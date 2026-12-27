package pbl6.ctsv.hocbong.kkht.dotxet;

import java.time.*;import java.util.*;
import org.junit.jupiter.api.Test;import org.junit.jupiter.api.BeforeEach;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.sponsorship.publication.*;
import pbl6.ctsv.hocbong.sponsorship.council.*;
import pbl6.ctsv.hocbong.kkht.kysobienban.*;
import pbl6.ctsv.foundation.api.*;
import static org.mockito.Mockito.*;import static org.assertj.core.api.Assertions.*;

/** Existing guarded TEST, actual shared SQL/constraints/TX; synthetic signing protocol and rollback. */
class SponsoredPublicationSqlIT extends SponsoredCouncilSqlIT {
 // Setup includes intake, precheck, appointment, Council and FOUR signing steps in one rollback TX.
 // Production performs these across separate requests. Keep per-statement timeout/DB guards unchanged.
 @BeforeEach void publicationFixtureBudget(){tx.setTimeout(60);}
 PublicationRepository publications(){return new PublicationRepository(jdbc,councilRepo(),json);}
 PublicationService publisher(){return publisher(context.getBean(NhatKyHocBongWriter.class));}
 PublicationService publisher(NhatKyHocBongWriter audit){var authz=mock(FoundationAuthzPort.class);when(authz.checkManagement(anyLong(),any(),anyString())).thenReturn(FoundationAuthzPort.AuthorizationDecision.allow());return new PublicationService(publications(),context.getBean(FoundationRoleAccess.class),authz,applications,audit,json,Clock.systemUTC(),mock(HocBongAccess.class),context.getBean(pbl6.ctsv.auth.AuthAccess.class),context.getBeanProvider(pbl6.ctsv.shared.files.ManagedFiles.class));}
 record Signed(Case app,long revision){}
 Signed signed(HocBongAccess.Actor a,boolean cap){var c=submitted(a);ready(c,a);var v=freeze(c,a);if(!cap)v=councils().command(c.notice().noticeId(),"save",List.of(new CouncilRules.Decision(""+c.id(),"KHONG_CAP","SYN council rejected")),UUID.randomUUID(),v.etag(),cv(a)).view();v=councils().command(c.notice().noticeId(),"confirm",List.of(),UUID.randomUUID(),v.etag(),cv(a)).view();long id=Long.parseLong(v.current().id());
  for(var plan:List.of(KyHoSoPlan.SPONSORED_MINUTES,KyHoSoPlan.SPONSORED_AWARDS)){var r=new SponsoredSigningRepository(context.getBean(jakarta.persistence.EntityManager.class),jdbc,plan,councilRepo());r.bind(id,a.userId(),UUID.randomUUID(),"a".repeat(64),pdfFile(a.userId()));SponsoredSigningSqlFixture.complete(r,id,a.userId(),jdbc,()->pdfFile(a.userId()),json);}
  return new Signed(c,id);
 }
 @Test void publishesSignedListAndOneFrozenGrantWithReplayOwnResultsAndReport(){managed(a->{
  var c=signed(a,true);var s=publisher();long notice=c.app().notice().noticeId();assertThat(s.own(0,20,a).items()).isEmpty();
  var status=s.status(notice,cv(a));assertThat(status.canPublish()).isTrue();var key=UUID.randomUUID();var result=s.publish(notice,key,status.etag(),cv(a));
  assertThat(result.publication().recipients()).isEqualTo(1);assertThat(result.publication().totalAmount()).isEqualTo("7000000");
  assertThat(s.publish(notice,key,status.etag(),cv(a)).replayed()).isTrue();assertThat(s.lookup(key,cv(a))).isEqualTo(result.publication());
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hbtt_hoc_bong_da_nhan WHERE nguon='HBTT_MODULE' AND khoa_nguon=?",Integer.class,""+c.app().id())).isEqualTo(1);
  assertThat(s.own(0,20,a).items().getFirst().annualTotal()).isEqualTo("7000000");assertThat(s.own(0,20,a).items().getFirst().amount()).isEqualTo("7000000");
  var report=s.report("2026-2027",notice,0,20,cv(a));assertThat(report.summary().recipients()).isEqualTo(1);assertThat(report.summary().totalAmount()).isEqualTo("7000000");
  assertThat(publications().own(a.studentId()+999999,0,20).items()).isEmpty();assertThatThrownBy(()->publications().ownPublication(Long.parseLong(result.publication().id()),a.studentId()+999999)).hasMessage("NOT_FOUND");
  assertThatThrownBy(()->s.publish(notice,UUID.randomUUID(),status.etag(),cv(a))).hasMessage("ALREADY_PUBLISHED");
  // Hiding intake must preserve own results without making TT publication school-wide like KKHT.
  service.visibility(notice,false,UUID.randomUUID(),service.notice(notice,cv(a)).etag(),cv(a));
  boolean schoolWide=jdbc.queryForObject("SELECT CASE WHEN EXISTS(SELECT 1 FROM dbo.hb_cong_bo WHERE kiem_tra_id IS NOT NULL) OR EXISTS(SELECT 1 FROM dbo.hbtt_thong_bao WHERE trang_thai='DANG_HIEN') THEN CAST(1 AS bit) ELSE CAST(0 AS bit) END",Boolean.class);
  var contributor=new pbl6.ctsv.hocbong.access.HocBongContextualRoleContributor(jdbc);
  assertThat(contributor.findDynamicRoles(new FoundationAuthzPort.UserIdentity(a.userId(),a.studentId(),null))).hasSize(1);
  assertThat(contributor.findDynamicRoles(new FoundationAuthzPort.UserIdentity(a.userId(),a.studentId()+99999999,null))).hasSize(schoolWide?1:0);
  assertThat(s.publish(notice,key,status.etag(),cv(a)).publication()).isEqualTo(result.publication());
 });}
 @Test void rejectedApplicationHasPublishedOwnResultButNoLedgerGrant(){managed(a->{var c=signed(a,false);var s=publisher();long notice=c.app().notice().noticeId();var result=s.publish(notice,UUID.randomUUID(),s.status(notice,cv(a)).etag(),cv(a));assertThat(result.publication().recipients()).isZero();assertThat(result.publication().totalAmount()).isEqualTo("0");assertThat(s.own(0,20,a).items().getFirst().decision()).isEqualTo("KHONG_CAP");assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hbtt_hoc_bong_da_nhan WHERE khoa_nguon=?",Integer.class,""+c.app().id())).isZero();});}
 @Test void confirmedCouncilWithoutSignedListCannotPublish(){managed(a->{var c=submitted(a);ready(c,a);var v=freeze(c,a);councils().command(c.notice().noticeId(),"confirm",List.of(),UUID.randomUUID(),v.etag(),cv(a));var s=publisher();var status=s.status(c.notice().noticeId(),cv(a));assertThat(status.canPublish()).isFalse();assertThatThrownBy(()->s.publish(c.notice().noticeId(),UUID.randomUUID(),status.etag(),cv(a))).hasMessage("SIGNING_NOT_READY");assertThat(publications().byNotice(c.notice().noticeId())).isNull();});}
 @Test void auditFailureRollsBackPublicationAndGrantTogether(){long count=jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hb_cong_bo",Long.class),ledger=jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hbtt_hoc_bong_da_nhan",Long.class);assertThatThrownBy(()->managed(a->{var c=signed(a,true);var audit=mock(NhatKyHocBongWriter.class);doThrow(new IllegalStateException("SYN audit rollback")).when(audit).ghi(any());var s=publisher(audit);s.publish(c.app().notice().noticeId(),UUID.randomUUID(),s.status(c.app().notice().noticeId(),cv(a)).etag(),cv(a));})).hasMessage("SYN audit rollback");assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hb_cong_bo",Long.class)).isEqualTo(count);assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hbtt_hoc_bong_da_nhan",Long.class)).isEqualTo(ledger);}
 @Test void publishedMetadataAndReceiptRemainImmutable(){assertThatThrownBy(()->managed(a->{var c=signed(a,true);var s=publisher();var p=s.publish(c.app().notice().noticeId(),UUID.randomUUID(),s.status(c.app().notice().noticeId(),cv(a)).etag(),cv(a)).publication();jdbc.update("UPDATE dbo.hb_cong_bo SET tieu_de_tt=N'SYN tampered' WHERE id=?",Long.valueOf(p.id()));})).hasStackTraceContaining("HB_PUBLICATION_IMMUTABLE");}
 @Test void ledgerAndCommandFencesSerializeCompetingTransactions(){managed(a->{
  var r=publications();var award=new PublicationRepository.Award(1,2,"SYN_FENCE","CAP",java.math.BigDecimal.ONE,"SYN","2026-2027","1","DA_NOP");r.ledgerFences(List.of(award));var key=UUID.randomUUID();r.commandFence(a.userId(),key);
  try(var connection=source.getConnection()){connection.setAutoCommit(false);try(var statement=connection.createStatement()){statement.executeQuery("SELECT COUNT(*) FROM sys.objects").close();}
   for(var resource:List.of("ctsv:hb:tt:ledger:SYN_FENCE:2026-2027","hocbong:minutes-command:"+a.userId()+":"+key))try(var statement=connection.prepareStatement("DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=?,@LockMode='Shared',@LockOwner='Transaction',@LockTimeout=100;SELECT @r")){statement.setString(1,resource);statement.setQueryTimeout(5);try(var result=statement.executeQuery()){assertThat(result.next()).isTrue();assertThat(result.getInt(1)).isEqualTo(-1);}}connection.rollback();
  }catch(Exception e){throw new AssertionError(e);}
 });}
}
