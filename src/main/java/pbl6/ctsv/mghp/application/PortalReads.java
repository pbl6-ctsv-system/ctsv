package pbl6.ctsv.mghp.application;
import java.util.*;import org.springframework.stereotype.Component;import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import static pbl6.ctsv.mghp.application.IntakeMapping.*;
@Component @ConditionalOnProperty(name="ctsv.mghp.applications.enabled",havingValue="true")
class PortalReads {
 final PublicationRepository r;final PublicationReads reads;
 PortalReads(PublicationRepository r,PublicationReads reads){this.r=r;this.reads=reads;}
 Map<String,Object> source(long student){var profiles=r.rows("SELECT id,mssv studentCode,ho_ten fullName,ma_lop classCode,ma_khoa unitCode,ma_chuong_trinh programCode,thoi_diem_dong_bo observedAt FROM dbo.cong_sv_thong_tin_sv WHERE sinh_vien_nguon_id=?",student);if(profiles.size()!=1)throw unavailable();return profiles.getFirst();}
 Map<String,Object> profile(long student){var p=new LinkedHashMap<>(source(student));p.remove("id");return wire(p);}
 List<Map<String,Object>> results(long student,String semester){
  var profile=source(student);
  var missing=r.rows("""
   SELECT k.id FROM dbo.mghp_ket_qua_hoc_ky k JOIN dbo.mghp_dong_qd l ON l.id=k.dong_qd_id
   JOIN dbo.mghp_cong_bo p ON p.phien_ban_qd_id=l.phien_ban_qd_id JOIN dbo.hoc_ky h ON h.id=k.hoc_ky_id
   WHERE k.sinh_vien_id=? AND (? IS NULL OR h.ma=?) AND NOT EXISTS(
    SELECT 1 FROM dbo.cong_sv_ket_qua_mghp c WHERE c.ket_qua_hoc_ky_id=k.id AND c.sinh_vien_id=? AND c.cong_bo_id=p.id AND c.sha256_du_lieu_nguon=p.sha256_tap_du_lieu AND c.lan_sua_doi_ket_qua_huong=k.lan_sua_doi)
   """,student,semester,semester,profile.get("id"));if(!missing.isEmpty())throw unavailable();
  return r.rows("""
   SELECT c.ma_ket_qua_huong benefitCode,c.lan_sua_doi_ket_qua_huong revision,c.ma_hoc_ky semesterCode,c.ten_hoc_ky semesterName,COALESCE(c.nam_hoc,h.nam_hoc_nguon) year,CONVERT(varchar(20),h.id) semesterId,CONVERT(varchar(20),rd.id) roundId,rd.ten roundName,
    c.ma_qua_trinh_hoc processCode,c.ma_pham_vi scopeCode,c.ma_chinh_sach policyCode,c.ten_chinh_sach policyName,c.ty_le_giam rate,c.loai_huong operation,
    c.la_ban_hien_hanh currentFlag,c.ma_qd decisionCode,c.so_qd decisionNumber,c.ngay_qd decisionDate,c.thoi_diem_cong_bo publishedAt,c.ghi_chu_cong_khai publicNote,k.dong_qd_id lineId
   FROM dbo.cong_sv_ket_qua_mghp c JOIN dbo.mghp_ket_qua_hoc_ky k ON k.id=c.ket_qua_hoc_ky_id
   JOIN dbo.mghp_cong_bo p ON p.id=c.cong_bo_id AND p.sha256_tap_du_lieu=c.sha256_du_lieu_nguon
   JOIN dbo.hoc_ky h ON h.id=k.hoc_ky_id JOIN dbo.mghp_phien_ban_qd qv ON qv.id=p.phien_ban_qd_id JOIN dbo.mghp_quyet_dinh root ON root.id=qv.quyet_dinh_id JOIN dbo.mghp_dot_xet rd ON rd.id=root.dot_xet_id
   WHERE c.sinh_vien_id=? AND k.sinh_vien_id=? AND (? IS NULL OR c.ma_hoc_ky=?) ORDER BY c.thoi_diem_cong_bo DESC,c.id DESC
   """,profile.get("id"),student,semester,semester).stream().map(row->{var out=wire(row);out.remove("lineId");out.put("rate",row.get("rate")==null?null:row.get("rate").toString());out.put("current",out.remove("currentFlag"));out.put("periods",reads.publicPeriods(((Number)row.get("lineId")).longValue(),(String)row.get("policyCode")));return out;}).toList();
 }
 static IntakeProblem unavailable(){return new IntakeProblem(503,"READ_MODEL_UNAVAILABLE","request");}
}
