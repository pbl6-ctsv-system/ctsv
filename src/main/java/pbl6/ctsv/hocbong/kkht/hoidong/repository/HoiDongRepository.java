package pbl6.ctsv.hocbong.kkht.hoidong.repository;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.hoidong.entity.*;
import pbl6.ctsv.hocbong.kkht.hoidong.service.HoiDongEngine.*;
import pbl6.ctsv.hocbong.kkht.hoidong.dto.HoiDongDtos.*;
import pbl6.ctsv.hocbong.kkht.xet.dto.KetQuaDtos;
import pbl6.ctsv.hocbong.kkht.xet.service.TienHocBong;

/** JPA writes; SQL Server locking/seal and bounded JSON/search projections stay within this repository. */
public class HoiDongRepository {
 private static final com.fasterxml.jackson.databind.ObjectMapper WARNING_JSON=new com.fasterxml.jackson.databind.ObjectMapper();
 private final EntityManager em;private final JdbcTemplate jdbc;
 private final pbl6.ctsv.foundation.api.StudentClassSource classes;
 public HoiDongRepository(EntityManager em,JdbcTemplate jdbc,pbl6.ctsv.foundation.api.StudentClassSource classes){this.em=em;this.jdbc=jdbc;this.classes=classes;}
 private void tx(){if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Council use case requires caller transaction");}
 private void lock(String resource,String mode){tx();Integer r=jdbc.queryForObject("DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=?,@LockMode=?,@LockOwner='Transaction',@LockTimeout=5000;SELECT @r",Integer.class,resource,mode);if(r==null||r<0)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");}
 public void khoaLenh(long actor,UUID key){tx();jdbc.queryForList("SELECT id FROM dbo.hb_phien_ket_qua_hoi_dong WHERE nguoi_nhap_id=? AND ma_lenh=?",Long.class,actor,key);lock("hocbong:council-request:"+actor+":"+key,"Exclusive");}
 public void khoa(long run,boolean write){tx();jdbc.queryForList("SELECT id FROM dbo.kkht_lan_xet WHERE id=?",Long.class,run);lock("hocbong:council:run:"+run,write?"Exclusive":"Shared");}
 public Optional<PhienKetQuaHoiDong> moiNhat(long run){tx();return em.createQuery("from PhienKetQuaHoiDong where lanXetId=:run and hoanTat=true order by phienBan desc",PhienKetQuaHoiDong.class).setParameter("run",run).setMaxResults(1).getResultStream().findFirst();}
 public PhienKetQuaHoiDong doc(long id){tx();var row=em.createQuery("from PhienKetQuaHoiDong where id=:id and lanXetId is not null",PhienKetQuaHoiDong.class).setParameter("id",id).getResultStream().findFirst().orElse(null);if(row==null||!row.isHoanTat())throw new HocBongFailure(404,"NOT_FOUND");return row;}
 public Optional<PhienKetQuaHoiDong> lenh(long actor,UUID key){tx();return em.createQuery("from PhienKetQuaHoiDong where nguoiNhapId=:actor and maLenh=:key and hoanTat=true and lanXetId is not null",PhienKetQuaHoiDong.class).setParameter("actor",actor).setParameter("key",key).getResultStream().findFirst();}
 public record BienNhanKhongDoi(long revision,String intent){}
 public Optional<BienNhanKhongDoi> lenhKhongDoi(long actor,UUID key){tx();return jdbc.query("SELECT doi_tuong_id,JSON_VALUE(du_lieu_sau,'$.requestHash') FROM dbo.hb_nhat_ky WHERE nguoi_dung_id=? AND correlation_id=? AND hanh_dong=N'council.noop' AND loai_doi_tuong=N'hb_phien_ket_qua_hoi_dong'",(r,n)->new BienNhanKhongDoi(r.getLong(1),r.getString(2)),actor,key).stream().findFirst();}
 public List<PhienKetQuaHoiDong> lichSu(long run,int[] page){tx();return em.createQuery("from PhienKetQuaHoiDong where lanXetId=:run and hoanTat=true order by phienBan desc",PhienKetQuaHoiDong.class).setParameter("run",run).setFirstResult(Math.multiplyExact(page[0],page[1])).setMaxResults(page[1]).getResultList();}
 public List<String> taiLieu(long revision){tx();return em.createQuery("select d.id from TaiLieuNghiepVu d where d.phienKetQuaId=:id order by d.id",Long.class).setParameter("id",revision).getResultStream().map(String::valueOf).toList();}
 public long dem(long run){tx();return em.createQuery("select count(h) from PhienKetQuaHoiDong h where lanXetId=:run and hoanTat=true",Long.class).setParameter("run",run).getSingleResult();}
 public Set<Long> grantedIds(long revision){
  tx();
  return new HashSet<>(jdbc.queryForList("""
   SELECT ket_qua_kkht_id FROM dbo.hb_ket_qua_cuoi WHERE phien_id=? AND quyet_dinh='CAP'
   """,Long.class,revision));
 }
 public record Totals(long revision,long groupId,int rows,int grants,BigDecimal amount){}
 public List<Totals> totals(List<Long> revisions){
  tx();
  if(revisions.isEmpty())return List.of();
  return jdbc.query("""
   SELECT c.phien_id,k.nhom_ctdt_id,COUNT(*),SUM(CASE WHEN c.quyet_dinh='CAP' THEN 1 ELSE 0 END),
          SUM(CASE WHEN c.quyet_dinh='CAP' THEN c.muc_hb_cuoi ELSE 0 END)
   FROM dbo.hb_ket_qua_cuoi c JOIN dbo.kkht_ket_qua_xet k ON k.id=c.ket_qua_kkht_id
   JOIN OPENJSON(?) WITH(id bigint '$') s ON s.id=c.phien_id
   GROUP BY c.phien_id,k.nhom_ctdt_id
   """,(r,n)->new Totals(r.getLong(1),r.getLong(2),r.getInt(3),r.getInt(4),r.getBigDecimal(5)),revisions.toString());
 }
 public List<Nguoi> eligible(long run,long generation){
  tx();
  return jdbc.query("""
   SELECT id,sinh_vien_id,hoc_ky_id,nhom_ctdt_id,loai_hoc_bong,so_tien_tu_dong
   FROM dbo.kkht_ket_qua_xet WHERE lan_xet_id=? AND generation=? AND trang_thai='DAT' AND ket_qua_dieu_kien='DAT'
   """,(r,n)->new Nguoi(r.getLong(1),r.getLong(2),r.getLong(3),r.getLong(4),r.getString(5),r.getBigDecimal(6)),run,generation);
 }

 public List<Dong> cacDong(long revision){tx();return em.createQuery("select c.ketQuaId,c.sinhVienId,c.hocKyId,k.nhomCtdtId,k.loaiHocBong,k.soTienTuDong,c.quyetDinh,c.mucCuoi,c.lyDo from KetQuaCuoiHoiDong c,KetQuaXet k where c.phienId=:id and c.ketQuaId=k.id order by c.ketQuaId",Object[].class).setParameter("id",revision).getResultStream().map(a->new Dong((Long)a[0],(Long)a[1],(Long)a[2],(Long)a[3],(String)a[4],(BigDecimal)a[5],(String)a[6],(BigDecimal)a[7],(String)a[8])).toList();}
 public void them(PhienKetQuaHoiDong value){tx();em.persist(value);em.flush();}
 public void themDong(long revision,List<Dong> rows){tx();int n=0;for(var row:rows){em.persist(new KetQuaCuoiHoiDong(revision,row));if(++n%200==0){em.flush();em.clear();}}em.flush();em.clear();}
 public PhienKetQuaHoiDong hoanTat(long id){tx();em.flush();int n=jdbc.update("UPDATE dbo.hb_phien_ket_qua_hoi_dong SET bam_tap_du_lieu=dbo.fn_hb_council_dataset(id),hoan_tat=1 WHERE id=? AND hoan_tat=0",id);em.clear();if(n!=1)throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");return doc(id);}
 public Trang<SinhVien> trang(PhienKetQuaHoiDong revision,int[] page,String decision,Long group,String query){
  tx();
  boolean stored=pbl6.ctsv.hocbong.kkht.xet.repository.KetQuaRepository.coThuTu(jdbc,revision.getLanXetId(),revision.getGeneration());
  String rank=stored?"k.thu_hang":"CONVERT(int,seq.[key])+1";
  String order=stored?"k.khoa_hoc_id,k.nhom_ctdt_id,k.thu_hang":"CONVERT(int,grp.[key]),CONVERT(int,seq.[key])";
  String source=stored?"JOIN dbo.kkht_ket_qua_xet k ON k.thu_hang IS NOT NULL":"""
    CROSS APPLY OPENJSON(lx.ket_qua_cong_bo_json,'$.groups') grp
    CROSS APPLY OPENJSON(grp.value,'$.eligibleResultIds') seq
    JOIN dbo.kkht_ket_qua_xet k ON k.id=CONVERT(bigint,seq.value)
    """;
  String filter=" FROM dbo.kkht_lan_xet lx "+source+" "+"""
      AND k.lan_xet_id=lx.id AND k.generation=lx.published_generation AND k.trang_thai='DAT'
    JOIN dbo.hb_ket_qua_cuoi c ON c.ket_qua_kkht_id=k.id AND c.phien_id=?
    WHERE lx.id=? AND lx.generation=? AND lx.published_generation=lx.generation
      AND lx.trang_thai='succeeded' AND lx.completed_at IS NOT NULL AND lx.result_hash=?
    """;
  var args=new ArrayList<Object>(List.of(revision.getId(),revision.getLanXetId(),revision.getGeneration(),revision.getResultHash()));
  if(decision!=null){filter+=" AND c.quyet_dinh=?";args.add(decision);}if(group!=null){filter+=" AND k.nhom_ctdt_id=?";args.add(group);}
  if(query!=null){filter+=pbl6.ctsv.hocbong.kkht.xet.repository.KetQuaRepository.namePredicate();args.add(query);}
  int offset=Math.multiplyExact(page[0],page[1]);
  var params=new ArrayList<>(args);
  params.add(offset);
  params.add(page[1]);
  record PageRow(SinhVien student,long count){}
  var items=jdbc.query("SELECT c.ket_qua_kkht_id,c.sinh_vien_id,c.hoc_ky_id,c.quyet_dinh,c.muc_hb_cuoi,c.ly_do,k.chuong_trinh_id,k.khoa_hoc_id,k.nhom_ctdt_id,k.diem_tb_hoc_bong,k.diem_ren_luyen,k.hoc_phi_da_nop,k.loai_hoc_bong,k.he_so_hoc_phi,k.so_tien_tu_dong,JSON_VALUE(k.can_cu_json,'$.studentNumber') student_number,JSON_VALUE(k.can_cu_json,'$.studentName') student_name,"+rank+" display_order,k.ly_do automatic_reason,JSON_QUERY(k.can_cu_json,'$.academic.issues') review_reasons,COUNT_BIG(*) OVER() row_count "+filter+" ORDER BY "+order+" OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",(r,n)->{
   String id=""+r.getLong(1),student=""+r.getLong(2);var review=reviewReasons(r.getString("review_reasons"));var auto=new KetQuaDtos.SinhVien(id,student,r.getString("student_number"),r.getString("student_name"),""+r.getLong(7),""+r.getLong(8),""+r.getLong(9),"DAT",r.getString("automatic_reason"),TienHocBong.canonical(r.getBigDecimal(10)),TienHocBong.canonical(r.getBigDecimal(11)),TienHocBong.canonical(r.getBigDecimal(12)),r.getString(13),TienHocBong.canonical(r.getBigDecimal(14)),TienHocBong.canonical(r.getBigDecimal(15)),r.getInt("display_order"),!review.isEmpty(),review);
   return new PageRow(new SinhVien(id,student,""+r.getLong(3),r.getString(4),TienHocBong.canonical(r.getBigDecimal(5)),r.getString(6),auto),r.getLong("row_count"));
  },params.toArray());
  // A page past the end has no row from which to read the window count.
  long count=items.isEmpty()?(offset==0?0L:jdbc.queryForObject("SELECT COUNT_BIG(*) "+filter,Long.class,args.toArray())):items.getFirst().count();
  if((decision==null&&group==null&&query==null&&count!=revision.getSoSinhVien())
     ||items.size()!=Math.min(page[1],Math.max(0L,count-offset)))throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");
  if(items.isEmpty())return new Trang<>(List.of(),page[0],page[1],count);
  var labels=classes.labels(items.stream().map(v->Long.valueOf(v.student().studentId())).distinct().toList());
  var students=items.stream().map(PageRow::student).map(v->new SinhVien(v.resultId(),v.studentId(),v.semesterId(),v.decision(),v.finalAmount(),v.reason(),v.autoResult().withClassName(labels.get(Long.valueOf(v.studentId()))))).toList();
  return new Trang<>(students,page[0],page[1],count);
 }
 private static List<String> reviewReasons(String value){try{
  if(value==null)return List.of();var rows=WARNING_JSON.readValue(value,new com.fasterxml.jackson.core.type.TypeReference<List<String>>(){});
  rows.forEach(pbl6.ctsv.hocbong.kkht.xet.service.HocVuXet::lyDo);return List.copyOf(rows);
 }catch(Exception e){throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");}}

}
