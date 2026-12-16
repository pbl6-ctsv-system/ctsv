package pbl6.ctsv.shcn.baocaokhoa;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.baocaokhoa.dto.BaoCaoKhoaDtos.*;
import pbl6.ctsv.shcn.baocaokhoa.entity.BaoCaoKhoa;
import pbl6.ctsv.shcn.baocaokhoa.exception.BaoCaoKhoaFailure;
import pbl6.ctsv.shcn.baocaokhoa.repository.BaoCaoKhoaRepository;
import pbl6.ctsv.shcn.baocaokhoa.service.*;
import pbl6.ctsv.shcn.baocaokhoa.service.BaoCaoKhoaSnapshot.Source;
import pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.HanhChinh;
import pbl6.ctsv.shcn.dotsinhhoat.entity.MauBienBan;
import pbl6.ctsv.shcn.dotsinhhoat.repository.MauRepository;
import pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort;
import pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort.StaffIdentity;
import pbl6.ctsv.shcn.xemlich.repository.XemLichRepository;
import static pbl6.ctsv.shcn.baocaokhoa.dto.BaoCaoKhoaDtos.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** UNIT: real service/snapshot/transaction orchestration, mock identity/ports/DB. */
class BaoCaoKhoaServiceTest {
    final ObjectMapper json=new ObjectMapper();final Tx tx=new Tx();
    final FoundationAccess identity=mock(FoundationAccess.class);
    final ShcnParticipantRolePort roles=mock(ShcnParticipantRolePort.class);
    final XemLichRepository participants=mock(XemLichRepository.class);
    final BaoCaoKhoaRepository repo=mock(BaoCaoKhoaRepository.class);
    final MauRepository templates=mock(MauRepository.class);
    final AuthAccess.Principal principal=new AuthAccess.Principal("ctsv",UUID.randomUUID(),1);
    final FoundationAccess.Identity who=new FoundationAccess.Identity(31,null,principal);
    final OffsetDateTime now=OffsetDateTime.parse("2026-12-15T00:00:00Z");
    final BaoCaoKhoaSnapshot snapshot=new BaoCaoKhoaSnapshot(json);
    final BaoCaoKhoaService service=new BaoCaoKhoaService(tx,identity,roles,participants,repo,templates,snapshot,Clock.fixed(now.toInstant(),ZoneOffset.UTC));
    Context c=new Context(7,"DA_PHAT_HANH","Đợt 1","2610","HK I","2026-2027","CNTT","Công nghệ thông tin",3);
    BaoCaoKhoa root;
    Source source(int id,String state) {
        return new Source(id,"L"+id,id%2==0?"ONLINE":"OFFLINE",LocalDate.of(2026,12,15),11,12,"F101",
            "CHUA_LAP".equals(state)?null:100L+id,state,40,38,2,
            json.createObjectNode().put("tenLop","Lớp "+id).put("tenGiaoVien","Thầy đã ký "+id),"HS-"+id);
    }
    BaoCaoKhoa root(String state) {
        var b=BaoCaoKhoa.draft(7,"CNTT","CB31","{\"snapshot\":\"bất biến\"}",json.valueToTree(MucIi.empty()).toString(),now);
        ReflectionTestUtils.setField(b,"id",90L);ReflectionTestUtils.setField(b,"trangThai",state);ReflectionTestUtils.setField(b,"phienBanGhi",new byte[8]);return b;
    }
    @BeforeEach void setup() {
        root=root("DANG_SOAN");
        when(identity.identify(principal,true)).thenReturn(who);when(repo.permissions(who)).thenReturn(new Permissions(true,true,false));
        when(roles.resolveFacultyRoleScopes(31,READ)).thenReturn(Set.of("CNTT"));when(roles.resolveFacultyRoleScopes(31,PREPARE)).thenReturn(Set.of("CNTT"));
        when(roles.resolveStaffIdentity(31)).thenReturn(Optional.of(new StaffIdentity(11,31,"CB31","Thư ký",null)));
        when(participants.source()).thenReturn(5L);when(repo.context(5,7,"CNTT")).thenAnswer(i->c);
        when(repo.secretaryScopes(who,5)).thenReturn(Set.of("CNTT"));
        when(repo.sources(eq(5L),eq(7L),eq("CNTT"),anyBoolean())).thenReturn(List.of(source(1,"HOAN_TAT"),source(2,"HOAN_TAT")));
        when(repo.find(eq(90L),anyBoolean())).thenAnswer(i->root);when(repo.find(7,"CNTT",false)).thenAnswer(i->root);
        when(repo.create(any(),anyString(),any(),any())).thenReturn(90L);
        when(repo.object(anyString())).thenAnswer(i->json.readTree((String)i.getArgument(0)));
        when(repo.content(anyString())).thenAnswer(i->json.readValue((String)i.getArgument(0),MucIi.class));
        when(repo.originals(7,"CNTT")).thenReturn(List.of(new Original("501","101","L1","Lớp 1","SINH_VIEN","Nội dung gốc",false),
            new Original("502","102","L2","Lớp 2","GVCN","Kiến nghị GVCN",false)));
        var template=MauBienBan.create(7,"Mẫu","31",now);ReflectionTestUtils.setField(template,"trangThai","DA_KHOA");
        when(templates.find(7)).thenReturn(template);when(templates.administrative(template)).thenReturn(new HanhChinh("BM_CNL_01","Báo cáo","2","Khoa","Thông báo 123"));
    }
    void failure(String code,org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        assertThatThrownBy(action).isInstanceOfSatisfying(BaoCaoKhoaFailure.class,e->assertThat(e.code()).isEqualTo(code));
    }
    void reader(boolean specialist) {
        when(repo.permissions(who)).thenReturn(new Permissions(true,false,specialist));
        when(roles.resolveFacultyRoleScopes(31,READ)).thenReturn(specialist?Set.of():Set.of("CNTT"));
    }
    @ParameterizedTest @ValueSource(strings={"DANG_SOAN","CHO_THU_KY_KHOA_KY"})
    void BCK4_headCannotReadDraftContentRecommendationsOrProgress(String state) {
        reader(false);root=root(state);
        failure("NOT_FOUND",()->service.get(principal,()->7L,()->"CNTT"));
        failure("NOT_FOUND",()->service.originals(principal,()->90L,()->{}));
        failure("NOT_FOUND",()->service.progress(principal,()->7L,()->"CNTT"));
    }
    @ParameterizedTest @ValueSource(strings={"CHO_TRUONG_KHOA_KY","HOAN_TAT_DA_GUI_CTSV"})
    void BCK4_headReadsPresentedAndCompletedReport(String state) {
        reader(false);root=root(state);assertThat(service.get(principal,()->7L,()->"CNTT").trangThai()).isEqualTo(state);
    }
    @Test void BCK4_reportContextsUseReportScopeWithoutReadingClassMinutesOrDrafts() {
        reader(false);var context=new ReportContext("7","Đợt 1","CNTT","Công nghệ thông tin");
        when(repo.contexts(5,Set.of("CNTT"),false)).thenReturn(List.of(context));
        assertThat(service.contexts(principal,()->{}).items()).containsExactly(context);
        verify(repo,never()).find(anyLong(),anyBoolean());verify(repo,never()).sources(anyLong(),anyLong(),anyString(),anyBoolean());
        verify(participants,never()).permissions(any());
    }
    @Test void BCK01_SVC_01_progressIncludesMissingAndUnsignedClassesAndCreatesNothing() {
        var rows=new ArrayList<Source>();for(int i=1;i<=41;i++) rows.add(source(i,i<=38?"HOAN_TAT":i==39?"CHUA_LAP":i==40?"DANG_SOAN":"CHO_GVCN_KY"));
        when(repo.sources(5,7,"CNTT",false)).thenReturn(rows);
        var result=service.progress(principal,()->7L,()->"CNTT");assertThat(result.tongSoLop()).isEqualTo(41);assertThat(result.soLopHoanTat()).isEqualTo(38);
        assertThat(result.nhanTienDo()).isEqualTo("38/41 lớp đã có biên bản");assertThat(result.tyLeHoanTat()).isEqualTo("92.68");
        assertThat(result.duDieuKienLapBaoCao()).isFalse();assertThat(result.lopChuaHoanTat()).hasSize(3);verify(repo,never()).create(any(),anyString(),any(),any());
    }
    @Test void BCK01_SVC_02_createBelow100ReturnsMissingClassesWithoutWrites() {
        when(repo.sources(5,7,"CNTT",true)).thenReturn(List.of(source(1,"HOAN_TAT"),source(2,"CHUA_LAP")));
        assertThatThrownBy(()->service.create(principal,()->7L,()->"CNTT")).isInstanceOfSatisfying(BaoCaoKhoaFailure.class,e->{
            assertThat(e.status()).isEqualTo(409);assertThat(e.code()).isEqualTo("SHCN_CHUA_DU_100_PHAN_TRAM_BIEN_BAN");
            assertThat(e.progress().lopChuaHoanTat()).extracting(Lop::maLop).containsExactly("L2");
        });verify(repo,never()).create(any(),anyString(),any(),any());
    }
    @Test void BCK01_SVC_03_zeroClassesCannotCreate() {
        when(repo.sources(eq(5L),eq(7L),eq("CNTT"),anyBoolean())).thenReturn(List.of());
        assertThat(service.progress(principal,()->7L,()->"CNTT").duDieuKienLapBaoCao()).isFalse();
        failure("SHCN_CHUA_DU_100_PHAN_TRAM_BIEN_BAN",()->service.create(principal,()->7L,()->"CNTT"));
    }
    @Test void BCK01_SVC_04_createCapturesAllCompletedSourcesAndStaffIdentity() {
        var result=service.create(principal,()->7L,()->"CNTT");var capture=org.mockito.ArgumentCaptor.forClass(ObjectNode.class);
        verify(repo).create(eq(c),eq("CB31"),capture.capture(),eq(now));
        assertThat(capture.getValue().path("tongSoLop").asInt()).isEqualTo(2);assertThat(capture.getValue().path("canCuThongBao").asText()).isEqualTo("Thông báo 123");
        assertThat(result.maTruongKhoa()).isNull();verify(repo).audit(31,90,"SHCN_BAO_CAO_KHOA_TAO_NHAP");assertThat(tx.commits).isEqualTo(1);
    }
    @Test void BCK01_SVC_05_existingReportConflicts() {
        when(repo.find(7,"CNTT",true)).thenReturn(root);failure("SHCN_BAO_CAO_KHOA_DA_TON_TAI",()->service.create(principal,()->7L,()->"CNTT"));
        verify(repo,never()).create(any(),anyString(),any(),any());
    }
    @Test void BCK01_SVC_06_crossFacultyReadAndWriteAre404() {
        when(roles.resolveFacultyRoleScopes(31,READ)).thenReturn(Set.of("OTHER"));when(roles.resolveFacultyRoleScopes(31,PREPARE)).thenReturn(Set.of("OTHER"));
        failure("NOT_FOUND",()->service.get(principal,()->7L,()->"CNTT"));failure("NOT_FOUND",()->service.create(principal,()->7L,()->"CNTT"));
        failure("NOT_FOUND",()->service.update(principal,()->90L,()->{throw new AssertionError("Scope before body");}));
    }
    @Test void BCK01_SVC_07_headCannotWriteAndCapabilityPrecedesInput() {
        reader(false);failure("FORBIDDEN",()->service.update(principal,()->90L,()->{throw new AssertionError();}));
        failure("FORBIDDEN",()->service.select(principal,()->90L,()->{throw new AssertionError();}));
        when(repo.permissions(who)).thenReturn(new Permissions(false,false,false));failure("FORBIDDEN",()->service.progress(principal,()->{throw new AssertionError();},()->"CNTT"));
    }
    @ParameterizedTest @ValueSource(strings={"DANG_SOAN","CHO_THU_KY_KHOA_KY","CHO_TRUONG_KHOA_KY"})
    void BCK01_SVC_08_specialistCannotReadInternalReportOrRecommendationsOrProgress(String state) {
        reader(true);root=root(state);failure("NOT_FOUND",()->service.get(principal,()->7L,()->"CNTT"));
        failure("NOT_FOUND",()->service.originals(principal,()->90L,()->{}));failure("NOT_FOUND",()->service.progress(principal,()->7L,()->"CNTT"));
    }
    @Test void BCK01_SVC_09_specialistReadsCompletedOnly() {
        reader(true);root=root("HOAN_TAT_DA_GUI_CTSV");assertThat(service.get(principal,()->7L,()->"CNTT").duocSua()).isFalse();
        assertThat(service.originals(principal,()->90L,()->{}).items()).hasSize(2);
    }
    @Test void BCK01_SVC_10_draftAllowsSixEmptySectionsAndKeepsSnapshot() {
        var before=root.getMucITongHop();service.update(principal,()->90L,()->new Update(new byte[8],MucIi.empty()));
        verify(repo).update(eq(90L),any(),eq(MucIi.empty()),eq(now));assertThat(root.getMucITongHop()).isEqualTo(before);
        verify(repo,never()).sources(anyLong(),anyLong(),anyString(),anyBoolean());verify(repo,never()).select(anyLong(),anyString(),any(),anyLong(),any());
    }
    @ParameterizedTest @ValueSource(strings={"CHO_THU_KY_KHOA_KY","CHO_TRUONG_KHOA_KY","HOAN_TAT_DA_GUI_CTSV"})
    void BCK01_SVC_11_lockedStatesRejectUpdateAndTickBeforeBody(String state) {
        root=root(state);failure("SHCN_BAO_CAO_KHOA_DA_KHOA",()->service.update(principal,()->90L,()->{throw new AssertionError();}));
        failure("SHCN_BAO_CAO_KHOA_DA_KHOA",()->service.select(principal,()->90L,()->{throw new AssertionError();}));
    }
    @Test void BCK01_SVC_12_staleVersionCannotWrite() {
        byte[] stale={1,0,0,0,0,0,0,0};failure("VERSION_CONFLICT",()->service.update(principal,()->90L,()->new Update(stale,MucIi.empty())));
        failure("VERSION_CONFLICT",()->service.select(principal,()->90L,()->new Select(stale,List.of(new Selection(501,true)))));
        verify(repo,never()).touch(anyLong(),any(),any());verify(repo,never()).select(anyLong(),anyString(),any(),anyLong(),any());
    }
    @Test void BCK01_SVC_13_tickAndUntickOnlyIssueSelectionCommands() {
        var before=root.getMucITongHop();var content=root.getMucIiNoiDung();
        for(boolean selected:List.of(true,false)) service.select(principal,()->90L,()->new Select(new byte[8],List.of(new Selection(501,selected))));
        verify(repo).select(7,"CNTT",new Selection(501,true),31,now);verify(repo).select(7,"CNTT",new Selection(501,false),31,now);
        assertThat(root.getMucITongHop()).isEqualTo(before);assertThat(root.getMucIiNoiDung()).isEqualTo(content);
        verify(repo,never()).update(anyLong(),any(),any(),any());verify(repo,times(2)).touch(eq(90L),any(),eq(now));
    }
    @Test void BCK01_SVC_14_foreignIdRejectsWholeBatchBeforeTouchOrFirstWrite() {
        failure("NOT_FOUND",()->service.select(principal,()->90L,()->new Select(new byte[8],List.of(new Selection(501,true),new Selection(999,true)))));
        verify(repo,never()).touch(anyLong(),any(),any());verify(repo,never()).select(anyLong(),anyString(),any(),anyLong(),any());
    }
    @Test void BCK01_SVC_15_duplicateIdAndEmptyBatch() {
        failure("VALIDATION_ERROR",()->service.select(principal,()->90L,()->new Select(new byte[8],List.of(new Selection(501,true),new Selection(501,false)))));
        assertThat(service.select(principal,()->90L,()->new Select(new byte[8],List.of())).version()).isEqualTo("AAAAAAAAAAA=");
        verify(repo,never()).touch(anyLong(),any(),any());verify(repo,never()).audit(anyLong(),anyLong(),anyString());
    }
    @Test void BCK01_SVC_16_auditFaultRequestsRollbackOfWholeBatch() {
        doThrow(new IllegalStateException("synthetic fault")).when(repo).audit(31,90,"SHCN_BAO_CAO_KHOA_LOC_KIEN_NGHI");
        assertThatThrownBy(()->service.select(principal,()->90L,()->new Select(new byte[8],List.of(new Selection(501,true))))).hasMessage("synthetic fault");
        assertThat(tx.commits).isZero();assertThat(tx.rollbacks).isEqualTo(1);
    }
    @Test void BCK01_SVC_17_unpublishedRoundReadHiddenWriteConflict() {
        c=new Context(7,"NHAP","Đợt","2610","HK I","2026-2027","CNTT","CNTT",3);
        failure("NOT_FOUND",()->service.get(principal,()->7L,()->"CNTT"));failure("SHCN_DOT_CHUA_PHAT_HANH",()->service.create(principal,()->7L,()->"CNTT"));
    }
    @Test void BCK01_SVC_18_missingOrMismatchedStaffCannotCreate() {
        when(roles.resolveStaffIdentity(31)).thenReturn(Optional.empty());failure("DEPENDENCY_UNAVAILABLE",()->service.create(principal,()->7L,()->"CNTT"));
        when(roles.resolveStaffIdentity(31)).thenReturn(Optional.of(new StaffIdentity(11,999,"CB31","Sai người",null)));
        failure("DEPENDENCY_UNAVAILABLE",()->service.create(principal,()->7L,()->"CNTT"));verify(repo,never()).create(any(),anyString(),any(),any());
    }
    @Test void BCK01_SVC_19_prepareCannotBorrowScopeFromAnotherFacultyRole() {
        when(repo.secretaryScopes(who,5)).thenReturn(Set.of("OTHER"));
        failure("NOT_FOUND",()->service.update(principal,()->90L,()->new Update(new byte[8],MucIi.empty())));
        verify(repo,never()).update(anyLong(),any(),any(),any());
    }
    @Test void BCK_UPDATE_createForwardsAllOriginalsInTheSameTransaction() {
        doAnswer(i->{assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();return null;})
            .when(repo).forwardAllOriginals(7,"CNTT",31,now);
        service.create(principal,()->7L,()->"CNTT");
        verify(repo).forwardAllOriginals(7,"CNTT",31,now);assertThat(tx.commits).isEqualTo(1);
    }
    @Test void BCK_UPDATE_forwardingFailureRollsBackReportCreation() {
        doThrow(new IllegalStateException("forwarding failed")).when(repo).forwardAllOriginals(7,"CNTT",31,now);
        assertThatThrownBy(()->service.create(principal,()->7L,()->"CNTT")).hasMessage("forwarding failed");
        assertThat(tx.commits).isZero();assertThat(tx.rollbacks).isEqualTo(1);
    }
    @Test void BCK_UPDATE_createFallsBackToRoundOrdinalButPreservesExplicitMeetingNumber() {
        var template=templates.find(7);var a=templates.administrative(template);
        when(templates.administrative(template)).thenReturn(new HanhChinh(a.maBieuMau(),a.tieuDe(),"  ",a.kinhGui(),a.canCuThongBao()));
        service.create(principal,()->7L,()->"CNTT");var capture=org.mockito.ArgumentCaptor.forClass(ObjectNode.class);
        verify(repo).create(eq(c),eq("CB31"),capture.capture(),eq(now));assertThat(capture.getValue().path("lanSinhHoat").asText()).isEqualTo("3");
    }
    @ParameterizedTest @ValueSource(strings={"", "  ", "4"})
    void BCK_UPDATE_legacyDetailFillsOnlyBlankMeetingNumberWithoutChangingStoredSnapshot(String number) {
        var summary=snapshot.build(number,"Thông báo",List.of(source(1,"HOAN_TAT"))).put("lanSinhHoat",number);
        ReflectionTestUtils.setField(root,"mucITongHop",summary.toString());String before=root.getMucITongHop();
        var result=service.get(principal,()->7L,()->"CNTT");
        assertThat(result.mucITongHop().path("lanSinhHoat").asText()).isEqualTo(number.isBlank()?"3":"4");
        assertThat(root.getMucITongHop()).isEqualTo(before);verify(repo,never()).update(anyLong(),any(),any(),any());
    }
    static class Tx extends AbstractPlatformTransactionManager {
        int commits,rollbacks;
        protected Object doGetTransaction(){return new Object();}protected void doBegin(Object t,TransactionDefinition d){}
        protected void doCommit(DefaultTransactionStatus s){commits++;}protected void doRollback(DefaultTransactionStatus s){rollbacks++;}
    }
}
