package pbl6.ctsv.hocbong.kkht.dotxet;

import java.time.*;
import java.util.*;
import java.util.function.Consumer;
import org.junit.jupiter.api.*;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.HocBongAccess.Actor;
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.sponsorship.application.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Same guarded TEST, real JPA/SQL/Shared metadata. All synthetic business fixtures rollback. */
class SponsoredSupplementSqlIT extends SponsoredApplicationSqlIT {
    private SupplementService supplements(){return context.getBean(SupplementService.class);}
    private Actor cv(Actor a){return new Actor(a.userId(),null,null);}
    private void managed(Consumer<Actor> action){enabled.add(SupplementDtos.MANAGE);try{fixture(action);}finally{enabled.remove(SupplementDtos.MANAGE);}}
    @Test void blankManagementSearchListsAllApplicationsAndKeepsPageTotals(){managed(a->{
        var n1=setupNotice(a);var first=applications.submit(n1.noticeId(),input(n1,null),UUID.randomUUID(),a).detail();
        var n2=setupNotice(a);var second=applications.submit(n2.noticeId(),input(n2,null),UUID.randomUUID(),a).detail();
        applications.withdraw(Long.parseLong(first.id()),"SYN withdrawal",UUID.randomUUID(),first.etag(),a);
        long expected=jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hbtt_ho_so",Long.class);
        for(String q:Arrays.asList(null,""," \t ")){
            var page0=supplements().list(q,0,1,cv(a));
            assertThat(page0.totalElements()).as("All application count for query [%s]",q).isEqualTo(expected);
            assertThat(page0.items()).extracting(r->r.application().id()).containsExactly(second.id());
            var page1=supplements().list(q,1,1,cv(a));
            assertThat(page1.totalElements()).isEqualTo(expected);
            assertThat(page1.items()).extracting(r->r.application().id()).containsExactly(first.id());
            assertThat(page1.items().getFirst().application().status()).isEqualTo("DA_RUT");
            var afterLast=supplements().list(q,Math.toIntExact(expected),1,cv(a));
            assertThat(afterLast.items()).isEmpty();assertThat(afterLast.totalElements()).isEqualTo(expected);
        }
    });}
    @Test void managementSearchStillMatchesStudentCodeAndScholarshipTitle(){managed(a->{
        var n1=setupNotice(a);var first=applications.submit(n1.noticeId(),input(n1,null),UUID.randomUUID(),a).detail();
        var n2=setupNotice(a);var second=applications.submit(n2.noticeId(),input(n2,null),UUID.randomUUID(),a).detail();
        String code=first.profile().mssv();
        var byStudent=supplements().list(code,0,50,cv(a));
        assertThat(byStudent.totalElements()).isEqualTo(2);
        assertThat(byStudent.items()).extracting(r->r.application().id()).containsExactly(second.id(),first.id());
        var byTitle=supplements().list(first.title(),0,50,cv(a));
        assertThat(byTitle.items()).extracting(r->r.application().id()).contains(second.id(),first.id());
        assertThat(byTitle.totalElements()).isGreaterThanOrEqualTo(2);
        var missing=supplements().list("SYN_MISSING_"+UUID.randomUUID(),0,20,cv(a));
        assertThat(missing.items()).isEmpty();assertThat(missing.totalElements()).isZero();
    });}
    @Test void scholarshipFilterCombinesWithSearchAndIncludesNoticesWithoutApplications(){managed(a->{
        var empty=setupNotice(a);var n1=setupNotice(a);var first=applications.submit(n1.noticeId(),input(n1,null),UUID.randomUUID(),a).detail();
        var n2=setupNotice(a);var second=applications.submit(n2.noticeId(),input(n2,null),UUID.randomUUID(),a).detail();
        var notice=service.notice(n1.noticeId(),a);service.visibility(n1.noticeId(),false,UUID.randomUUID(),notice.etag(),a);
        for(String q:Arrays.asList(null,""," \t ",first.profile().mssv(),first.title())){
            var matching=supplements().list(q,n1.noticeId(),0,20,cv(a));
            assertThat(matching.items()).extracting(r->r.application().id()).containsExactly(first.id());assertThat(matching.totalElements()).isEqualTo(1);
            var other=supplements().list(q,n2.noticeId(),0,20,cv(a));
            assertThat(other.items()).extracting(r->r.application().id()).containsExactly(second.id());assertThat(other.totalElements()).isEqualTo(1);
        }
        var absent=supplements().list("",empty.noticeId(),0,20,cv(a));assertThat(absent.items()).isEmpty();assertThat(absent.totalElements()).isZero();
        var missing=supplements().list("SYN_MISSING_"+UUID.randomUUID(),n1.noticeId(),0,20,cv(a));assertThat(missing.items()).isEmpty();assertThat(missing.totalElements()).isZero();
        enabled.remove("hocbong.taitro.notice.manage");try{
            var choices=supplements().scholarships(0,50,cv(a));assertThat(choices.items()).extracting(pbl6.ctsv.hocbong.api.ThongBaoTaiTroAccess.LuaChonHoSo::id).contains(Long.toString(empty.noticeId()),Long.toString(n1.noticeId()),Long.toString(n2.noticeId()));
            assertThat(supplements().scholarships(0,1,cv(a)).items()).hasSize(1);
            assertThat(supplements().scholarships(Math.toIntExact(choices.totalElements()),1,cv(a)).items()).isEmpty();
        }finally{enabled.add("hocbong.taitro.notice.manage");}
    });}
    private SupplementRules.Request request(){return new SupplementRules.Request("SYN bổ sung minh chứng",OffsetDateTime.now(ZoneOffset.UTC).plusDays(2));}
    @Test void requestThenResponseKeepsOldSnapshotReusesEvidenceAndAdvancesRootCas(){managed(a->{
        var n=setupNotice(a);long file=file(a.userId());var original=applications.submit(n.noticeId(),input(n,file),UUID.randomUUID(),a).detail();long id=Long.parseLong(original.id());
        var r=supplements().request(id,request(),UUID.randomUUID(),original.etag(),cv(a)).workspace();assertThat(r.application().etag()).isNotEqualTo(original.etag());assertThat(r.canRequest()).isFalse();
        var c=input(n,file);c.answers().deepCopy();((com.fasterxml.jackson.databind.node.ObjectNode)c.answers()).put(n.nameField(),"SYN corrected");
        var answer=supplements().supplement(id,Long.parseLong(r.requests().getFirst().id()),c,UUID.randomUUID(),r.application().etag(),a).workspace();
        assertThat(answer.submissions()).extracting(SupplementDtos.SubmissionView::number).containsExactly(2,1);assertThat(answer.requests().getFirst().status()).isEqualTo("DA_BO_SUNG");
        assertThat(answer.application().answers().path(n.nameField()).asText()).isEqualTo("SYN corrected");assertThat(answer.canRequest()).isFalse();
        var old=supplements().snapshot(id,1,a,false);assertThat(old.answers()).isEqualTo(original.answers());assertThat(old.files()).isEqualTo(original.files());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hbtt_tep_ho_so WHERE tep_id=?",Integer.class,file)).isEqualTo(2);
        assertThat(supplements().get(id,cv(a),true).canRequest()).isTrue();
        assertThat(context.getBean(TepHocBongAccess.class).describeForSponsoredRecord(cv(a),file).sha256()).isEqualTo("a".repeat(64));
    });}
    @Test void replaySurvivesResponseAndWithdrawalAndRejectsChangedContent(){managed(a->{
        var n=setupNotice(a);var d=applications.submit(n.noticeId(),input(n,null),UUID.randomUUID(),a).detail();long id=Long.parseLong(d.id());var key=UUID.randomUUID();var command=request();
        var r=supplements().request(id,command,key,d.etag(),cv(a));var req=r.workspace().requests().getFirst();var answerKey=UUID.randomUUID();var c=input(n,null);
        var answer=supplements().supplement(id,Long.parseLong(req.id()),c,answerKey,r.workspace().application().etag(),a);
        applications.withdraw(id,"SYN",UUID.randomUUID(),answer.workspace().application().etag(),a);
        assertThat(supplements().request(id,command,key,d.etag(),cv(a)).replayed()).isTrue();
        assertThat(supplements().supplement(id,Long.parseLong(req.id()),c,answerKey,r.workspace().application().etag(),a).workspace()).isEqualTo(answer.workspace());
        assertThat(supplements().lookup(answerKey,a,false).workspace()).isEqualTo(answer.workspace());
        assertThatThrownBy(()->supplements().request(id,new SupplementRules.Request("Different",command.deadline()),key,d.etag(),cv(a))).hasMessage("KEY_REUSED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hbtt_lan_nop_ho_so WHERE ho_so_tt_id=?",Integer.class,id)).isEqualTo(2);
    });}
    @Test void staleTagPendingRequestAndWrongStudentAreBlocked(){managed(a->{
        var n=setupNotice(a);var d=applications.submit(n.noticeId(),input(n,null),UUID.randomUUID(),a).detail();long id=Long.parseLong(d.id());
        var r=supplements().request(id,request(),UUID.randomUUID(),d.etag(),cv(a)).workspace();
        assertThatThrownBy(()->supplements().request(id,request(),UUID.randomUUID(),d.etag(),cv(a))).hasMessage("VERSION_CONFLICT");
        assertThatThrownBy(()->supplements().request(id,request(),UUID.randomUUID(),r.application().etag(),cv(a))).hasMessage("SUPPLEMENT_PENDING");
        assertThatThrownBy(()->supplements().supplement(id,Long.parseLong(r.requests().getFirst().id()),input(n,null),UUID.randomUUID(),r.application().etag(),new Actor(a.userId(),a.studentId()+999,null))).hasMessage("NOT_FOUND");
        assertThatThrownBy(()->supplements().snapshot(id,1,new Actor(a.userId(),a.studentId()+999,null),false)).hasMessage("NOT_FOUND");
    });}
    @Test void hiddenAndOriginalDeadlineDoNotBlockSupplementButCouncilLockDoes(){managed(a->{
        var n=setupNotice(a);var d=applications.submit(n.noticeId(),input(n,null),UUID.randomUUID(),a).detail();long id=Long.parseLong(d.id());
        var r=supplements().request(id,request(),UUID.randomUUID(),d.etag(),cv(a)).workspace();var notice=service.notice(n.noticeId(),a);service.visibility(n.noticeId(),false,UUID.randomUUID(),notice.etag(),a);
        assertThat(supplements().supplement(id,Long.parseLong(r.requests().getFirst().id()),input(n,null),UUID.randomUUID(),r.application().etag(),a).workspace().submissions()).hasSize(2);
        var next=supplements().request(id,request(),UUID.randomUUID(),applications.get(id,a).etag(),cv(a)).workspace();service.khoaRut(n.noticeId(),a);
        assertThatThrownBy(()->supplements().supplement(id,Long.parseLong(next.requests().getFirst().id()),input(n,null),UUID.randomUUID(),next.application().etag(),a)).hasMessage("WITHDRAWAL_LOCKED");
        assertThat(supplements().get(id,a,false).requests().getFirst().canRespond()).isFalse();
    });}
    @Test void expiredPendingIsRetainedAndReplacedWithoutEditingHistory(){managed(a->{
        var n=setupNotice(a);var past=Clock.offset(Clock.systemUTC(),Duration.ofHours(-2));
        var appPast=new ApplicationService(context.getBean(ApplicationRepository.class),json,service,formService,context.getBean(TepHocBongAccess.class),context.getBean(StudentClassSource.class),context.getBean(FoundationAuthzPort.class),context.getBean(FoundationRoleAccess.class),context.getBean(NhatKyHocBongWriter.class),past);
        var d=appPast.submit(n.noticeId(),input(n,null),UUID.randomUUID(),a).detail();long id=Long.parseLong(d.id());
        var old=at(Clock.offset(past,Duration.ofMinutes(1))).request(id,new SupplementRules.Request("SYN old",OffsetDateTime.now(past).plusMinutes(30)),UUID.randomUUID(),d.etag(),cv(a)).workspace();
        assertThat(supplements().get(id,a,false).requests().getFirst().canRespond()).isFalse();
        assertThatThrownBy(()->supplements().supplement(id,Long.parseLong(old.requests().getFirst().id()),input(n,null),UUID.randomUUID(),old.application().etag(),a)).hasMessage("SUPPLEMENT_EXPIRED");
        var replacement=supplements().request(id,request(),UUID.randomUUID(),old.application().etag(),cv(a)).workspace();
        assertThat(replacement.requests()).extracting(SupplementDtos.RequestView::status).containsExactly("CHO_BO_SUNG","HET_HAN");assertThat(replacement.requests().get(1).content()).isEqualTo("SYN old");
    });}
    @Test void actualLateResponseAfterInitialWindowStillWorks(){managed(a->{
        var n=setupNotice(a);var d=applications.submit(n.noticeId(),input(n,null),UUID.randomUUID(),a).detail();long id=Long.parseLong(d.id());
        var r=supplements().request(id,new SupplementRules.Request("SYN later",OffsetDateTime.now(ZoneOffset.UTC).plusDays(4)),UUID.randomUUID(),d.etag(),cv(a)).workspace();
        var late=at(Clock.offset(Clock.systemUTC(),Duration.ofDays(2))).supplement(id,Long.parseLong(r.requests().getFirst().id()),input(n,null),UUID.randomUUID(),r.application().etag(),a).workspace();assertThat(late.submissions()).hasSize(2);
    });}
    @Test void supplementCommandStartsSqlAndHoldsTransactionOwnedFenceAcrossConnections(){
        tx.executeWithoutResult(status->{var key=UUID.randomUUID();context.getBean(SupplementRepository.class).commandLock(987654321,key);
            try(var c=source.getConnection()){c.setAutoCommit(false);try(var begin=c.createStatement();var read=begin.executeQuery("SELECT COUNT(*) FROM dbo.vai_tro WHERE id=-1")){assertThat(read.next()).isTrue();}
                try(var st=c.prepareStatement("DECLARE @r int; EXEC @r=sys.sp_getapplock @Resource=?,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=0; SELECT @r")){st.setString(1,"ctsv:hb:tt:supplement:987654321:"+key);try(var rs=st.executeQuery()){assertThat(rs.next()).isTrue();assertThat(rs.getInt(1)).isEqualTo(-1);}}c.rollback();
            }catch(Exception e){throw new IllegalStateException(e);}status.setRollbackOnly();});
    }
    @Test void rawSqlCannotRewriteRequestContent(){assertThatThrownBy(()->managed(a->{var n=setupNotice(a);var d=applications.submit(n.noticeId(),input(n,null),UUID.randomUUID(),a).detail();var r=supplements().request(Long.parseLong(d.id()),request(),UUID.randomUUID(),d.etag(),cv(a)).workspace();jdbc.update("UPDATE dbo.hbtt_yeu_cau_bo_sung SET noi_dung=N'forged' WHERE id=?",Long.parseLong(r.requests().getFirst().id()));})).hasStackTraceContaining("HBTT_SUPPLEMENT_IMMUTABLE");}
    @Test void rawSqlCannotSkipSubmissionNumberOrRequest(){assertThatThrownBy(()->managed(a->{var n=setupNotice(a);var d=applications.submit(n.noticeId(),input(n,null),UUID.randomUUID(),a).detail();jdbc.update("INSERT dbo.hbtt_lan_nop_ho_so(ho_so_tt_id,lan_nop,form_id,cau_tra_loi_json,anh_chup_lop_khoa,can_cu_json,nop_luc) SELECT ho_so_tt_id,2,form_id,cau_tra_loi_json,anh_chup_lop_khoa,can_cu_json,nop_luc FROM dbo.hbtt_lan_nop_ho_so WHERE ho_so_tt_id=?",Long.parseLong(d.id()));})).hasStackTraceContaining("ck_hbtt_submission_json");}
    @Test void cannotReuseEvidenceInAnotherApplicationEvenSameOwner(){managed(a->{var n=setupNotice(a);long f=file(a.userId());applications.submit(n.noticeId(),input(n,f),UUID.randomUUID(),a);var n2=setupNotice(a);var d=applications.submit(n2.noticeId(),input(n2,null),UUID.randomUUID(),a).detail();var r=supplements().request(Long.parseLong(d.id()),request(),UUID.randomUUID(),d.etag(),cv(a)).workspace();assertThatThrownBy(()->supplements().supplement(Long.parseLong(d.id()),Long.parseLong(r.requests().getFirst().id()),input(n2,f),UUID.randomUUID(),r.application().etag(),a)).hasMessage("FILE_ALREADY_BOUND");});}
    @Test void auditExceptionRollsBackNewSupplementAndResponseState(){
        long count=jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hbtt_lan_nop_ho_so",Long.class);
        assertThatThrownBy(()->managed(a->{var n=setupNotice(a);var d=applications.submit(n.noticeId(),input(n,null),UUID.randomUUID(),a).detail();var r=supplements().request(Long.parseLong(d.id()),request(),UUID.randomUUID(),d.etag(),cv(a)).workspace();var broken=mock(NhatKyHocBongWriter.class);doThrow(new IllegalStateException("SYN supplement audit fail")).when(broken).ghi(any());
            var failing=new SupplementService(context.getBean(SupplementRepository.class),context.getBean(ApplicationRepository.class),applications,json,service,formService,context.getBean(TepHocBongAccess.class),context.getBean(StudentClassSource.class),context.getBean(FoundationAuthzPort.class),context.getBean(FoundationRoleAccess.class),broken,Clock.systemUTC(),context.getBean(pbl6.ctsv.hocbong.sponsorship.application.SponsoredAcademicReader.class));
            failing.supplement(Long.parseLong(d.id()),Long.parseLong(r.requests().getFirst().id()),input(n,null),UUID.randomUUID(),r.application().etag(),a);throw new AssertionError("Audit failure swallowed");
        })).hasMessage("SYN supplement audit fail");assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hbtt_lan_nop_ho_so",Long.class)).isEqualTo(count);
    }
    private SupplementService at(Clock clock){return new SupplementService(context.getBean(SupplementRepository.class),context.getBean(ApplicationRepository.class),applications,json,service,formService,context.getBean(TepHocBongAccess.class),context.getBean(StudentClassSource.class),context.getBean(FoundationAuthzPort.class),context.getBean(FoundationRoleAccess.class),context.getBean(NhatKyHocBongWriter.class),clock,context.getBean(pbl6.ctsv.hocbong.sponsorship.application.SponsoredAcademicReader.class));}
}
