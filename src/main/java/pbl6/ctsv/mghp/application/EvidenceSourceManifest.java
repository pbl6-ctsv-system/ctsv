package pbl6.ctsv.mghp.application;
import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import static pbl6.ctsv.mghp.application.EvaluationEntities.*;
import pbl6.ctsv.mghp.application.EvaluationEntities.Period;
import static pbl6.ctsv.mghp.application.EvidenceLifecycleEntities.*;
import static pbl6.ctsv.mghp.application.IntakeMapping.*;
import static pbl6.ctsv.mghp.application.IntakeProblem.*;

/** One authoritative v2 manifest. Read-after-seal never consults mutable root/latest/check projections. */
@Component @ConditionalOnProperty(name="ctsv.mghp.applications.enabled",havingValue="true")
class EvidenceSourceManifest {
 record Prepared(Map<String,Object> body,String hash,ReviewSourceAccess.Snapshot snapshot){}
 final DecisionRepository decisions;final IntakeRepository i;final EvidenceLifecycleRepository r;final EvaluationRepository evaluations;
 final EvaluationService service;final EvidenceSourceCodec codec;final pbl6.ctsv.mghp.configuration.IntakeConfiguration config;
 EvidenceSourceManifest(DecisionRepository decisions,IntakeRepository i,EvidenceLifecycleRepository r,EvaluationRepository evaluations,EvaluationService service,EvidenceSourceCodec codec,pbl6.ctsv.mghp.configuration.IntakeConfiguration config){
  this.decisions=decisions;this.i=i;this.r=r;this.evaluations=evaluations;this.service=service;this.codec=codec;this.config=config;
 }
 Prepared prepare(long round,ReviewSourceAccess.Snapshot legacy){
  evaluations.flush();var blockers=new ArrayList<>(legacy.blockers());int eligible=legacy.eligibleCount(),excluded=legacy.excludedCount();
  // Include active work in earlier episodes of this exact round, too. Never seal an active request out of reach.
  for(var pending:i.rows("""
   SELECT y.ho_so_id root FROM dbo.mghp_yeu_cau_bo_sung y JOIN dbo.mghp_ngu_canh_cap_nhat_minh_chung c ON c.id=y.ngu_canh_minh_chung_id
   WHERE c.dot_xet_id=? AND y.trang_thai IN(N'open',N'responded',N'expired') ORDER BY y.id
   """,round))blockers.add(new ReviewSourceAccess.Blocker(pending.get("root").toString(),null,"SUPPLEMENT_NOT_READY"));
  var contexts=i.rows("""
   SELECT c.id,c.ho_so_id root FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung c WHERE c.dot_xet_id=?
   AND NOT EXISTS(SELECT 1 FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung n WHERE n.ho_so_id=c.ho_so_id AND n.hoc_ky_id=c.hoc_ky_id
    AND n.ma_pham_vi=c.ma_pham_vi AND n.dot_xet_id=c.dot_xet_id AND n.so_vong>c.so_vong) ORDER BY c.id
   """,round);
  for(var ctx:contexts){
   var ids=i.rows("SELECT TOP(1) id FROM dbo.mghp_danh_gia_dieu_kien WHERE ngu_canh_minh_chung_id=? ORDER BY so_phien_ban_danh_gia DESC",ctx.get("id"));
   if(ids.isEmpty()){blockers.add(new ReviewSourceAccess.Blocker(ctx.get("root").toString(),null,"MISSING_ASSESSMENT"));continue;}
   var e=r.find(Evaluation.class,((Number)ids.getFirst().get("id")).longValue());
   if(!"confirmed".equals(e.status)||!Boolean.TRUE.equals(e.current)||!Objects.equals(e.roundId,round)){blockers.add(new ReviewSourceAccess.Blocker(ctx.get("root").toString(),null,"STALE_OR_UNCONFIRMED_ASSESSMENT"));continue;}
   try{service.ready(e);if("dat".equals(e.result)){eligible++;if(conflicting(e,round))blockers.add(new ReviewSourceAccess.Blocker(ctx.get("root").toString(),null,"EVIDENCE_SOURCE_CONFLICT"));}else excluded++;}
   catch(IntakeProblem failure){blockers.add(new ReviewSourceAccess.Blocker(ctx.get("root").toString(),null,failure.getMessage()));}
  }
  var ids=i.rows("""
   SELECT e.id FROM dbo.mghp_danh_gia_dieu_kien e LEFT JOIN dbo.mghp_ho_so h ON h.id=e.ho_so_nguon_id
   WHERE e.dot_xet_id=? AND e.trang_thai_xu_ly=N'confirmed' AND e.la_ban_hien_hanh=1
   AND (e.ngu_canh_minh_chung_id IS NULL OR NOT EXISTS(SELECT 1 FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung c
    JOIN dbo.mghp_ngu_canh_cap_nhat_minh_chung n ON n.ho_so_id=c.ho_so_id AND n.hoc_ky_id=c.hoc_ky_id AND n.ma_pham_vi=c.ma_pham_vi
    AND n.dot_xet_id=c.dot_xet_id AND n.so_vong>c.so_vong WHERE c.id=e.ngu_canh_minh_chung_id))
   AND (h.id IS NULL OR h.trang_thai NOT IN(N'withdrawn',N'rejected')) ORDER BY e.id
   """,round);
  var groups=new TreeMap<String,Map<String,Object>>();
  for(var row:ids){var e=r.find(Evaluation.class,((Number)row.get("id")).longValue());
   try{service.ready(e);}catch(IntakeProblem invalid){continue;}
   String key=e.processId+":"+e.semesterId+":"+e.scopeCode;
   var group=groups.computeIfAbsent(key,k->map("processId",e.processId,"semesterId",e.semesterId,"scopeCode",e.scopeCode,"members",new ArrayList<Map<String,Object>>(),"sources",new ArrayList<Map<String,Object>>()));
   @SuppressWarnings("unchecked")var members=(List<Map<String,Object>>)group.get("members");
   @SuppressWarnings("unchecked")var sources=(List<Map<String,Object>>)group.get("sources");
   var proof=evaluations.children(Evidence.class,e.id);
   if(proof.isEmpty())members.add(member(e,null));else for(var use:proof)members.add(member(e,use));
   if("dat".equals(e.result)){
    var policy=config.policy(e.policyVersionId);
    for(var period:evaluations.children(Period.class,e.id))sources.add(map("student",e.studentId,"process",e.processId,"semester",e.semesterId,"scope",e.scopeCode,
     "evaluation",e.id,"policyVersion",e.policyVersionId,"period",period.id,"rate",policy.get("rate"),"priority",policy.get("tiePriority"),"from",period.from,"to",period.to));
   }
  }
  var body=map("protocol",2,"roundId",round,"legacyHash",legacy.sha256(),"eligibleCount",eligible,"excludedCount",excluded,"groups",new ArrayList<>(groups.values()));
  String hash=codec.hash(body);return new Prepared(body,hash,new ReviewSourceAccess.Snapshot(hash,eligible,excluded,List.copyOf(blockers)));
 }
 boolean conflicting(Evaluation e,long round){return decisions.conflictingAward(e.processId,e.semesterId,e.scopeCode,round);}
 Map<String,Object> member(Evaluation e,Evidence use){
  var body=map("evaluationId",e.id,"contextId",e.evidenceContextId,"documentId",use==null?null:use.documentId,"confirmationId",use==null?null:use.evidenceConfirmationId,
   "assessment",service.view(e).body());
  if(use!=null){var doc=r.find(ApplicationEntities.Document.class,use.documentId);long file=i.fileId(doc);
   body.put("paper",map("id",doc.id,"submissionId",doc.versionId,"requirementId",doc.requirementId,"sourceDocumentId",doc.sourceDocumentId,"issuedOn",doc.issuedOn,"expiresOn",doc.expiresOn,"fileId",file));
   body.put("file",wire(i.row("SELECT id,sha256 hash,trang_thai_luu_tru state,kieu_noi_dung mime,thoi_diem_xoa deleted FROM dbo.tep_dinh_kem WHERE id=?",file)));
   if(use.evidenceConfirmationId!=null){var v=r.find(Confirmation.class,use.evidenceConfirmationId);
    body.put("verification",map("id",v.id,"documentId",v.documentId,"result",v.result,"expiryKind",v.expiryKind,"expiresOn",v.expiresOn,"proofFrom",v.proofFrom,"proofUntil",v.proofUntil,"ruleSnapshot",v.rules));
    body.put("checks",i.rows("SELECT b.kiem_tra_id id,b.loai_kiem_tra kind,k.ket_qua result,k.ket_qua_kiem_tra_duoc_thay_the_id previousId FROM dbo.mghp_can_cu_xac_nhan_minh_chung b JOIN dbo.mghp_ket_qua_kiem_tra_giay_to k ON k.id=b.kiem_tra_id WHERE b.xac_nhan_id=? ORDER BY b.loai_kiem_tra",v.id).stream().map(IntakeMapping::wire).toList());
   }else body.put("checks",i.children(ApplicationEntities.DocumentCheck.class,"documentId",doc.id,"id").stream().map(k->map("id",k.id,"kind",k.kind,"result",k.result,"previousId",k.previousId)).toList());
  }
  return body;
 }
 String persist(long round,Prepared p,long actor,Instant at){
  if(!p.snapshot.blockers().isEmpty())throw conflict("EVIDENCE_SOURCE_CONFLICT");
  var now=at.atOffset(ZoneOffset.UTC);var data=codec.json.valueToTree(p.body);
  for(var group:data.path("groups")){
   var source=new SealedSource();source.roundId=round;source.processId=Long.parseLong(group.path("processId").asText());source.semesterId=Long.parseLong(group.path("semesterId").asText());source.scope=group.path("scopeCode").asText();
   source.protocol=2;source.payload=codec.encode(group);source.hash=codec.hash(group);source.actorId=actor;source.at=now;r.save(source);
   for(var m:group.path("members")){
    var member=new SealedMember();member.sourceId=source.id;member.evaluationId=Long.parseLong(m.path("evaluationId").asText());member.contextId=nullableLong(m,"contextId");
    member.documentId=nullableLong(m,"documentId");member.confirmationId=nullableLong(m,"confirmationId");member.payload=codec.encode(m);member.hash=codec.hash(m);r.save(member);
   }
  }
  r.flush();
  for(var ctx:i.rows("SELECT id FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung WHERE dot_xet_id=? ORDER BY id",round)){
   var c=r.find(Context.class,((Number)ctx.get("id")).longValue());c.status="sealed";
  }
  r.flush();return codec.encode(p.body);
 }
 JsonNode read(long round){
  var header=i.row("SELECT giao_thuc_nguon protocol,snapshot_nguon_dong_xet payload,sha256_nguon_dong_xet hash,thoi_diem_dong_xet closedAt FROM dbo.mghp_dot_xet WHERE id=?",round);
  if(!Integer.valueOf(2).equals(header.get("protocol"))||header.get("closedAt")==null||header.get("payload")==null)throw conflict("EVIDENCE_SOURCE_CONFLICT");
  var body=codec.verify(header.get("payload").toString(),header.get("hash").toString());
  if(!body.path("roundId").asText().equals(Long.toString(round))||body.path("protocol").asInt()!=2)throw conflict("EVIDENCE_SOURCE_CONFLICT");
  var groups=i.rows("SELECT id,du_lieu_nguon payload,sha256 hash FROM dbo.mghp_nguon_chot_dot WHERE dot_xet_id=? ORDER BY id",round);
  if(groups.size()!=body.path("groups").size())throw conflict("EVIDENCE_SOURCE_CONFLICT");
  var expected=new HashMap<String,JsonNode>();for(var group:body.path("groups"))expected.put(codec.hash(group),group);
  for(var group:groups){var stored=codec.verify(group.get("payload").toString(),group.get("hash").toString());var wanted=expected.remove(group.get("hash").toString());if(wanted==null||!stored.equals(wanted))throw conflict("EVIDENCE_SOURCE_CONFLICT");
   var members=i.rows("SELECT du_lieu_nguon payload,sha256 hash FROM dbo.mghp_thanh_phan_nguon_chot WHERE nguon_chot_id=? ORDER BY id",group.get("id"));
   if(members.size()!=stored.path("members").size())throw conflict("EVIDENCE_SOURCE_CONFLICT");var hashes=new HashMap<String,Integer>();stored.path("members").forEach(m->hashes.merge(codec.hash(m),1,Integer::sum));
   for(var m:members){codec.verify(m.get("payload").toString(),m.get("hash").toString());String hash=m.get("hash").toString();if(hashes.getOrDefault(hash,0)<1)throw conflict("EVIDENCE_SOURCE_CONFLICT");hashes.put(hash,hashes.get(hash)-1);}
  }
  return body;
 }
 ReviewSourceAccess.Snapshot frozen(long round){var body=read(round);return new ReviewSourceAccess.Snapshot(codec.hash(body),body.path("eligibleCount").asInt(),body.path("excludedCount").asInt(),List.of());}
 List<DecisionRules.Source> decisionSources(long round){
  var result=new ArrayList<DecisionRules.Source>();for(var group:read(round).path("groups"))for(var s:group.path("sources"))
   result.add(new DecisionRules.Source(s.path("student").asLong(),s.path("process").asLong(),s.path("semester").asLong(),s.path("scope").asText(),s.path("evaluation").asLong(),s.path("policyVersion").asLong(),s.path("period").asLong(),new BigDecimal(s.path("rate").asText()),s.path("priority").isNull()?null:s.path("priority").asInt(),LocalDate.parse(s.path("from").asText()),LocalDate.parse(s.path("to").asText())));
  return List.copyOf(result);
 }
 private static Long nullableLong(JsonNode n,String key){return n.path(key).isNull()||n.path(key).isMissingNode()?null:Long.valueOf(n.path(key).asText());}
}
