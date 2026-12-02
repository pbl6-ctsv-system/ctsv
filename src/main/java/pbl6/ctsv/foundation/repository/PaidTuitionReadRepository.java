package pbl6.ctsv.foundation.repository;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.PaidTuitionSource;

/** Narrow source projection; follows existing Foundation read-port/JDBC conventions. */
public final class PaidTuitionReadRepository implements PaidTuitionSource {
 private final JdbcTemplate jdbc;
 public PaidTuitionReadRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
 @Override public List<Fact> read(List<Long> studentIds){
  if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Tuition source requires caller transaction");
  if(studentIds==null||studentIds.size()>MAX_STUDENT_IDS||studentIds.stream().anyMatch(id->id==null||id<=0))throw new IllegalArgumentException("Expected up to 256 positive CTSV student IDs");
  if(studentIds.isEmpty())return List.of();
  var ids=studentIds.stream().distinct().sorted().toList();
  return jdbc.query("""
   SELECT f.id,f.sinh_vien_id,f.hoc_ky_id,h.ma,h.ten,h.nam_hoc_nguon,h.ngay_bat_dau,h.ngay_ket_thuc,h.trang_thai_xac_minh_moc,
          f.hoc_phi_da_nop,f.sha256_ban_ghi_nguon,f.trang_thai_chuan_hoa,f.loi_chuan_hoa,f.dang_hien_dien_nguon
   FROM dbo.hoc_phi_sinh_vien_ky f WITH(HOLDLOCK) JOIN dbo.hoc_ky h WITH(HOLDLOCK) ON h.id=f.hoc_ky_id
   WHERE f.dang_hien_dien_nguon=1 AND f.sinh_vien_id IN (
   """+String.join(",",Collections.nCopies(ids.size(),"?"))+") ORDER BY f.sinh_vien_id,h.ngay_bat_dau,h.id,f.id",
   (r,n)->new Fact(r.getLong(1),r.getLong(2),r.getLong(3),r.getString(4),r.getString(5),r.getString(6),r.getObject(7,java.time.LocalDate.class),r.getObject(8,java.time.LocalDate.class),r.getString(9),r.getBigDecimal(10),r.getString(11),r.getString(12),r.getString(13),r.getBoolean(14)),ids.toArray());
 }
}
