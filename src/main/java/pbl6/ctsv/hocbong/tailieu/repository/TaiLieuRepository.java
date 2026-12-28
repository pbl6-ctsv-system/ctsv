package pbl6.ctsv.hocbong.tailieu.repository;

import jakarta.persistence.EntityManager;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.tailieu.entity.*;

/** JPA persistence; JDBC only for SQL Server fences, rowversion CAS and first freeze. */
public class TaiLieuRepository {
 private final EntityManager em;private final JdbcTemplate jdbc;
 public TaiLieuRepository(EntityManager em,JdbcTemplate jdbc){this.em=em;this.jdbc=jdbc;}
 private void tx(){if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Document use case requires caller transaction");}
 public void khoaLenh(long actor,UUID key){
  tx();jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_tai_lieu_nghiep_vu WHERE nguoi_tao_id=? AND ma_lenh_tao=?",Long.class,actor,key);
  Integer lock=jdbc.queryForObject("DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=?,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;SELECT @r",Integer.class,"hocbong:document-request:"+actor+":"+key);
  if(lock==null||lock<0)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
 }
 public void khoa(long run){
  fence(run,"Exclusive");
 }
 public void docNhatQuan(long run){fence(run,"Shared");}
 private void fence(long run,String mode){
  tx();jdbc.queryForList("SELECT id FROM dbo.kkht_lan_xet WHERE id=?",Long.class,run);
  Integer lock=jdbc.queryForObject("DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=?,@LockMode=?,@LockOwner='Transaction',@LockTimeout=5000;SELECT @r",Integer.class,"hocbong:documents:run:"+run,mode);
  if(lock==null||lock<0)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
 }
 public TaiLieuNghiepVu doc(long id){tx();return em.createQuery("from TaiLieuNghiepVu where id=:id and lanXetId is not null",TaiLieuNghiepVu.class).setParameter("id",id).getResultStream().findFirst().orElseThrow(()->new HocBongFailure(404,"NOT_FOUND"));}
 public TaiLieuNghiepVu khoaTaiLieu(long id){
  tx();em.flush();var rows=jdbc.queryForList("SELECT id FROM dbo.hb_tai_lieu_nghiep_vu WITH(UPDLOCK,HOLDLOCK) WHERE id=?",Long.class,id);
  if(rows.isEmpty())throw new HocBongFailure(404,"NOT_FOUND");var row=doc(id);em.refresh(row);return row;
 }
 public Optional<TaiLieuNghiepVu> lenh(long actor,UUID key){tx();return em.createQuery("from TaiLieuNghiepVu where nguoiTaoId=:actor and requestId=:key and lanXetId is not null",TaiLieuNghiepVu.class).setParameter("actor",actor).setParameter("key",key).getResultStream().findFirst();}
 public List<TaiLieuNghiepVu> danhSach(long round,long run,int[] page){tx();return em.createQuery("from TaiLieuNghiepVu where dotXetId=:round and lanXetId=:run order by id desc",TaiLieuNghiepVu.class).setParameter("round",round).setParameter("run",run).setFirstResult(Math.multiplyExact(page[0],page[1])).setMaxResults(page[1]).getResultList();}
 public long dem(long round,long run){tx();return em.createQuery("select count(d) from TaiLieuNghiepVu d where dotXetId=:round and lanXetId=:run",Long.class).setParameter("round",round).setParameter("run",run).getSingleResult();}
 public List<PhienBanVanBanHocBong> cacPhien(long document,int[] page){tx();return em.createQuery("from PhienBanVanBanHocBong where vanBanId=:document order by soPhienBan desc",PhienBanVanBanHocBong.class).setParameter("document",document).setFirstResult(Math.multiplyExact(page[0],page[1])).setMaxResults(page[1]).getResultList();}
 public long demPhien(long document){tx();return em.createQuery("select count(v) from PhienBanVanBanHocBong v where vanBanId=:document",Long.class).setParameter("document",document).getSingleResult();}
 public PhienBanVanBanHocBong phien(long document,int number){tx();return em.createQuery("from PhienBanVanBanHocBong where vanBanId=:document and soPhienBan=:number",PhienBanVanBanHocBong.class).setParameter("document",document).setParameter("number",number).getResultStream().findFirst().orElseThrow(()->new HocBongFailure(404,"NOT_FOUND"));}
 public PhienBanVanBanHocBong moiNhat(long document){return cacPhien(document,new int[]{0,1}).stream().findFirst().orElseThrow(()->new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE"));}
 public Map<Long,Boolean> documentScopes(Set<Long> files){
  tx();var scopes=new HashMap<Long,Boolean>();
  if(files.isEmpty())return scopes;
  var rows=em.createQuery("""
   select distinct v.tepId,b.maPhanHe from TaiLieuNghiepVu d,PhienBanVanBanHocBong v
   left join VanBanHocBong b on b.id=v.vanBanId
   where d.vanBanId=v.vanBanId and v.tepId in :files and d.lanXetId is not null
   """,Object[].class).setParameter("files",files).getResultList();
  for(var row:rows)scopes.merge((Long)row[0],"HOC_BONG".equals(row[1]),Boolean::logicalAnd);
  return scopes;
 }
 public List<TaiLieuNghiepVu> thamChieuTep(long file){tx();return em.createQuery("select distinct d from TaiLieuNghiepVu d,PhienBanVanBanHocBong v where d.vanBanId=v.vanBanId and v.tepId=:file and d.lanXetId is not null",TaiLieuNghiepVu.class).setParameter("file",file).getResultList();}
 public void them(Object row){tx();em.persist(row);em.flush();if(row instanceof TaiLieuNghiepVu)em.refresh(row);}
 public VanBanHocBong vanBan(long id){tx();var row=em.find(VanBanHocBong.class,id);if(row==null||!"HOC_BONG".equals(row.getMaPhanHe()))throw new HocBongFailure(404,"NOT_FOUND");return row;}
 public TaiLieuNghiepVu doi(long id,byte[] expected,String state,OffsetDateTime at){
  tx();em.flush();int changed=jdbc.update("UPDATE dbo.hb_tai_lieu_nghiep_vu SET trang_thai=?,cap_nhat_luc=? WHERE id=? AND phien_ban_ky_thuat=?",state,at,id,expected);em.clear();if(changed!=1)throw new HocBongFailure(412,"VERSION_CONFLICT");return doc(id);
 }
 public void khoaPhien(long version,long actor,OffsetDateTime at){tx();em.flush();int count=jdbc.update("UPDATE dbo.phien_ban_van_ban SET trang_thai_noi_dung=N'locked',nguoi_chot_id=?,thoi_diem_chot=? WHERE id=? AND thoi_diem_chot IS NULL",actor,at,version);em.clear();if(count!=1)throw new HocBongFailure(412,"VERSION_CONFLICT");}
}
