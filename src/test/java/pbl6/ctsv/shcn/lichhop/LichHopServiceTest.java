package pbl6.ctsv.shcn.lichhop;

import java.time.*;
import java.util.*;
import java.util.function.Consumer;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.*;
import org.springframework.transaction.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.*;
import pbl6.ctsv.shcn.shared.access.ShcnSchedulingAccess;
import pbl6.ctsv.shcn.dotsinhhoat.dto.DotDtos.CauHinh;
import pbl6.ctsv.shcn.dotsinhhoat.entity.DotSinhHoat;
import pbl6.ctsv.shcn.dotsinhhoat.repository.DotRepository;
import pbl6.ctsv.shcn.lichhop.config.LichHopSchedulingProperties;
import pbl6.ctsv.shcn.lichhop.dto.LichHopDtos.*;
import pbl6.ctsv.shcn.lichhop.port.*;
import pbl6.ctsv.shcn.lichhop.reference.LichHopReference;
import pbl6.ctsv.shcn.lichhop.repository.LichHopRepository;
import pbl6.ctsv.shcn.lichhop.repository.LichHopRepository.Row;
import pbl6.ctsv.shcn.lichhop.service.LichHopService;
import pbl6.ctsv.shcn.lichhop.service.LichHopService.Job;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Real transaction callbacks, repositories and external ports are doubles. NOT SQL proof. */
class LichHopServiceTest {
    final LocalDate day=LocalDate.of(2026,12,14);
    final Clock clock=Clock.fixed(Instant.parse("2026-12-09T00:00:00Z"),ZoneOffset.UTC);
    final byte[] token={0,0,0,0,0,0,0,1};
    final AuthAccess.Principal principal=new AuthAccess.Principal("ctsv",UUID.randomUUID(),1);
    final FoundationAccess.Identity identity=new FoundationAccess.Identity(31,null,principal);
    final FoundationAccess access=mock(FoundationAccess.class);final LichHopReference reference=mock(LichHopReference.class);
    final DotRepository dots=mock(DotRepository.class);final LichHopRepository repo=mock(LichHopRepository.class);
    final GvcnTimetablePort teachers=mock(GvcnTimetablePort.class);final RoomAllocationPort rooms=mock(RoomAllocationPort.class);
    final LocalTx manager=new LocalTx();final List<Job> jobs=new ArrayList<>();
    final LichHopSchedulingProperties settings=new LichHopSchedulingProperties();
    final FoundationAuthzPort authz=mock(FoundationAuthzPort.class);
    final ShcnSchedulingAccess permissions=new ShcnSchedulingAccess(authz);
    void grant(String... codes){
        var allowed=Set.of(codes);
        when(authz.checkManagement(eq(31L),eq(SubsystemCode.SHCN),anyString())).thenAnswer(call->
            allowed.contains(call.getArgument(2))?AuthorizationDecision.allow():AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
    }
    LichHopService service;DotSinhHoat root;
    @BeforeEach void setup(){
        root=DotSinhHoat.nhap(new CauHinh("2610","Synthetic",11,12,List.of()),4,"CV",OffsetDateTime.now(clock));ReflectionTestUtils.setField(root,"id",7L);
        when(access.identify(principal,true)).thenReturn(identity);grant("shcn.lichHop.manage");when(reference.sourceId()).thenReturn(9L);
        when(dots.find(eq(7L),anyBoolean())).thenReturn(root);when(repo.rows(7,9)).thenReturn(List.of(row(1,"CHUA_XEP_LICH","ONLINE")));
        when(repo.row(eq(7L),anyLong(),eq(9L))).thenAnswer(c->row(c.getArgument(1),"CHUA_XEP_LICH","ONLINE"));
        when(repo.statistics(7,11,12)).thenReturn(new Statistics(1,0,0,1,0,0,0,1));
        service=create(job->{assertThat(manager.commits).isPositive();jobs.add(job);});
    }
    LichHopService create(Consumer<Job> dispatch){return new LichHopService(manager,access,reference,dots,repo,teachers,rooms,settings,clock,dispatch,permissions);}
    Row row(long id,String state,String mode){return new Row(id,7,"L"+id,"Lớp", "102","Khoa","GV","GVCN",mode,day,day, "DA_XEP_LICH".equals(state)?day:null,"DA_XEP_LICH".equals(state)?11:null,"DA_XEP_LICH".equals(state)?12:null,null,null,state,null,null,token);}
    AcceptedRun start(){return service.execute(principal,true,a->service.start(a,7,new Start("XEP_LAI_TOAN_BO")));}
    @Test void deniesPermissionBeforeParsingOrRepositoryAccess(){grant();assertThatThrownBy(()->service.execute(principal,true,a->{throw new AssertionError("must not parse");})).hasMessage("PERMISSION_DENIED");verifyNoInteractions(dots,repo,teachers,rooms);}
    @Test void deputyReadsButCannotWrite(){grant("shcn.thongBaoDot.approveSign");boolean allowed=service.execute(principal,false,a->a.permissions().schedule());assertThat(allowed).isFalse();assertThatThrownBy(this::start).hasMessage("PERMISSION_DENIED");}
    @Test void durableRunningStateAndAuditPrecedeDispatchAfterCommit(){var result=start();assertThat(result.soLopDuaVaoXep()).isEqualTo(1);assertThat(jobs).hasSize(1);var order=inOrder(repo,teachers);order.verify(repo).globalLock(10000);order.verify(repo).rows(7,9);order.verify(teachers).loadBusySlots("2610",Set.of("GV"),day,day);order.verify(repo).begin(eq(7L),eq(List.of(1L)),anyString(),any());order.verify(repo).audit(eq(31L),eq("SHCN_LICH_HOP_AUTO_START"),eq(7L),anyString());}
    @Test void preflightMissingDataNeverAcceptsOrDispatches(){when(teachers.loadBusySlots(anyString(),anySet(),any(),any())).thenThrow(new SchedulingDataFailure("SHCN_THIEU_DU_LIEU_LOP_HOC_PHAN","missing"));assertThatThrownBy(this::start).isInstanceOf(SchedulingDataFailure.class);assertThat(jobs).isEmpty();verify(repo,never()).begin(anyLong(),anyList(),anyString(),any());}
    @Test void runningRoundBlocksAnotherStart(){when(repo.statistics(7,11,12)).thenReturn(new Statistics(1,0,0,0,1,0,0,1));assertThatThrownBy(this::start).hasMessage("SHCN_DANG_XEP_LICH");verify(repo,never()).begin(anyLong(),anyList(),anyString(),any());}
    @Test void retrySelectsOnlyErrorsOrPendingAndRejectsShrinkingDates(){when(repo.rows(7,9)).thenReturn(List.of(row(1,"DA_XEP_LICH","ONLINE"),row(2,"LOI_XEP_LICH","ONLINE")));service.execute(principal,true,a->service.retry(a,7,new Retry(null,day.plusDays(1))));verify(repo).begin(eq(7L),eq(List.of(2L)),anyString(),any());assertThat(jobs.getFirst().until()).isEqualTo(day.plusDays(1));assertThatThrownBy(()->service.execute(principal,true,a->service.retry(a,7,new Retry(day.plusDays(1),null)))).hasMessage("VALIDATION_ERROR");}
    @Test void staleManualNeverWrites(){var wrong=new Manual(new byte[8],day,11,12,null);assertThatThrownBy(()->service.execute(principal,true,a->service.manual(a,7,1,wrong))).hasMessage("VERSION_CONFLICT");verify(repo,never()).manual(anyLong(),anyLong(),any(),any(),any());}
    @Test void manualRejectsSundayCrossSessionAndOnlineRoom(){for(var input:List.of(new Manual(token,day.minusDays(1),11,12,null),new Manual(token,day,5,6,null),new Manual(token,day,11,12,"F101")))assertThatThrownBy(()->service.execute(principal,true,a->service.manual(a,7,1,input))).hasMessage("VALIDATION_ERROR");verify(repo,never()).manual(anyLong(),anyLong(),any(),any(),any());}
    @Test void manualTeacherConflictHasUsefulIntervalAndDoesNotWrite(){when(teachers.loadBusySlots(anyString(),anySet(),any(),any())).thenReturn(List.of(new pbl6.ctsv.shcn.lichhop.port.SchedulingDataModels.GvcnBusySlot("GV",day,new pbl6.ctsv.shcn.lichhop.port.SchedulingDataModels.PeriodSlot(12,14),42L)));assertThatThrownBy(()->service.execute(principal,true,a->service.manual(a,7,1,new Manual(token,day,11,12,null)))).hasMessage("SHCN_TRUNG_LICH_GVCN");verify(repo,never()).manual(anyLong(),anyLong(),any(),any(),any());}
    @Test void queueFailureMarksOnlyAcceptedRequestAsError(){service=create(job->{throw new java.util.concurrent.RejectedExecutionException();});when(repo.failRequest(anyLong(),anyString(),anyString(),any())).thenReturn(1);assertThat(start().soLopDuaVaoXep()).isEqualTo(1);verify(repo).failRequest(eq(7L),anyString(),contains("hàng đợi"),any());}
    @Test void committedAcceptanceSurvivesTemporaryCleanupFailure(){service=create(job->{throw new java.util.concurrent.RejectedExecutionException();});when(repo.failRequest(anyLong(),anyString(),anyString(),any())).thenThrow(new IllegalStateException("DB unavailable"));assertThatCode(this::start).doesNotThrowAnyException();}
    @Test void workerUsesCurrentPortsAndCompletesOnlyItsRunningRequest(){
        var request="01234567-0000-0000-0000-000000000001";var pending=row(1,"DANG_XEP_LICH","ONLINE");
        var running=new Row(pending.id(),7,pending.classCode(),null,"102",null,"GV",null,"ONLINE",day,day,null,null,null,null,null,"DANG_XEP_LICH",request,null,token);
        when(repo.rows(7,9)).thenReturn(List.of(running));service.process(new Job(7,request,31,principal,null,null));
        verify(repo).complete(eq(7L),argThat(a->a.meetingId()==1&&day.equals(a.date())&&a.roomCode()==null&&a.error()==null),isNull(),eq(request),any());verify(rooms,never()).reserveRoom(anyLong(),anyLong(),anyString(),any(),any());
    }
    @Test void jobCannotUseAnotherIdentity(){
        var other=new FoundationAccess.Identity(32,null,principal);
        when(access.identify(principal,true)).thenReturn(other);
        assertThatThrownBy(()->service.process(new Job(7,"request",31,principal,null,null))).hasMessage("PERMISSION_DENIED");
        verifyNoInteractions(repo,dots,authz,teachers,rooms);
    }
    @Test void revocationDuringPreflightPreventsRunAcceptance(){
        when(teachers.loadBusySlots(anyString(),anySet(),any(),any())).thenAnswer(call->{grant();return List.of();});
        assertThatThrownBy(this::start).hasMessage("PERMISSION_DENIED");
        verify(repo,never()).begin(anyLong(),anyList(),anyString(),any());
        assertThat(jobs).isEmpty();
    }
    @Test void revokedSchedulingGrantStopsWorkerBeforeAnyResultWrite(){grant("shcn.thongBaoDot.approveSign");assertThatThrownBy(()->service.process(new Job(7,"request",31,principal,null,null))).hasMessage("PERMISSION_DENIED");verifyNoInteractions(repo,dots,teachers,rooms);}
    @Test void offlineManualRejectsUnavailableRoom(){when(repo.row(7,1,9)).thenReturn(row(1,"CHUA_XEP_LICH","OFFLINE"));assertThatThrownBy(()->service.execute(principal,true,a->service.manual(a,7,1,new Manual(token,day,11,12,"F101")))).hasMessage("SHCN_PHONG_KHONG_KHA_DUNG");verify(repo,never()).manual(anyLong(),anyLong(),any(),any(),any());}
    @Test void watchdogUsesFiveMinuteCutoffAndSystemAudit(){when(repo.staleRequests(OffsetDateTime.now(clock).minusMinutes(5))).thenReturn(List.of(new LichHopRepository.Pending(7,"01234567-0000-0000-0000-000000000001")));when(repo.failRequest(anyLong(),anyString(),anyString(),any())).thenReturn(1);service.recoverStale();verify(repo).failRequest(eq(7L),anyString(),contains("5 phút"),any());verify(repo).audit(isNull(),eq("SHCN_LICH_HOP_AUTO_COMPLETED"),eq(7L),anyString());}
    @Test void permissionRevokedDuringCalculationStopsWorkerBeforeReservationsOrCompletions(){
        var pending=row(1,"DANG_XEP_LICH","ONLINE");
        var running=new Row(pending.id(),7,pending.classCode(),null,"102",null,"GV",null,"ONLINE",day,day,null,null,null,null,null,"DANG_XEP_LICH","request",null,token);
        when(repo.rows(7,9)).thenReturn(List.of(running));
        when(teachers.loadHolidayDates(day,day)).thenAnswer(call->{
            grant();
            return Set.of();
        });
        assertThatThrownBy(()->service.process(new Job(7,"request",31,principal,null,null))).isInstanceOf(pbl6.ctsv.shcn.lichhop.exception.LichHopFailure.class);
        verify(repo,never()).complete(anyLong(),any(),any(),anyString(),any());
        verify(rooms,never()).reserveRoom(anyLong(),anyLong(),anyString(),any(),any());
    }
    static class LocalTx extends AbstractPlatformTransactionManager {
        int commits;
        @Override protected Object doGetTransaction(){return new Object();}
        @Override protected void doBegin(Object tx,TransactionDefinition definition){}
        @Override protected void doCommit(DefaultTransactionStatus status){commits++;}
        @Override protected void doRollback(DefaultTransactionStatus status){}
    }
}
