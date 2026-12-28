package pbl6.ctsv.hocbong.sponsorship.council;

import jakarta.persistence.EntityManager;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.kysobienban.*;

/** TT supplies only its real Council context; ledger/lease/receipt persistence stays in the shared HB engine. */
public class SponsoredSigningRepository extends KyBienBanRepository {
 final CouncilRepository councils;
 public SponsoredSigningRepository(EntityManager em,JdbcTemplate jdbc,KyHoSoPlan plan,CouncilRepository councils){super(em,jdbc,plan);this.councils=councils;if(!plan.sponsored())throw new IllegalArgumentException("TT plan required");}
 String type(){return plan().minutes()?"BIEN_BAN_HOI_DONG":"DANH_SACH_KET_QUA";}
 @Override public Source source(long id){return jdbc.query("""
 SELECT c.id,c.thong_bao_tt_id,c.nguoi_nhap_id,c.tt_rowversion,n.ten_hb,p.tep_goc_id
 FROM dbo.hb_phien_ket_qua_hoi_dong c JOIN dbo.hbtt_thong_bao n ON n.id=c.thong_bao_tt_id
 OUTER APPLY(SELECT TOP(1) p.tep_goc_id FROM dbo.hb_tai_lieu_nghiep_vu h JOIN dbo.phien_ban_van_ban p ON p.van_ban_id=h.van_ban_id
 WHERE h.phien_ket_qua_id=c.id AND h.thong_bao_tt_id=c.thong_bao_tt_id AND h.loai_tai_lieu=? ORDER BY p.so_phien_ban DESC)p
 WHERE c.id=? AND c.hoan_tat=1 AND c.tt_xac_nhan_luc IS NOT NULL
 """,(r,n)->new Source(new Context(r.getLong(1),r.getLong(2),r.getLong(1),r.getLong(3),null,r.getBytes(4)),r.getLong(1),r.getString(5),r.getLong(6)),type(),id).stream().findFirst().orElseThrow(()->new HocBongFailure(404,"NOT_FOUND"));}
 private String visible(){return """
 FROM dbo.hb_phien_ket_qua_hoi_dong c WHERE c.thong_bao_tt_id IS NOT NULL AND c.hoan_tat=1 AND c.tt_xac_nhan_luc IS NOT NULL AND
 ((?=1 AND c.nguoi_nhap_id=?) OR ?=1 OR (?=1 AND EXISTS(SELECT 1 FROM dbo.yeu_cau_ky q
 JOIN dbo.phien_ban_van_ban v ON v.id=q.phien_ban_van_ban_id JOIN dbo.hb_tai_lieu_nghiep_vu h ON h.van_ban_id=v.van_ban_id
 JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=q.id AND b.thu_tu_ky=1 AND b.trang_thai='completed'
 JOIN dbo.buoc_ky p ON p.yeu_cau_ky_id=q.id AND p.thu_tu_ky=2
 WHERE h.phien_ket_qua_id=c.id AND q.phien_ban_adapter=? AND(p.nguoi_dung_noi_bo_id IS NULL OR p.nguoi_dung_noi_bo_id=?))))
 """;}
 private Object[] args(KyBienBanAccess.Actor a){return new Object[]{a.cv()!=null,a.user(),plan()==KyHoSoPlan.SPONSORED_AWARDS&&a.pp()!=null,a.pht()!=null,plan().adapter,a.user()};}
 @Override public List<Source> list(KyBienBanAccess.Actor a,int[] page){var args=new ArrayList<>(Arrays.asList(args(a)));args.add(Math.multiplyExact(page[0],page[1]));args.add(page[1]);return pageSources(jdbc.queryForList("SELECT c.id "+visible()+" ORDER BY c.id DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",Long.class,args.toArray()));}
 @Override protected List<Source> pageSources(List<Long> ids){
  if(ids.isEmpty())return List.of();
  var rows=jdbc.query("""
   SELECT c.id,c.thong_bao_tt_id,c.nguoi_nhap_id,c.tt_rowversion,n.ten_hb
   FROM dbo.hb_phien_ket_qua_hoi_dong c JOIN dbo.hbtt_thong_bao n ON n.id=c.thong_bao_tt_id
   JOIN OPENJSON(?) WITH(id bigint '$') i ON i.id=c.id
   WHERE c.hoan_tat=1 AND c.tt_xac_nhan_luc IS NOT NULL ORDER BY c.id DESC
   """,(r,n)->new Source(new Context(r.getLong(1),r.getLong(2),r.getLong(1),r.getLong(3),null,r.getBytes(4)),r.getLong(1),r.getString(5),0),ids.toString());
  if(rows.size()!=ids.size())throw new HocBongFailure(404,"NOT_FOUND");
  return rows;
 }
 @Override public long count(KyBienBanAccess.Actor a){return jdbc.queryForObject("SELECT COUNT_BIG(*) "+visible(),Long.class,args(a));}
 @Override protected Selection visibleItems(KyBienBanAccess.Actor a){return new Selection("SELECT c.id "+visible(),new ArrayList<>(Arrays.asList(args(a))));}
 @Override protected Selection filterYear(Selection roots,String year){if(year==null)return roots;var args=new ArrayList<>(roots.args());args.add(year);return new Selection("SELECT x.id FROM ("+roots.sql()+") x JOIN dbo.hb_phien_ket_qua_hoi_dong c ON c.id=x.id JOIN dbo.hbtt_thong_bao n ON n.id=c.thong_bao_tt_id WHERE n.nam_hoc=?",args);}
 @Override public void lock(long id){var source=source(id);councils.fence("ctsv:hb:tt:notice:"+source.context().round());}
 @Override protected String requestSql(){return """
 SELECT q.*,r.id review FROM dbo.yeu_cau_ky q JOIN dbo.phien_ban_van_ban v ON v.id=q.phien_ban_van_ban_id
 JOIN dbo.van_ban d ON d.id=v.van_ban_id AND d.ma_phan_he=N'HOC_BONG'
 JOIN dbo.hb_tai_lieu_nghiep_vu h ON h.van_ban_id=v.van_ban_id
 JOIN dbo.hb_phien_ket_qua_hoi_dong r ON r.id=h.phien_ket_qua_id AND r.thong_bao_tt_id=h.thong_bao_tt_id AND r.tt_xac_nhan_luc IS NOT NULL
 WHERE q.phien_ban_adapter=?
 """;}
 @Override public long version(long id){return jdbc.queryForObject("SELECT TOP(1) v.id FROM dbo.hb_tai_lieu_nghiep_vu h JOIN dbo.phien_ban_van_ban v ON v.van_ban_id=h.van_ban_id WHERE h.phien_ket_qua_id=? AND h.thong_bao_tt_id IS NOT NULL AND h.loai_tai_lieu=? ORDER BY v.so_phien_ban DESC",Long.class,id,type());}
 @Override public byte[] contextVersion(Source source){return source.file()==0?source.context().version():jdbc.queryForObject("SELECT phien_ban_ky_thuat FROM dbo.hb_tai_lieu_nghiep_vu WHERE phien_ket_qua_id=? AND loai_tai_lieu=?",byte[].class,source.context().id(),type());}
 @Override protected void prepareDocument(long id,long actor){if(!plan().minutes()&&!minutesCompleted(id))throw new HocBongFailure(409,"MINUTES_NOT_SIGNED");long version=version(id);jdbc.update("UPDATE dbo.phien_ban_van_ban SET trang_thai_noi_dung=N'locked',nguoi_chot_id=?,thoi_diem_chot=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00') WHERE id=? AND thoi_diem_chot IS NULL",actor,version);jdbc.update("UPDATE h SET trang_thai=N'locked',cap_nhat_luc=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00') FROM dbo.hb_tai_lieu_nghiep_vu h JOIN dbo.phien_ban_van_ban v ON v.van_ban_id=h.van_ban_id WHERE v.id=? AND h.trang_thai<>N'locked'",version);}
 @Override public boolean minutesCompleted(long id){return jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hb_tai_lieu_nghiep_vu h JOIN dbo.phien_ban_van_ban v ON v.van_ban_id=h.van_ban_id JOIN dbo.yeu_cau_ky q ON q.phien_ban_van_ban_id=v.id WHERE h.phien_ket_qua_id=? AND h.loai_tai_lieu=N'BIEN_BAN_HOI_DONG' AND q.phien_ban_adapter=N'ctsv-hbtt-minutes-v1' AND q.trang_thai='completed' AND(SELECT COUNT(*) FROM dbo.buoc_ky b WHERE b.yeu_cau_ky_id=q.id AND b.trang_thai='completed')=2",Integer.class,id)==1;}
 public void bind(long id,long actor,UUID key,String sha,long file){var s=source(id);Long document=jdbc.queryForList("SELECT van_ban_id FROM dbo.hb_tai_lieu_nghiep_vu WHERE phien_ket_qua_id=? AND thong_bao_tt_id=? AND loai_tai_lieu=?",Long.class,id,s.context().round(),type()).stream().findFirst().orElse(null);
  if(document==null){document=jdbc.queryForObject("DECLARE @ids TABLE(id bigint);INSERT dbo.van_ban(ma_van_ban,ma_phan_he,loai_van_ban,tieu_de,nguoi_tao_id,thoi_diem_tao,thoi_diem_cap_nhat) OUTPUT inserted.id INTO @ids VALUES(NEWID(),N'HOC_BONG',?,?,?,SYSDATETIMEOFFSET(),SYSDATETIMEOFFSET());SELECT id FROM @ids",Long.class,type(),s.name(),actor);
   jdbc.update("INSERT dbo.hb_tai_lieu_nghiep_vu(van_ban_id,thong_bao_tt_id,phien_ket_qua_id,loai_tai_lieu,loai_pham_vi,trang_thai,nguoi_tao_id,tao_luc,cap_nhat_luc,ma_lenh_tao,bam_lenh_tao) VALUES(?,?,?,?,N'round',N'draft',?,SYSDATETIMEOFFSET(),SYSDATETIMEOFFSET(),?,CONVERT(binary(32),?,2))",document,s.context().round(),id,type(),actor,key,sha);
  }
  jdbc.update("INSERT dbo.phien_ban_van_ban(van_ban_id,so_phien_ban,tieu_de_tai_thoi_diem_chot,tep_goc_id,ma_tham_chieu_nghiep_vu,sha256_tap_du_lieu,trang_thai_noi_dung,nguoi_tao_id,thoi_diem_tao) SELECT ?,COALESCE((SELECT MAX(so_phien_ban) FROM dbo.phien_ban_van_ban WHERE van_ban_id=?),0)+1,?, ?,?,c.bam_tap_du_lieu,N'draft',?,SYSDATETIMEOFFSET() FROM dbo.hb_phien_ket_qua_hoi_dong c WHERE c.id=?",document,document,s.name(),file,"HBTT:"+id,actor,id);
  // Invalidate pre-upload signing consent even before a request exists.
  jdbc.update("UPDATE dbo.hb_tai_lieu_nghiep_vu SET cap_nhat_luc=SYSDATETIMEOFFSET() WHERE van_ban_id=?",document);
 }
}
