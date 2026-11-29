package pbl6.ctsv.mghp.application;
import java.util.*;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import static pbl6.ctsv.mghp.application.IntakeMapping.*;
import static pbl6.ctsv.mghp.application.PublicationEntities.*;

@Component @ConditionalOnProperty(name="ctsv.mghp.applications.enabled",havingValue="true")
class PublicationReads {
 final PublicationRepository r;final DecisionRepository decisions;final DecisionReads decisionReads;
 PublicationReads(PublicationRepository r,DecisionRepository decisions,DecisionReads decisionReads){this.r=r;this.decisions=decisions;this.decisionReads=decisionReads;}
 Map<String,Object> publication(Publication p){return p==null?null:map("id",p.id,"code",p.code,"decisionVersionId",p.versionId,"publishedAt",p.publishedAt,"datasetSha256",p.hash,"publicNote",p.note);}
 List<String> blockers(DecisionEntities.Version v,List<PublicationRules.DocumentProof> docs){
  var b=new ArrayList<String>();
  if(!"locked".equals(v.status)||v.lockedAt==null||!decisions.versions(v.rootId).getFirst().id.equals(v.id))b.add("Quyết định chưa được chốt hoặc không phải phiên bản hiện hành.");
  if(v.lineCount==null||v.lineCount<1)b.add("Danh sách quyết định chưa có kết quả hưởng để công bố.");
  String hold=r.blockReason(v.id);if(hold!=null&&!hold.isBlank())b.add("Bộ văn bản đang bị chặn công bố: "+hold);
  for(String type:List.of("bien_ban","quyet_dinh")){var rows=docs.stream().filter(d->type.equals(d.type())).toList();if(rows.size()!=1||!PublicationRules.ready(rows.getFirst(),v.hash))b.add((type.equals("bien_ban")?"Biên bản":"Quyết định")+" chưa đủ hai chữ ký và bằng chứng PDF hợp lệ đúng bộ đã lưu CTSV.");}
  return b;
 }
 ApplicationReads.Detail context(long id){
  var v=decisions.find(DecisionEntities.Version.class,id);var root=decisions.find(DecisionEntities.Root.class,v.rootId);var proofs=r.proofs(id);var pub=r.publication(id);
  var blockers=blockers(v,proofs);var round=r.row("SELECT d.id,d.ma_dot_xet code,d.ten name,d.hoc_ky_id semesterId,d.trang_thai status,d.thoi_diem_hoan_tat completedAt,d.cong_bo_hoan_tat_id completionPublicationId,p.nguoi_cong_bo_id completedByUserId,d.cong_bo_du_kien_tu publicationPlannedStartAt,d.cong_bo_du_kien_den publicationPlannedEndAt FROM dbo.mghp_dot_xet d LEFT JOIN dbo.mghp_cong_bo p ON p.id=d.cong_bo_hoan_tat_id WHERE d.id=?",root.roundId);
  var documents=proofs.stream().map(d->{var out=new ArrayList<Map<String,Object>>();for(var step:d.steps())out.add(map("order",step.order(),"role",step.role(),"userId",step.user(),"fileId",step.file(),"verified",step.verified()&&step.fileReady()));
   Long file=d.steps().isEmpty()?null:d.steps().getLast().file();var metadata=file==null||file==0?null:r.rows("SELECT id,ten_tep fileName,kich_thuoc_tep size,sha256,kieu_noi_dung contentType FROM dbo.tep_dinh_kem WHERE id=?",file).stream().map(IntakeMapping::wire).findFirst().orElse(null);
   return map("documentVersionId",d.version(),"documentType",d.type(),"status",d.state(),"ready",PublicationRules.ready(d,v.hash),"file",metadata,"steps",out);
  }).toList();
  var b=map("decision",decisionReads.header(v),"round",wire(round),"documents",documents,"blockers",blockers,"canPublish",pub==null&&blockers.isEmpty(),"code","MGHP-CB-"+id,"publication",publication(pub),"portalStatus",pub==null?"not_published":r.portalStatus(pub),"publishedCount",pub==null?0:r.results(pub.id).size(),"accountingHandoff","deferred_by_owner");
  return new ApplicationReads.Detail(b,"\""+decisionReads.hash(List.of("P12/context",Base64.getEncoder().encodeToString(v.fence),b))+"\"");
 }
 Object list(long semester,Long round,String status,int page,int size){
  validateRound(semester,round);if(!Set.of("all","ready","blocked","published").contains(status))throw IntakeProblem.invalid("status");
  var heads=r.rows("""
   SELECT v.id FROM dbo.mghp_phien_ban_qd v JOIN dbo.mghp_quyet_dinh q ON q.id=v.quyet_dinh_id
   JOIN dbo.mghp_dot_xet d ON d.id=q.dot_xet_id
   WHERE d.hoc_ky_id=? AND (? IS NULL OR d.id=?) AND NOT EXISTS(SELECT 1 FROM dbo.mghp_phien_ban_qd newer WHERE newer.quyet_dinh_id=q.id AND newer.lan_sua_doi>v.lan_sua_doi)
   ORDER BY q.id DESC
   """,semester,round,round);
  var items=new ArrayList<Map<String,Object>>();for(var head:heads){var c=context(((Number)head.get("id")).longValue()).body();boolean published=c.get("publication")!=null,ready=Boolean.TRUE.equals(c.get("canPublish"));if(!status.equals("all")&&!(status.equals("published")&&published||status.equals("ready")&&ready||status.equals("blocked")&&!published&&!ready))continue;items.add(c);}
  return DecisionReads.page(items,page,size);
 }
 void validateRound(long semester,Long round){if(r.rows("SELECT id FROM dbo.hoc_ky WHERE id=?",semester).isEmpty())throw IntakeProblem.invalid("semesterId");if(round!=null&&r.rows("SELECT id FROM dbo.mghp_dot_xet WHERE id=? AND hoc_ky_id=?",round,semester).isEmpty())throw IntakeProblem.invalid("roundId");}
 Object published(long semester,Long round,String operation,String policy,int page,int size){
  validateRound(semester,round);if(!Set.of("all","granted","adjusted","revoked").contains(operation))throw IntakeProblem.invalid("operation");if(!pbl6.ctsv.mghp.configuration.PolicyDisplayCodes.valid(policy))throw IntakeProblem.invalid("policyCode");
  var rows=r.rows(RESULT_SQL+" WHERE k.la_ban_hien_hanh=1 AND k.hoc_ky_id=? AND (? IS NULL OR q.dot_xet_id=?) ORDER BY p.thoi_diem_cong_bo DESC,k.id DESC",semester,round,round).stream().map(this::result).filter(x->operation.equals("all")||operation.equals(x.get("operation"))).filter(x->policy==null||policy.equals(x.get("policyCode"))||policy.equals("UNMAPPED")&&x.get("policyCode")==null).toList();return DecisionReads.page(rows,page,size);
 }
 static final String RESULT_SQL="""
  SELECT k.id resultId,k.ma_ket_qua_huong benefitCode,k.lan_sua_doi revision,k.sinh_vien_id studentId,k.ma_pham_vi scopeCode,k.ty_le_giam rate,k.loai_thao_tac operation,k.la_ban_hien_hanh currentFlag,k.dong_qd_id lineId,
   h.ma semesterCode,h.ten semesterName,h.nam_hoc_nguon yearName,t.ma_qua_trinh_hoc processCode,COALESCE((SELECT cr.code_snapshot FROM dbo.mghp_policy_content_revision cr WHERE cr.physical_id=pv.id),c.ma) policyCode,l.ten_chinh_sach_luc_chot policyName,l.mssv_luc_chot studentCode,l.ho_ten_luc_chot fullName,l.ma_lop_luc_chot classCode,
   v.ma_qd_luc_chot decisionCode,v.so_qd_luc_chot decisionNumber,v.ngay_qd_luc_chot decisionDate,p.thoi_diem_cong_bo publishedAt,p.ghi_chu_cong_khai publicNote,v.id decisionVersionId,q.dot_xet_id roundId,d.ten roundName
  FROM dbo.mghp_ket_qua_hoc_ky k JOIN dbo.mghp_dong_qd l ON l.id=k.dong_qd_id JOIN dbo.mghp_phien_ban_qd v ON v.id=l.phien_ban_qd_id
  JOIN dbo.mghp_cong_bo p ON p.phien_ban_qd_id=v.id JOIN dbo.mghp_quyet_dinh q ON q.id=v.quyet_dinh_id JOIN dbo.mghp_dot_xet d ON d.id=q.dot_xet_id
  JOIN dbo.hoc_ky h ON h.id=k.hoc_ky_id JOIN dbo.qua_trinh_theo_hoc t ON t.id=k.qua_trinh_hoc_id
  LEFT JOIN dbo.mghp_phien_ban_chinh_sach pv ON pv.id=k.phien_ban_chinh_sach_id LEFT JOIN dbo.mghp_chinh_sach c ON c.id=pv.chinh_sach_id
  """;
 static String operation(Object value){return switch(Objects.toString(value,"")){case "apply"->"granted";case "adjust"->"adjusted";case "revoke"->"revoked";default->Objects.toString(value,null);};}
 Map<String,Object> result(Map<String,Object> row){var out=wire(row);out.remove("lineId");out.put("current",row.get("currentFlag"));out.remove("currentFlag");out.put("operation",operation(row.get("operation")));out.put("rate",row.get("rate")==null?null:row.get("rate").toString());out.put("year",out.remove("yearName"));out.put("periods",publicPeriods(((Number)row.get("lineId")).longValue(),(String)row.get("policyCode")));return out;}
 List<Map<String,Object>> publicPeriods(long line,String policy){return r.rows("SELECT ngay_bat_dau dateFrom,ngay_ket_thuc dateTo,ty_le_giam rate FROM dbo.mghp_khoang_huong WHERE dong_qd_id=? ORDER BY ngay_bat_dau,id",line).stream().map(p->map("from",p.get("dateFrom"),"to",p.get("dateTo"),"rate",p.get("rate").toString(),"policyCode",policy)).toList();}
}
