package pbl6.ctsv.mghp.application;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import pbl6.ctsv.foundation.api.FoundationAccess.Identity;
import static pbl6.ctsv.mghp.application.ApplicationEntities.*;
import static pbl6.ctsv.mghp.application.EvidenceLifecycleEntities.*;
import static pbl6.ctsv.mghp.application.IntakeRules.*;
import static pbl6.ctsv.mghp.application.IntakeProblem.*;

/** Explicit present-day aggregate over historical observations. Never invents a past verification or student response. */
@Service @ConditionalOnProperty(name="ctsv.mghp.applications.enabled",havingValue="true")
class EvidenceExistingPaperService {
 final EvidenceContextService c;final EvidenceLifecycleRepository r;final IntakeRepository i;
 EvidenceExistingPaperService(EvidenceContextService c){this.c=c;this.r=c.r;this.i=c.i;}
 ApplicationReads.Detail confirm(Identity actor,long dutyId,JsonNode n,String tag){
  shape(n,List.of("documentId","reason","expiryKind","issuedOn","expiresOn","proofFrom","proofUntil","checkIds"));
  var duty=r.find(Duty.class,dutyId);var ctx=c.writable(actor,duty.contextId,tag);
  if(!"needed".equals(duty.status)||duty.confirmationId!=null)throw conflict("SUPPLEMENT_STATE_CONFLICT");
  var doc=r.find(Document.class,id(n.get("documentId"),"documentId"));var submission=r.find(Submission.class,doc.versionId);
  if(!ctx.rootId.equals(submission.applicationId)||!doc.requirementId.equals(duty.requirementId)&&!r.documentType(doc.id,duty.typeId))throw conflict("EVIDENCE_SOURCE_CONFLICT");
  var v=new Confirmation();v.documentId=doc.id;v.submissionId=doc.versionId;v.contextId=ctx.id;v.dutyId=duty.id;v.typeId=duty.typeId;v.subject=duty.subject;v.result="satisfied";v.reason=text(n.get("reason"),"reason",4000,false);
  if(v.reason==null||v.reason.isBlank())v.reason="Đã kiểm căn cứ hiện có và xác minh metadata cho học kỳ đang xử lý.";
  v.expiryKind=SupplementService.choice(n,"expiryKind",Set.of("dated","none","unknown"));v.issuedOn=date(n.get("issuedOn"),"issuedOn",false);v.expiresOn=date(n.get("expiresOn"),"expiresOn",false);
  v.proofFrom=date(n.get("proofFrom"),"proofFrom",true);v.proofUntil=date(n.get("proofUntil"),"proofUntil",true);EvidenceLifecycleRules.dates(v.expiryKind,v.expiresOn,v.proofFrom,v.proofUntil);
  var term=i.row("SELECT ngay_bat_dau starts,ngay_ket_thuc ends FROM dbo.hoc_ky WHERE id=?",ctx.semesterId);
  if(!EvidenceLifecycleRules.covers(v.proofFrom,v.proofUntil,(LocalDate)term.get("starts"),(LocalDate)term.get("ends"))||v.expiresOn!=null&&v.expiresOn.isBefore((LocalDate)term.get("ends"))||v.expiryKind.equals("unknown"))throw conflict("EVIDENCE_PERIOD_NOT_COVERED");
  c.requirePeriodicSource(ctx,duty,doc.id);
  var ids=array(n.get("checkIds"),"checkIds",true).stream().map(a->id(a,"checkIds")).toList();if(ids.size()>5||new HashSet<>(ids).size()!=ids.size())throw invalid("checkIds");
  var checks=ids.stream().map(a->r.find(DocumentCheck.class,a)).toList();
  for(var check:checks)if(!doc.id.equals(check.documentId)||!i.rows("SELECT id FROM dbo.mghp_ket_qua_kiem_tra_giay_to WHERE giay_to_ho_so_id=? AND loai_kiem_tra=? AND id>?",doc.id,check.kind,check.id).isEmpty())throw conflict("EVIDENCE_CHECKS_INCOMPLETE");
  if(!EvidenceLifecycleRules.checksReady(doc.id,c.parse(duty.rules).path("hardCopy").asBoolean(),checks.stream().map(x->new EvidenceLifecycleRules.Check(x.id,x.documentId,x.kind,"hard_copy".equals(x.kind)&&"received".equals(x.result)?"pass":x.result)).toList()))throw conflict("EVIDENCE_CHECKS_INCOMPLETE");
  var root=i.find(Application.class,ctx.rootId);long owner=((Number)i.row("SELECT nguoi_dung_id owner FROM dbo.sinh_vien WHERE id=?",root.studentId).get("owner")).longValue();i.fileHash(owner,i.fileId(doc),root);
  v.rules=duty.rules;v.actorId=actor.userId();v.at=c.now();v.finalized=false;r.save(v);
  for(var check:checks){var basis=new ConfirmationBasis();basis.confirmationId=v.id;basis.documentId=doc.id;basis.checkId=check.id;basis.kind=check.kind;r.save(basis);}
  r.flush();v.finalized=true;r.flush();duty.confirmationId=v.id;duty.status="satisfied";r.touch(ctx);
  c.audit(ctx,null,duty.id,actor,"EL_VERIFY_EXISTING_PAPER",v.reason,null,null,null);return c.duty(actor,dutyId);
 }
}
