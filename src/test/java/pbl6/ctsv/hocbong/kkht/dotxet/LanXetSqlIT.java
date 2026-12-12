package pbl6.ctsv.hocbong.kkht.dotxet;

import java.util.*;
import org.junit.jupiter.api.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.xet.dto.LanXetDtos.*;
import pbl6.ctsv.hocbong.kkht.xet.repository.LanXetRepository;
import pbl6.ctsv.hocbong.kkht.xet.service.*;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real SQL/JPA/source. Auth identity and the not-yet-existing full pipeline are test doubles.
 * The pipeline deliberately throws; this suite never manufactures a succeeded/proof result. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class LanXetSqlIT {
 final QuyNhomSqlIT fund=new QuyNhomSqlIT();LanXetRepository repo;LanXetService service,production;ThucThiLanXet work;LanXetGuard guard;
 AuthAccess auth=mock(AuthAccess.class);final AuthAccess.Principal principal=new AuthAccess.Principal("CTSV",UUID.randomUUID(),1);
 final HoanTatQuyTrinh next=new HoanTatQuyTrinh(){public String phienBan(){return "SYN-T051-CONDITIONS";}public void hoanTat(long id,long generation,UUID owner){throw new HocBongFailure(503,"ENGINE_VERSION_UNAVAILABLE");}};
 ChuanBiDotXetSqlIT db(){return fund.db();}
 @BeforeAll void setup()throws Exception{
  fund.setup();repo=new LanXetRepository(db().em,db().jdbc);guard=new LanXetGuard(repo,db().json);
  service=service(List.of(next),fund.wiring.getBean(NhatKyHocBongWriter.class));production=service(List.of(),fund.wiring.getBean(NhatKyHocBongWriter.class));
  work=new ThucThiLanXet(db().context.getBean(org.springframework.transaction.PlatformTransactionManager.class),repo,db().context.getBean(DotXetRepository.class),fund.hsi.groups.writer,service,
   db().context.getBean(QuyTacApDungAccess.class),fund.service,auth,db().identities,db().authz,fund.wiring.getBean(HocVuHocBongTheoKySource.class),db().json,fund.wiring.getBean(NhatKyHocBongWriter.class),List.of(next));
 }
 LanXetService service(List<HoanTatQuyTrinh> pipelines,NhatKyHocBongWriter audit){return new LanXetService(repo,db().context.getBean(DotXetRepository.class),fund.hsi.groups.writer,db().context.getBean(QuyTacApDungAccess.class),fund.service,fund.hsi.groups.scope,fund.wiring.getBean(HocVuHocBongTheoKySource.class),db().json,audit,pipelines,ChinhSachThuLai.macDinh(),()->true);}
 @AfterAll void close(){fund.close();}
 void fixture(java.util.function.Consumer<HsiDuLieuSqlIT.Fixture> body){reset(auth);fund.fixture(f->{fund.save(f,fund.preview(f));
  when(auth.requireAcceptedWorkAccess(any(),any())).thenReturn(new AuthAccess.State(principal.accountId(),true,"1",true));
  when(db().identities.identify(any(),eq(false))).thenReturn(new FoundationAccess.Identity(f.base().actor().userId(),null,principal));
  when(db().roles.findActiveGlobalRole(f.base().actor().userId(),"HOC_BONG","cv_ctsv")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(f.base().actor().roleId())));
  body.accept(f);
 });}
 long enqueue(HsiDuLieuSqlIT.Fixture f){var c=service.nguCanh(f.round());return Long.parseLong(service.gui(f.round(),c.roundEtag(),new Lenh(UUID.randomUUID(),c.contextRevision(),c.fundRevision()),f.base().actor(),principal).body().id());}
 @Test void productionIsUnavailableAndNeverEnqueuesConditionsOnly(){fixture(f->{var c=production.nguCanh(f.round());assertThat(c.canStart()).isFalse();assertThat(c.blockingReasons()).contains("RUN_ENGINE_UNAVAILABLE");long n=repo.dem(f.round()),audit=fund.count("hb_nhat_ky");
  assertThatThrownBy(()->production.gui(f.round(),c.roundEtag(),new Lenh(UUID.randomUUID(),c.contextRevision(),c.fundRevision()),f.base().actor(),principal)).hasMessage("RUN_ENGINE_UNAVAILABLE");assertThat(repo.dem(f.round())).isEqualTo(n);assertThat(fund.count("hb_nhat_ky")).isEqualTo(audit);
 });}
 @Test void persistedReceiptPrecedesStaleOrUnavailableEngineAndLookupIsActorScoped(){fixture(f->{var c=service.nguCanh(f.round());var cmd=new Lenh(UUID.randomUUID(),c.contextRevision(),c.fundRevision());var accepted=service.gui(f.round(),c.roundEtag(),cmd,f.base().actor(),principal);
  assertThat(accepted.replayed()).isFalse();assertThat(production.gui(f.round(),c.roundEtag(),cmd,f.base().actor(),principal).replayed()).isTrue();
  assertThat(service.traCuu(f.round(),cmd.requestId(),f.base().actor().userId())).isEqualTo(accepted.body());
  assertThatThrownBy(()->service.traCuu(f.round(),cmd.requestId(),f.base().actor().userId()+1)).hasMessage("NOT_FOUND");
  assertThatThrownBy(()->service.gui(f.round()+1,c.roundEtag(),cmd,f.base().actor(),principal)).hasMessage("KEY_REUSED");
  assertThatThrownBy(()->service.doc(f.round()+1,Long.parseLong(accepted.body().id()))).hasMessage("NOT_FOUND");assertThat(repo.dem(f.round())).isEqualTo(1);
 });}
 @Test void activeRunBlocksAnotherKeyAndBothMutationGuards(){fixture(f->{long run=enqueue(f);var c=service.nguCanh(f.round());assertThat(c.activeRunId()).isEqualTo(""+run);assertThat(c.canStart()).isFalse();
  assertThatThrownBy(()->service.gui(f.round(),c.roundEtag(),new Lenh(UUID.randomUUID(),c.contextRevision(),c.fundRevision()),f.base().actor(),principal)).hasMessage("ROUND_RUN_ACTIVE");
  assertThatThrownBy(()->guard.yeuCauDuocSua(f.round())).hasMessage("ROUND_RUN_ACTIVE");assertThatThrownBy(()->guard.yeuCauDuocSuaQuy(f.base().source(),f.group().cohort(),f.group().groupId())).hasMessage("ROUND_RUN_ACTIVE");
  var writer=new pbl6.ctsv.hocbong.kkht.dotxet.service.DotXetNhomService(db().context.getBean(DotXetRepository.class),db().context.getBean(pbl6.ctsv.hocbong.kkht.phamvi.repository.PhamViRepository.class),db().context.getBean(pbl6.ctsv.hocbong.api.KetQuaXetHoanTatAccess.class),
   fund.hsi.groups.child.getBean(pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService.class),fund.hsi.groups.scope,db().context.getBean(QuyTacApDungAccess.class),List.of(guard),fund.wiring.getBean(NhatKyHocBongWriter.class),db().json,java.time.Clock.systemUTC());
  var command=fund.hsi.groups.command(f.base(),f.group());
  assertThatThrownBy(()->writer.capNhat(f.round(),fund.hsi.groups.update(command),c.roundEtag(),f.base().actor())).hasMessage("ROUND_RUN_ACTIVE");
  var guardedFunds=new pbl6.ctsv.hocbong.kkht.cauhinh.quy.service.QuyService(fund.repo,fund.hsi.groups.writer,fund.wiring.getBean(pbl6.ctsv.hocbong.api.NguCanhNhomDotXetAccess.class),fund.hsi.groups.scope,
   fund.wiring.getBean(HocVuHocBongTheoKySource.class),db().json,fund.wiring.getBean(NhatKyHocBongWriter.class),java.time.Clock.systemUTC(),List.of(guard));
  assertThatThrownBy(()->guardedFunds.luu(f.round(),f.group().cohort(),f.group().groupId(),c.roundEtag(),"\"fund\"","A".repeat(43),f.base().actor())).hasMessage("ROUND_RUN_ACTIVE");
 });}
 @Test void claimCasHasOneWinnerAndOldOwnerCannotRenewOrStage(){fixture(f->{long id=enqueue(f);var r=repo.doc(id);byte[] tag=r.getPhienBan();var owner=UUID.randomUUID();var claimed=repo.nhan(id,tag,owner,ChinhSachThuLai.macDinh()).orElseThrow();
  assertThat(claimed.getAttempt()).isEqualTo(1);assertThat(claimed.getGeneration()).isEqualTo(1);assertThat(repo.nhan(id,tag,UUID.randomUUID(),ChinhSachThuLai.macDinh())).isEmpty();
  assertThat(repo.nhip(id,1,UUID.randomUUID(),120)).isFalse();assertThat(repo.nhip(id,1,owner,120)).isTrue();
  assertThatThrownBy(()->repo.yeuCauSoHuu(id,0,owner)).hasMessage("RUN_FENCE_LOST");
 });}
 @Test void actualConditionsRemainHiddenAndNullStudentHasNoFakeConditionRows(){fixture(f->{long id=enqueue(f);var claim=work.nhan(id).orElseThrow();assertThatThrownBy(()->work.tinh(claim)).hasMessage("ENGINE_VERSION_UNAVAILABLE");
  assertThat(db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_ket_qua_xet WHERE lan_xet_id=?",Long.class,id)).isEqualTo(2);
  assertThat(db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_kiem_tra_dieu_kien c JOIN dbo.kkht_ket_qua_xet k ON k.id=c.ket_qua_id WHERE k.lan_xet_id=? AND k.sinh_vien_id=?",Long.class,id,f.b())).isZero();
  assertThat(db().jdbc.queryForObject("SELECT ly_do FROM dbo.kkht_ket_qua_xet WHERE lan_xet_id=? AND sinh_vien_id=?",String.class,id,f.b())).isEqualTo("Không xét: chưa có điểm trung bình học bổng");
  assertThat(service.doc(f.round(),id).resultAvailable()).isFalse();assertThat(service.doc(f.round(),id).completedAt()).isNull();
  work.thatBai(claim,new HocBongFailure(503,"ENGINE_VERSION_UNAVAILABLE"));assertThat(service.doc(f.round(),id).status()).isEqualTo("failed");guard.yeuCauDuocSua(f.round());
 });}
 @Test void changedSourceStalesRunRatherThanUsingNewValues(){fixture(f->{long id=enqueue(f);var c=work.nhan(id).orElseThrow();
  db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET diem_tb_hoc_bong=8 WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());
  assertThatThrownBy(()->work.tinh(c)).hasMessage("PREPARED_DATA_CHANGED");work.thatBai(c,new HocBongFailure(409,"PREPARED_DATA_CHANGED"));assertThat(service.doc(f.round(),id).status()).isEqualTo("stale");
 });}
 @Test void sourceBecomingInvalidIsStaleBeforeEligibilityValidation(){fixture(f->{long id=enqueue(f);var c=work.nhan(id).orElseThrow();
  db().jdbc.update("UPDATE dbo.hoc_phi_sinh_vien_ky SET dang_hien_dien_nguon=0 WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());
  assertThatThrownBy(()->work.tinh(c)).hasMessage("PREPARED_DATA_CHANGED");work.thatBai(c,new HocBongFailure(409,"PREPARED_DATA_CHANGED"));assertThat(service.doc(f.round(),id).status()).isEqualTo("stale");
 });}
 @Test void watchdogInvalidatesEvenWhileLeaseIsLiveAndPreservesBackoff(){fixture(f->{long id=enqueue(f);var c=work.nhan(id).orElseThrow();
  db().jdbc.update("UPDATE dbo.kkht_lan_xet SET attempt_deadline=DATEADD(second,-1,SYSUTCDATETIME()),lease_until=DATEADD(second,120,SYSUTCDATETIME()) WHERE id=?",id);
  assertThat(repo.hetHan()).contains(id);work.phucHoi(id);var r=repo.doc(id);assertThat(r.getTrangThai()).isEqualTo("retry_wait");assertThat(r.getGeneration()).isGreaterThan(c.generation());assertThat(r.getNextRetryAt()).isAfter(repo.bayGio());
  assertThat(work.nhip(c)).isFalse();assertThat(repo.nhan(id,r.getPhienBan(),UUID.randomUUID(),ChinhSachThuLai.macDinh())).isEmpty();
 });}
 @Test void acceptedWorkRechecksLocalGrantBeforeClaim(){fixture(f->{long id=enqueue(f);when(db().roles.findActiveGlobalRole(f.base().actor().userId(),"HOC_BONG","cv_ctsv")).thenReturn(Optional.empty());db().permissionGranted.set(false);
  assertThat(work.nhan(id)).isEmpty();var r=service.doc(f.round(),id);assertThat(r.status()).isEqualTo("failed");assertThat(r.error().code()).isEqualTo("ACCEPTED_WORK_FORBIDDEN");assertThat(r.attempt()).isZero();
 });}
 @Test void authInfrastructureFailureKeepsQueuedWorkRatherThanInventingRevocation(){fixture(f->{long id=enqueue(f);
  var unavailable=mock(pbl6.ctsv.auth.AuthFailure.class);when(unavailable.status()).thenReturn(503);when(unavailable.code()).thenReturn("DEPENDENCY_UNAVAILABLE");when(unavailable.getMessage()).thenReturn("DEPENDENCY_UNAVAILABLE");
  when(auth.requireAcceptedWorkAccess(any(),any())).thenThrow(unavailable);
  assertThatThrownBy(()->work.nhan(id)).hasMessage("DEPENDENCY_UNAVAILABLE");assertThat(service.doc(f.round(),id).status()).isEqualTo("queued");
 });}
 @Test void applicationLockTimeoutUsesRetryPolicyRatherThanPermanentFailure(){fixture(f->{long id=enqueue(f);var c=work.nhan(id).orElseThrow();
  work.thatBai(c,new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE"));var r=service.doc(f.round(),id);assertThat(r.status()).isEqualTo("retry_wait");assertThat(r.error().retryable()).isTrue();
 });}
 @Test void twoConnectionsSerializeClaimWithoutCommittingSyntheticHistory()throws Exception{
  try(var other=db().ds.getConnection()){
   fixture(f->{long id=enqueue(f);var run=repo.doc(id);assertThat(repo.nhan(id,run.getPhienBan(),UUID.randomUUID(),ChinhSachThuLai.macDinh())).isPresent();
    try(var statement=other.prepareStatement("SET LOCK_TIMEOUT 100; UPDATE dbo.kkht_lan_xet SET processed=processed WHERE id=?")){
     statement.setLong(1,id);assertThatThrownBy(statement::executeUpdate).isInstanceOf(java.sql.SQLException.class).satisfies(e->assertThat(((java.sql.SQLException)e).getErrorCode()).isEqualTo(1222));
    }catch(java.sql.SQLException e){throw new IllegalStateException(e);}
   });
  }
 }
 @Test void queueStateCheckRejectsInactiveQueuedRow(){fixture(f->{long id=enqueue(f);assertThatThrownBy(()->db().jdbc.update("UPDATE dbo.kkht_lan_xet SET dang_hoat_dong=0 WHERE id=?",id)).hasStackTraceContaining("ck_kkht_run_state");});}
 @Test void runningRequiresNonNullOwnerAndLease(){fixture(f->{long id=enqueue(f);work.nhan(id).orElseThrow();assertThatThrownBy(()->db().jdbc.update("UPDATE dbo.kkht_lan_xet SET worker_owner=NULL WHERE id=?",id)).hasStackTraceContaining("ck_kkht_run_owner");});}
 @Test void cannotPublishWithoutCompletedHashAndGeneration(){fixture(f->{long id=enqueue(f);assertThatThrownBy(()->db().jdbc.update("UPDATE dbo.kkht_lan_xet SET trang_thai='succeeded',dang_hoat_dong=0,phase='finished',processed=total WHERE id=?",id)).hasStackTraceContaining("ck_kkht_run_publish");});}
 @Test void terminalRunAndReceiptCannotBeReopenedOrRetargeted(){fixture(f->{long id=enqueue(f);var c=work.nhan(id).orElseThrow();work.thatBai(c,new HocBongFailure(503,"ENGINE_VERSION_UNAVAILABLE"));
  assertThatThrownBy(()->db().jdbc.update("UPDATE dbo.kkht_lan_xet SET last_error_message=N'changed' WHERE id=?",id)).hasStackTraceContaining("RUN_HISTORY_IMMUTABLE");
 });}
 @Test void immutableConditionHistoryCannotBeChangedAfterAnAttempt(){fixture(f->{long id=enqueue(f);var c=work.nhan(id).orElseThrow();assertThatThrownBy(()->work.tinh(c)).hasMessage("ENGINE_VERSION_UNAVAILABLE");
  assertThatThrownBy(()->db().jdbc.update("UPDATE dbo.kkht_kiem_tra_dieu_kien SET thuc_te=N'10' WHERE ma_dieu_kien='ACADEMIC_AVERAGE_MIN' AND ket_qua_id IN(SELECT id FROM dbo.kkht_ket_qua_xet WHERE lan_xet_id=?)",id)).hasStackTraceContaining("CONDITION_APPEND_ONLY");
 });}
 @Test void threeAttemptsExhaustSnapshottedPolicyAndKeepEveryGeneration(){fixture(f->{long id=enqueue(f);
  for(int attempt=1;attempt<=3;attempt++){
   var c=work.nhan(id).orElseThrow();assertThat(repo.doc(id).getAttempt()).isEqualTo(attempt);
   work.thatBai(c,new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE"));var r=repo.doc(id);
   if(attempt<3){assertThat(r.getTrangThai()).isEqualTo("retry_wait");db().jdbc.update("UPDATE dbo.kkht_lan_xet SET next_retry_at=DATEADD(second,-1,SYSUTCDATETIME()) WHERE id=?",id);db().em.clear();}
   else{assertThat(r.getTrangThai()).isEqualTo("failed");assertThat(r.getDangHoatDong()).isFalse();assertThat(r.getAttemptHistoryJson()).contains("\"attempt\":1","\"attempt\":2","\"attempt\":3");}
  }
 });}
 @Test void retryPolicyCannotBeRetargetedAfterAcceptance(){fixture(f->{long id=enqueue(f);assertThatThrownBy(()->db().jdbc.update("UPDATE dbo.kkht_lan_xet SET max_attempts=10 WHERE id=?",id)).hasStackTraceContaining("RUN_CONTEXT_IMMUTABLE");});}
 @Test void anotherRoundCannotReserveTheSameGroup(){fixture(f->{enqueue(f);
  var r=new pbl6.ctsv.hocbong.kkht.dotxet.entity.DotXet();r.setHocKyFoundationId(f.base().source());r.setNumber(2);r.setName("SYN T051 overlap");r.setStatus("draft");r.setCreatedBy(f.base().actor().userId());
  var roots=db().context.getBean(DotXetRepository.class);roots.persist(r);long id=r.getId();var cmd=fund.hsi.groups.command(f.base(),f.group());
  var selected=fund.hsi.groups.scope.xacDinh(f.base().source(),cmd.catalogRevision(),cmd.scope(),id);
  long scope=fund.hsi.groups.scope.luu(id,1,selected,f.base().actor(),java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC));
  roots.changeInputs(id,roots.khoaDotXet(id),scope,f.base().rule(),false,"KHONG_LOC",1);
  assertThat(service.nguCanh(id).blockingReasons()).contains("SCOPE_GROUP_UNAVAILABLE");
 });}
 @Test void enqueueAuditFailureRollsBackReceiptRootTouchAndRun(){
  long runs=db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_lan_xet",Long.class),audits=fund.count("hb_nhat_ky");
  var broken=mock(NhatKyHocBongWriter.class);doThrow(new IllegalStateException("SYN enqueue audit failure")).when(broken).ghi(any());var failing=service(List.of(next),broken);
  assertThatThrownBy(()->fixture(f->{var c=failing.nguCanh(f.round());failing.gui(f.round(),c.roundEtag(),new Lenh(UUID.randomUUID(),c.contextRevision(),c.fundRevision()),f.base().actor(),principal);})).hasMessage("SYN enqueue audit failure");
  assertThat(db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_lan_xet",Long.class)).isEqualTo(runs);assertThat(fund.count("hb_nhat_ky")).isEqualTo(audits);
 }
 @Test void foundationPageCursorPreservesHistoricalFullReadAndHash()throws Exception{fixture(f->{
  var source=fund.wiring.getBean(HocVuHocBongTheoKySource.class);var ids=List.of(f.group().a(),f.group().b());var full=source.doc(f.base().source(),ids);
  var first=source.docTrang(f.base().source(),ids,0,1);var second=source.docTrang(f.base().source(),ids,first.nextAfterStudentId(),1);var end=source.docTrang(f.base().source(),ids,second.nextAfterStudentId(),1);
  assertThat(first.duLieu().sinhVien()).hasSize(1);assertThat(second.duLieu().sinhVien()).hasSize(1);assertThat(end.sinhVienIds()).isEmpty();assertThat(end.nextAfterStudentId()).isNull();
  assertThat(java.util.stream.Stream.concat(first.duLieu().sinhVien().stream(),second.duLieu().sinhVien().stream()).toList()).isEqualTo(full.sinhVien());
  assertThat(java.util.stream.Stream.concat(first.duLieu().hocVu().stream(),second.duLieu().hocVu().stream()).sorted(Comparator.comparingLong(h->h.hocVu().id())).toList()).isEqualTo(full.hocVu());
  try{var digest=java.security.MessageDigest.getInstance("SHA-256");digest.update("foundation:hb:historical:v1|".getBytes(java.nio.charset.StandardCharsets.UTF_8));var expected=Base64.getUrlEncoder().withoutPadding().encodeToString(digest.digest(db().json.writeValueAsBytes(List.of(f.base().source(),ids.stream().sorted().toList(),full.thanhVien(),full.sinhVien(),full.chuongTrinh(),full.hocVu(),full.hocPhi(),full.diemHocPhan()))));assertThat(full.phienDuLieu()).isEqualTo(expected);}catch(Exception e){throw new IllegalStateException(e);}
  assertThat(source.doc(f.base().source(),ids)).isEqualTo(full);assertThatThrownBy(()->source.docTrang(f.base().source(),ids,0,201)).isInstanceOf(IllegalArgumentException.class);
 });}
 @Test void twoHundredAndOneStudentsAreReadAndWrittenAcrossTwoPages(){fixture(f->{
  for(int i=0;i<199;i++){
   long student=db().insert("INSERT dbo.sinh_vien(mssv,ho_ten,chuong_trinh_hien_tai_id) OUTPUT INSERTED.id VALUES(?,N'SYN T051 page',?)","SYN-T051-PAGE-"+UUID.randomUUID(),f.group().a());
   db().jdbc.update("INSERT dbo.du_lieu_hoc_vu_dong_bo(sinh_vien_id,hoc_ky_id,chuong_trinh_dao_tao_id) VALUES(?,?,?)",student,f.base().source(),f.group().a());fund.hsi.fee(f.external(),student,f.base().source(),"10.0000000001");
  }
  fund.save(f,fund.preview(f));long id=enqueue(f);var c=work.nhan(id).orElseThrow();assertThatThrownBy(()->work.tinh(c)).hasMessage("ENGINE_VERSION_UNAVAILABLE");
  assertThat(service.doc(f.round(),id).progress().processed()).isEqualTo(201);assertThat(db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_ket_qua_xet WHERE lan_xet_id=?",Long.class,id)).isEqualTo(201);
  try{var pages=db().json.readTree(repo.doc(id).getCanCuDuLieu()).path("pages");assertThat(pages.size()).isEqualTo(2);assertThat(pages.get(0).path("studentIds").size()).isEqualTo(200);assertThat(pages.get(1).path("studentIds").size()).isEqualTo(1);}catch(Exception e){throw new IllegalStateException(e);}
 });}
}
