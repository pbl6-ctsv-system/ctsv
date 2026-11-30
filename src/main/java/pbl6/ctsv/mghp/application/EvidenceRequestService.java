package pbl6.ctsv.mghp.application;
import com.fasterxml.jackson.databind.*;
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
class EvidenceRequestService {
 record Accepted(ApplicationReads.Detail detail,boolean replay){}
 final EvidenceContextService c;final EvidenceLifecycleRepository r;final IntakeRepository i;
 EvidenceRequestService(EvidenceContextService c){this.c=c;this.r=c.r;this.i=c.i;}
 Supplement scoped(Identity actor,long id){var s=i.find(Supplement.class,id);if(s==null||s.evidenceContextId==null)throw missing();c.context(actor,s.evidenceContextId);return s;}
 Supplement writable(Identity actor,long id,String tag){c.config.lockWrites();var read=scoped(actor,id);var context=r.lockContext(read.evidenceContextId);
  var s=i.supplement(id);ApplicationReads.matchTag(view(s).tag(),tag);c.requireMutable(context);return s;}
 ApplicationReads.Detail get(Identity actor,long id){return view(scoped(actor,id));}
 List<SupplementItem> items(Supplement s){return i.children(SupplementItem.class,"supplementId",s.id,"id");}
 Map<String,Object> itemBody(SupplementItem x){
  var d=r.find(Duty.class,x.evidenceDutyId);var docs=new ArrayList<Map<String,Object>>();
  if(x.responseDocumentId!=null){var doc=i.find(Document.class,x.responseDocumentId);docs.add(map("id",doc.id,"fileId",i.fileId(doc),"issuedOn",doc.issuedOn,"expiresOn",doc.expiresOn,"issuer",doc.issuer,"documentNumber",doc.documentNumber,"sourceDocumentId",doc.sourceDocumentId));}
  var confirmations=i.rows("SELECT id,ket_qua result,ly_do reason,loai_thoi_han expiryKind,ngay_het_han expiresOn,chung_minh_tu proofFrom,chung_minh_den proofUntil FROM dbo.mghp_xac_nhan_minh_chung WHERE muc_bo_sung_id=? ORDER BY id",x.id).stream().map(IntakeMapping::wire).toList();
  var checks=x.responseDocumentId==null?List.of():i.rows("SELECT id,loai_kiem_tra kind,ket_qua result,ghi_chu note,thoi_diem_thao_tac checkedAt FROM dbo.mghp_ket_qua_kiem_tra_giay_to WHERE giay_to_ho_so_id=? ORDER BY id",x.responseDocumentId).stream().map(IntakeMapping::wire).toList();
  return map("id",x.id,"duty",c.dutyBody(d),"receiptMode",x.receiptMode,"responseDocumentId",x.responseDocumentId,"reviewResult",x.result,"reviewedAt",x.reviewedAt,"documents",docs,"checks",checks,"confirmations",confirmations);
 }
 ApplicationReads.Detail view(Supplement s){
  var context=r.find(Context.class,s.evidenceContextId);var root=i.find(Application.class,s.applicationId);
  var revisions=r.revisions(s.id).stream().map(v->map("id",v.id,"number",v.number,"reason",v.reason,"deadline",v.deadline,"roundAtIssue",v.roundId,"issuedAt",v.at,"items",i.rows("SELECT id,nghia_vu_id dutyId,quy_tac_ap_dung rules,ly_do reason FROM dbo.mghp_muc_phien_ban_bo_sung WHERE phien_ban_id=? ORDER BY id",v.id).stream().map(IntakeMapping::wire).toList())).toList();
  var body=map("id",s.id,"contextId",s.evidenceContextId,"application",summary(root),"semesterId",s.evidenceSemesterId,"roundId",context.roundId,
   "student",wire(i.row("SELECT mssv code,ho_ten name FROM dbo.sinh_vien WHERE id=?",root.studentId)),
   "semester",wire(i.row("SELECT id,ten name,nam_hoc_nguon academicYear,ngay_bat_dau starts,ngay_ket_thuc ends FROM dbo.hoc_ky WHERE id=?",s.evidenceSemesterId)),
   "status",s.status,"reason",s.reason,"deadline",s.deadline,"respondedAt",s.respondedAt,"closedAt",s.closedAt,"outcome",s.closureOutcome,
   "revisionId",s.contentRevisionId,"items",items(s).stream().map(this::itemBody).toList(),"revisions",revisions,"history",c.history(context.id),
   "overdue",Set.of("open","expired").contains(s.status)&&c.clock.instant().isAfter(s.deadline.toInstant()),
   "canRespond",!r.sealed(context)&&EvidenceLifecycleRules.canRespond(s.status,s.deadline.toInstant(),c.clock.instant()),
   "canEdit",!r.sealed(context)&&"open".equals(s.status)&&!c.clock.instant().isAfter(s.deadline.toInstant()),
   "sourceSealed",r.sealed(context));
  return new ApplicationReads.Detail(body,c.codec.tag("EL-request:"+s.id,Map.of("fence",HexFormat.of().formatHex(s.fence),"body",body)));
 }
 List<Long> dutyIds(JsonNode n){var ids=array(n.get("dutyIds"),"dutyIds",true).stream().map(v->id(v,"dutyIds")).toList();if(ids.size()>100||new HashSet<>(ids).size()!=ids.size())throw invalid("dutyIds");return ids;}
 OffsetDateTime deadline(JsonNode n){try{var v=Instant.parse(text(n.get("deadline"),"deadline",64,true));if(!v.isAfter(c.clock.instant())||v.getNano()%100!=0)throw invalid("deadline");return v.atOffset(ZoneOffset.UTC);}catch(DateTimeException e){throw invalid("deadline");}}
 Accepted create(Identity actor,long contextId,JsonNode n,String tag){
  shape(n,List.of("operationId","reason","deadline","dutyIds"));var op=operation(n.get("operationId"));c.config.lockWrites();i.lockOperation(op);
  var context=c.context(actor,contextId);var previous=i.rows("SELECT id FROM dbo.mghp_yeu_cau_bo_sung WHERE ma_phat_hanh=?",op.toString());
  if(!previous.isEmpty()){
   var s=scoped(actor,((Number)previous.getFirst().get("id")).longValue());var first=r.revisions(s.id).getFirst();
   var old=i.rows("SELECT nghia_vu_id id FROM dbo.mghp_muc_phien_ban_bo_sung WHERE phien_ban_id=?",first.id).stream().map(v->((Number)v.get("id")).longValue()).collect(java.util.stream.Collectors.toSet());
   if(!s.evidenceContextId.equals(contextId)||!first.reason.equals(SupplementService.reason(n))||!first.deadline.toInstant().equals(Instant.parse(n.path("deadline").asText()))||!old.equals(new HashSet<>(dutyIds(n))))throw conflict("SUBMISSION_KEY_CONFLICT");
   return new Accepted(view(s),true);
  }
  context=c.writable(actor,contextId,tag);var ids=dutyIds(n);var due=deadline(n);var reason=SupplementService.reason(n);
  var root=i.root(context.rootId);if(!i.rows("SELECT id FROM dbo.mghp_yeu_cau_bo_sung WHERE ho_so_id=? AND trang_thai IN(N'open',N'responded',N'expired')",root.id).isEmpty())throw conflict("SUPPLEMENT_ACTIVE_EXISTS");
  var s=new Supplement();s.applicationId=root.id;s.baseVersionId=i.versions(root.id).getFirst().id;s.evidenceContextId=context.id;s.evidenceSemesterId=context.semesterId;
  s.receivingRoundId=context.roundId;s.updateType="periodic_update";s.status="open";s.dispatchId=op;s.reason=reason;s.deadline=due;s.requestedBy=actor.userId();s.requestedAt=c.now();
  s.number=((Number)i.row("SELECT COALESCE(MAX(so_vong),0)+1 n FROM dbo.mghp_yeu_cau_bo_sung WHERE ho_so_id=?",root.id).get("n")).intValue();i.save(s);
  revision(context,s,ids,actor,reason,due);context.status="processing";r.touch(context);r.refresh(s);return new Accepted(view(s),false);
 }
 ApplicationReads.Detail edit(Identity actor,long id,JsonNode n,String tag){shape(n,List.of("reason","deadline","dutyIds"));var s=writable(actor,id,tag);var context=r.find(Context.class,s.evidenceContextId);
  if(!"open".equals(s.status)||s.respondedAt!=null||c.clock.instant().isAfter(s.deadline.toInstant()))throw conflict("SUPPLEMENT_CONTENT_LOCKED");
  var ids=dutyIds(n);if(!ids.containsAll(items(s).stream().map(x->x.evidenceDutyId).toList()))throw invalid("dutyIds");
  revision(context,s,ids,actor,SupplementService.reason(n),deadline(n));r.touch(s);return view(s);
 }
 void revision(Context context,Supplement s,List<Long> ids,Identity actor,String reason,OffsetDateTime due){
  var rev=new ContentRevision();rev.requestId=s.id;rev.number=r.revisions(s.id).size()+1;rev.reason=reason;rev.deadline=due;rev.actorId=actor.userId();rev.at=c.now();rev.roundId=context.roundId;r.save(rev);
  var existing=items(s);for(long id:ids){var d=r.find(Duty.class,id);if(!d.contextId.equals(context.id))throw missing();if("satisfied".equals(d.status))throw conflict("EVIDENCE_ALREADY_PLANNED");
   var content=new ContentItem();content.revisionId=rev.id;content.dutyId=d.id;content.rules=d.rules;content.reason=d.reason;r.save(content);
   var x=existing.stream().filter(v->v.evidenceDutyId.equals(d.id)).findFirst().orElse(null);
   if(x==null){x=new SupplementItem();x.supplementId=s.id;x.evidenceDutyId=d.id;x.requirementId=d.requirementId;x.semesterId=context.semesterId;x.type="document";x.reason=d.reason;i.save(x);}
   x.contentItemId=content.id;d.status="waiting";
  }
  var old=s.deadline;s.contentRevisionId=rev.id;s.reason=reason;s.deadline=due;r.flush();
  c.audit(context,s,null,actor,"EL_REQUEST_REVISION",reason,old,due,rev.id);notify(context,s,actor,rev.id,"Yêu cầu cập nhật minh chứng");
 }
 ApplicationReads.Detail extend(Identity actor,long id,JsonNode n,String tag){shape(n,List.of("deadline","reason","exceptional"));var s=writable(actor,id,tag);var context=r.find(Context.class,s.evidenceContextId);
  Boolean exception=bool(n.get("exceptional"),"exceptional");if(exception==null)throw invalid("exceptional");
  if(!EvidenceLifecycleRules.canExtend(s.status,s.deadline.toInstant(),c.clock.instant(),exception,r.sealed(context)))throw conflict("SUPPLEMENT_EXCEPTION_NOT_ALLOWED");
  var due=deadline(n);if(!due.isAfter(s.deadline))throw invalid("deadline");var reason=SupplementService.reason(n);var old=s.deadline;
  revision(context,s,items(s).stream().map(x->x.evidenceDutyId).toList(),actor,s.reason,due);s.status="open";r.touch(s);
  c.audit(context,s,null,actor,exception?"EL_EXCEPTION_EXTEND":"EL_EXTEND",reason,old,due,s.contentRevisionId);return view(s);
 }
 ApplicationReads.Detail close(Identity actor,long id,JsonNode n,String tag,boolean cancel){shape(n,List.of("reason"));var s=writable(actor,id,tag);var context=r.find(Context.class,s.evidenceContextId);
  String outcome=cancel?"cancelled":EvidenceLifecycleRules.outcome(s.status,s.deadline.toInstant(),c.clock.instant(),items(s).stream().map(x->x.result).toList());
  if(!SupplementRules.ACTIVE.contains(s.status))throw conflict("SUPPLEMENT_STATE_CONFLICT");
  for(var x:items(s)){var d=r.find(Duty.class,x.evidenceDutyId);
   if(cancel){if(!EvidenceLifecycleRules.FINAL_RESULTS.contains(Objects.toString(x.result,"")))d.status="needed";}else if("no_response".equals(outcome)){x.result="unsatisfied";x.reviewerId=actor.userId();x.reviewedAt=c.now();d.status="unsatisfied";}
  }
  s.closureOutcome=outcome;s.status=cancel?"cancelled":"completed";s.closedAt=c.now();r.refresh(s);
  context.status=r.duties(context.id).stream().allMatch(d->Set.of("satisfied","unsatisfied").contains(d.status))?"resolved":"planning";r.touch(context);
  c.audit(context,s,null,actor,cancel?"EL_CANCEL":"EL_COMPLETE",SupplementService.reason(n),null,null,s.contentRevisionId);notify(context,s,actor,s.contentRevisionId,"Đã xử lý yêu cầu cập nhật minh chứng");return view(s);
 }
 void notify(Context context,Supplement s,Identity actor,long revision,String title){
  var root=i.find(Application.class,context.rootId);var owner=i.row("SELECT nguoi_dung_id owner FROM dbo.sinh_vien WHERE id=?",root.studentId).get("owner");if(!(owner instanceof Long user))throw conflict("IDENTITY_MAPPING_REQUIRED");
  var n=new Notification();n.module="MGHP";n.title=title;n.content=title+" · "+root.code+" · phiên bản "+r.find(ContentRevision.class,revision).number;
  n.category="mghp";n.objectType="mghp_yeu_cau_bo_sung";n.objectId=s.id.toString();n.actionUrl="/mghp/minh-chung?yeu-cau="+s.id+"&phien-ban="+revision;n.deadline=s.deadline;
  n.status="published";n.publishedAt=c.now();n.createdAt=c.now();n.createdBy=actor.userId();i.save(n);var recipient=new Recipient();recipient.notificationId=n.id;recipient.userId=user;recipient.createdAt=c.now();i.save(recipient);
 }
}
