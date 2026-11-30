package pbl6.ctsv.mghp.application;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import pbl6.ctsv.foundation.api.FoundationAccess.Identity;
import static pbl6.ctsv.mghp.application.ApplicationEntities.*;
import static pbl6.ctsv.mghp.application.EvidenceLifecycleEntities.*;
import static pbl6.ctsv.mghp.application.IntakeRules.*;
import static pbl6.ctsv.mghp.application.IntakeProblem.*;

@Service @ConditionalOnProperty(name="ctsv.mghp.applications.enabled",havingValue="true")
class EvidenceVerificationService {
 final EvidenceRequestService requests;final EvidenceContextService c;final IntakeRepository i;final EvidenceLifecycleRepository r;
 EvidenceVerificationService(EvidenceRequestService requests){this.requests=requests;this.c=requests.c;this.i=requests.i;this.r=requests.r;}
 SupplementItem lock(Identity actor,long id,String tag){var x=i.find(SupplementItem.class,id);if(x==null||x.evidenceDutyId==null)throw missing();
  var s=requests.writable(actor,x.supplementId,tag);if(!"responded".equals(s.status)||x.result!=null&&EvidenceLifecycleRules.FINAL_RESULTS.contains(x.result))throw conflict("SUPPLEMENT_STATE_CONFLICT");return x;}
 ApplicationReads.Detail check(Identity actor,long id,JsonNode n,String tag){
  shape(n,List.of("kind","result","note"));var x=lock(actor,id,tag);if(x.responseDocumentId==null)throw conflict("EVIDENCE_CHECKS_INCOMPLETE");
  String kind=SupplementService.choice(n,"kind",EvidenceLifecycleRules.CHECK_KINDS),result=SupplementService.choice(n,"result",Set.of("pass","fail","needs_verification","not_applicable"));
  var previous=i.children(DocumentCheck.class,"documentId",x.responseDocumentId,"id desc").stream().filter(v->kind.equals(v.kind)).findFirst().orElse(null);
  var v=new DocumentCheck();v.documentId=x.responseDocumentId;v.kind=kind;v.result=result;v.note=text(n.get("note"),"note",4000,false);v.actorId=actor.userId();v.checkedAt=c.now();v.previousId=previous==null?null:previous.id;i.save(v);
  var s=i.supplement(x.supplementId);r.touch(s);return requests.view(s);
 }
 ApplicationReads.Detail confirm(Identity actor,long id,JsonNode n,String tag){
  shape(n,List.of("result","reason","expiryKind","issuedOn","expiresOn","proofFrom","proofUntil","checkIds","sourceConfirmationId"));var x=lock(actor,id,tag);var s=i.supplement(x.supplementId);
  var duty=r.find(Duty.class,x.evidenceDutyId);var context=r.find(Context.class,s.evidenceContextId);
  String result=SupplementService.choice(n,"result",Set.of("satisfied","unsatisfied"));String reason=text(n.get("reason"),"reason",4000,!result.equals("satisfied"));
  if(x.responseDocumentId==null){
   if(!result.equals("unsatisfied"))throw conflict("EVIDENCE_CHECKS_INCOMPLETE");
   x.result=result;x.reviewerId=actor.userId();x.reviewedAt=c.now();duty.status=result;r.touch(s);
   c.audit(context,s,duty.id,actor,"EL_MISSING_UNSATISFIED",reason,null,null,s.contentRevisionId);return requests.view(s);
  }
  var document=i.find(Document.class,x.responseDocumentId);var submission=i.find(Submission.class,document.versionId);
  if(!Objects.equals(submission.supplementId,s.id)||!Objects.equals(submission.evidenceContextId,context.id)||!Objects.equals(document.evidenceTypeId,duty.typeId)||!Objects.equals(document.evidenceSubject,duty.subject))throw conflict("EVIDENCE_SOURCE_CONFLICT");
  var v=new Confirmation();v.documentId=document.id;v.submissionId=document.versionId;v.contextId=context.id;v.itemId=x.id;v.typeId=duty.typeId;v.subject=duty.subject;
  v.result=result;v.reason=reason;v.expiryKind=SupplementService.choice(n,"expiryKind",Set.of("dated","none","unknown"));
  v.issuedOn=date(n.get("issuedOn"),"issuedOn",false);v.expiresOn=date(n.get("expiresOn"),"expiresOn",false);v.proofFrom=date(n.get("proofFrom"),"proofFrom",false);v.proofUntil=date(n.get("proofUntil"),"proofUntil",false);
  EvidenceLifecycleRules.dates(v.expiryKind,v.expiresOn,v.proofFrom,v.proofUntil);if(v.issuedOn!=null&&v.expiresOn!=null&&v.issuedOn.isAfter(v.expiresOn))throw invalid("issuedOn");
  var ids=array(n.get("checkIds"),"checkIds",false).stream().map(a->id(a,"checkIds")).toList();if(ids.size()>5||new HashSet<>(ids).size()!=ids.size())throw invalid("checkIds");
  var checks=ids.stream().map(a->r.find(DocumentCheck.class,a)).toList();
  for(var check:checks){if(!document.id.equals(check.documentId))throw invalid("checkIds");
   if(!i.rows("SELECT id FROM dbo.mghp_ket_qua_kiem_tra_giay_to WHERE giay_to_ho_so_id=? AND loai_kiem_tra=? AND id>?",document.id,check.kind,check.id).isEmpty())throw conflict("EVIDENCE_CHECKS_INCOMPLETE");}
  var rule=c.parse(duty.rules);boolean hard=rule.path("hardCopy").asBoolean();
  if(result.equals("satisfied")){
   if(!EvidenceLifecycleRules.checksReady(document.id,hard,checks.stream().map(a->new EvidenceLifecycleRules.Check(a.id,a.documentId,a.kind,a.result)).toList()))throw conflict("EVIDENCE_CHECKS_INCOMPLETE");
   var term=i.row("SELECT ngay_bat_dau starts,ngay_ket_thuc ends FROM dbo.hoc_ky WHERE id=?",context.semesterId);
   var start=(java.time.LocalDate)term.get("starts");var end=(java.time.LocalDate)term.get("ends");
   if(!EvidenceLifecycleRules.covers(v.proofFrom,v.proofUntil,start,end)||v.expiresOn!=null&&v.expiresOn.isBefore(end)||v.expiryKind.equals("unknown"))throw conflict("EVIDENCE_PERIOD_NOT_COVERED");
  }
  v.sourceId=nullableId(n,"sourceConfirmationId");
  if(v.sourceId!=null){var old=r.find(Confirmation.class,v.sourceId);
   if(!"satisfied".equals(old.result)||!old.typeId.equals(duty.typeId)||!old.subject.equals(duty.subject)||!r.find(Context.class,old.contextId).rootId.equals(context.rootId)||!Objects.equals(document.sourceDocumentId,old.documentId))throw invalid("sourceConfirmationId");}
  v.rules=duty.rules;v.actorId=actor.userId();v.at=c.now();v.dutyId=duty.id;v.finalized=false;r.save(v);
  for(var check:checks){var b=new ConfirmationBasis();b.confirmationId=v.id;b.documentId=document.id;b.checkId=check.id;b.kind=check.kind;r.save(b);}
  r.flush();v.finalized=true;r.flush();x.result=result;x.reviewerId=actor.userId();x.reviewedAt=c.now();duty.status=result;duty.confirmationId=v.id;r.touch(s);
  c.audit(context,s,duty.id,actor,"EL_VERIFY_FINAL",reason==null?"Giấy đã được xác minh cho học kỳ đang xử lý.":reason,null,null,s.contentRevisionId);
  return requests.view(s);
 }
}
