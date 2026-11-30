package pbl6.ctsv.mghp.application;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import pbl6.ctsv.foundation.api.FoundationAccess.Identity;
import static pbl6.ctsv.mghp.application.ApplicationEntities.*;
import static pbl6.ctsv.mghp.application.EvidenceLifecycleEntities.*;
import static pbl6.ctsv.mghp.application.IntakeMapping.*;
import static pbl6.ctsv.mghp.application.IntakeRules.*;
import static pbl6.ctsv.mghp.application.IntakeProblem.*;

@Service @ConditionalOnProperty(name="ctsv.mghp.applications.enabled",havingValue="true")
class EvidenceObligationService {
 final EvidenceContextService c;final EvidenceLifecycleRepository r;final IntakeRepository i;
 EvidenceObligationService(EvidenceContextService c){this.c=c;this.r=c.r;this.i=c.i;}
 ApplicationReads.Detail note(Identity actor,long id,JsonNode n,String tag){shape(n,List.of("reason"));var d=r.find(Duty.class,id);var ctx=c.writable(actor,d.contextId,tag);
  c.audit(ctx,null,id,actor,"EL_DUTY_NOTE",SupplementService.reason(n),null,null,null);r.touch(ctx);return c.duty(actor,id);}
 ApplicationReads.Detail reuse(Identity actor,long id,JsonNode n,String tag){shape(n,List.of("confirmationId","reason"));var d=r.find(Duty.class,id);var ctx=c.writable(actor,d.contextId,tag);
  if(!"needed".equals(d.status))throw conflict("SUPPLEMENT_STATE_CONFLICT");
  var proof=r.find(Confirmation.class,id(n.get("confirmationId"),"confirmationId"));var old=r.find(Context.class,proof.contextId);
  if(!Boolean.TRUE.equals(proof.finalized)||!ctx.rootId.equals(old.rootId)||!d.typeId.equals(proof.typeId)||!d.subject.equals(proof.subject)||!"satisfied".equals(proof.result)
   ||!i.rows("SELECT id FROM dbo.mghp_xac_nhan_minh_chung WHERE thay_the_id=?",proof.id).isEmpty())throw conflict("EVIDENCE_SOURCE_CONFLICT");
  var term=i.row("SELECT ngay_bat_dau starts,ngay_ket_thuc ends,nam_hoc_nguon academicYear FROM dbo.hoc_ky WHERE id=?",ctx.semesterId);
  if(!EvidenceLifecycleRules.covers(proof.proofFrom,proof.proofUntil,(LocalDate)term.get("starts"),(LocalDate)term.get("ends"))||proof.expiresOn!=null&&proof.expiresOn.isBefore((LocalDate)term.get("ends"))||"unknown".equals(proof.expiryKind))throw conflict("EVIDENCE_PERIOD_NOT_COVERED");
  c.requirePeriodicSource(ctx,d,proof.documentId);
  var rule=c.parse(d.rules);var flags=rule.path("configuration");
  if(flags.path("eachSemester").asBoolean()&&!old.semesterId.equals(ctx.semesterId))throw conflict("EVIDENCE_PERIOD_NOT_COVERED");
  if(flags.path("eachAcademicYear").asBoolean()){
   var oldYear=i.row("SELECT nam_hoc_nguon academicYear FROM dbo.hoc_ky WHERE id=?",old.semesterId).get("academicYear");
   if(term.get("academicYear")==null||!term.get("academicYear").equals(oldYear))throw conflict("EVIDENCE_PERIOD_NOT_COVERED");
  }
  var basis=i.rows("SELECT b.kiem_tra_id id,b.loai_kiem_tra kind,k.ket_qua result FROM dbo.mghp_can_cu_xac_nhan_minh_chung b JOIN dbo.mghp_ket_qua_kiem_tra_giay_to k ON k.id=b.kiem_tra_id WHERE b.xac_nhan_id=?",proof.id);
  if(!EvidenceLifecycleRules.checksReady(proof.documentId,rule.path("hardCopy").asBoolean(),basis.stream().map(b->new EvidenceLifecycleRules.Check(((Number)b.get("id")).longValue(),proof.documentId,b.get("kind").toString(),"hard_copy".equals(b.get("kind"))&&"received".equals(b.get("result"))?"pass":b.get("result").toString())).toList()))throw conflict("EVIDENCE_CHECKS_INCOMPLETE");
  d.confirmationId=proof.id;d.status="satisfied";r.touch(ctx);c.audit(ctx,null,d.id,actor,"EL_REUSE_VERIFIED",SupplementService.reason(n),null,null,null);return c.duty(actor,id);
 }
 Object scan(Identity actor,JsonNode n){
  if(n.size()==1)shape(n,List.of("semesterId"));else shape(n,List.of("semesterId","afterRootId","size"));
  long term=id(n.get("semesterId"),"semesterId"),after=n.hasNonNull("afterRootId")?id(n.get("afterRootId"),"afterRootId"):0;
  int size=n.has("size")?page(n.path("size").asText(),"size",50,1,100):50;c.config.lockWrites();
  var calendar=i.row("SELECT ngay_bat_dau starts,ngay_ket_thuc ends FROM dbo.hoc_ky WHERE id=?",term);if(calendar.get("starts")==null||calendar.get("ends")==null)throw invalid("semesterId");
  var roots=i.rows("""
   SELECT TOP(?) h.id,h.phien_ban_chinh_sach_id policy FROM dbo.mghp_ho_so h
   WHERE h.id>? AND EXISTS(SELECT 1 FROM dbo.mghp_danh_gia_dieu_kien e JOIN dbo.mghp_ket_qua_hoc_ky k ON k.danh_gia_dieu_kien_id=e.id
   JOIN dbo.mghp_dong_qd d ON d.id=k.dong_qd_id JOIN dbo.mghp_cong_bo p ON p.phien_ban_qd_id=d.phien_ban_qd_id WHERE e.ho_so_nguon_id=h.id)
   ORDER BY h.id
   """,size,after);
  int created=0,missingConfig=0;long cursor=after;
  for(var row:roots){long root=((Number)row.get("id")).longValue();cursor=root;long policy=((Number)row.get("policy")).longValue();
   var requirements=r.requirementOptions(policy);var configured=requirements.stream().filter(q->q.get("rules")!=null).toList();
   if(configured.isEmpty()){missingConfig++;continue;}
   var previous=i.rows("SELECT id,trang_thai state FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung WHERE ho_so_id=? AND hoc_ky_id=? AND phien_ban_chinh_sach_id=? ORDER BY so_vong DESC",root,term,policy);
   Context ctx=previous.isEmpty()?null:r.find(Context.class,((Number)previous.getFirst().get("id")).longValue());
   if(ctx!=null&&(r.sealed(ctx)||c.superseded(ctx)))continue;
   for(var req:configured){var rule=c.parse(req.get("rules").toString());boolean periodic=rule.path("eachSemester").asBoolean()||rule.path("eachAcademicYear").asBoolean();
    var temporary=new Context();temporary.policyVersionId=policy;long type=c.resolveType(temporary,req);String subject=Objects.toString(req.get("subject"),"theo_yeu_cau_chinh_sach");
    var proofs=r.confirmations(root,type,subject);boolean expires=rule.path("trackActualExpiry").asBoolean()&&proofs.stream().anyMatch(p->"satisfied".equals(p.result)&&p.expiresOn!=null&&!p.expiresOn.isAfter(LocalDate.now(c.clock).plusDays(30)));
    boolean missingDates=rule.path("trackActualExpiry").asBoolean()&&(proofs.isEmpty()||"unknown".equals(proofs.getFirst().expiryKind));
    if(!periodic&&!expires&&!missingDates)continue;
    if(ctx==null){
     var pv=c.config.policy(policy);var body=c.codec.json.createObjectNode().put("semesterId",Long.toString(term)).put("policyVersionId",Long.toString(policy)).put("scopeCode",pv.get("scopeCode").toString()).putNull("roundId").put("reason","Rà soát quy tắc minh chứng theo học kỳ");
     long context=Long.parseLong(c.create(actor,root,body,c.reads.detail(i.root(root)).tag()).body().get("id").toString());ctx=r.find(Context.class,context);
    }
    if(r.duties(ctx.id).stream().anyMatch(d->d.typeId==type&&d.subject.equals(subject)))continue;
    var d=new Duty();d.contextId=ctx.id;d.typeId=type;d.requirementId=((Number)req.get("id")).longValue();d.subject=subject;d.rules=c.ruleSnapshot(req);d.reason=periodic&&expires?"Đến kỳ bổ sung và giấy sắp/đã hết hạn":periodic?"Đến kỳ bổ sung minh chứng":missingDates?"Cần xác minh metadata ngày của giấy":"Giấy sắp/đã hết hạn cần rà soát";
    d.neededBy=(LocalDate)calendar.get("starts");d.status="needed";d.actorId=actor.userId();d.at=c.now();r.save(d);created++;c.audit(ctx,null,d.id,actor,"EL_RULE_DUTY",d.reason,null,null,null);
   }
   if(ctx!=null)r.touch(ctx);
  }
  return map("processed",roots.size(),"created",created,"missingRuleConfiguration",missingConfig,"nextRootId",roots.size()==size?cursor:null);
 }
}
