package pbl6.ctsv.hocbong.kkht.dotxet;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import org.junit.jupiter.api.*;
import org.springframework.transaction.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.kkht.xet.service.*;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Actual independent commits/connections/executor. Fixed isolated SYN DB; Auth/grant mocked, no history cleanup. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PipelineCommitSqlIT {
 final HoanTatLanXetSqlIT h=new HoanTatLanXetSqlIT();HsiDuLieuSqlIT.Fixture fixture;final List<Long> ownRuns=new ArrayList<>();java.sql.Connection mutex;
 <T>T tx(Supplier<T> body){return h.db().tx.execute(s->body.get());}
 @BeforeAll void setup()throws Exception{
  var isolated=new HocBongSqlFixture(){
   @Override Long bootstrapRule(){
    if(!Boolean.getBoolean("hocbong.nctdt07.test.enabled"))return null;
    var owned=jdbc.queryForObject("SELECT CONVERT(nvarchar(max),value) FROM sys.extended_properties WHERE class=0 AND name=N'hoc_bong_nctdt07_upgrade_fixture'",String.class);
    try{long id=json.readValue(owned,HsiDuLieuSqlIT.Fixture.class).base().rule();assertThat(jdbc.queryForObject("SELECT can_cu FROM dbo.kkht_phien_ban_quy_tac WHERE id=?",String.class,id)).startsWith("SYN-HB-T037-");return id;}catch(java.io.IOException e){throw new IllegalStateException("Verified upgrade SYN bootstrap required; never replace it",e);}
   }
   @Override String semesterCode(){return Boolean.getBoolean("hocbong.nctdt07.test.enabled") ? "8820" : super.semesterCode();}@Override javax.sql.DataSource database()throws Exception{return Boolean.getBoolean("hocbong.nctdt07.test.enabled") ? Nctdt07TestDatabase.migrate(Nctdt07TestDatabase.Target.UPGRADE,null) : PipelineTestDatabase.migrate();}};
  h.base.fund.hsi.groups.db=isolated;h.setup();
  assertThat(h.db()).as("Fixture initialization must preserve the committed-test target").isSameAs(isolated);
  assertThat(h.db().jdbc.queryForObject("SELECT DB_NAME()",String.class)).isEqualTo(Boolean.getBoolean("hocbong.nctdt07.test.enabled") ? Nctdt07TestDatabase.name(Nctdt07TestDatabase.Target.UPGRADE) : "ctsv_hocbong_pipeline_test");
  mutex=h.db().ds.getConnection();try(var s=mutex.createStatement();var r=s.executeQuery("DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=N'hocbong:pipeline-fixture:20261203',@LockMode='Exclusive',@LockOwner='Session',@LockTimeout=0;SELECT @r")){assertThat(r.next()).isTrue();assertThat(r.getInt(1)).isGreaterThanOrEqualTo(0);}
  fixture=tx(()->{
   var prior=h.db().jdbc.queryForList("SELECT CONVERT(nvarchar(max),value) FROM sys.extended_properties WHERE class=0 AND name=N'hoc_bong_pipeline_fixture'",String.class);
   if(!prior.isEmpty())try{return h.db().json.readValue(prior.getFirst(),HsiDuLieuSqlIT.Fixture.class);}catch(Exception e){throw new IllegalStateException("Existing fixture metadata invalid; never replace",e);}
   var f=h.base.fund.hsi.seed(h.db().seed());h.db().jdbc.update("UPDATE dbo.diem_ky_hoc SET diem_nguon=6 WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());
   assertThat(h.db().jdbc.queryForObject("SELECT so_du_ky_truoc FROM dbo.kkht_nhom_quy WHERE hoc_ky_id=? AND nhom_ctdt_id=?",java.math.BigDecimal.class,f.base().source(),f.group().groupId())).isEqualByComparingTo("-100.000000000001");h.base.fund.save(f,h.base.fund.preview(f));
   try{h.db().jdbc.update("EXEC sys.sp_addextendedproperty @name=N'hoc_bong_pipeline_fixture',@value=?",h.db().json.writeValueAsString(f));}catch(Exception e){throw new IllegalStateException(e);}return f;
  });
  assertThat(h.db().jdbc.queryForObject("SELECT COUNT(*) FROM dbo.nguoi_dung WHERE id=? AND dia_chi_email LIKE 'SYN-HB-T037-%@example.invalid'",Long.class,fixture.base().actor().userId())).isEqualTo(1);
  // HPTS adds an independent explicit due value to this verified owned SYN source only.
  // Old run/result/receipt rows stay immutable; existing paid source and its legacy hash stay unchanged.
  tx(()->{h.db().jdbc.update("UPDATE dbo.hoc_phi_sinh_vien_ky SET hoc_phi=123.1234567890 WHERE sinh_vien_id=? AND hoc_ky_id=? AND hoc_phi IS NULL AND ma_ho_so_goc_nguon=N'SYN' AND phien_ban_anh_xa=N'SYN-v1'",fixture.a(),fixture.base().source());
   assertThat(h.db().jdbc.queryForObject("SELECT hoc_phi FROM dbo.hoc_phi_sinh_vien_ky WHERE sinh_vien_id=? AND hoc_ky_id=?",java.math.BigDecimal.class,fixture.a(),fixture.base().source())).isEqualByComparingTo("123.1234567890");return null;});
  when(h.base.auth.requireAcceptedWorkAccess(any(),any())).thenReturn(new AuthAccess.State(h.base.principal.accountId(),true,"1",true));
  when(h.db().identities.identify(any(),eq(false))).thenReturn(new FoundationAccess.Identity(fixture.base().actor().userId(),null,h.base.principal));
  when(h.db().roles.findActiveGlobalRole(fixture.base().actor().userId(),"HOC_BONG","cv_ctsv")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(fixture.base().actor().roleId())));
 }
 @AfterAll void close()throws Exception{if(mutex!=null)mutex.close();h.close();}
 @AfterEach void releaseOnlyOwnUnfinishedRuns(){for(long id:ownRuns)if(tx(()->h.base.repo.doc(id).getDangHoatDong()))h.worker.dung(id,null,"SYN_TEST_ABORTED",false,false);ownRuns.clear();}
 long enqueue(){long id=tx(()->h.enqueue(fixture));ownRuns.add(id);return id;}
 @Test void twoConnectionsClaimOneCommittedReceiptAndOnlyWinnerPublishes()throws Exception{
  long id=enqueue();var start=new CountDownLatch(1);try(var pool=Executors.newFixedThreadPool(2)){
   Callable<Optional<ThucThiLanXet.QuyenSoHuu>> claim=()->{start.await();return h.worker.nhan(id);};var a=pool.submit(claim);var b=pool.submit(claim);start.countDown();var outcomes=List.of(a.get(30,TimeUnit.SECONDS),b.get(30,TimeUnit.SECONDS));
   assertThat(outcomes.stream().filter(Optional::isPresent).count()).isEqualTo(1);var owner=outcomes.stream().flatMap(Optional::stream).findFirst().orElseThrow();h.worker.tinh(owner);
   assertThat(tx(()->h.service.doc(fixture.round(),id).resultAvailable())).isTrue();assertThat(tx(()->h.proofs().lanHoanTatMoiNhat(fixture.round()).orElseThrow().runId())).isEqualTo(id);
  }
 }
 @Test void abandonedCommittedAttemptKeepsRowsAndOldGenerationCannotFinish()throws Exception{
  long id=enqueue();var first=h.stage(fixture,id);assertThat(tx(()->h.results.dem(id,first.generation()))).isEqualTo(2);
  tx(()->{h.db().jdbc.update("UPDATE dbo.kkht_lan_xet SET lease_until=DATEADD(second,-1,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')),attempt_deadline=DATEADD(second,-1,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')) WHERE id=?",id);return null;});
  h.worker.phucHoi(id);assertThat(tx(()->h.base.repo.doc(id).getTrangThai())).isEqualTo("retry_wait");assertThat(h.worker.nhan(id)).isEmpty();Thread.sleep(5500);
  var next=h.worker.nhan(id).orElseThrow();assertThat(next.generation()).isGreaterThan(first.generation());assertThat(h.worker.nhip(first)).isFalse();assertThatThrownBy(()->h.full.hoanTat(id,first.generation(),first.owner())).hasMessage("RUN_FENCE_LOST");
  h.worker.tinh(next);assertThat(tx(()->h.results.dem(id,first.generation()))).isEqualTo(2);assertThat(tx(()->h.results.dem(id,next.generation()))).isEqualTo(2);assertThat(tx(()->h.read().danhSach(fixture.round(),id,new int[]{0,20},null,null,null,null).totalElements())).isEqualTo(2);
 }
 @Test void exceptionAfterRealPublicationCommitDoesNotCreateRetryOrSecondAudit(){
  long id=enqueue();var claim=h.worker.nhan(id).orElseThrow();long audits=tx(()->h.base.fund.count("hb_nhat_ky"));var delegate=h.db().context.getBean(PlatformTransactionManager.class);var armed=new AtomicBoolean(true);
  PlatformTransactionManager uncertain=new PlatformTransactionManager(){public TransactionStatus getTransaction(TransactionDefinition d){return delegate.getTransaction(d);}public void rollback(TransactionStatus s){delegate.rollback(s);}public void commit(TransactionStatus s){boolean published=s.isNewTransaction()&&h.db().jdbc.queryForObject("SELECT trang_thai FROM dbo.kkht_lan_xet WHERE id=?",String.class,id).equals("succeeded");delegate.commit(s);if(published&&armed.compareAndSet(true,false))throw new TransactionSystemException("SYN commit acknowledgement lost",new java.sql.SQLException("SYN after real COMMIT","08S01"));}};
  var full=new HoanTatLanXetService(uncertain,h.base.repo,h.results,h.db().context.getBean(DotXetRepository.class),h.base.fund.hsi.groups.writer,h.db().context.getBean(QuyTacApDungAccess.class),h.base.fund.service,h.base.auth,h.db().identities,h.db().authz,h.base.fund.wiring.getBean(HocVuHocBongTheoKySource.class),h.db().json,h.base.fund.wiring.getBean(NhatKyHocBongWriter.class));
  RuntimeException error=catchThrowableOfType(()->h.worker(List.of(full)).tinh(claim),RuntimeException.class);assertThat(error).hasMessageContaining("SYN commit acknowledgement lost");h.worker.thatBai(claim,error);
  assertThat(tx(()->h.base.repo.doc(id).getTrangThai())).isEqualTo("succeeded");assertThat(tx(()->h.base.fund.count("hb_nhat_ky"))).isEqualTo(audits+1);h.full.hoanTat(id,claim.generation(),claim.owner());assertThat(tx(()->h.base.fund.count("hb_nhat_ky"))).isEqualTo(audits+1);
 }
 @Test void newExecutorFindsACommittedQueueWithoutAnInMemorySubmitSignal()throws Exception{
  long id=enqueue();var executor=new LanXetWorker(h.worker);try{executor.start();long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(30);while(System.nanoTime()<until&&!tx(()->h.service.doc(fixture.round(),id).resultAvailable()))Thread.sleep(100);
   assertThat(tx(()->h.service.doc(fixture.round(),id).resultAvailable())).isTrue();
  }finally{executor.stop();}
 }
}
