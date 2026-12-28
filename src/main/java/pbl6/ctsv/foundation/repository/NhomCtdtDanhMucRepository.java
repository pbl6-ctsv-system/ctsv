package pbl6.ctsv.foundation.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.NhomCtdtDanhMucSource;

/** Programme faculties come only from their direct source FK. No student or financial scan. */
public final class NhomCtdtDanhMucRepository implements NhomCtdtDanhMucSource {
 private final JdbcTemplate jdbc;private final ObjectMapper json;
 public NhomCtdtDanhMucRepository(JdbcTemplate jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json;}
 public String scopeStamp(){
  if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Group metadata requires caller transaction");
  return jdbc.queryForObject("""
    SELECT CONVERT(varchar(64),HASHBYTES('SHA2_256',(
      SELECT (SELECT id,ma,nam_tuyen_sinh_nguon FROM dbo.khoa_hoc WITH(HOLDLOCK) WHERE dang_hien_dien_nguon=1 ORDER BY id FOR JSON PATH) AS cohorts,
       (SELECT id,ma,ten FROM dbo.don_vi WITH(HOLDLOCK) WHERE dang_hien_dien_nguon=1 ORDER BY id FOR JSON PATH) AS units,
       (SELECT id,ma,ten FROM dbo.nganh_quoc_gia WITH(HOLDLOCK) WHERE dang_hien_dien_nguon=1 ORDER BY id FOR JSON PATH) AS majors,
       (SELECT c.id,c.ma,c.ten,c.nganh_quoc_gia_id,c.bat_dau_nguon,c.loai_ctdt_nguon,c.hoc_ky_bat_dau_id,
          h.ma AS termCode,h.dang_hien_dien_nguon AS termPresent,c.khoa_quan_ly_id,d.ma AS facultyCode,
          d.ten AS facultyName,d.dang_hien_dien_nguon AS facultyPresent
        FROM dbo.chuong_trinh_dao_tao c WITH(HOLDLOCK)
        LEFT JOIN dbo.hoc_ky h WITH(HOLDLOCK) ON h.id=c.hoc_ky_bat_dau_id
        LEFT JOIN dbo.don_vi d WITH(HOLDLOCK) ON d.id=c.khoa_quan_ly_id
        WHERE c.dang_hien_dien_nguon=1 ORDER BY c.id FOR JSON PATH) AS programmes
      FOR JSON PATH)),2)
    """,String.class);
 }
 public DanhMuc doc(){return labels(null,null,null,null);}
 private static String restrict(String field,List<Long> ids){
  return ids==null?"":" AND "+field+" IN (SELECT id FROM OPENJSON(?) WITH(id bigint '$'))";
 }
 private static Object[] args(List<Long> ids){return ids==null?new Object[0]:new Object[]{ids.toString()};}
 public DanhMuc labels(List<Long> cohortIds,List<Long> facultyIds,List<Long> majorIds,List<Long> programmeIds){
  if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Group metadata requires caller transaction");
  var cohorts=jdbc.query("SELECT id,ma,nam_tuyen_sinh_nguon FROM dbo.khoa_hoc WITH(HOLDLOCK) WHERE dang_hien_dien_nguon=1"+restrict("id",cohortIds)+" ORDER BY id",(r,n)->new KhoaHoc(r.getLong(1),r.getString(2),r.getString(3)),args(cohortIds));
  // Unit classification is not supplied by Training; do not infer faculties from majors or local loai_don_vi.
  var faculties=jdbc.query("SELECT id,ma,ten FROM dbo.don_vi WITH(HOLDLOCK) WHERE dang_hien_dien_nguon=1"+restrict("id",facultyIds)+" ORDER BY id",(r,n)->new Khoa(r.getLong(1),r.getString(2),r.getString(3)),args(facultyIds));
  var majors=jdbc.query("SELECT id,ma,ten FROM dbo.nganh_quoc_gia WITH(HOLDLOCK) WHERE dang_hien_dien_nguon=1"+restrict("id",majorIds)+" ORDER BY id",(r,n)->new Nganh(r.getLong(1),r.getString(2),r.getString(3),null,null,null,true),args(majorIds));
  var programmes=jdbc.query("SELECT c.id,c.ma,c.ten,c.nganh_quoc_gia_id,c.bat_dau_nguon,c.loai_ctdt_nguon,c.hoc_ky_bat_dau_id,h.ma,h.dang_hien_dien_nguon,c.khoa_quan_ly_id,d.ma,d.ten,d.dang_hien_dien_nguon FROM dbo.chuong_trinh_dao_tao c WITH(HOLDLOCK) LEFT JOIN dbo.hoc_ky h WITH(HOLDLOCK) ON h.id=c.hoc_ky_bat_dau_id LEFT JOIN dbo.don_vi d WITH(HOLDLOCK) ON d.id=c.khoa_quan_ly_id WHERE c.dang_hien_dien_nguon=1"+restrict("c.id",programmeIds)+" ORDER BY c.id",(r,n)->new ChuongTrinh(r.getLong(1),r.getString(2),r.getString(3),(Long)r.getObject(4),r.getString(5),ScholarshipScopeRepository.programType(r.getString(6)),(Long)r.getObject(7),r.getString(8),r.getBoolean(9),(Long)r.getObject(10),r.getString(11),r.getString(12),r.getBoolean(13)),args(programmeIds));
  try{String revision=Base64.getUrlEncoder().withoutPadding().encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(List.of("foundation:configured-group-catalogue:3",cohorts,faculties,majors,programmes))));return new DanhMuc(revision,cohorts,faculties,majors,programmes);}
  catch(Exception e){throw new IllegalStateException("Cannot fingerprint group metadata",e);}
 }
}
