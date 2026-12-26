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
 void selectedStage(Case c,Actor a,String expected){for(String stage:ReviewRules.STAGES){var selected=reviews().list("",c.notice().noticeId(),stage,0,20,cv(a));assertThat(selected.totalElements()).as(stage).isEqualTo(stage.equals(expected)?1:0);assertThat(selected.items()).allSatisfy(row->assertThat(row.review().stage()).isEqualTo(stage));}}
 @Test void inboxStageCountAndPaginationShareScholarshipAndLiteralSearchFilters(){managed(a->{
  var n=setupNotice(a);var n2=setupNotice(a);
  var one=applications.submit(n.noticeId(),input(n,null),UUID.randomUUID(),a).detail();
  var two=applications.submit(n2.noticeId(),input(n2,null),UUID.randomUUID(),a).detail();
  String code=one.profile().mssv();
  assertThat(reviews().list(code,null,"CHUA_SO_DUYET",0,1,cv(a)).totalElements()).isEqualTo(2);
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
  assertThat(r.amount()).isEqualTo("7000000");assertThat(r.threshold()).isEqualTo("5000000");assertThat(r.receivedYearTotal()).isNull();assertThat(r.ledgerStatus()).isEqualTo("NOT_ASSESSED");assertThat(first.duplicateCheckAvailable()).isFalse();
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
   var r=new ReviewService(context.getBean(ReviewRepository.class),context.getBean(ApplicationRepository.class),context.getBean(SupplementRepository.class),applications,context.getBean(SupplementService.class),context.getBean(pbl6.ctsv.hocbong.api.ThongBaoTaiTroAccess.class),context.getBean(pbl6.ctsv.foundation.api.FoundationRoleAccess.class),broken,json,Clock.systemUTC());
   r.complete(c.id(),new ReviewRules.Complete(1,null),UUID.randomUUID(),c.application().etag(),cv(a));
  })).hasMessage("SYN audit fail");
  assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hbtt_ho_so",Long.class)).isEqualTo(roots);
  assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky",Long.class)).isEqualTo(events);
 }
}
