package pbl6.ctsv.mghp.configuration;

import java.time.*;
import java.util.*;
import pbl6.ctsv.mghp.configuration.entity.MghpDotXet;

/** Internal round boundary. Caller holds a SQL transaction; no external I/O or user-supplied flags. */
final class RoundCompletion {
 private final ConfigurationRepository r;
 RoundCompletion(ConfigurationRepository r){this.r=r;}
 boolean complete(long publication,Instant at){
  var matches=r.rows("""
   SELECT p.id,q.dot_xet_id roundId,p.nguoi_cong_bo_id actor FROM dbo.mghp_cong_bo p
   JOIN dbo.mghp_phien_ban_qd v ON v.id=p.phien_ban_qd_id JOIN dbo.mghp_quyet_dinh q ON q.id=v.quyet_dinh_id WHERE p.id=?
   """,publication);
  if(matches.size()!=1)return false;
  long roundId=Long.parseLong(matches.getFirst().get("roundId").toString());
  r.serializeWrites();byte[] fence=r.fence("mghp_dot_xet",roundId);var round=r.find(MghpDotXet.class,roundId);r.em.refresh(round);
  if("completed".equals(round.getTrangThai()))return Objects.equals(round.getCongBoHoanTatId(),publication);
  if(!"closed".equals(round.getTrangThai())||round.getThoiDiemDongXet()==null||r.pending(roundId))return false;
  var proof=r.rows("""
   SELECT p.id FROM dbo.mghp_cong_bo p JOIN dbo.mghp_phien_ban_qd v ON v.id=p.phien_ban_qd_id
   JOIN dbo.mghp_quyet_dinh q ON q.id=v.quyet_dinh_id JOIN dbo.mghp_dot_xet d ON d.id=q.dot_xet_id
   JOIN dbo.tep_dinh_kem bb ON bb.id=p.tep_bb_da_ky_id JOIN dbo.tep_dinh_kem qd ON qd.id=p.tep_qd_da_ky_id
   WHERE p.id=? AND p.nguoi_cong_bo_id IS NOT NULL AND p.thoi_diem_cong_bo IS NOT NULL
   AND v.trang_thai=N'locked' AND v.thoi_diem_chot IS NOT NULL AND v.so_dong>0
   AND NULLIF(v.ly_do_chan_cong_bo,N'') IS NULL AND p.sha256_tap_du_lieu=v.sha256_tap_du_lieu
   AND d.sha256_nguon_dong_xet=v.sha256_nguon
   AND NOT EXISTS(SELECT 1 FROM dbo.mghp_phien_ban_qd n WHERE n.quyet_dinh_id=q.id AND n.lan_sua_doi>v.lan_sua_doi)
   AND bb.trang_thai_luu_tru=N'available' AND bb.thoi_diem_xoa IS NULL AND bb.sha256=p.sha256_pdf_bb AND bb.kieu_phan_phoi=N'authenticated'
   AND qd.trang_thai_luu_tru=N'available' AND qd.thoi_diem_xoa IS NULL AND qd.sha256=p.sha256_pdf_qd AND qd.kieu_phan_phoi=N'authenticated'
   """,publication);
  if(proof.size()!=1||!portalApplied(publication))return false;
  var values=new LinkedHashMap<String,Object>();values.put("trang_thai","completed");values.put("thoi_diem_hoan_tat",at.atOffset(ZoneOffset.UTC));
  values.put("cong_bo_hoan_tat_id",publication);values.put("thoi_diem_cap_nhat",at.atOffset(ZoneOffset.UTC));r.cas("mghp_dot_xet",roundId,fence,values);
  long actor=Long.parseLong(matches.getFirst().get("actor").toString());
  r.audit(actor,"ROUND_COMPLETE","mghp_dot_xet",roundId,"Tự hoàn tất sau công bố "+publication+" và Portal đúng toàn bộ kết quả; P13 hoãn theo owner27/11.");
  return true;
 }
 private boolean portalApplied(long publication){
  var pub=r.one("SELECT phien_ban_qd_id versionId,sha256_tap_du_lieu hash FROM dbo.mghp_cong_bo WHERE id=?",publication);
  long version=Long.parseLong(pub.get("versionId").toString());
  int results=r.jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_ket_qua_hoc_ky k JOIN dbo.mghp_dong_qd l ON l.id=k.dong_qd_id WHERE l.phien_ban_qd_id=?",Integer.class,version);
  if(results<1)return false;
  int jobs=r.jdbc.queryForObject("SELECT COUNT(*) FROM dbo.cong_sv_su_kien_cap_nhat WHERE cong_bo_id=? AND loai_doi_tuong=N'mghp_result'",Integer.class,publication);
  int projections=r.jdbc.queryForObject("SELECT COUNT(*) FROM dbo.cong_sv_ket_qua_mghp WHERE cong_bo_id=?",Integer.class,publication);
  int matched=r.jdbc.queryForObject("""
   SELECT COUNT(*) FROM dbo.mghp_ket_qua_hoc_ky k JOIN dbo.mghp_dong_qd l ON l.id=k.dong_qd_id
   JOIN dbo.cong_sv_su_kien_cap_nhat j ON j.ket_qua_hoc_ky_nguon_id=k.id AND j.cong_bo_id=? AND j.loai_doi_tuong=N'mghp_result'
   JOIN dbo.cong_sv_ket_qua_mghp c ON c.ket_qua_hoc_ky_id=k.id AND c.cong_bo_id=j.cong_bo_id AND c.su_kien_cap_nhat_id=j.id
   JOIN dbo.cong_sv_thong_tin_sv s ON s.id=c.sinh_vien_id AND s.sinh_vien_nguon_id=k.sinh_vien_id
   WHERE l.phien_ban_qd_id=? AND j.trang_thai=N'processed' AND j.sha256_du_lieu_gui=? AND c.sha256_du_lieu_nguon=j.sha256_du_lieu_gui
   AND j.lan_sua_doi_nguon=k.lan_sua_doi AND c.lan_sua_doi_ket_qua_huong=k.lan_sua_doi
   """,Integer.class,publication,version,pub.get("hash"));
  return jobs==results&&projections==results&&matched==results;
 }
}
