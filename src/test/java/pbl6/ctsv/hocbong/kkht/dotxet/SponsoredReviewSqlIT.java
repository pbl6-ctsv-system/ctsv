package pbl6.ctsv.hocbong.kkht.dotxet;

import java.time.*;import java.util.*;import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.hocbong.access.HocBongAccess.Actor;
import pbl6.ctsv.hocbong.sponsorship.application.*;
import pbl6.ctsv.hocbong.sponsorship.review.*;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Existing guarded TEST only. Synthetic data rollback; source tables/history fingerprinted by base. */
class SponsoredReviewSqlIT extends SponsoredApplicationSqlIT {
 ReviewService reviews(){return context.getBean(ReviewService.class);}
 Actor cv(Actor a){return new Actor(a.userId(),null,null);}
 void managed(Consumer<Actor> action){enabled.add(SupplementDtos.MANAGE);try{fixture(action);}finally{enabled.remove(SupplementDtos.MANAGE);}}
 record Case(long id,Setup notice,pbl6.ctsv.hocbong.sponsorship.application.ApplicationDtos.Detail application){}
 Case submitted(Actor a){var n=setupNotice(a);var d=applications.submit(n.noticeId(),input(n,null),UUID.randomUUID(),a).detail();return new Case(Long.parseLong(d.id()),n,d);}
 ReviewDtos.View complete(Case c,Actor a){return reviews().complete(c.id(),new ReviewRules.Complete(1,"SYN đủ hồ sơ"),UUID.randomUUID(),c.application().etag(),cv(a)).view();}
 ReviewDtos.View schedule(Case c,Actor a,ReviewDtos.View v){return reviews().schedule(c.id(),new ReviewRules.Schedule(v.submissionNumber(),OffsetDateTime.now(ZoneOffset.UTC).plusDays(1),"SYN phòng CTSV"),UUID.randomUUID(),v.etag(),cv(a)).view();}
 ReviewDtos.View compare(Case c,Actor a,ReviewDtos.View v,boolean matches){return reviews().compare(c.id(),Long.parseLong(v.appointments().getFirst().id()),new ReviewRules.Compare(v.submissionNumber(),matches,matches?null:"SYN khác bản gốc"),UUID.randomUUID(),v.etag(),cv(a)).view();}
 ReviewRules.Propose proposal(ReviewDtos.View v,String outcome){return new ReviewRules.Propose(v.submissionNumber(),Long.parseLong(v.appointments().getFirst().id()),outcome,outcome.equals("TRUNG_TUYEN")?null:"SYN lý do");}
 long ledger(Actor a,String student,String year,Long notice,String amount,Long parent,String source,String key,OffsetDateTime when){return jdbc.queryForObject("DECLARE @ids TABLE(id bigint); INSERT dbo.hbtt_hoc_bong_da_nhan(ma_sv,nam_hoc,thong_bao_tt_id,ten_hb,so_tien_da_nhan,ngay_nhan,nguon,khoa_nguon,nguoi_xac_nhan_id,xac_nhan_luc,ghi_nhan_luc,ban_ghi_dieu_chinh_cho_id,ly_do_dieu_chinh) OUTPUT INSERTED.id INTO @ids VALUES(?,?,?,N'SYN tài trợ',?,CONVERT(date,'20100101'),?,?,?,?,?,?,?); SELECT id FROM @ids",Long.class,student,year,notice,new java.math.BigDecimal(amount),source,key,a.userId(),when,when,parent,parent==null?null:"SYN điều chỉnh");}
 OffsetDateTime past(){return OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(1);}
 @Test void annualLedgerScopesYearIdentityCutoffExcludesCurrentGrantAndItsAdjustments(){managed(a->{
  var c=submitted(a);String student=c.application().profile().mssv();long original=ledger(a,student,"2026-2027",c.notice().noticeId(),"3000000",null,"TEST",UUID.randomUUID().toString(),past());
  ledger(a,student,"2026-2027",c.notice().noticeId(),"-500000",original,"TEST",UUID.randomUUID().toString(),past());
  ledger(a,student,"2025-2026",c.notice().noticeId(),"9000000",null,"TEST",UUID.randomUUID().toString(),past());
  ledger(a,"OTHER_"+student,"2026-2027",null,"8000000",null,"TEST",UUID.randomUUID().toString(),past());
  ledger(a,student,"2026-2027",null,"1000000",null,"TEST",UUID.randomUUID().toString(),OffsetDateTime.now(ZoneOffset.UTC).plusDays(1));
  long own=ledger(a,student,"2026-2027",c.notice().noticeId(),"7000000",null,"HBTT_MODULE",Long.toString(c.id()),past());
  ledger(a,student,"2026-2027",c.notice().noticeId(),"-500000",own,"TEST",UUID.randomUUID().toString(),past());
  var current=reviews().currentLedger(c.id(),cv(a));assertThat(current.studentCode()).isEqualTo(student);assertThat(current.total()).isEqualTo("2500000");assertThat(current.entries()).hasSize(2);assertThat(current.threshold()).isEqualTo("5000000");assertThat(current.reachesThreshold()).isFalse();
 });}
 @Test void annualThresholdKeepsManualOutcomeAndDoesNotWriteAwardAtProvisionalStage(){
  for(String amount:List.of("4999999","5000000","5000001"))managed(a->{var c=submitted(a);ledger(a,c.application().profile().mssv(),"2026-2027",null,amount,null,"TEST",UUID.randomUUID().toString(),past());
   var v=compare(c,a,schedule(c,a,complete(c,a)),true);long before=jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hbtt_hoc_bong_da_nhan",Long.class);
   var result=reviews().propose(c.id(),proposal(v,"TRUNG_TUYEN"),UUID.randomUUID(),v.etag(),cv(a)).view().candidates().getFirst();
   assertThat(result.outcome()).isEqualTo("TRUNG_TUYEN");assertThat(result.receivedYearTotal()).isEqualTo(amount);assertThat(result.waitingCouncil()).isEqualTo(!amount.equals("4999999"));assertThat(result.ledgerStatus()).isEqualTo("ASSESSED");assertThat(result.ledgerScope().path("studentCode").asText()).isEqualTo(c.application().profile().mssv());assertThat(result.ledgerBasis().path("entries")).hasSize(1);
   assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hbtt_hoc_bong_da_nhan",Long.class)).isEqualTo(before);
  });
 }
 @Test void annualSnapshotsAndReplayDoNotChangeWhenLaterAwardsArrive(){managed(a->{
  var c=submitted(a);ledger(a,c.application().profile().mssv(),"2026-2027",null,"1000",null,"TEST",UUID.randomUUID().toString(),past());var v=compare(c,a,schedule(c,a,complete(c,a)),true);var command=proposal(v,"TRUNG_TUYEN");var key=UUID.randomUUID();
  var first=reviews().propose(c.id(),command,key,v.etag(),cv(a)).view();var saved=first.candidates().getFirst();
  ledger(a,c.application().profile().mssv(),"2026-2027",null,"9000",null,"TEST",UUID.randomUUID().toString(),past());
  assertThat(reviews().currentLedger(c.id(),cv(a)).total()).isEqualTo("10000");assertThat(reviews().get(c.id(),cv(a)).candidates().getFirst()).isEqualTo(saved);
  assertThat(reviews().propose(c.id(),command,key,v.etag(),cv(a)).view()).isEqualTo(first);
  var second=reviews().propose(c.id(),proposal(first,"TRUNG_TUYEN"),UUID.randomUUID(),first.etag(),cv(a)).view();assertThat(second.candidates().getFirst().receivedYearTotal()).isEqualTo("10000");assertThat(second.candidates().get(1)).isEqualTo(saved);
 });}
 @Test void futureCreditCannotCoverNegativeBalanceAtEarlierCutoff(){
  assertThatThrownBy(()->managed(a->{var c=submitted(a);String code=c.application().profile().mssv();var when=past();long id=ledger(a,code,"2026-2027",null,"100",null,"TEST",UUID.randomUUID().toString(),when);ledger(a,code,"2026-2027",null,"100",id,"TEST",UUID.randomUUID().toString(),when.plusDays(1));ledger(a,code,"2026-2027",null,"-150",id,"TEST",UUID.randomUUID().toString(),when.plusSeconds(1));})).hasStackTraceContaining("HBTT_LEDGER_NEGATIVE_BALANCE");
 }
 @Test void annualLedgerReadFenceBlocksSameStudentYearWriterAcrossConnections(){managed(a->{
  var c=submitted(a);reviews().currentLedger(c.id(),cv(a));String key="ctsv:hb:tt:ledger:"+c.application().profile().mssv()+":2026-2027";
  try(var connection=source.getConnection();var statement=connection.prepareStatement("DECLARE @r int; EXEC @r=sys.sp_getapplock @Resource=?,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=0; SELECT @r")){
   connection.setAutoCommit(false);try(var begin=connection.createStatement();var rows=begin.executeQuery("SELECT COUNT(*) FROM dbo.vai_tro WHERE id=-1")){assertThat(rows.next()).isTrue();}
   statement.setString(1,key);try(var rows=statement.executeQuery()){assertThat(rows.next()).isTrue();assertThat(rows.getInt(1)).isEqualTo(-1);}
   statement.setString(1,key+"-other");try(var rows=statement.executeQuery()){assertThat(rows.next()).isTrue();assertThat(rows.getInt(1)).isGreaterThanOrEqualTo(0);}connection.rollback();
  }catch(Exception e){throw new IllegalStateException(e);}
 });}
 @Test void ledgerBookSharesFilteredCountAndPaginationWithoutSummingOnlyOnePage(){managed(a->{
  var c=submitted(a);String code=c.application().profile().mssv();var when=past();
  for(int i=0;i<3;i++)ledger(a,code,"2026-2027",null,"1000",null,"TEST",UUID.randomUUID().toString(),when);
  ledger(a,code,"2025-2026",null,"2000",null,"TEST",UUID.randomUUID().toString(),when);
  var first=reviews().ledgerBook(code,"2026-2027",0,2,cv(a));assertThat(first.totalElements()).isEqualTo(3);assertThat(first.items()).hasSize(2);
  var second=reviews().ledgerBook(code,"2026-2027",1,2,cv(a));assertThat(second.totalElements()).isEqualTo(3);assertThat(second.items()).hasSize(1);assertThat(first.items()).noneMatch(second.items()::contains);
  assertThat(reviews().ledgerBook(code,"2025-2026",0,20,cv(a)).totalElements()).isEqualTo(1);assertThat(reviews().ledgerBook("%","2026-2027",0,20,cv(a)).totalElements()).isZero();
 });}
 @Test void ledgerAppendOnlyAndSourceKeyAreProtected(){
  assertThatThrownBy(()->managed(a->{var c=submitted(a);long id=ledger(a,c.application().profile().mssv(),"2026-2027",null,"1",null,"TEST",UUID.randomUUID().toString(),past());jdbc.update("UPDATE dbo.hbtt_hoc_bong_da_nhan SET ten_hb=N'changed' WHERE id=?",id);})).hasStackTraceContaining("HBTT_LEDGER_IMMUTABLE");
  assertThatThrownBy(()->managed(a->{var c=submitted(a);long id=ledger(a,c.application().profile().mssv(),"2026-2027",null,"1",null,"TEST",UUID.randomUUID().toString(),past());jdbc.update("DELETE dbo.hbtt_hoc_bong_da_nhan WHERE id=?",id);})).hasStackTraceContaining("HBTT_LEDGER_IMMUTABLE");
  assertThatThrownBy(()->managed(a->{var c=submitted(a);String key=UUID.randomUUID().toString();ledger(a,c.application().profile().mssv(),"2026-2027",null,"1",null,"TEST",key,past());ledger(a,c.application().profile().mssv(),"2026-2027",null,"2",null,"TEST",key,past());})).hasStackTraceContaining("uq_hbtt_ledger_source");
 }
 @Test void ledgerRejectsNegativeNetCrossScopeAndAdjustmentChains(){
  assertThatThrownBy(()->managed(a->{var c=submitted(a);String student=c.application().profile().mssv();long id=ledger(a,student,"2026-2027",null,"1",null,"TEST",UUID.randomUUID().toString(),past());ledger(a,student,"2026-2027",null,"-2",id,"TEST",UUID.randomUUID().toString(),past());})).hasStackTraceContaining("HBTT_LEDGER_NEGATIVE_BALANCE");
  assertThatThrownBy(()->managed(a->{var c=submitted(a);String student=c.application().profile().mssv();long id=ledger(a,student,"2026-2027",null,"1",null,"TEST",UUID.randomUUID().toString(),past());ledger(a,student,"2025-2026",null,"1",id,"TEST",UUID.randomUUID().toString(),past());})).hasStackTraceContaining("HBTT_LEDGER_ADJUSTMENT_SCOPE");
  assertThatThrownBy(()->managed(a->{var c=submitted(a);String student=c.application().profile().mssv();long id=ledger(a,student,"2026-2027",null,"1",null,"TEST",UUID.randomUUID().toString(),past());long adjustment=ledger(a,student,"2026-2027",null,"1",id,"TEST",UUID.randomUUID().toString(),past());ledger(a,student,"2026-2027",null,"1",adjustment,"TEST",UUID.randomUUID().toString(),past());})).hasStackTraceContaining("HBTT_LEDGER_ADJUSTMENT_SCOPE");
 }
 void selectedStage(Case c,Actor a,String expected){for(String stage:ReviewRules.STAGES){var selected=reviews().list("",c.notice().noticeId(),stage,0,20,cv(a));assertThat(selected.totalElements()).as(stage).isEqualTo(stage.equals(expected)?1:0);assertThat(selected.items()).allSatisfy(row->assertThat(row.review().stage()).isEqualTo(stage));}}
 @Test void inboxStageCountAndPaginationShareScholarshipAndLiteralSearchFilters(){managed(a->{
  var n=setupNotice(a);var n2=setupNotice(a);
  var one=applications.submit(n.noticeId(),input(n,null),UUID.randomUUID(),a).detail();
  var two=applications.submit(n2.noticeId(),input(n2,null),UUID.randomUUID(),a).detail();
  String code=one.profile().mssv();
  assertThat(reviews().list(code,null,"CHUA_SO_DUYET",0,1,cv(a)).totalElements()).isEqualTo(2);
  assertThat(reviews().list(code,null,"DU_HO_SO",0,1,cv(a)).stageCounts()).containsEntry("ALL",2L).containsEntry("CHUA_SO_DUYET",2L).containsEntry("DU_HO_SO",0L);
  assertThat(reviews().list(code,n.noticeId(),"DU_HO_SO",0,1,cv(a)).stageCounts()).containsEntry("ALL",1L).containsEntry("CHUA_SO_DUYET",1L);
  assertThat(reviews().list("%",n.noticeId(),"CHUA_SO_DUYET",0,20,cv(a)).stageCounts().values()).allMatch(total->total==0L);
  assertThat(reviews().list(code,null,"CHUA_SO_DUYET",0,1,cv(a)).items()).extracting(x->x.application().id()).containsExactly(two.id());
  assertThat(reviews().list(code,null,"CHUA_SO_DUYET",1,1,cv(a)).items()).extracting(x->x.application().id()).containsExactly(one.id());
  assertThat(reviews().list(code,n.noticeId(),"CHUA_SO_DUYET",0,20,cv(a)).totalElements()).isEqualTo(1);
  assertThat(reviews().list("SYN_NOT_PRESENT_"+UUID.randomUUID(),n.noticeId(),"CHUA_SO_DUYET",0,20,cv(a)).items()).isEmpty();
  assertThat(reviews().list("%",n.noticeId(),"CHUA_SO_DUYET",0,20,cv(a)).totalElements()).isZero();
  var changed=reviews().complete(Long.parseLong(one.id()),new ReviewRules.Complete(1,null),UUID.randomUUID(),one.etag(),cv(a)).view();
  assertThat(reviews().list(code,n.noticeId(),"CHUA_SO_DUYET",0,20,cv(a)).totalElements()).isZero();
  assertThat(reviews().list(code,n.noticeId(),"DU_HO_SO",0,20,cv(a)).items()).extracting(x->x.application().id()).containsExactly(one.id());
  var withdrawn=applications.withdraw(Long.parseLong(one.id()),"SYN rút",UUID.randomUUID(),changed.etag(),a);
  assertThat(reviews().list(code,n.noticeId(),"DA_RUT",0,20,cv(a)).totalElements()).isEqualTo(1);
  assertThat(reviews().list(code,n.noticeId(),"DU_HO_SO",0,20,cv(a)).totalElements()).isZero();
 });}
 @Test void supplementArrivingBeforeFirstCompletenessAppearsAsNewSupplement(){managed(a->{
  var c=submitted(a);var supplements=context.getBean(SupplementService.class);
  var request=supplements.request(c.id(),new SupplementRules.Request("SYN cần bổ sung",OffsetDateTime.now(ZoneOffset.UTC).plusDays(1)),UUID.randomUUID(),c.application().etag(),cv(a)).workspace();
  assertThat(reviews().list("",c.notice().noticeId(),"CAN_BO_SUNG",0,20,cv(a)).totalElements()).isEqualTo(1);
  var answer=supplements.supplement(c.id(),Long.parseLong(request.requests().getFirst().id()),input(c.notice(),null),UUID.randomUUID(),request.application().etag(),a).workspace();
  assertThat(reviews().get(c.id(),cv(a)).stage()).isEqualTo("CAN_SO_DUYET_LAI");
  assertThat(reviews().list("",c.notice().noticeId(),"CAN_SO_DUYET_LAI",0,20,cv(a)).totalElements()).isEqualTo(1);
  assertThat(reviews().list("",c.notice().noticeId(),"CHUA_SO_DUYET",0,20,cv(a)).totalElements()).isZero();
  reviews().complete(c.id(),new ReviewRules.Complete(2,null),UUID.randomUUID(),answer.application().etag(),cv(a));
  assertThat(reviews().list("",c.notice().noticeId(),"CAN_SO_DUYET_LAI",0,20,cv(a)).totalElements()).isZero();
  assertThat(reviews().list("",c.notice().noticeId(),"DU_HO_SO",0,20,cv(a)).totalElements()).isEqualTo(1);
 });}
 @Test void reviewLifecyclePreservesHistoryAndNeverPretendsLedgerWasAssessed(){managed(a->{
  var c=submitted(a);selectedStage(c,a,"CHUA_SO_DUYET");var v=complete(c,a);assertThat(v.stage()).isEqualTo("DU_HO_SO");selectedStage(c,a,"DU_HO_SO");v=schedule(c,a,v);assertThat(v.stage()).isEqualTo("DA_HEN");selectedStage(c,a,"DA_HEN");v=compare(c,a,v,true);assertThat(v.stage()).isEqualTo("DA_DOI_CHIEU");selectedStage(c,a,"DA_DOI_CHIEU");
  var first=reviews().propose(c.id(),proposal(v,"TRUNG_TUYEN"),UUID.randomUUID(),v.etag(),cv(a)).view();
  assertThat(first.candidateCurrent()).isTrue();assertThat(first.stage()).isEqualTo("CO_KET_QUA_DU_KIEN");selectedStage(c,a,"CO_KET_QUA_DU_KIEN");var r=first.candidates().getFirst();
  assertThat(r.amount()).isEqualTo("7000000");assertThat(r.threshold()).isEqualTo("5000000");assertThat(r.receivedYearTotal()).isEqualTo("0");assertThat(r.ledgerStatus()).isEqualTo("ASSESSED");assertThat(first.duplicateCheckAvailable()).isTrue();
  var second=reviews().propose(c.id(),proposal(first,"CHO_HOI_DONG"),UUID.randomUUID(),first.etag(),cv(a)).view();assertThat(second.candidates()).extracting(ReviewDtos.Candidate::version).containsExactly(2,1);assertThat(second.candidates().get(1)).isEqualTo(r);
  var rescheduled=schedule(c,a,second);assertThat(rescheduled.appointments()).hasSize(2);assertThat(rescheduled.candidateCurrent()).isFalse();assertThat(rescheduled.stage()).isEqualTo("DA_HEN");
  var student=reviews().student(c.id(),a);String safe=json.valueToTree(student).toString();assertThat(safe).doesNotContain("candidates","SYN lý do","SYN khác bản gốc","7000000","precheck");
  assertThat(reviews().list("",c.notice().noticeId(),0,20,cv(a)).items().getFirst().review().stage()).isEqualTo("DA_HEN");
 });}
 @Test void pendingSupplementThenNewSubmissionRequiresFreshReview(){managed(a->{
  var c=submitted(a);var v=compare(c,a,schedule(c,a,complete(c,a)),true);
  var provisional=reviews().propose(c.id(),proposal(v,"TRUNG_TUYEN"),UUID.randomUUID(),v.etag(),cv(a)).view();
  var s=context.getBean(SupplementService.class);var req=s.request(c.id(),new SupplementRules.Request("SYN cần bổ sung",OffsetDateTime.now(ZoneOffset.UTC).plusDays(1)),UUID.randomUUID(),provisional.etag(),cv(a)).workspace();
  assertThat(reviews().get(c.id(),cv(a)).capabilities().canPropose()).isFalse();
  assertThatThrownBy(()->reviews().propose(c.id(),proposal(provisional,"TRUNG_TUYEN"),UUID.randomUUID(),req.application().etag(),cv(a))).hasMessage("REVIEW_SUPPLEMENT_REQUIRED");
  var answer=s.supplement(c.id(),Long.parseLong(req.requests().getFirst().id()),input(c.notice(),null),UUID.randomUUID(),req.application().etag(),a).workspace();
  var current=reviews().get(c.id(),cv(a));assertThat(current.submissionNumber()).isEqualTo(2);assertThat(current.stage()).isEqualTo("CAN_SO_DUYET_LAI");assertThat(current.candidateCurrent()).isFalse();assertThat(current.candidates()).hasSize(1);
  assertThatThrownBy(()->reviews().complete(c.id(),new ReviewRules.Complete(1,null),UUID.randomUUID(),answer.application().etag(),cv(a))).hasMessage("REVIEW_SUBMISSION_CHANGED");
  var renewed=reviews().complete(c.id(),new ReviewRules.Complete(2,null),UUID.randomUUID(),answer.application().etag(),cv(a)).view();assertThat(renewed.capabilities().canCompare()).isFalse();assertThat(renewed.capabilities().canSchedule()).isTrue();
 });}
 @Test void mismatchBlocksAcceptanceAndRepeatedComparisonButKeepsReason(){managed(a->{
  var c=submitted(a);var v=compare(c,a,schedule(c,a,complete(c,a)),false);
  assertThatThrownBy(()->reviews().propose(c.id(),proposal(v,"TRUNG_TUYEN"),UUID.randomUUID(),v.etag(),cv(a))).hasMessage("REVIEW_ORIGINAL_MISMATCH");
  assertThatThrownBy(()->reviews().compare(c.id(),Long.parseLong(v.appointments().getFirst().id()),new ReviewRules.Compare(1,true,null),UUID.randomUUID(),v.etag(),cv(a))).hasMessage("REVIEW_ALREADY_RECORDED");
  var rejected=reviews().propose(c.id(),proposal(v,"KHONG_TRUNG_TUYEN"),UUID.randomUUID(),v.etag(),cv(a)).view();assertThat(rejected.candidates().getFirst().note()).isEqualTo("SYN lý do");
 });}
 @Test void casAndReplayWorkAfterWithdrawalWithActorScopedReceipts(){managed(a->{
  var c=submitted(a);var key=UUID.randomUUID();var command=new ReviewRules.Complete(1,"SYN đủ");var first=reviews().complete(c.id(),command,key,c.application().etag(),cv(a));
  assertThatThrownBy(()->reviews().schedule(c.id(),new ReviewRules.Schedule(1,OffsetDateTime.now(ZoneOffset.UTC).plusDays(1),"SYN"),UUID.randomUUID(),c.application().etag(),cv(a))).hasMessage("VERSION_CONFLICT");
  var withdrawn=applications.withdraw(c.id(),"SYN rút",UUID.randomUUID(),first.view().etag(),a).detail();
  assertThat(reviews().complete(c.id(),command,key,c.application().etag(),cv(a)).view()).isEqualTo(first.view());assertThat(reviews().lookup(key,cv(a)).view()).isEqualTo(first.view());
  assertThatThrownBy(()->reviews().complete(c.id(),new ReviewRules.Complete(1,"changed"),key,c.application().etag(),cv(a))).hasMessage("KEY_REUSED");
  assertThatThrownBy(()->reviews().complete(c.id(),command,UUID.randomUUID(),withdrawn.etag(),cv(a))).hasMessage("APPLICATION_STATE_CONFLICT");
  assertThatThrownBy(()->reviews().student(c.id(),new Actor(a.userId(),a.studentId()+999,null))).hasMessage("NOT_FOUND");
 });}
 @Test void comparisonRequiresCurrentAppointmentAndCompleteness(){managed(a->{
  var c=submitted(a);assertThatThrownBy(()->reviews().schedule(c.id(),new ReviewRules.Schedule(1,OffsetDateTime.now(ZoneOffset.UTC).plusDays(1),"SYN"),UUID.randomUUID(),c.application().etag(),cv(a))).hasMessage("REVIEW_COMPLETENESS_REQUIRED");
  var first=schedule(c,a,complete(c,a));var second=schedule(c,a,first);
  assertThatThrownBy(()->reviews().compare(c.id(),Long.parseLong(first.appointments().getFirst().id()),new ReviewRules.Compare(1,true,null),UUID.randomUUID(),second.etag(),cv(a))).hasMessage("REVIEW_APPOINTMENT_CHANGED");
  service.khoaRut(c.notice().noticeId(),a);assertThat(reviews().get(c.id(),cv(a)).capabilities().canCompare()).isFalse();
  assertThatThrownBy(()->reviews().compare(c.id(),Long.parseLong(second.appointments().getFirst().id()),new ReviewRules.Compare(1,true,null),UUID.randomUUID(),second.etag(),cv(a))).hasMessage("WITHDRAWAL_LOCKED");
 });}
 @Test void rawSqlCannotRewriteComparisonOrProvisionalHistory(){
  assertThatThrownBy(()->managed(a->{var c=submitted(a);var v=compare(c,a,schedule(c,a,complete(c,a)),true);jdbc.update("UPDATE dbo.hbtt_doi_chieu_ban_goc SET noi_dung_doi_chieu=N'changed' WHERE id=?",Long.parseLong(v.appointments().getFirst().id()));})).hasStackTraceContaining("HBTT_ORIGINAL_IMMUTABLE");
  assertThatThrownBy(()->managed(a->{var c=submitted(a);var v=compare(c,a,schedule(c,a,complete(c,a)),true);var p=reviews().propose(c.id(),proposal(v,"TRUNG_TUYEN"),UUID.randomUUID(),v.etag(),cv(a)).view();jdbc.update("DELETE dbo.hbtt_ket_qua_du_kien WHERE id=?",Long.parseLong(p.candidates().getFirst().id()));})).hasStackTraceContaining("HBTT_PROVISIONAL_IMMUTABLE");
 }
 @Test void auditFailureRollsBackRootRevisionAndReviewTogether(){
  long roots=jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hbtt_ho_so",Long.class),events=jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky",Long.class);
  assertThatThrownBy(()->managed(a->{
   var c=submitted(a);var broken=mock(NhatKyHocBongWriter.class);doThrow(new IllegalStateException("SYN audit fail")).when(broken).ghi(any());
   var r=new ReviewService(context.getBean(ReviewRepository.class),context.getBean(ApplicationRepository.class),context.getBean(SupplementRepository.class),applications,context.getBean(SupplementService.class),context.getBean(pbl6.ctsv.hocbong.api.ThongBaoTaiTroAccess.class),context.getBean(pbl6.ctsv.foundation.api.FoundationRoleAccess.class),broken,json,Clock.systemUTC(),context.getBean(pbl6.ctsv.hocbong.sponsorship.award.AwardLedgerRepository.class),context.getBean(pbl6.ctsv.hocbong.sponsorship.application.SponsoredAcademicReader.class));
   r.complete(c.id(),new ReviewRules.Complete(1,null),UUID.randomUUID(),c.application().etag(),cv(a));
  })).hasMessage("SYN audit fail");
  assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hbtt_ho_so",Long.class)).isEqualTo(roots);
  assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky",Long.class)).isEqualTo(events);
 }
}
