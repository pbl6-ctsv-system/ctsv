package pbl6.ctsv.shcn.thongbaodot;

import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIf;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shared.ca.*;
import pbl6.ctsv.shared.ca.CaProviderDtos.*;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningOptions.*;
import pbl6.ctsv.shcn.thongbaodot.signing.PhoPhongSigningRepository;
import pbl6.ctsv.shcn.thongbaodot.signing.PhoPhongSigningRepository.*;
import static org.assertj.core.api.Assertions.*;

/** PP03-SQL: exact DEV target guard inherited by composition; each synthetic fixture rolls back. */
@EnabledIf("enabled") @TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PhoPhongSigningSqlIT {
 static boolean enabled(){return Boolean.getBoolean("shcn.pp03.sql.dev.enabled");}
 final ThongBaoDotSqlIT f=new ThongBaoDotSqlIT();PhoPhongSigningRepository repo;
 @BeforeAll void setup(){f.setup();repo=new PhoPhongSigningRepository(f.jdbc);}
 @AfterAll void close(){f.close();}
 record Fixture(long dot,NoticeRow notice,RequestRow request){}
 Fixture fixture(){long dot=f.fixture();var saved=f.save(dot);f.repo.submit(dot,saved,saved.root().getPhienBanGhi(),f.user,new PreparedPlan("TEST",f.provider,UUID.randomUUID()),OffsetDateTime.now(ZoneOffset.UTC));f.dots.find(dot,true);var n=repo.lockNotice(dot,saved.root().getId());return new Fixture(dot,n,repo.requestByVersion(n.documentVersion()).orElseThrow());}
 void enqueue(Fixture x,long signer){var step=repo.singleStep(x.request.id());repo.enqueue(x.notice.id(),x.notice.version(),x.request.id(),step.id(),signer,new ResolvedPlan("TEST",f.provider,x.request.categoryId(),"staff.c@dut.udn.vn","Synthetic PP03"),new CaPdfPreflight.Box(1,20,30,200,60),new AuthAccess.Principal("synthetic",UUID.randomUUID(),0),x.notice.file(),repo.docVersion(x.notice.documentVersion()).inputHash());}
 @Test void PP03_SQL_01_returnCancelsAndReviewsBothRootsAtomically(){f.rollback(()->{var x=fixture();repo.returnNotice(x.notice,x.request.id(),f.user,"PP03-SYN","Sửa thể thức phụ lục");assertThat(repo.lockRequest(x.request.id()).state()).isEqualTo("cancelled");assertThat(repo.singleStep(x.request.id()).state()).isEqualTo("cancelled");assertThat(repo.lockNotice(x.dot,x.notice.id()).state()).isEqualTo("BI_TRA_LAI");assertThat(f.dots.find(x.dot,true).getTrangThai()).isEqualTo("BI_TRA_LAI");assertThat(f.jdbc.queryForObject("SELECT ket_qua_nhan_xet FROM dbo.ghi_nhan_xem_van_ban WHERE phien_ban_van_ban_id=?",String.class,x.notice.documentVersion())).isEqualTo("returned");assertThat(repo.history(x.notice.id())).hasSize(1);});}
 @Test void PP03_SQL_02_queueRotatesBothTokensAndHasOnlyOneLease(){f.rollback(()->{var x=fixture();byte[] before=f.dots.find(x.dot,true).getPhienBanGhi();enqueue(x,f.user);var n=repo.lockNotice(x.dot,x.notice.id());assertThat(n.version()).isNotEqualTo(x.notice.version());assertThat(f.dots.find(x.dot,true).getPhienBanGhi()).isNotEqualTo(before);assertThat(repo.lockRequest(x.request.id()).state()).isEqualTo("queued");var w=repo.latestWork(x.request.id()).orElseThrow();assertThat(repo.claim(w,UUID.randomUUID())).isTrue();assertThat(repo.claim(w,UUID.randomUUID())).isFalse();assertThat(repo.linkByRequest(x.request.id()).orElseThrow()).isEqualTo(new Link(x.dot,x.notice.id()));});}
 @Test void PP03_SQL_03_definiteFailureAutomaticallyRestoresPrepared(){f.rollback(()->{var x=fixture();enqueue(x,f.user);var w=repo.latestWork(x.request.id()).orElseThrow();UUID lease=UUID.randomUUID();assertThat(repo.claim(w,lease)).isTrue();repo.markSigningActive(w.requestId(),w.stepId());repo.recordError(w,lease,"failed","CA_GEOMETRY_INVALID",false);assertThat(repo.lockRequest(w.requestId()).state()).isEqualTo("prepared");assertThat(repo.singleStep(w.requestId()).state()).isEqualTo("waiting");assertThat(repo.lockNotice(x.dot,x.notice.id()).state()).isEqualTo("CHO_PHO_PHONG_DUYET_KY");assertThat(f.dots.find(x.dot,true).getTrangThai()).isEqualTo("CHO_PHO_PHONG_DUYET_KY");});}
 @Test void PP03_SQL_04_unknownMustReconcileSameAttempt(){f.rollback(()->{var x=fixture();enqueue(x,f.user);var w=repo.latestWork(x.request.id()).orElseThrow();UUID lease=UUID.randomUUID();repo.claim(w,lease);repo.markSigningActive(w.requestId(),w.stepId());repo.recordUploaded(w,lease,UUID.randomUUID());repo.recordError(w,lease,"failed","CA_TIMEOUT",true);var stopped=repo.latestWork(w.requestId()).orElseThrow();assertThat(repo.canReconcile(stopped)).isTrue();var notice=repo.lockNotice(x.dot,x.notice.id());repo.resumeUnknown(notice.id(),notice.version(),stopped);assertThat(repo.latestWork(w.requestId()).orElseThrow().id()).isEqualTo(w.id());assertThat(repo.latestWork(w.requestId()).orElseThrow().phase()).isEqualTo("reconcile");assertThat(repo.lockRequest(w.requestId()).state()).isEqualTo("queued");});}
 @Test void PP03_SQL_05_faultRollsBackReturnAndReview(){long[] id=new long[1];assertThatThrownBy(()->f.tx.executeWithoutResult(s->{var x=fixture();id[0]=x.notice.documentVersion();repo.returnNotice(x.notice,x.request.id(),f.user,"PP03-SYN","Rollback synthetic");throw new IllegalStateException("PP03 rollback");})).hasMessage("PP03 rollback");assertThat(f.jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ghi_nhan_xem_van_ban WHERE phien_ban_van_ban_id=?",Integer.class,id[0])).isZero();}
 @Test void PP03_SQL_06_completeCreatesImmutableArtifactReviewAndStopsAtDeputy(){f.rollback(()->{
  var x=fixture();long owner=f.user;enqueue(x,owner);var w=repo.latestWork(x.request.id()).orElseThrow();UUID lease=UUID.randomUUID(),external=UUID.randomUUID(),certificate=UUID.randomUUID();repo.claim(w,lease);repo.markSigningActive(w.requestId(),w.stepId());
  repo.recordCertificate(w.stepId(),new Certificate(certificate,UUID.randomUUID(),"Synthetic PP03","65","active",Instant.now().minusSeconds(60),Instant.now().plusSeconds(600),true,true));repo.recordUploaded(w,lease,external);
  String hash="b".repeat(64),key="pp03-"+w.operation();
  long output=f.insert("INSERT dbo.tep_dinh_kem(ten_cloud,ma_tai_nguyen,ma_cong_khai,loai_tai_nguyen,kieu_phan_phoi,phien_ban_luu_tru,dinh_dang_tep,ten_tep,kieu_noi_dung,kich_thuoc_tep,sha256,trang_thai_luu_tru,nguoi_so_huu_id,nguoi_tai_len_id,thoi_diem_tai_len) VALUES(N'PP03-SYN',?,?,'raw','authenticated',1,'pdf',N'PP03 rollback fixture.pdf','application/pdf',100,?,'available',?,?,SYSDATETIMEOFFSET())",key,key,hash,owner,owner);
  f.jdbc.update("INSERT dbo.luot_tai_tep(id,nguoi_dung_id,ten_cloud,ma_cong_khai,loai_tep,kich_thuoc,sha256,trang_thai,tep_id,ma_tai_nguyen,doi_soat_sau) VALUES(?,?,N'PP03-SYN',?,'document',100,?,'committed',?,?,DATEADD(day,1,SYSDATETIMEOFFSET()))",w.operation().toString(),owner,key,hash,output,key);
  f.jdbc.update("INSERT dbo.lan_kiem_tra_tep(tep_dinh_kem_id,so_thu_tu,sha256_mong_doi,sha256_thuc_te,kieu_noi_dung_thuc_te,kich_thuoc_thuc_te,so_trang_pdf,pdf_co_mat_khau,trang_thai_toan_ven,trang_thai_cau_truc_pdf,phuong_phap_kiem_tra,phien_ban_cong_cu,nguoi_kiem_tra_id,thoi_diem_bat_dau,thoi_diem_ket_thuc) VALUES(?,1,?,?,'application/pdf',100,1,0,'verified','valid',N'PP03 SQL fixture',N'synthetic',?,SYSDATETIMEOFFSET(),SYSDATETIMEOFFSET())",output,hash,hash,owner);
  repo.recordReceipt(w,lease,f.provider,new Receipt(UUID.randomUUID(),external,certificate,"65","staff.c@dut.udn.vn","Synthetic PP03",repo.docVersion(x.notice.documentVersion()).inputHash(),hash,Instant.now(),"valid"));repo.completeSigning(w,lease,x.notice.id(),x.dot,output,hash);
  assertThat(repo.lockRequest(w.requestId()).state()).isEqualTo("completed");assertThat(repo.lockNotice(x.dot,x.notice.id()).state()).isEqualTo("DA_DUYET_KY");assertThat(f.dots.find(x.dot,true).getTrangThai()).isEqualTo("DA_DUYET_KY");assertThat(f.dots.find(x.dot,true).getNgayPhatHanh()).isNull();assertThat(repo.verifiedOutput(w.requestId()).orElseThrow().fileId()).isEqualTo(output);
  assertThat(f.jdbc.queryForObject("SELECT ket_qua_nhan_xet FROM dbo.ghi_nhan_xem_van_ban WHERE phien_ban_van_ban_id=?",String.class,x.notice.documentVersion())).isEqualTo("approved");assertThat(f.repo.ownsFile(output)).isTrue();assertThat(f.repo.visibleFile(output,false)).isTrue();assertThat(repo.history(x.notice.id())).extracting("hanhDong").contains("PHO_PHONG_KY_THONG_BAO_HOAN_TAT");
 });}
 @Test void PP03_SQL_08_recoveredReceiptHasExplicitProvenance(){f.rollback(()->{
  var x=fixture();enqueue(x,f.user);var w=repo.latestWork(x.request.id()).orElseThrow();UUID lease=UUID.randomUUID(),external=UUID.randomUUID(),certificate=UUID.randomUUID();repo.claim(w,lease);repo.recordUploaded(w,lease,external);
  repo.recordRecoveredReceipt(w,lease,f.provider,new Receipt(UUID.randomUUID(),external,certificate,"DUT-SEED-OPAQUE","officer.e@dut.udn.vn","Synthetic E",repo.docVersion(x.notice.documentVersion()).inputHash(),"b".repeat(64),Instant.now(),"valid"));
  assertThat(repo.findReceipt(w.id()).orElseThrow().certificateSerial()).isEqualTo("DUT-SEED-OPAQUE");assertThat(f.jdbc.queryForObject("SELECT phien_ban_hop_dong FROM dbo.bien_nhan_ky WHERE lan_goi_id=?",String.class,w.id())).isEqualTo("SHCN-PP-03-recovered-v1");
 });}
 @Test void PP03_SQL_07_roundLockSerializesAnotherConnection(){
  assertThat(f.jdbc.queryForObject("SELECT COUNT(*) FROM shcn.shcn_dot_sinh_hoat WHERE id=3 AND ma_hoc_ky='2610'",Integer.class)).isEqualTo(1);
  f.rollback(()->{
   f.dots.find(3,true);
   var blocked=java.util.concurrent.CompletableFuture.supplyAsync(()->{
    try(var connection=f.jdbc.getDataSource().getConnection();var statement=connection.createStatement()){
     statement.execute("SET LOCK_TIMEOUT 1000");try(var rows=statement.executeQuery("SELECT id FROM shcn.shcn_dot_sinh_hoat WITH(UPDLOCK,HOLDLOCK) WHERE id=3")){return rows.next()?0:-1;}
    }catch(java.sql.SQLException e){return e.getErrorCode();}
   });
   try{assertThat(blocked.get(5,java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(1222);}catch(Exception e){throw new AssertionError(e);}
  });
 }
}
