package pbl6.ctsv.mghp.application;
import java.time.LocalDate;
import java.util.*;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import static pbl6.ctsv.mghp.application.EvaluationEntities.*;
import static pbl6.ctsv.mghp.application.EvidenceLifecycleEntities.*;
import static pbl6.ctsv.mghp.application.IntakeProblem.*;

/** Bounded extension of P08. Paper verification is not an MGHP award or publication. */
@Component @ConditionalOnProperty(name="ctsv.mghp.applications.enabled",havingValue="true")
class EvidenceEvaluationAccess {
 final EvidenceContextService c;final EvaluationRepository store;final DecisionRepository decisions;
 EvidenceEvaluationAccess(EvidenceContextService c,EvaluationRepository store,DecisionRepository decisions){this.c=c;this.store=store;this.decisions=decisions;}
 Context context(Evaluation e){var ctx=c.r.lockContext(e.evidenceContextId);c.requireMutable(ctx);return ctx;}
 boolean conflictingGrant(Evaluation e){return decisions.conflictingAward(e.processId,e.semesterId,e.scopeCode,e.roundId);}
 void source(Evaluation e){
  var ctx=context(e);var root=c.i.root(ctx.rootId);
  if(!Objects.equals(e.applicationId,root.id)||e.benefitId!=null||e.updateSubmissionId!=null||!Objects.equals(e.processId,root.processId)
   ||!ctx.semesterId.equals(e.semesterId)||!ctx.policyVersionId.equals(e.policyVersionId)||!ctx.scope.equals(e.scopeCode)||ctx.roundId==null)throw conflict("EVALUATION_SOURCE_CONFLICT");
  var sub=c.i.find(ApplicationEntities.Submission.class,e.submissionId);
  if(sub==null||!root.id.equals(sub.applicationId)||ctx.sourceSubmissionId!=null&&!ctx.sourceSubmissionId.equals(sub.id))throw conflict("EVALUATION_SOURCE_CONFLICT");
  c.config.requireReviewOpen(ctx.roundId);e.roundId=ctx.roundId;e.studentId=root.studentId;e.onlineChecklistId=null;
  if(c.i.rows("SELECT id FROM dbo.qua_trinh_theo_hoc WHERE id=? AND trang_thai_doi_chieu=N'verified'",e.processId).isEmpty())throw conflict("EVALUATION_SOURCE_CONFLICT");
  if(e.statusHistoryId!=null&&c.i.rows("SELECT id FROM dbo.lich_su_trang_thai_sv WHERE id=? AND qua_trinh_hoc_id=? AND hoc_ky_ap_dung_id=?",e.statusHistoryId,e.processId,e.semesterId).isEmpty())throw conflict("EVALUATION_SOURCE_CONFLICT");
  e.observedAt=(java.time.OffsetDateTime)c.i.student(root.studentId).get("observedAt");e.ruleVersion=Objects.toString(c.config.policy(ctx.policyVersionId).get("ruleVersion"),null);
 }
 Confirmation proof(Evaluation e,long document,long confirmation){
  var v=c.r.find(Confirmation.class,confirmation);
  if(!Boolean.TRUE.equals(v.finalized)||!"satisfied".equals(v.result)||!v.documentId.equals(document)||
   c.i.rows("SELECT id FROM dbo.mghp_nghia_vu_minh_chung WHERE ngu_canh_id=? AND xac_nhan_su_dung_id=? AND trang_thai=N'satisfied'",e.evidenceContextId,confirmation).isEmpty())throw conflict("EVALUATION_SOURCE_CONFLICT");
  return v;
 }
 boolean matchesRequirement(Confirmation v,Map<String,Object> req){
  var doc=c.i.find(ApplicationEntities.Document.class,v.documentId);
  if(doc.requirementId.toString().equals(req.get("id")))return true;
  return c.r.requirementType(Long.parseLong(req.get("id").toString()),v.typeId);
 }
 void ready(Evaluation e){
  var ctx=c.r.find(Context.class,e.evidenceContextId);var duties=c.r.duties(ctx.id);
  if(!"confirmed".equals(e.status)&&!"draft".equals(e.status))throw conflict("EVALUATION_NOT_READY");
  var requests=c.r.requests(ctx.id);if(requests.stream().anyMatch(s->SupplementRules.ACTIVE.contains(s.status)))throw conflict("SUPPLEMENT_NOT_READY");
  if(duties.stream().anyMatch(d->!Set.of("satisfied","unsatisfied").contains(d.status)))throw conflict("EVALUATION_NOT_READY");
  if(!"dat".equals(e.result)){
   if(!"khong_dat".equals(e.result)||e.reason==null||e.reason.isBlank()||!store.children(Period.class,e.id).isEmpty()
    ||duties.stream().noneMatch(d->"unsatisfied".equals(d.status))&&store.children(Criterion.class,e.id).stream().noneMatch(v->"khong_dat".equals(v.result)&&v.note!=null&&!v.note.isBlank())&&!conflictingGrant(e))throw conflict("EVALUATION_NOT_READY");return;
  }
  var policy=c.config.policy(e.policyVersionId);var criteria=store.children(Criterion.class,e.id);
  if(!EvaluationRules.ageReady(c.config.policyCode(e.policyVersionId),e.birthDateUsed,e.ageReferenceDate))throw conflict("EVALUATION_NOT_READY");
  for(var definition:pbl6.ctsv.mghp.configuration.IntakeConfiguration.list(policy,"criteria")){
   if(!Boolean.TRUE.equals(definition.get("required")))continue;
   var result=criteria.stream().filter(x->x.criterionId.toString().equals(definition.get("id"))).findFirst().orElse(null);
   if(result==null||!"dat".equals(result.result)&&!("khong_ap_dung".equals(result.result)&&Boolean.TRUE.equals(definition.get("conditional"))&&result.note!=null&&!result.note.isBlank()))throw conflict("EVALUATION_NOT_READY");
  }
  var term=c.i.row("SELECT ngay_bat_dau start,ngay_ket_thuc finish,trang_thai_xac_minh_moc state FROM dbo.hoc_ky WHERE id=?",e.semesterId);
  var process=c.i.row("SELECT trang_thai_doi_chieu state,thoi_diem_bat_dau start,ngay_ket_thuc_thuc_te finish FROM dbo.qua_trinh_theo_hoc WHERE id=?",e.processId);
  var window=EvaluationRules.window(c.config.policyCode(e.policyVersionId),policy,term,process);
  var periods=store.children(Period.class,e.id);if(periods.isEmpty()||e.timeEvidence==null||e.timeEvidence.isBlank())throw conflict("EVALUATION_NOT_READY");
  EvaluationRules.periods(periods.stream().map(p->new EvaluationRules.Interval(p.from,p.to)).toList(),window.from(),window.to());
  var uses=store.children(Evidence.class,e.id);if(uses.isEmpty())throw conflict("EVALUATION_NOT_READY");
  for(var use:uses){if(use.evidenceConfirmationId==null||!"dat".equals(use.result))throw conflict("EVALUATION_NOT_READY");var v=proof(e,use.documentId,use.evidenceConfirmationId);
   if(!Boolean.TRUE.equals(v.finalized))throw conflict("EVIDENCE_SOURCE_CONFLICT");}
  for(var period:periods)for(var group:pbl6.ctsv.mghp.configuration.IntakeConfiguration.list(policy,"documentGroups")){
   int count=0;for(var req:pbl6.ctsv.mghp.configuration.IntakeConfiguration.list(group,"documents")){
    if(uses.stream().anyMatch(use->{var v=c.r.find(Confirmation.class,use.evidenceConfirmationId);return matchesRequirement(v,req)
     &&EvidenceLifecycleRules.covers(v.proofFrom,v.proofUntil,period.from,period.to)&&EvidenceLifecycleRules.covers(use.from,use.to,period.from,period.to)
     &&(v.expiresOn==null||!v.expiresOn.isBefore(period.to));}))count++;
   }
   if(count<((Number)group.get("minimumRequired")).intValue())throw conflict("EVIDENCE_PERIOD_NOT_COVERED");
  }
 }
}
