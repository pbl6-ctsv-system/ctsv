package pbl6.ctsv.mghp.application;

import com.fasterxml.jackson.databind.*;
import java.time.*;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import pbl6.ctsv.foundation.api.FoundationAccess.Identity;
import pbl6.ctsv.mghp.configuration.IntakeConfiguration;
import static pbl6.ctsv.mghp.application.ApplicationEntities.*;
import static pbl6.ctsv.mghp.application.EvidenceLifecycleEntities.*;
import static pbl6.ctsv.mghp.application.IntakeMapping.*;
import static pbl6.ctsv.mghp.application.IntakeRules.*;
import static pbl6.ctsv.mghp.application.IntakeProblem.*;

@Service @ConditionalOnProperty(name="ctsv.mghp.applications.enabled",havingValue="true")
class EvidenceContextService {
 final EvidenceLifecycleRepository r;final IntakeRepository i;final IntakeConfiguration config;
 final ApplicationReads reads;final EvidenceSourceCodec codec;final Clock clock;
 EvidenceContextService(EvidenceLifecycleRepository r,IntakeConfiguration config,ApplicationReads reads,EvidenceSourceCodec codec,Clock clock){
  this.r=r;this.i=r.intake();this.config=config;this.reads=reads;this.codec=codec;this.clock=clock;
 }
 OffsetDateTime now(){return clock.instant().atOffset(ZoneOffset.UTC);}
 Context context(Identity actor,long id){var c=r.find(Context.class,id);reads.scoped(actor,c.rootId);return c;}
 Context writable(Identity actor,long id,String tag){config.lockWrites();var c=r.lockContext(id);reads.scoped(actor,c.rootId);ApplicationReads.matchTag(view(c).tag(),tag);requireMutable(c);return c;}
 boolean superseded(Context c){return !i.rows("SELECT id FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung WHERE ngu_canh_truoc_id=?",c.id).isEmpty();}
 void requireMutable(Context c){if(r.sealed(c)||superseded(c))throw conflict("EVIDENCE_CONTEXT_LOCKED");}
 ApplicationReads.Detail get(Identity actor,long id){return view(context(actor,id));}
 ApplicationReads.Detail view(Context c){
  var root=i.find(Application.class,c.rootId);
  var body=map("id",c.id,"application",summary(root),"semesterId",c.semesterId,"scopeCode",c.scope,
   "continuation",i.rows("SELECT l.id,l.dot_nguon_id sourceRoundId,s.ten sourceRoundName,l.dot_dich_id targetRoundId,t.ten targetRoundName FROM dbo.mghp_luot_xet_tiep l JOIN dbo.mghp_dot_xet s ON s.id=l.dot_nguon_id JOIN dbo.mghp_dot_xet t ON t.id=l.dot_dich_id WHERE l.ngu_canh_dich_id=?",c.id).stream().map(IntakeMapping::wire).findFirst().orElse(null),
   "policyVersionId",c.policyVersionId,"roundId",c.roundId,"sequence",c.sequence,"previousId",c.previousId,"publishedOriginId",c.publicationId,"sourceSubmissionId",c.sourceSubmissionId,
   "student",wire(i.row("SELECT mssv code,ho_ten name FROM dbo.sinh_vien WHERE id=?",root.studentId)),
   "semester",wire(i.row("SELECT id,ten name,nam_hoc_nguon academicYear,ngay_bat_dau starts,ngay_ket_thuc ends FROM dbo.hoc_ky WHERE id=?",c.semesterId)),
   "policy",config.publicPolicy(c.policyVersionId),
   "activeRequest",i.rows("""
    SELECT y.id,y.ngu_canh_minh_chung_id contextId,y.han_xu_ly deadline,k.ten semesterName
    FROM dbo.mghp_yeu_cau_bo_sung y LEFT JOIN dbo.hoc_ky k ON k.id=y.hoc_ky_minh_chung_id
    WHERE y.ho_so_id=? AND y.trang_thai IN(N'open',N'responded',N'expired')
    """,c.rootId).stream().map(IntakeMapping::wire).findFirst().orElse(null),
   "status",c.status,"readOnly",r.sealed(c)||superseded(c),"superseded",superseded(c),"requirements",r.requirementOptions(c.policyVersionId).stream().map(IntakeMapping::wire).toList(),
   "duties",r.duties(c.id).stream().map(this::dutyBody).toList(),"requests",r.requests(c.id).stream().map(s->map("id",s.id,"status",s.status,"deadline",s.deadline,"reason",s.reason,"revisionId",s.contentRevisionId,"outcome",s.closureOutcome)).toList(),
   "evaluations",i.rows("SELECT id,so_phien_ban_danh_gia revision,trang_thai_xu_ly status,ket_qua result,la_ban_hien_hanh currentVersion FROM dbo.mghp_danh_gia_dieu_kien WHERE ngu_canh_minh_chung_id=? ORDER BY so_phien_ban_danh_gia DESC",c.id).stream().map(IntakeMapping::wire).toList(),
   "verifiedEvidence",i.rows("""
    SELECT v.id confirmationId,v.giay_to_id documentId,d.id dutyId,p.ten name,link.tep_dinh_kem_id fileId,
     v.chung_minh_tu proofFrom,v.chung_minh_den proofUntil
    FROM dbo.mghp_nghia_vu_minh_chung d JOIN dbo.mghp_xac_nhan_minh_chung v ON v.id=d.xac_nhan_su_dung_id
    JOIN dbo.mghp_giay_to_ho_so doc ON doc.id=v.giay_to_id JOIN dbo.mghp_giay_to_bat_buoc p ON p.id=d.giay_to_bat_buoc_id
    JOIN dbo.mghp_tep_minh_chung link ON link.giay_to_ho_so_id=doc.id WHERE d.ngu_canh_id=? AND d.trang_thai=N'satisfied' AND v.da_hoan_tat=1
    """,c.id).stream().map(IntakeMapping::wire).toList(),
   "history",history(c.id));
  return new ApplicationReads.Detail(body,codec.tag("EL-context:"+c.id,Map.of("fence",HexFormat.of().formatHex(c.fence),"body",body)));
 }
 List<Map<String,Object>> history(long context){return i.rows("""
  SELECT e.id,e.hanh_dong action,e.ly_do reason,e.thoi_diem_tao at,e.nguoi_thao_tac_id actorId,
   COALESCE(NULLIF(LTRIM(RTRIM(u.ho_ten)),N''),NULLIF(LTRIM(RTRIM(u.dia_chi_email)),N''),N'Người dùng CTSV') actorName,e.yeu_cau_bo_sung_id requestId,
   e.nghia_vu_minh_chung_id dutyId,e.phien_ban_noi_dung_id revisionId,e.han_cu oldDeadline,e.han_moi newDeadline
  FROM dbo.mghp_nhat_ky_ho_so e LEFT JOIN dbo.nguoi_dung u ON u.id=e.nguoi_thao_tac_id WHERE e.ngu_canh_minh_chung_id=? ORDER BY e.id DESC
  """,context).stream().map(IntakeMapping::wire).toList();}
 ApplicationReads.Detail create(Identity actor,long rootId,JsonNode n,String tag){
  shape(n,List.of("semesterId","scopeCode","policyVersionId","roundId","reason"));config.lockWrites();
  var root=i.root(rootId);reads.match(root,tag);
  if(!r.published(rootId))throw conflict("EVIDENCE_NOT_PUBLISHED");
  long policy=id(n.get("policyVersionId"),"policyVersionId"),term=id(n.get("semesterId"),"semesterId");
  var pv=config.policy(policy);String scope=text(n.get("scopeCode"),"scopeCode",128,true);
  if(!root.policyId.toString().equals(pv.get("policyId"))||!scope.equals(pv.get("scopeCode"))||!"locked".equals(pv.get("status")))throw conflict("EVIDENCE_POLICY_MISMATCH");
  var semester=i.row("SELECT ngay_bat_dau starts,ngay_ket_thuc ends,trang_thai_xac_minh_moc verified FROM dbo.hoc_ky WHERE id=?",term);
  if(semester.get("starts")==null||semester.get("ends")==null||!"verified".equals(semester.get("verified")))throw invalid("semesterId");
  var c=new Context();c.rootId=rootId;c.semesterId=term;c.scope=scope;c.policyVersionId=policy;c.roundId=nullableId(n,"roundId");
  var origin=i.row("""
   SELECT TOP(1) pub.id publicationId,COALESCE(e.phien_ban_cap_nhat_minh_chung_id,e.phien_ban_ho_so_nguon_id) submissionId
   FROM dbo.mghp_danh_gia_dieu_kien e JOIN dbo.mghp_ket_qua_hoc_ky k ON k.danh_gia_dieu_kien_id=e.id
   JOIN dbo.mghp_dong_qd line ON line.id=k.dong_qd_id JOIN dbo.mghp_cong_bo pub ON pub.phien_ban_qd_id=line.phien_ban_qd_id
   JOIN dbo.mghp_phien_ban_ho_so sub ON sub.id=COALESCE(e.phien_ban_cap_nhat_minh_chung_id,e.phien_ban_ho_so_nguon_id)
   WHERE sub.ho_so_id=? AND pub.thoi_diem_cong_bo IS NOT NULL ORDER BY pub.thoi_diem_cong_bo,pub.id,e.id
   """,rootId);
  c.publicationId=((Number)origin.get("publicationId")).longValue();c.sourceSubmissionId=((Number)origin.get("submissionId")).longValue();
  if(c.roundId!=null)validateRound(c,c.roundId);
  var former=i.rows("SELECT id,so_vong number,trang_thai state FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung WHERE ho_so_id=? AND hoc_ky_id=? AND ma_pham_vi=? ORDER BY so_vong DESC",rootId,term,scope);
  if(!former.isEmpty()&&!Set.of("resolved","sealed").contains(former.getFirst().get("state")))throw conflict("EVIDENCE_ALREADY_PLANNED");
  c.sequence=former.isEmpty()?1:((Number)former.getFirst().get("number")).intValue()+1;c.previousId=former.isEmpty()?null:((Number)former.getFirst().get("id")).longValue();
  c.status="planning";c.actorId=actor.userId();c.at=now();r.save(c);r.flush();r.refresh(c);
  audit(c,null,null,actor,"EL_CONTEXT_CREATE",SupplementService.reason(n),null,null,null);return view(c);
 }
 void validateRound(Context c,long round){var d=i.row("SELECT hoc_ky_id term,thoi_diem_dong_xet sealed,trang_thai state FROM dbo.mghp_dot_xet WHERE id=?",round);
  if(!c.semesterId.equals(d.get("term"))||d.get("sealed")!=null||"completed".equals(d.get("state")))throw conflict("EVIDENCE_CONTEXT_LOCKED");
  if(i.rows("SELECT id FROM dbo.mghp_chinh_sach_dot_xet WHERE dot_xet_id=? AND phien_ban_chinh_sach_id=?",round,c.policyVersionId).isEmpty())throw conflict("EVIDENCE_POLICY_MISMATCH");
 }
 ApplicationReads.Detail attach(Identity actor,long id,JsonNode n,String tag){shape(n,List.of("roundId","reason"));var c=writable(actor,id,tag);if(c.roundId!=null)throw conflict("EVIDENCE_CONTEXT_LOCKED");
  long round=id(n.get("roundId"),"roundId");validateRound(c,round);c.roundId=round;r.touch(c);audit(c,null,null,actor,"EL_ATTACH_ROUND",SupplementService.reason(n),null,null,null);return view(c);}
 ApplicationReads.Detail addDuty(Identity actor,long contextId,JsonNode n,String tag){
  shape(n,List.of("requirementId","subjectKey","reason","neededBy"));var c=writable(actor,contextId,tag);
  long requirement=id(n.get("requirementId"),"requirementId");String subject=text(n.get("subjectKey"),"subjectKey",128,true);
  var rule=r.requirementOptions(c.policyVersionId).stream().filter(v->v.get("id").toString().equals(Long.toString(requirement))).findFirst().orElseThrow(()->invalid("requirementId"));
  if(rule.get("subject")!=null&&!Objects.equals(rule.get("subject"),subject))throw invalid("subjectKey");
  long type=resolveType(c,rule);
  if(r.duties(c.id).stream().anyMatch(d->d.typeId==type&&d.subject.equals(subject)))throw conflict("EVIDENCE_ALREADY_PLANNED");
  var d=new Duty();d.contextId=c.id;d.requirementId=requirement;d.typeId=type;d.subject=subject;d.reason=SupplementService.reason(n);
  d.rules=ruleSnapshot(rule);d.neededBy=date(n.get("neededBy"),"neededBy",false);d.status="needed";d.actorId=actor.userId();d.at=now();r.save(d);r.touch(c);
  audit(c,null,d.id,actor,"EL_DUTY_CREATE",d.reason,null,null,null);return view(c);
 }
 long resolveType(Context c,Map<String,Object> requirement){
  if(requirement.get("typeId") instanceof Number n)return n.longValue();
  String code=typeKey(config.policy(c.policyVersionId).get("policyId").toString(),requirement.get("groupCode").toString(),requirement.get("code").toString());
  var known=i.rows("SELECT id FROM dbo.mghp_loai_minh_chung WHERE ma=?",code);if(!known.isEmpty())return ((Number)known.getFirst().get("id")).longValue();
  var t=new EvidenceType();t.code=code;t.name=Objects.toString(requirement.get("name"),code);return r.save(t).id;
 }
 static String typeKey(String policy,String group,String document){try{
  String identity="policy:"+policy+":"+group.length()+":"+group+":"+document.length()+":"+document;
  return "lineage:"+HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(identity.getBytes(java.nio.charset.StandardCharsets.UTF_16LE)));
 }catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
 String ruleSnapshot(Map<String,Object> req){
  JsonNode rule=codec.json.createObjectNode();
  if(req.get("rules")!=null){try{rule=codec.json.readTree(req.get("rules").toString());}catch(java.io.IOException e){throw invalid("rules");}}
  var body=new LinkedHashMap<String,Object>();body.put("configuration",rule);body.put("requirementId",req.get("id").toString());
  body.put("hardCopy",Boolean.TRUE.equals(req.get("hardCopy")));body.put("certified",Boolean.TRUE.equals(req.get("certified")));
  body.put("legacyMode",req.get("legacyMode"));return codec.encode(body);
 }
 void requirePeriodicSource(Context context,Duty duty,long document){
  var flags=parse(duty.rules).path("configuration");if(!flags.path("eachSemester").asBoolean()&&!flags.path("eachAcademicYear").asBoolean())return;
  // A carried declaration copy is not a fresh paper: follow immutable paper provenance to its actual receipt.
  var origin=i.rows("""
   WITH lineage AS (
    SELECT id,giay_nguon_id,phien_ban_ho_so_id FROM dbo.mghp_giay_to_ho_so WHERE id=?
    UNION ALL SELECT source.id,source.giay_nguon_id,source.phien_ban_ho_so_id FROM dbo.mghp_giay_to_ho_so source
    JOIN lineage child ON child.giay_nguon_id=source.id
   ) SELECT phien_ban_ho_so_id submission FROM lineage WHERE giay_nguon_id IS NULL OPTION(MAXRECURSION 100)
   """,document);
  if(origin.size()!=1)throw conflict("EVIDENCE_SOURCE_CONFLICT");long submission=((Number)origin.getFirst().get("submission")).longValue();
  if(flags.path("eachSemester").asBoolean()&&i.rows("SELECT id FROM dbo.mghp_hoc_ky_de_nghi WHERE phien_ban_ho_so_id=? AND hoc_ky_id=?",submission,context.semesterId).isEmpty())throw conflict("EVIDENCE_PERIOD_NOT_COVERED");
  if(flags.path("eachAcademicYear").asBoolean()&&i.rows("""
   SELECT p.id FROM dbo.mghp_hoc_ky_de_nghi p JOIN dbo.hoc_ky k ON k.id=p.hoc_ky_id
   JOIN dbo.hoc_ky target ON target.id=? WHERE p.phien_ban_ho_so_id=?
   AND k.nam_hoc_nguon IS NOT NULL AND k.nam_hoc_nguon=target.nam_hoc_nguon
   """,context.semesterId,submission).isEmpty())throw conflict("EVIDENCE_PERIOD_NOT_COVERED");
 }
 Map<String,Object> dutyBody(Duty d){return map("id",d.id,"contextId",d.contextId,"typeId",d.typeId,"typeName",r.find(EvidenceType.class,d.typeId).name,"requirementId",d.requirementId,"subjectKey",d.subject,"reason",d.reason,"status",d.status,"neededBy",d.neededBy,"confirmationId",d.confirmationId,"ruleSnapshot",parse(d.rules));}
 JsonNode parse(String value){try{return codec.json.readTree(value);}catch(java.io.IOException e){throw new IllegalStateException(e);}}
 ApplicationReads.Detail duty(Identity actor,long id){var d=r.find(Duty.class,id);var c=context(actor,d.contextId);
  var confirmations=r.confirmations(c.rootId,d.typeId,d.subject).stream().map(this::confirmationBody).toList();
  var b=new LinkedHashMap<>(dutyBody(d));b.put("context",view(c).body());b.put("confirmations",confirmations);
  b.put("availableDocuments",i.rows("""
   SELECT doc.id,doc.phien_ban_ho_so_id submissionId,doc.ngay_cap issuedOn,doc.ngay_het_han expiresOn,doc.so_giay_to documentNumber,doc.don_vi_cap issuer,
    fileRef.tep_dinh_kem_id fileId,version.lan_sua_doi revision,version.thoi_diem_nop submittedAt,requirement.ten name
   FROM dbo.mghp_giay_to_ho_so doc JOIN dbo.mghp_phien_ban_ho_so version ON version.id=doc.phien_ban_ho_so_id
   JOIN dbo.mghp_tep_minh_chung fileRef ON fileRef.giay_to_ho_so_id=doc.id
   JOIN dbo.mghp_giay_to_bat_buoc requirement ON requirement.id=doc.giay_to_bat_buoc_id
   JOIN dbo.mghp_nhom_yeu_cau_giay_to reqGroup ON reqGroup.id=requirement.nhom_id
   JOIN dbo.mghp_phien_ban_chinh_sach reqPolicy ON reqPolicy.id=reqGroup.phien_ban_chinh_sach_id
   JOIN dbo.mghp_loai_minh_chung stableType ON stableType.id=?
   WHERE version.ho_so_id=? AND (doc.giay_to_bat_buoc_id=? OR doc.loai_minh_chung_id=stableType.id OR requirement.loai_minh_chung_id=stableType.id
    OR stableType.ma=N'lineage:'+LOWER(CONVERT(varchar(64),HASHBYTES('SHA2_256',CONVERT(varbinary(max),CONCAT(N'policy:',reqPolicy.chinh_sach_id,N':',DATALENGTH(reqGroup.ma)/2,N':',reqGroup.ma,N':',DATALENGTH(requirement.ma)/2,N':',requirement.ma))),2))) ORDER BY doc.id DESC
   """,d.typeId,c.rootId,d.requirementId).stream().map(v->{var value=wire(v);value.put("checks",i.rows("SELECT id,loai_kiem_tra kind,ket_qua result FROM dbo.mghp_ket_qua_kiem_tra_giay_to WHERE giay_to_ho_so_id=? ORDER BY id",v.get("id")).stream().map(IntakeMapping::wire).toList());return value;}).toList());
  return new ApplicationReads.Detail(b,view(c).tag());}
 Map<String,Object> confirmationBody(Confirmation v){return map("id",v.id,"documentId",v.documentId,"submissionId",v.submissionId,"contextId",v.contextId,"result",v.result,"expiryKind",v.expiryKind,"issuedOn",v.issuedOn,"expiresOn",v.expiresOn,"proofFrom",v.proofFrom,"proofUntil",v.proofUntil,"confirmedAt",v.at,"reason",v.reason);}
 void audit(Context c,Supplement request,Long duty,Identity actor,String action,String reason,OffsetDateTime oldDue,OffsetDateTime newDue,Long revision){
  var e=new ApplicationEvent();e.applicationId=c.rootId;e.evidenceContextId=c.id;e.evidenceDutyId=duty;e.supplementId=request==null?null:request.id;e.contentRevisionId=revision;
  e.actorId=actor.userId();e.actorType="user";e.action=action;e.reason=reason;e.oldDeadline=oldDue;e.newDeadline=newDue;e.createdAt=now();e.requestId=UUID.randomUUID();i.save(e);
 }
}
