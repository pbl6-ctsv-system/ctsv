package pbl6.ctsv.foundation.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.NhomCtdtDanhMucSource;

/** Direct national-major catalogue. Never requires an internal major or reads student facts. */
public final class NhomCtdtDanhMucRepository implements NhomCtdtDanhMucSource {
 private final JdbcTemplate jdbc;private final ObjectMapper json;
 public NhomCtdtDanhMucRepository(JdbcTemplate jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json;}
 public DanhMuc doc(){
  if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Group metadata requires caller transaction");
  var cohorts=jdbc.query("SELECT id,ma,nam_tuyen_sinh_nguon FROM dbo.khoa_hoc WITH(HOLDLOCK) WHERE dang_hien_dien_nguon=1 ORDER BY id",(r,n)->new KhoaHoc(r.getLong(1),r.getString(2),r.getString(3)));
  // Unit classification is not supplied by Training; do not infer faculties from majors or local loai_don_vi.
  var faculties=jdbc.query("SELECT id,ma,ten FROM dbo.don_vi WITH(HOLDLOCK) WHERE dang_hien_dien_nguon=1 ORDER BY id",(r,n)->new Khoa(r.getLong(1),r.getString(2),r.getString(3)));
  var majors=jdbc.query("SELECT q.id,q.ma,q.ten,d.id faculty_id,d.ma faculty_code,d.ten faculty_name,d.dang_hien_dien_nguon faculty_present FROM dbo.nganh_quoc_gia q WITH(HOLDLOCK) LEFT JOIN dbo.don_vi d WITH(HOLDLOCK) ON d.id=q.don_vi_id WHERE q.dang_hien_dien_nguon=1 ORDER BY q.id",(r,n)->new Nganh(r.getLong(1),r.getString(2),r.getString(3),(Long)r.getObject(4),r.getString(5),r.getString(6),r.getBoolean(7)));
  var programmes=jdbc.query("SELECT c.id,c.ma,c.ten,c.nganh_quoc_gia_id,c.bat_dau_nguon,c.loai_ctdt_nguon,c.hoc_ky_bat_dau_id,h.ma,h.dang_hien_dien_nguon FROM dbo.chuong_trinh_dao_tao c WITH(HOLDLOCK) LEFT JOIN dbo.hoc_ky h WITH(HOLDLOCK) ON h.id=c.hoc_ky_bat_dau_id WHERE c.dang_hien_dien_nguon=1 ORDER BY c.id",(r,n)->new ChuongTrinh(r.getLong(1),r.getString(2),r.getString(3),(Long)r.getObject(4),r.getString(5),ScholarshipScopeRepository.programType(r.getString(6)),(Long)r.getObject(7),r.getString(8),r.getBoolean(9)));
  try{String revision=Base64.getUrlEncoder().withoutPadding().encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(List.of("foundation:configured-group-catalogue:2",cohorts,faculties,majors,programmes))));return new DanhMuc(revision,cohorts,faculties,majors,programmes);}
  catch(Exception e){throw new IllegalStateException("Cannot fingerprint group metadata",e);}
 }
}
