package pbl6.ctsv.mghp.application;
import com.fasterxml.jackson.databind.JsonNode;import java.time.*;import java.util.*;
import org.springframework.stereotype.Service;import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import pbl6.ctsv.foundation.api.FoundationAccess.Identity;
import static pbl6.ctsv.mghp.application.IntakeMapping.*;import static pbl6.ctsv.mghp.application.IntakeRules.*;
import static pbl6.ctsv.mghp.application.EvidenceLifecycleEntities.*;
@Service @ConditionalOnProperty(name="ctsv.mghp.applications.enabled",havingValue="true")
class ReviewContinuationService {
 record Accepted(Map<String,Object> body,boolean replay){}
 final ReviewContinuationRepository r;final EvidenceContextService c;final IntakeRepository i;
 ReviewContinuationService(ReviewContinuationRepository r,EvidenceContextService c){this.r=r;this.c=c;this.i=c.i;}
 String blocked(Map<String,Object> round){
  if(!"open".equals(round.get("state"))||round.get("onlineClosedAt")!=null||round.get("sealedAt")!=null)return "Đợt phải đang công khai và chưa chốt tiếp nhận.";
  if(round.get("opensAt")==null||round.get("deadline")==null||c.clock.instant().isBefore(((OffsetDateTime)round.get("opensAt")).toInstant())||c.clock.instant().isAfter(((OffsetDateTime)round.get("deadline")).toInstant()))return "Chưa đến hoặc đã hết thời hạn tiếp nhận.";return null;
 }
 String tag(Map<String,Object> round){return c.codec.tag("DR-round",map("roundId",round.get("id"),"fence",HexFormat.of().formatHex((byte[])round.get("fence"))));}
 ApplicationReads.Detail eligible(long round,String q,String policy,int page,int size){var target=r.round(round);String reason=blocked(target);var items=r.eligible(round,q,policy,page,size).stream().map(IntakeMapping::wire).toList();return new ApplicationReads.Detail(map("policies",r.policies(round),"roundId",round,"canReceive",reason==null,"blockedReason",reason,"items",items,"page",page,"size",size,"totalElements",r.count(round,q,policy)),tag(target));}
 Accepted receive(Identity actor,long targetId,JsonNode body,String supplied){
  shape(body,List.of("operationId","candidateIds"));var operation=operation(body.get("operationId"));var ids=array(body.get("candidateIds"),"candidateIds",true).stream().map(n->id(n,"candidateIds")).sorted().toList();
  if(ids.isEmpty()||ids.size()>100||new HashSet<>(ids).size()!=ids.size())throw IntakeProblem.invalid("candidateIds");
  c.config.lockWrites();i.lockOperation(operation);c.config.lock(targetId);
  String hash=c.codec.hash(map("round",targetId,"candidateIds",ids));var replay=r.operation(operation);
  if(!replay.isEmpty()){if(replay.stream().anyMatch(l->!l.commandHash.equals(hash)||!l.targetRoundId.equals(targetId)))throw IntakeProblem.conflict("CONTINUATION_COMMAND_CONFLICT");return new Accepted(receipt(operation,targetId,replay),true);}
  var target=r.round(targetId);ApplicationReads.matchTag(tag(target),supplied);if(blocked(target)!=null)throw IntakeProblem.conflict("CONTINUATION_NOT_ELIGIBLE");
  var sources=ids.stream().map(id->r.eligible(targetId,id)).toList();if(sources.stream().map(s->s.get("applicationId")).distinct().count()!=sources.size())throw IntakeProblem.conflict("CONTINUATION_NOT_ELIGIBLE");
  var received=new ArrayList<ReviewContinuationRepository.Link>();
  for(var source:sources){long rootId=((Number)source.get("applicationId")).longValue();i.root(rootId);var again=r.eligible(targetId,((Number)source.get("candidateId")).longValue());
   var previous=i.rows("SELECT TOP(1) id,so_vong sequence FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung WHERE ho_so_id=? AND hoc_ky_id=? AND ma_pham_vi=? ORDER BY so_vong DESC",rootId,target.get("semesterId"),source.get("scopeCode"));
   var context=new Context();context.rootId=rootId;context.semesterId=((Number)target.get("semesterId")).longValue();context.scope=source.get("scopeCode").toString();context.policyVersionId=((Number)source.get("policyVersionId")).longValue();context.roundId=targetId;context.publicationId=null;context.sourceSubmissionId=((Number)source.get("submissionId")).longValue();context.sequence=previous.isEmpty()?1:((Number)previous.getFirst().get("sequence")).intValue()+1;context.previousId=previous.isEmpty()?null:((Number)previous.getFirst().get("id")).longValue();context.status="processing";context.actorId=actor.userId();context.at=c.now();c.r.save(context);c.r.refresh(context);
   var link=new ReviewContinuationRepository.Link();link.rootId=rootId;link.candidateId=((Number)source.get("candidateId")).longValue();link.evaluationId=((Number)source.get("evaluationId")).longValue();link.versionId=((Number)source.get("versionId")).longValue();link.sourceRoundId=((Number)source.get("sourceRoundId")).longValue();link.targetRoundId=targetId;link.contextId=context.id;link.operationId=operation;link.commandHash=hash;link.actorId=actor.userId();link.at=c.now();r.save(link);
   c.audit(context,null,null,actor,"DR_RECEIVE_CONTINUATION","Xét tiếp từ "+source.get("sourceRoundName")+": "+source.get("reason"),null,null,null);
   var reason="Rà soát giấy của hồ sơ được Hội đồng dời sang đợt tiếp theo.";
   var usedRequirements=i.rows("SELECT DISTINCT d.giay_to_bat_buoc_id id FROM dbo.mghp_can_cu_danh_gia a JOIN dbo.mghp_giay_to_ho_so d ON d.id=a.giay_to_ho_so_id WHERE a.danh_gia_dieu_kien_id=?",link.evaluationId).stream().map(v->v.get("id").toString()).collect(java.util.stream.Collectors.toSet());
   for(var requirement:c.r.requirementOptions(context.policyVersionId).stream().filter(v->usedRequirements.contains(v.get("id").toString())).toList()){var n=c.codec.json.createObjectNode().put("requirementId",requirement.get("id").toString()).put("subjectKey",Objects.toString(requirement.get("subject"),"theo_yeu_cau_chinh_sach")).put("reason",reason).putNull("neededBy");c.addDuty(actor,context.id,n,c.view(context).tag());}
   notify(rootId,actor.userId(),"Hồ sơ đã được tiếp nhận xét tiếp","Chuyên viên đã tiếp nhận hồ sơ vào đợt mới cùng học kỳ. Bạn không cần nộp lại toàn bộ; theo dõi yêu cầu bổ sung nếu có.");received.add(link);
  }
  r.touchRound(targetId);return new Accepted(receipt(operation,targetId,received),false);
 }
 Map<String,Object> receipt(UUID operation,long target,List<ReviewContinuationRepository.Link> rows){return map("operationId",operation,"roundId",target,"items",rows.stream().map(l->map("id",l.id,"candidateId",l.candidateId,"applicationId",l.rootId,"contextId",l.contextId,"sourceRoundId",l.sourceRoundId,"targetRoundId",l.targetRoundId,"status","processing")).toList());}
 void notify(long root,long actor,String title,String message){var app=i.find(ApplicationEntities.Application.class,root);var owner=i.row("SELECT nguoi_dung_id id FROM dbo.sinh_vien WHERE id=?",app.studentId).get("id");if(owner==null)return;var n=new ApplicationEntities.Notification();n.module="MGHP";n.title=title;n.content=message;n.category="mghp";n.objectType="mghp_ho_so";n.objectId=Long.toString(root);n.actionUrl="/mghp/ho-so?ho-so="+root;n.status="published";n.createdBy=actor;n.createdAt=c.now();n.publishedAt=c.now();i.save(n);i.flush();var recipient=new ApplicationEntities.Recipient();recipient.notificationId=n.id;recipient.userId=((Number)owner).longValue();recipient.createdAt=c.now();i.save(recipient);}
 ApplicationReads.Detail history(Identity actor,long root){c.reads.scoped(actor,root);boolean student=actor.studentId()!=null;
  var outcomes=i.rows("""
   SELECT DISTINCT q.dot_xet_id roundId,round.ten roundName,v.id versionId,v.lan_sua_doi revision,candidate.danh_gia_dieu_kien_id evaluationId,
   candidate.trang_thai_lua_chon councilResult,candidate.ly_do reason,pub.thoi_diem_cong_bo publishedAt
   FROM dbo.mghp_ung_vien_phien_ban_qd candidate JOIN dbo.mghp_danh_gia_dieu_kien e ON e.id=candidate.danh_gia_dieu_kien_id
   JOIN dbo.mghp_phien_ban_qd v ON v.id=candidate.phien_ban_qd_id JOIN dbo.mghp_quyet_dinh q ON q.id=v.quyet_dinh_id
   JOIN dbo.mghp_dot_xet round ON round.id=q.dot_xet_id LEFT JOIN dbo.mghp_cong_bo pub ON pub.phien_ban_qd_id=v.id
   WHERE COALESCE(e.ho_so_nguon_id,(SELECT ho_so_id FROM dbo.mghp_phien_ban_ho_so WHERE id=e.phien_ban_cap_nhat_minh_chung_id))=? AND v.trang_thai=N'locked' AND NOT EXISTS(SELECT 1 FROM dbo.mghp_phien_ban_qd next WHERE next.quyet_dinh_id=v.quyet_dinh_id AND next.lan_sua_doi>v.lan_sua_doi)
   ORDER BY v.id
   """,root).stream().filter(row->!student||row.get("publishedAt")!=null).map(IntakeMapping::wire).toList();
  var links=i.rows("SELECT l.id,l.ngu_canh_dich_id contextId,l.dot_nguon_id sourceRoundId,s.ten sourceRoundName,l.dot_dich_id targetRoundId,t.ten targetRoundName,l.thoi_diem_tiep_nhan receivedAt FROM dbo.mghp_luot_xet_tiep l JOIN dbo.mghp_dot_xet s ON s.id=l.dot_nguon_id JOIN dbo.mghp_dot_xet t ON t.id=l.dot_dich_id WHERE l.ho_so_id=? ORDER BY l.id",root).stream().map(IntakeMapping::wire).toList();
  var body=map("applicationId",root,"outcomes",outcomes,"items",links);return new ApplicationReads.Detail(body,c.codec.tag("DR-history",body));
 }
}
