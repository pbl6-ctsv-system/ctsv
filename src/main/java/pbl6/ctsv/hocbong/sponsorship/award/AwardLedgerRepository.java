package pbl6.ctsv.hocbong.sponsorship.award;

import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.hocbong.exception.HocBongFailure;

/** Read model for the official publication ledger. The T11.15 writer owns atomic grant creation. */
public class AwardLedgerRepository {
 private static final String ENTRY_COLUMNS="l.id,l.thong_bao_tt_id,l.ten_hb,l.so_tien_da_nhan,l.ngay_nhan,l.nguon,l.khoa_nguon,"
  +"l.ghi_nhan_luc,l.xac_nhan_luc,l.nguoi_xac_nhan_id,l.ban_ghi_dieu_chinh_cho_id,l.ly_do_dieu_chinh,l.can_cu_tep_id";
 private final JdbcTemplate jdbc;
 public AwardLedgerRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
 public AwardLedgerDtos.BookPage book(String search,String year,int page,int size,OffsetDateTime asOf){return book(search,year,null,page,size,asOf);}
 public AwardLedgerDtos.BookPage book(String search,String year,String entryType,int page,int size,OffsetDateTime asOf){
  if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Ledger requires caller TX");
  AwardRules.yearFilter(year);var args=new ArrayList<Object>();args.add(asOf);args.add(asOf);
  String where=" WHERE l.trang_thai_xac_nhan='DA_XAC_NHAN' AND l.ghi_nhan_luc<=? AND l.xac_nhan_luc<=?";
  if(year!=null){where+=" AND l.nam_hoc=?";args.add(year);}
  pbl6.ctsv.hocbong.web.HocBongListFilters.entryType(entryType);
  if(entryType!=null)where+=" AND l.ban_ghi_dieu_chinh_cho_id IS "+("grant".equals(entryType)?"NULL":"NOT NULL");
  if(search!=null&&!search.isBlank()){where+=" AND(CHARINDEX(?,l.ma_sv COLLATE Vietnamese_100_CI_AS_SC)>0 OR CHARINDEX(?,l.ten_hb)>0)";args.add(search);args.add(search);}
  long total=jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hbtt_hoc_bong_da_nhan l"+where,Long.class,args.toArray());
  args.add(Math.multiplyExact(page,size));args.add(size);
  var items=jdbc.query("SELECT l.ma_sv,l.nam_hoc,"+ENTRY_COLUMNS+" FROM dbo.hbtt_hoc_bong_da_nhan l"+where+" ORDER BY l.ghi_nhan_luc DESC,l.id DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",(r,n)->new AwardLedgerDtos.BookItem(r.getString("ma_sv"),r.getString("nam_hoc"),new AwardLedgerDtos.Entry(r.getString("id"),r.getString("thong_bao_tt_id"),r.getString("ten_hb"),r.getBigDecimal("so_tien_da_nhan").toPlainString(),r.getDate("ngay_nhan").toLocalDate().toString(),r.getString("nguon"),r.getString("khoa_nguon"),r.getObject("ghi_nhan_luc",OffsetDateTime.class).toInstant().toString(),r.getObject("xac_nhan_luc",OffsetDateTime.class).toInstant().toString(),r.getString("nguoi_xac_nhan_id"),r.getString("ban_ghi_dieu_chinh_cho_id"),r.getString("ly_do_dieu_chinh"),r.getString("can_cu_tep_id"))),args.toArray());
  return new AwardLedgerDtos.BookPage(items,page,size,total,asOf.toInstant().toString());
 }
 public AwardLedgerDtos.Snapshot capture(String studentCode,String academicYear,long excludedApplicationId,Clock clock){
  if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Ledger requires caller TX");
  if(studentCode==null||studentCode.isBlank()||studentCode.length()>64||academicYear==null||!academicYear.matches("[0-9]{4}-[0-9]{4}"))throw new HocBongFailure(409,"APPLICATION_INTEGRITY_FAILED");
  Integer locked=jdbc.queryForObject("DECLARE @r int; EXEC @r=sys.sp_getapplock @Resource=?,@LockMode='Shared',@LockOwner='Transaction',@LockTimeout=5000; SELECT @r",Integer.class,"ctsv:hb:tt:ledger:"+studentCode+":"+academicYear);
  if(locked==null||locked<0)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
  var now=OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC);now=now.withNano(now.getNano()/100*100);
  var entries=jdbc.query("""
   SELECT %s FROM dbo.hbtt_hoc_bong_da_nhan l WITH(HOLDLOCK)
   LEFT JOIN dbo.hbtt_hoc_bong_da_nhan p ON p.id=l.ban_ghi_dieu_chinh_cho_id
   WHERE l.ma_sv=? AND l.nam_hoc=? AND l.trang_thai_xac_nhan='DA_XAC_NHAN'
    AND l.ghi_nhan_luc<=? AND l.xac_nhan_luc<=?
    AND NOT(COALESCE(p.nguon,l.nguon)='HBTT_MODULE' AND COALESCE(p.khoa_nguon,l.khoa_nguon)=?)
   ORDER BY l.id
   """.formatted(ENTRY_COLUMNS),(r,n)->new AwardLedgerDtos.Entry(r.getString("id"),r.getString("thong_bao_tt_id"),r.getString("ten_hb"),r.getBigDecimal("so_tien_da_nhan").toPlainString(),
    r.getDate("ngay_nhan").toLocalDate().toString(),r.getString("nguon"),r.getString("khoa_nguon"),r.getObject("ghi_nhan_luc",OffsetDateTime.class).toInstant().toString(),
    r.getObject("xac_nhan_luc",OffsetDateTime.class).toInstant().toString(),r.getString("nguoi_xac_nhan_id"),r.getString("ban_ghi_dieu_chinh_cho_id"),r.getString("ly_do_dieu_chinh"),r.getString("can_cu_tep_id")),studentCode,academicYear,now,now,Long.toString(excludedApplicationId));
  return new AwardLedgerDtos.Snapshot(studentCode,academicYear,now.toInstant().toString(),AwardRules.total(entries),List.copyOf(entries));
 }
}
