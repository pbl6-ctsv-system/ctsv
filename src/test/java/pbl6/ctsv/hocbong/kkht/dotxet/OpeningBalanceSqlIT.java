package pbl6.ctsv.hocbong.kkht.dotxet;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.*;
import org.junit.jupiter.api.*;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.repository.NhomCtdtRepository;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.repository.*;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.service.SoDuDauKyService;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.xet.service.LanXetGuard;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real guarded TEST/JPA/SQL/worker/review, synthetic rollback. Auth and file provider are doubles. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OpeningBalanceSqlIT {
 final KiemTraSqlIT workflow=new KiemTraSqlIT();SoDuDauKyService service;
 HoanTatLanXetSqlIT h(){return workflow.data.h();} HocBongSqlFixture db(){return h().db();}
 @BeforeAll void setup()throws Exception{workflow.setup();service=service(h().base.fund.wiring.getBean(NhatKyHocBongWriter.class));}
 @AfterAll void close(){workflow.close();}
 SoDuDauKyService service(NhatKyHocBongWriter audit){return new SoDuDauKyService(new NhomCtdtRepository(db().em,db().jdbc),h().base.fund.repo,new SoDuDauKyRepository(db().em,db().jdbc),db().context.getBean(QuyTacApDungAccess.class),db().context.getBean(DotXetRepository.class),db().context.getBean(AcademicSemesterSource.class),List.of(new LanXetGuard(h().base.repo,db().json)),db().json,audit,Clock.systemUTC());}
 long g(HsiDuLieuSqlIT.Fixture f){return f.group().groupId();} long t(HsiDuLieuSqlIT.Fixture f){return f.base().source();}
 void change(HsiDuLieuSqlIT.Fixture f,String amount){service.sua(g(f),t(f),new BigDecimal(amount),service.doc(g(f),t(f)).etag(),f.base().actor());}
 long anotherTerm(){return db().insert("INSERT dbo.hoc_ky(ma,ten,ngay_bat_dau) OUTPUT INSERTED.id VALUES('8920',?,'2089-02-01')","SYN opening balance "+UUID.randomUUID());}
 @Test void signedReplacementNoopCasAuditAndOtherSemester(){h().base.fixture(f->{
  var before=service.doc(g(f),t(f));long audits=h().base.fund.count("hb_nhat_ky");var changed=service.sua(g(f),t(f),new BigDecimal("-0.123456789012"),before.etag(),f.base().actor());
  assertThat(changed.body().amount()).isEqualTo("-0.123456789012");assertThat(changed.etag()).isNotEqualTo(before.etag());
  assertThat(service.sua(g(f),t(f),new BigDecimal("-0.123456789012"),changed.etag(),f.base().actor())).isEqualTo(changed);assertThat(h().base.fund.count("hb_nhat_ky")).isEqualTo(audits+1);
  assertThatThrownBy(()->service.sua(g(f),t(f),BigDecimal.TEN,before.etag(),f.base().actor())).hasMessage("VERSION_CONFLICT");
  long other=anotherTerm();var missing=service.doc(g(f),other);assertThat(missing.body().amount()).isNull();service.sua(g(f),other,BigDecimal.ZERO,missing.etag(),f.base().actor());
  assertThat(service.doc(g(f),t(f)).body().amount()).isEqualTo("-0.123456789012");assertThat(service.danhSach(g(f)).items()).hasSize(2);
 });}
 @Test void changedOpeningPreservesOldFundAndStalesPreviewUntilReconfirmed(){h().base.fixture(f->{
  var old=h().base.fund.save(f,h().base.fund.preview(f));var preview=h().base.fund.preview(f);change(f,"300");
  assertThatThrownBy(()->h().base.fund.save(f,preview)).hasMessage("VERSION_CONFLICT");
  var stale=h().base.fund.service.danhSach(f.round()).groups().getFirst().fund();assertThat(stale.needsConfirmation()).isTrue();assertThat(stale.current()).isEqualTo(old.fund().current());assertThat(h().service.nguCanh(f.round()).canStart()).isFalse();
  var next=h().base.fund.save(f,h().base.fund.preview(f));assertThat(next.fund().needsConfirmation()).isFalse();assertThat(next.fund().current().version()).isEqualTo(2);assertThat(next.fund().current().previousVersionId()).isEqualTo(old.fund().current().id());
 });}
 @Test void changingBackToSameNumberStillNeedsANewFund(){h().base.fixture(f->{var first=h().base.fund.save(f,h().base.fund.preview(f));String original=first.fund().sourceOpeningBalance();change(f,"1");change(f,original);assertThat(h().base.fund.service.danhSach(f.round()).groups().getFirst().fund().needsConfirmation()).isTrue();assertThat(h().base.fund.save(f,h().base.fund.preview(f)).changed()).isTrue();});}
 @Test void activeWorkerReservationRejectsOpeningChange(){h().base.fixture(f->{h().eligible(f);h().base.fund.save(f,h().base.fund.preview(f));h().enqueue(f);assertThatThrownBy(()->change(f,"0")).hasMessage("ROUND_RUN_ACTIVE");});}
 @Test void summerPeriodCanBeReadButNotWritten(){h().base.fixture(f->{long summer=db().insert("INSERT dbo.hoc_ky(ma,ten) OUTPUT INSERTED.id VALUES('8921',?)","SYN summer "+UUID.randomUUID());var v=service.doc(g(f),summer);assertThat(v.body().editable()).isFalse();assertThatThrownBy(()->service.sua(g(f),summer,BigDecimal.ZERO,v.etag(),f.base().actor())).hasMessage("SEMESTER_NOT_SELECTABLE");});}
 @Test void balanceWriteHoldsTheSameGlobalFenceAsPpAndWorkerUntilTransactionEnds(){h().base.fixture(f->{change(f,"123");try(var c=db().ds.getConnection()){
  c.setAutoCommit(false);try(var s=c.createStatement();var r=s.executeQuery("IF @@TRANCOUNT=0 BEGIN TRANSACTION;DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=N'ctsv.hocbong.kkht.rounds',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=100;SELECT @r")){assertThat(r.next()).isTrue();assertThat(r.getInt(1)).isEqualTo(-1);}finally{c.rollback();}
 }catch(java.sql.SQLException e){throw new IllegalStateException(e);}});}
 @Test void completedRunBecomesHistoricalAndRequiresNewRunAfterFundConfirmation(){h().base.fixture(f->{h().eligible(f);h().base.fund.save(f,h().base.fund.preview(f));long run=h().enqueue(f);h().worker.tinh(h().worker.nhan(run).orElseThrow());assertThat(h().proofs().lanHoanTatMoiNhat(f.round())).isPresent();change(f,"999");assertThat(h().proofs().lanHoanTatMoiNhat(f.round())).isEmpty();assertThat(h().read().danhSach(f.round(),run,new int[]{0,20},null,null,null,null).items()).isNotEmpty();var liveTag=h().base.fund.hsi.groups.writer.doc(f.round()).etag();var live=h().base.fund.service.xemTruoc(f.round(),f.group().cohort(),g(f),liveTag);h().base.fund.service.luu(f.round(),f.group().cohort(),g(f),liveTag,live.fundEtag(),live.previewRevision(),f.base().actor());assertThat(h().proofs().lanHoanTatMoiNhat(f.round())).isEmpty();long next=h().enqueue(f);h().worker.tinh(h().worker.nhan(next).orElseThrow());assertThat(h().proofs().lanHoanTatMoiNhat(f.round())).isPresent();});}
 @Test void submittedReviewLocksOnlyItsGroupAndSemesterAndReturnReopens(){workflow.fixture(true,c->{var f=c.source().fixture();var sent=workflow.send(c);assertThat(service.doc(g(f),t(f)).body().lockReason()).isEqualTo("ROUND_REVIEW_IN_PROGRESS");assertThatThrownBy(()->change(f,"0")).hasMessage("ROUND_REVIEW_IN_PROGRESS");long other=anotherTerm();var missing=service.doc(g(f),other);service.sua(g(f),other,BigDecimal.TEN,missing.etag(),f.base().actor());workflow.service.ketLuan(workflow.id(sent),"changes_requested","Sửa số dư",UUID.randomUUID(),sent.view().etag(),c.pp());change(f,"0");assertThatThrownBy(()->workflow.send(c)).hasMessage("PREPARED_DATA_CHANGED");});}
 @Test void confirmationLocksBalanceButMembershipFreezeDoesNotLockAnotherSemester(){workflow.fixture(false,c->{var f=c.source().fixture();var sent=workflow.send(c);workflow.service.ketLuan(workflow.id(sent),"confirmed",null,UUID.randomUUID(),sent.view().etag(),c.pp());assertThat(service.doc(g(f),t(f)).body().lockReason()).isEqualTo("FUND_BALANCE_LOCKED");assertThatThrownBy(()->change(f,"0")).hasMessage("FUND_BALANCE_LOCKED");long other=anotherTerm();var fresh=service.doc(g(f),other);assertThat(fresh.body().editable()).isTrue();service.sua(g(f),other,BigDecimal.ZERO,fresh.etag(),c.cv());});}
 @Test void databaseRejectsBypassWhileReviewing(){workflow.fixture(false,c->{var f=c.source().fixture();workflow.send(c);assertThatThrownBy(()->db().jdbc.update("UPDATE dbo.kkht_nhom_quy SET so_du_ky_truoc=0 WHERE nhom_ctdt_id=? AND hoc_ky_id=?",g(f),t(f))).hasStackTraceContaining("OPENING_BALANCE_REVIEW_OR_FINAL_LOCKED");});}
 @Test void auditFailureRollsBackBalanceAndBasis(){long audits=h().base.fund.count("hb_nhat_ky");var broken=mock(NhatKyHocBongWriter.class);doThrow(new IllegalStateException("SYN opening audit failure")).when(broken).ghi(any());assertThatThrownBy(()->h().base.fixture(f->service(broken).sua(g(f),t(f),BigDecimal.TEN,service.doc(g(f),t(f)).etag(),f.base().actor()))).hasMessage("SYN opening audit failure");assertThat(h().base.fund.count("hb_nhat_ky")).isEqualTo(audits);}
}
