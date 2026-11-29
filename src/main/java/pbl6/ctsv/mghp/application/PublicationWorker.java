package pbl6.ctsv.mghp.application;

import java.time.*;
import java.util.*;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.mghp.configuration.IntakeConfiguration;

/** Local durable Portal consumer. GET endpoints never create or repair projections. */
@Component @ConditionalOnProperty(name="ctsv.mghp.applications.enabled",havingValue="true")
public class PublicationWorker {
 final PublicationRepository r;final IntakeConfiguration config;final Clock clock;final TransactionTemplate tx;
 PublicationWorker(PublicationRepository r,IntakeConfiguration config,Clock clock,PlatformTransactionManager manager){this.r=r;this.config=config;this.clock=clock;tx=new TransactionTemplate(manager);}
 public void tick(){
  // The source identity is canonical; ambiguous study processes do not get a guessed class.
  tx.executeWithoutResult(s->{lock();for(var student:r.rows("""
   SELECT TOP(100) s.id FROM dbo.sinh_vien s LEFT JOIN dbo.cong_sv_thong_tin_sv p ON p.sinh_vien_nguon_id=s.id
   LEFT JOIN dbo.lop_sinh_hoat l ON l.id=s.lop_hien_tai_id LEFT JOIN dbo.don_vi d ON d.id=s.khoa_quan_ly_hien_tai_id
   LEFT JOIN dbo.chuong_trinh_dao_tao c ON c.id=s.chuong_trinh_hien_tai_id
   WHERE s.thoi_diem_xoa IS NULL AND (p.id IS NULL OR EXISTS(SELECT s.mssv,s.ho_ten,l.ma,d.ma,c.ma EXCEPT SELECT p.mssv,p.ho_ten,p.ma_lop,p.ma_khoa,p.ma_chuong_trinh)) ORDER BY s.id
   """))profile(((Number)student.get("id")).longValue());});
  var ids=tx.execute(s->r.rows("SELECT TOP(25) id FROM dbo.cong_sv_su_kien_cap_nhat WHERE phien_ban_bo_chieu=N'ctsv-p12-v1' AND loai_doi_tuong=N'mghp_result' AND trang_thai IN(N'pending',N'failed') AND COALESCE(so_lan_thu,0)<5 AND (thoi_diem_thu_lai_tiep IS NULL OR thoi_diem_thu_lai_tiep<=?) ORDER BY id",now()));
  for(var row:ids)process(((Number)row.get("id")).longValue());
  var publications=tx.execute(s->r.rows("SELECT TOP(25) p.id FROM dbo.mghp_cong_bo p JOIN dbo.mghp_phien_ban_qd v ON v.id=p.phien_ban_qd_id JOIN dbo.mghp_quyet_dinh q ON q.id=v.quyet_dinh_id JOIN dbo.mghp_dot_xet d ON d.id=q.dot_xet_id WHERE d.trang_thai=N'closed' AND d.thoi_diem_dong_xet IS NOT NULL AND p.tep_bb_da_ky_id IS NOT NULL AND p.tep_qd_da_ky_id IS NOT NULL ORDER BY p.id"));
  for(var publication:publications)try{tx.executeWithoutResult(s->config.completePublishedRound(((Number)publication.get("id")).longValue(),clock.instant()));}
  catch(RuntimeException failure){org.slf4j.LoggerFactory.getLogger(PublicationWorker.class).warn("Round completion deferred for publication {}",publication.get("id"));}
 }
 public void process(long id){
  try{tx.executeWithoutResult(s->{lock();apply(id);var job=r.row("SELECT cong_bo_id publicationId FROM dbo.cong_sv_su_kien_cap_nhat WHERE id=?",id);config.completePublishedRound(((Number)job.get("publicationId")).longValue(),clock.instant());});}
  catch(RuntimeException failure){tx.executeWithoutResult(s->{lock();r.update("UPDATE dbo.cong_sv_su_kien_cap_nhat SET trang_thai=N'failed',so_lan_thu=COALESCE(so_lan_thu,0)+1,ma_loi=N'PORTAL_PROJECTION_FAILED',loi_gan_nhat=N'Không áp dụng được kết quả; giữ nguồn công bố để kiểm tra và thử lại.',thoi_diem_thu_lai_tiep=? WHERE id=? AND trang_thai<>N'processed'",now().plusMinutes(1),id);});}
 }
 void lock(){r.rows("SELECT TOP(1) id FROM dbo.mghp_chinh_sach");config.lockWrites();}
 OffsetDateTime now(){return clock.instant().atOffset(ZoneOffset.UTC);}
 long profile(long student){
  var existing=r.rows("SELECT id FROM dbo.cong_sv_thong_tin_sv WHERE sinh_vien_nguon_id=?",student);
  var source=r.row("SELECT s.mssv,s.ho_ten,l.ma classCode,d.ma unitCode,c.ma programCode FROM dbo.sinh_vien s LEFT JOIN dbo.lop_sinh_hoat l ON l.id=s.lop_hien_tai_id LEFT JOIN dbo.don_vi d ON d.id=s.khoa_quan_ly_hien_tai_id LEFT JOIN dbo.chuong_trinh_dao_tao c ON c.id=s.chuong_trinh_hien_tai_id WHERE s.id=?",student);
  if(existing.size()==1){long id=((Number)existing.getFirst().get("id")).longValue();r.update("UPDATE dbo.cong_sv_thong_tin_sv SET mssv=?,ho_ten=?,ma_lop=?,ma_khoa=?,ma_chuong_trinh=?,lan_sua_doi_danh_ba=COALESCE(lan_sua_doi_danh_ba,0)+1,thoi_diem_dong_bo=? WHERE id=? AND EXISTS(SELECT ?,?,?,?,? EXCEPT SELECT mssv,ho_ten,ma_lop,ma_khoa,ma_chuong_trinh)",source.get("mssv"),source.get("ho_ten"),source.get("classCode"),source.get("unitCode"),source.get("programCode"),now(),id,source.get("mssv"),source.get("ho_ten"),source.get("classCode"),source.get("unitCode"),source.get("programCode"));return id;}
  return r.insert("cong_sv_thong_tin_sv",values("sinh_vien_nguon_id",student,"mssv",source.get("mssv"),"ho_ten",source.get("ho_ten"),"ma_lop",source.get("classCode"),"ma_khoa",source.get("unitCode"),"ma_chuong_trinh",source.get("programCode"),"lan_sua_doi_danh_ba",1L,"thoi_diem_dong_bo",now()));
 }
 void apply(long id){
  var job=r.row("SELECT * FROM dbo.cong_sv_su_kien_cap_nhat WITH(UPDLOCK,HOLDLOCK) WHERE id=? AND phien_ban_bo_chieu=N'ctsv-p12-v1'",id);
  if("processed".equals(job.get("trang_thai")))return;
  var found=r.rows("""
   SELECT k.*,p.id publicationId,p.sha256_tap_du_lieu datasetHash,p.thoi_diem_cong_bo publishedAt,p.ghi_chu_cong_khai publicNote,
    h.ma semesterCode,h.ten semesterName,h.nam_hoc_nguon yearName,t.ma_qua_trinh_hoc processCode,
    COALESCE((SELECT cr.code_snapshot FROM dbo.mghp_policy_content_revision cr WHERE cr.physical_id=pv.id),c.ma) policyCode,COALESCE((SELECT c.business_number FROM dbo.mghp_policy_content_revision cr JOIN dbo.mghp_policy_version_config c ON c.id=cr.configuration_id WHERE cr.physical_id=pv.id),pv.phien_ban) policyRevision,l.ten_chinh_sach_luc_chot policyName,
    v.ma_qd_luc_chot decisionCode,v.lan_sua_doi decisionRevision,v.so_qd_luc_chot decisionNumber,v.ngay_qd_luc_chot decisionDate
   FROM dbo.mghp_ket_qua_hoc_ky k JOIN dbo.mghp_dong_qd l ON l.id=k.dong_qd_id
   JOIN dbo.mghp_phien_ban_qd v ON v.id=l.phien_ban_qd_id JOIN dbo.mghp_cong_bo p ON p.phien_ban_qd_id=v.id
   JOIN dbo.hoc_ky h ON h.id=k.hoc_ky_id JOIN dbo.qua_trinh_theo_hoc t ON t.id=k.qua_trinh_hoc_id
   LEFT JOIN dbo.mghp_phien_ban_chinh_sach pv ON pv.id=k.phien_ban_chinh_sach_id LEFT JOIN dbo.mghp_chinh_sach c ON c.id=pv.chinh_sach_id
   WHERE k.id=?
   """,job.get("ket_qua_hoc_ky_nguon_id"));
  if(found.size()!=1)throw IntakeProblem.conflict("PUBLICATION_CONFLICT");var k=found.getFirst();
  for(var pair:List.of(new String[]{"cong_bo_id","publicationId"},new String[]{"sha256_du_lieu_gui","datasetHash"},new String[]{"ma_doi_tuong","ma_ket_qua_huong"},new String[]{"lan_sua_doi_nguon","lan_sua_doi"}))if(!Objects.toString(job.get(pair[0]),"").equals(Objects.toString(k.get(pair[1]),"")))throw IntakeProblem.conflict("PUBLICATION_CONFLICT");
  var old=r.rows("SELECT lan_sua_doi_ket_qua_huong revision,sha256_du_lieu_nguon hash FROM dbo.cong_sv_ket_qua_mghp WHERE ket_qua_hoc_ky_id=?",k.get("id"));
  if(old.isEmpty()){
   long profile=profile(((Number)k.get("sinh_vien_id")).longValue());
   boolean current=Boolean.TRUE.equals(k.get("la_ban_hien_hanh"));
   // Canonical current flag is authoritative. A delayed old job cannot evict a newer result.
   if(current&&!r.rows("SELECT id FROM dbo.mghp_ket_qua_hoc_ky WHERE ma_ket_qua_huong=? AND lan_sua_doi>?",k.get("ma_ket_qua_huong"),k.get("lan_sua_doi")).isEmpty())current=false;
   if(current)r.update("UPDATE dbo.cong_sv_ket_qua_mghp SET la_ban_hien_hanh=0 WHERE sinh_vien_id=? AND ma_qua_trinh_hoc=? AND ma_hoc_ky=? AND ma_pham_vi=? AND la_ban_hien_hanh=1",profile,k.get("processCode"),k.get("semesterCode"),k.get("ma_pham_vi"));
   r.insert("cong_sv_ket_qua_mghp",values("sinh_vien_id",profile,"ket_qua_hoc_ky_id",k.get("id"),"cong_bo_id",k.get("publicationId"),"su_kien_cap_nhat_id",id,
    "ma_ket_qua_huong",k.get("ma_ket_qua_huong"),"lan_sua_doi_ket_qua_huong",k.get("lan_sua_doi"),"ma_hoc_ky",k.get("semesterCode"),"ten_hoc_ky",k.get("semesterName"),"nam_hoc",k.get("yearName"),"ma_qua_trinh_hoc",k.get("processCode"),"ma_pham_vi",k.get("ma_pham_vi"),"ma_chinh_sach",k.get("policyCode"),"phien_ban_chinh_sach",Objects.toString(k.get("policyRevision"),null),"ten_chinh_sach",k.get("policyName"),"ty_le_giam",k.get("ty_le_giam"),"loai_huong",PublicationReads.operation(k.get("loai_thao_tac")),"ma_qd",k.get("decisionCode"),"lan_sua_doi_qd",k.get("decisionRevision"),"so_qd",k.get("decisionNumber"),"ngay_qd",k.get("decisionDate"),"thoi_diem_cong_bo",k.get("publishedAt"),"ghi_chu_cong_khai",k.get("publicNote"),"sha256_du_lieu_nguon",k.get("datasetHash"),"trang_thai",PublicationReads.operation(k.get("loai_thao_tac")),"la_ban_hien_hanh",current,"thoi_diem_dong_bo",now(),"pham_vi_thoi_gian_huong",k.get("pham_vi_thoi_gian_huong")));
  }else PublicationRules.applyProjection(((Number)old.getFirst().get("revision")).intValue(),(String)old.getFirst().get("hash"),((Number)k.get("lan_sua_doi")).intValue(),(String)k.get("datasetHash"));
  r.update("UPDATE dbo.cong_sv_su_kien_cap_nhat SET trang_thai=N'processed',so_lan_thu=COALESCE(so_lan_thu,0)+1,thoi_diem_xu_ly=?,thoi_diem_thu_lai_tiep=NULL,ma_loi=NULL,loi_gan_nhat=NULL WHERE id=?",now(),id);
 }
 static Map<String,Object> values(Object... pairs){var m=new LinkedHashMap<String,Object>();for(int i=0;i<pairs.length;i+=2)m.put((String)pairs[i],pairs[i+1]);return m;}
}
