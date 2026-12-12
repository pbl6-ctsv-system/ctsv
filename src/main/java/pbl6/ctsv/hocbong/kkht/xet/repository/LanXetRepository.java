package pbl6.ctsv.hocbong.kkht.xet.repository;

import jakarta.persistence.EntityManager;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.xet.entity.*;
import pbl6.ctsv.hocbong.kkht.xet.service.ChinhSachThuLai;

/** JPA for receipts/output. SQL is confined to row locks, DB-clock scheduling and fenced lifecycle CAS. */
public class LanXetRepository {
 private final EntityManager em;private final JdbcTemplate jdbc;
 public LanXetRepository(EntityManager em,JdbcTemplate jdbc){this.em=em;this.jdbc=jdbc;}
 public LanXet doc(long id){tx();return Optional.ofNullable(em.find(LanXet.class,id)).orElseThrow(()->new HocBongFailure(404,"NOT_FOUND"));}
 public Optional<LanXet> receipt(long actor,UUID key){tx();return em.createQuery("from LanXet where nguoiChayId=:actor and requestId=:key",LanXet.class).setParameter("actor",actor).setParameter("key",key).getResultStream().findFirst();}
 public List<LanXet> danhSach(long round,int[] page){tx();return em.createQuery("from LanXet where dotXetId=:round order by lanChay desc,id desc",LanXet.class).setParameter("round",round).setFirstResult(Math.multiplyExact(page[0],page[1])).setMaxResults(page[1]).getResultList();}
 public long dem(long round){return em.createQuery("select count(r) from LanXet r where dotXetId=:round",Long.class).setParameter("round",round).getSingleResult();}
 public List<LanXet> hoatDong(){tx();return em.createQuery("from LanXet where dangHoatDong=true order by id",LanXet.class).getResultList();}
 /** Completed reservations survive later failures; rerunning the same round remains valid. */
 public boolean sinhVienDaXet(long term,long currentRound,Set<Long> students){
  tx();var ids=students.stream().sorted().toList();
  for(int start=0;start<ids.size();start+=200){long count=em.createQuery("select count(k.id) from KetQuaXet k,LanXet r where k.lanXetId=r.id and k.generation=r.publishedGeneration and r.trangThai='succeeded' and r.hocKyId=:term and r.dotXetId<>:round and k.sinhVienId in :ids",Long.class).setParameter("term",term).setParameter("round",currentRound).setParameter("ids",ids.subList(start,Math.min(start+200,ids.size()))).getSingleResult();if(count>0)return true;}
  return false;
 }
 public boolean dangChay(long round){return em.createQuery("select count(r) from LanXet r where dotXetId=:id and dangHoatDong=true",Long.class).setParameter("id",round).getSingleResult()>0;}
 public int soTiep(long round){return Math.addExact(em.createQuery("select coalesce(max(r.lanChay),0) from LanXet r where dotXetId=:id",Integer.class).setParameter("id",round).getSingleResult(),1);}
 public OffsetDateTime bayGio(){tx();return jdbc.queryForObject("SELECT TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')",(r,n)->r.getObject(1,OffsetDateTime.class));}
 public void them(LanXet run){tx();em.persist(run);em.flush();}
 public List<Long> choNhan(){tx();return jdbc.queryForList("SELECT TOP(10) id FROM dbo.kkht_lan_xet WHERE trang_thai='queued' OR(trang_thai='retry_wait' AND next_retry_at<=SYSUTCDATETIME() AND attempt<max_attempts) ORDER BY requested_at,id",Long.class);}
 public List<Long> hetHan(){tx();return jdbc.queryForList("SELECT TOP(100) id FROM dbo.kkht_lan_xet WHERE trang_thai='running' AND(lease_until<=SYSUTCDATETIME() OR attempt_deadline<=SYSUTCDATETIME()) ORDER BY id",Long.class);}
 public record ThongKe(int active,long queueAgeSeconds) {}
 public ThongKe thongKe(){tx();return jdbc.queryForObject("SELECT COUNT(*),COALESCE(DATEDIFF_BIG(second,MIN(requested_at),SYSUTCDATETIME()),0) FROM dbo.kkht_lan_xet WHERE dang_hoat_dong=1",(r,n)->new ThongKe(r.getInt(1),Math.max(0,r.getLong(2))));}
 public LanXet khoa(long id){tx();em.flush();var ids=jdbc.queryForList("SELECT id FROM dbo.kkht_lan_xet WITH(UPDLOCK,HOLDLOCK) WHERE id=?",Long.class,id);em.clear();if(ids.isEmpty())throw new HocBongFailure(404,"NOT_FOUND");return doc(id);}
 public Optional<LanXet> nhan(long id,byte[] version,UUID owner,ChinhSachThuLai p){
  tx();em.flush();int changed=jdbc.update("""
   UPDATE dbo.kkht_lan_xet SET trang_thai='running',phase='validating',attempt=attempt+1,generation=generation+1,
    worker_owner=?,lease_until=DATEADD(second,?,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')),
    heartbeat_at=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'),attempt_deadline=DATEADD(second,?,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')),
    next_retry_at=NULL,processed=0,started_at=COALESCE(started_at,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')),updated_at=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')
   WHERE id=? AND phien_ban_ky_thuat=? AND attempt<max_attempts
    AND(trang_thai='queued' OR(trang_thai='retry_wait' AND next_retry_at<=SYSUTCDATETIME()))
   """,owner,p.leaseSeconds(),p.deadlineSeconds(),id,version);
  em.clear();return changed==1?Optional.of(doc(id)):Optional.empty();
 }
 public boolean nhip(long id,long gen,UUID owner,int seconds){
  tx();em.flush();int changed=jdbc.update("""
   UPDATE dbo.kkht_lan_xet SET lease_until=DATEADD(second,?,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')),
    heartbeat_at=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'),updated_at=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')
   WHERE id=? AND trang_thai='running' AND generation=? AND worker_owner=? AND lease_until>SYSUTCDATETIME() AND attempt_deadline>SYSUTCDATETIME()
   """,seconds,id,gen,owner);em.clear();return changed==1;
 }
 public void yeuCauSoHuu(long id,long gen,UUID owner){
  var run=khoa(id);var now=bayGio();if(!"running".equals(run.getTrangThai())||run.getGeneration()!=gen||!owner.equals(run.getWorkerOwner())
   ||!run.getLeaseUntil().isAfter(now)||!run.getAttemptDeadline().isAfter(now))throw new HocBongFailure(409,"RUN_FENCE_LOST");
 }
 public void them(KetQuaXet result,List<pbl6.ctsv.hocbong.kkht.xet.service.DieuKienEngine.KiemTra> checks){tx();em.persist(result);em.flush();checks.forEach(c->em.persist(new KiemTraDieuKien(result.getId(),c)));}
 public void tienDo(long id,long gen,UUID owner,int count){
  em.flush();int changed=jdbc.update("""
   UPDATE dbo.kkht_lan_xet SET phase='amounts',processed=?,updated_at=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')
   WHERE id=? AND trang_thai='running' AND generation=? AND worker_owner=? AND lease_until>SYSUTCDATETIME() AND attempt_deadline>SYSUTCDATETIME()
   """,count,id,gen,owner);em.clear();if(changed!=1)throw new HocBongFailure(409,"RUN_FENCE_LOST");
 }
 /** Must be called in a fresh ordered rule/round/root/run transaction, never by upgrading a run-only lock. */
 public boolean dung(LanXet run,String state,String code,boolean retry,int delay,String history){
  em.flush();int changed=jdbc.update("""
   UPDATE dbo.kkht_lan_xet SET trang_thai=?,dang_hoat_dong=?,generation=generation+1,worker_owner=NULL,lease_until=NULL,
    heartbeat_at=NULL,attempt_deadline=NULL,next_retry_at=CASE WHEN ?=1 THEN DATEADD(second,?,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')) ELSE NULL END,
    terminal_at=CASE WHEN ?=1 THEN NULL ELSE TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00') END,
    last_error_code=?,last_error_message=?,retryable=?,attempt_history_json=?,updated_at=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')
   WHERE id=? AND phien_ban_ky_thuat=? AND dang_hoat_dong=1
   """,state,retry,retry,delay,retry,code,thongBao(code),retry,history,run.getId(),run.getPhienBan());em.clear();return changed==1;
 }
 public void chamDot(long id){em.flush();jdbc.update("UPDATE dbo.kkht_dot_xet SET phien_ban_dau_vao=phien_ban_dau_vao WHERE id=?",id);em.clear();}
 /** Final publication shares the caller's transaction with root touch and audit. */
 public void phanDoan(long id,long generation,UUID owner,String phase,int processed){
  if(!Set.of("ranking","publishing").contains(phase))throw new IllegalArgumentException("Unsupported final phase");em.flush();int changed=jdbc.update("""
   UPDATE dbo.kkht_lan_xet SET phase=?,processed=?,updated_at=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')
   WHERE id=? AND trang_thai='running' AND generation=? AND worker_owner=? AND lease_until>SYSUTCDATETIME() AND attempt_deadline>SYSUTCDATETIME()
   """,phase,processed,id,generation,owner);em.clear();if(changed!=1)throw new HocBongFailure(409,"RUN_FENCE_LOST");
 }
 public void hoanTat(LanXet run,long generation,UUID owner,String manifest,String hash){
  em.flush();int changed=jdbc.update("""
   UPDATE dbo.kkht_lan_xet SET trang_thai='succeeded',phase='finished',dang_hoat_dong=0,published_generation=generation,
    completed_at=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'),updated_at=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'),
    worker_owner=NULL,lease_until=NULL,heartbeat_at=NULL,attempt_deadline=NULL,next_retry_at=NULL,
    last_error_code=NULL,last_error_message=NULL,retryable=0,ket_qua_cong_bo_json=?,result_hash=?
   WHERE id=? AND phien_ban_ky_thuat=? AND trang_thai='running' AND generation=? AND worker_owner=? AND processed=total
    AND lease_until>SYSUTCDATETIME() AND attempt_deadline>SYSUTCDATETIME()
   """,manifest,hash,run.getId(),run.getPhienBan(),generation,owner);
  em.clear();if(changed!=1)throw new HocBongFailure(409,"RUN_FENCE_LOST");
 }
 public static String thongBao(String code){return switch(code){
  case "PREPARED_DATA_CHANGED" -> "Dữ liệu đã thay đổi. Kiểm tra lại ngữ cảnh và tạo lần xét mới.";
  case "ACCEPTED_WORK_FORBIDDEN" -> "Tài khoản hoặc quyền thực hiện không còn hợp lệ.";
  case "ENGINE_VERSION_UNAVAILABLE","RUN_ENGINE_UNAVAILABLE" -> "Bộ xử lý chưa hỗ trợ toàn bộ quy trình của lần xét này.";
  case "WORKER_LEASE_EXPIRED","ATTEMPT_DEADLINE_EXCEEDED","DEPENDENCY_UNAVAILABLE" -> "Gián đoạn kỹ thuật; hệ thống áp dụng chính sách thử lại của lần xét.";
  default -> "Không thể hoàn tất lần xét. Kiểm tra dữ liệu và ngữ cảnh trước khi chạy lại.";
 };}
 private static void tx(){if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Run repository requires caller transaction");}
}
