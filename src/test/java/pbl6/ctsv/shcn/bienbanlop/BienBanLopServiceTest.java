package pbl6.ctsv.shcn.bienbanlop;

import com.fasterxml.jackson.databind.*;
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
import pbl6.ctsv.shcn.bienbanlop.dto.BienBanLopDtos.*;
import pbl6.ctsv.shcn.bienbanlop.entity.BienBanLop;
import pbl6.ctsv.shcn.bienbanlop.exception.BienBanLopFailure;
import pbl6.ctsv.shcn.bienbanlop.repository.BienBanLopRepository;
import pbl6.ctsv.shcn.bienbanlop.service.BienBanLopService;
import pbl6.ctsv.shcn.bienbanlop.validation.BienBanLopValidator;
import pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.HanhChinh;
import pbl6.ctsv.shcn.dotsinhhoat.entity.MauBienBan;
import pbl6.ctsv.shcn.dotsinhhoat.repository.MauRepository;
import pbl6.ctsv.shcn.dotsinhhoat.validation.TemplateDictionary;
import pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort;
import pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort.*;
import pbl6.ctsv.shcn.xemlich.dto.XemLichDtos;
import pbl6.ctsv.shcn.xemlich.dto.XemLichDtos.Grants;
import pbl6.ctsv.shcn.xemlich.dto.XemLichDtos.Mode;
import pbl6.ctsv.shcn.xemlich.repository.XemLichRepository;
import static pbl6.ctsv.shcn.bienbanlop.dto.BienBanLopDtos.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real validation/service/transaction boundary; Foundation, participant and persistence ports mocked. */
class BienBanLopServiceTest {
    final ObjectMapper json=new ObjectMapper();final Tx tx=new Tx();
    final FoundationAccess access=mock(FoundationAccess.class);final ShcnParticipantRolePort roles=mock(ShcnParticipantRolePort.class);
    final XemLichRepository participants=mock(XemLichRepository.class);final BienBanLopRepository repo=mock(BienBanLopRepository.class);final MauRepository templates=mock(MauRepository.class);
    final AuthAccess.Principal principal=new AuthAccess.Principal("ctsv",UUID.randomUUID(),1);
    final FoundationAccess.Identity student=new FoundationAccess.Identity(31,101L,principal),staff=new FoundationAccess.Identity(31,null,principal);
    final OffsetDateTime now=OffsetDateTime.parse("2026-12-14T00:00:00Z");
    final BienBanLopService service=new BienBanLopService(tx,access,roles,participants,repo,templates,new BienBanLopValidator(),Clock.fixed(now.toInstant(),ZoneOffset.UTC));
    final Query query=new Query(null,null,null,Mode.TAT_CA,0,25);
    Context context(String state,String classroom,String faculty,String teacher) {
        var f=json.createObjectNode().put("tenDot","Đợt 1").put("maHocKy","2610").put("tenHocKy","HK I").put("namHoc","2026-2027").put("maLop",classroom).put("tenLop","Lớp "+classroom).put("khoaHoc","2023").put("maKhoa",faculty).put("tenKhoa","Khoa "+faculty).put("tenNganh","CNTT").put("maGiaoVien",teacher).put("tenGiaoVien","Thầy "+teacher).put("ngayHop","2026-12-14").put("tietDau",11).put("tietCuoi",12).put("hinhThuc","ONLINE").putNull("maPhong").put("phongHienThi","Trực tuyến / Ms Teams");
        return new Context(1,7,state,"2610",classroom,faculty,teacher,f);
    }
    Context c=context("DA_PHAT_HANH","L1","CNTT","A");
    Input input(byte[] v) { var n=json.createObjectNode();n.putObject("TRIEN_KHAI").put("NOI_DUNG","Đã trao đổi");return new Input(v,40,38,2,n,List.of(new KienNghiInput(null,"Ý kiến SV")),List.of(new KienNghiInput(null,"Ý kiến GV"))); }
    BienBanLop root(String state) {
        var f=c.facts().deepCopy().put("mssvLopTruong","SV1").put("tenLopTruong","Lớp trưởng ban đầu");f.set("cauHinhHanhChinh",json.valueToTree(HanhChinh.defaults()));
        var b=BienBanLop.draft(7,"CNTT",1,8,"SV1",40,38,2,input(null).noiDung().toString(),f.toString(),now);
        ReflectionTestUtils.setField(b,"id",90L);ReflectionTestUtils.setField(b,"phienBanGhi",new byte[8]);ReflectionTestUtils.setField(b,"trangThai",state);return b;
    }
    @BeforeEach void setup() {
        when(access.identify(principal,true)).thenReturn(student);when(participants.permissions(student)).thenReturn(new Grants(Set.of(READ,PREPARE),Set.of(),true,false));when(participants.source()).thenReturn(5L);
        when(roles.resolveStudentClass(31,"2610")).thenReturn(Optional.of(new StudentClassIdentity(101,31,"SV1","Lớp trưởng","L1","CNTT",true)));
        when(roles.findActiveClassPresidentsByClasses(eq("2610"),any())).thenReturn(Map.of());
        when(participants.semesters(eq(5L),any())).thenReturn(List.of("2610"));when(repo.context(eq(5L),eq(1L),anyBoolean())).thenAnswer(i->c);
        var t=MauBienBan.create(7,"Mẫu lớp","31",now);ReflectionTestUtils.setField(t,"id",8L);ReflectionTestUtils.setField(t,"trangThai","DA_KHOA");
        when(templates.find(7)).thenReturn(t);when(templates.sections(8)).thenReturn(TemplateDictionary.defaults());when(templates.administrative(t)).thenReturn(HanhChinh.defaults());
        when(repo.encode(any())).thenAnswer(i->json.writeValueAsString(i.getArgument(0)));when(repo.object(anyString())).thenAnswer(i->(ObjectNode)json.readTree((String)i.getArgument(0)));
        when(repo.page(eq(5L),any(),any())).thenReturn(new DataPage(List.of(1L),1));
    }
    @Test void BCK4_pureHeadCannotListOrReadMinutesEvenWithLegacyFacultyScope(){
        when(access.identify(principal,true)).thenReturn(staff);when(participants.permissions(staff)).thenReturn(new Grants(Set.of(),Set.of(),false,false));
        when(roles.resolveFacultyRoleScopes(31,READ)).thenReturn(Set.of("CNTT"));
        failure("FORBIDDEN",()->service.list(principal,()->{throw new AssertionError("Authorize before parsing");}));
        failure("FORBIDDEN",()->service.get(principal,()->1L,()->{}));verify(repo,never()).context(anyLong(),anyLong(),anyBoolean());
    }
    @Test void BCK4_headWithLecturerRoleKeepsOwnMinutesButCannotBorrowHeadFacultyScope(){
        teacher("B",Set.of("L1"));when(participants.permissions(staff)).thenReturn(new Grants(Set.of(),Set.of(READ,XemLichDtos.READ_OWN),false,false));when(roles.resolveFacultyRoleScopes(31,READ)).thenReturn(Set.of("CNTT"));
        assertThat(service.get(principal,()->1L,()->{}).cheDoBanGiao()).isTrue();
        when(roles.resolveCurrentActiveHomeroomClasses("B")).thenReturn(Set.of("OTHER"));
        failure("NOT_FOUND",()->service.get(principal,()->1L,()->{}));
    }
    void teacher(String code,Set<String> classes) {
        when(access.identify(principal,true)).thenReturn(staff);when(participants.permissions(staff)).thenReturn(new Grants(Set.of(READ,XemLichDtos.READ_OWN),Set.of(),false,false));
        when(roles.resolveStaffIdentity(31)).thenReturn(Optional.of(new StaffIdentity(11,31,code,"Thầy "+code,null)));when(roles.resolveCurrentActiveHomeroomClasses(code)).thenReturn(classes);
    }
    void failure(String code,org.assertj.core.api.ThrowableAssert.ThrowingCallable action) { assertThatThrownBy(action).isInstanceOfSatisfying(BienBanLopFailure.class,e->assertThat(e.code()).isEqualTo(code)); }
    @Test void BB01_SVC_01_getWithoutMinutesDoesNotCreateAnything() { var r=service.get(principal,()->1L,()->{});assertThat(r.id()).isNull();assertThat(r.duocSua()).isTrue();assertThat(r.trangThai()).isEqualTo("CHUA_LAP");verify(repo,never()).create(any(),anyLong(),any(),any(),any(),anyString(),any());verify(repo,never()).audit(anyLong(),anyLong()); }
    @Test void BB01_SVC_02_createCapturesSnapshotAndSynchronizesBothGroups() {
        var b=root("DANG_SOAN");when(repo.create(any(),eq(8L),any(),any(),any(),eq("SV1"),eq(now))).thenReturn(90L);when(repo.find(1,false)).thenReturn(b);
        var r=service.save(principal,()->1L,()->input(null));assertThat(r.id()).isEqualTo("90");var capture=org.mockito.ArgumentCaptor.forClass(ObjectNode.class);
        verify(repo).create(eq(c),eq(8L),any(),any(),capture.capture(),eq("SV1"),eq(now));assertThat(capture.getValue().path("maPhong").isNull()).isTrue();assertThat(capture.getValue().path("tenLopTruong").asText()).isEqualTo("Lớp trưởng");assertThat(capture.getValue().path("cauHinhHanhChinh").path("maBieuMau").asText()).isEqualTo("BM_CNL_01");
        verify(repo).syncOriginals(eq(c),eq(90L),any(),eq("31"),eq(now));verify(repo).audit(31,90);assertThat(tx.commits).isEqualTo(1);
    }
    @Test void BB01_SVC_03_updateKeepsSnapshotAndRequiresCurrentVersion() { var b=root("DANG_SOAN");when(repo.find(eq(1L),anyBoolean())).thenReturn(b);var r=service.save(principal,()->1L,()->input(new byte[8]));verify(repo).update(eq(90L),any(),any(),eq(now));verify(repo,never()).create(any(),anyLong(),any(),any(),any(),anyString(),any());assertThat(r.thongTinChot().path("tenLopTruong").asText()).isEqualTo("Lớp trưởng ban đầu"); }
    @Test void BB01_SVC_04_staleOrMissingVersionCannotWriteChildren() { when(repo.find(1,true)).thenReturn(root("DANG_SOAN"));for(byte[] v:Arrays.asList(null,new byte[]{1,0,0,0,0,0,0,0})) failure("VERSION_CONFLICT",()->service.save(principal,()->1L,()->input(v)));verify(repo,never()).syncOriginals(any(),anyLong(),any(),anyString(),any()); }
    @ParameterizedTest @ValueSource(strings={"CHO_LOP_TRUONG_KY","CHO_GVCN_KY","HOAN_TAT"})
    void BB01_SVC_05_lockedStatesRejectBeforeBody(String state) { when(repo.find(1,true)).thenReturn(root(state));failure("SHCN_BIEN_BAN_DA_KHOA",()->service.save(principal,()->1L,()->{throw new AssertionError("Locked state must precede parsing");})); }
    @Test void BB01_SVC_06_sameClassRequiredForReadAndWrite() { c=context("DA_PHAT_HANH","L2","CNTT","A");failure("NOT_FOUND",()->service.get(principal,()->1L,()->{}));failure("NOT_FOUND",()->service.save(principal,()->1L,()->input(null))); }
    @Test void BB01_SVC_07_normalStudentAndTeacherCannotWrite() { when(participants.permissions(student)).thenReturn(new Grants(Set.of(READ),Set.of(),false,false));failure("FORBIDDEN",()->service.save(principal,()->1L,()->input(null)));failure("NOT_FOUND",()->service.get(principal,()->1L,()->{}));teacher("A",Set.of("L1"));failure("FORBIDDEN",()->service.save(principal,()->1L,()->input(null))); }
    @Test void BB01_SVC_08_missingCapabilityDeniedBeforeParsing() { when(participants.permissions(student)).thenReturn(new Grants(Set.of(),Set.of(),true,false));failure("FORBIDDEN",()->service.list(principal,()->{throw new AssertionError("Authorize first");})); }
    @Test void BB01_SVC_09_unpublishedReadHiddenAndWriteConflict() { c=context("NHAP","L1","CNTT","A");failure("NOT_FOUND",()->service.get(principal,()->1L,()->{}));failure("SHCN_DOT_CHUA_PHAT_HANH",()->service.save(principal,()->1L,()->input(null))); }
    @Test void BB01_SVC_10_currentTeacherReadsWithoutEditing() { teacher("A",Set.of("L1"));var r=service.get(principal,()->1L,()->{});assertThat(r.loaiHienThiGvcn()).isEqualTo("DANG_PHU_TRACH");assertThat(r.duocSua()).isFalse(); }
    @Test void BB01_SVC_11_oldTeacherHistoryStillReads() { teacher("A",Set.of());assertThat(service.get(principal,()->1L,()->{}).loaiHienThiGvcn()).isEqualTo("LICH_SU_DA_PHU_TRACH"); }
    @Test void BB01_SVC_12_newTeacherHandoverPreservesOriginalName() { teacher("B",Set.of("L1"));when(repo.find(1,false)).thenReturn(root("DANG_SOAN"));var r=service.get(principal,()->1L,()->{});assertThat(r.cheDoBanGiao()).isTrue();assertThat(r.duocSua()).isFalse();assertThat(r.thongTinChot().path("tenGiaoVien").asText()).isEqualTo("Thầy A"); }
    @Test void BB01_SVC_13_unrelatedTeacherCannotRead() { teacher("B",Set.of("L2"));failure("NOT_FOUND",()->service.get(principal,()->1L,()->{})); }
    @Test void OWNER16_secretaryScopeWorksButLegacySchoolReadCannotExposeMinutes() { when(access.identify(principal,true)).thenReturn(staff);when(participants.permissions(staff)).thenReturn(new Grants(Set.of(),Set.of(READ),false,false));when(participants.secretaryMinutesScopes(staff)).thenReturn(Set.of("CNTT"));assertThat(service.get(principal,()->1L,()->{}).duocSua()).isFalse();when(participants.secretaryMinutesScopes(staff)).thenReturn(Set.of("OTHER"));failure("NOT_FOUND",()->service.get(principal,()->1L,()->{}));when(participants.permissions(staff)).thenReturn(new Grants(Set.of(READ),Set.of(),false,true));failure("NOT_FOUND",()->service.get(principal,()->1L,()->{})); }
    @Test void BB01_SVC_15_listCarriesRule9AndScopedTotal() { teacher("B",Set.of("L1"));var r=service.list(principal,()->query);assertThat(r.totalElements()).isEqualTo(1);assertThat(r.items()).singleElement().satisfies(i->{assertThat(i.cheDoBanGiao()).isTrue();assertThat(i.tenGiaoVien()).isEqualTo("Thầy A");assertThat(i.duocSua()).isFalse();}); }
    @Test void BB01_SVC_16_doesNotTrustOutOfScopeRepositoryPage() { teacher("B",Set.of("L2"));failure("DEPENDENCY_UNAVAILABLE",()->service.list(principal,()->query)); }
    @Test void BB01_SVC_17_auditFailureRollsBackWholeCommand() { when(repo.find(eq(1L),anyBoolean())).thenReturn(root("DANG_SOAN"));doThrow(new IllegalStateException("Synthetic fault")).when(repo).audit(31,90);assertThatThrownBy(()->service.save(principal,()->1L,()->input(new byte[8]))).hasMessage("Synthetic fault");assertThat(tx.commits).isZero();assertThat(tx.rollbacks).isEqualTo(1); }
    @Test void BB01_SVC_18_secondCreateWithNullVersionConflicts() { when(repo.find(1,true)).thenReturn(root("DANG_SOAN"));failure("VERSION_CONFLICT",()->service.save(principal,()->1L,()->input(null)));verify(repo,never()).create(any(),anyLong(),any(),any(),any(),anyString(),any()); }
    @Test void BB01_SVC_19_identityMustMatchAuthenticatedStudent() { when(roles.resolveStudentClass(31,"2610")).thenReturn(Optional.of(new StudentClassIdentity(999,31,"ALIEN","Alien","L1","CNTT",true)));failure("DEPENDENCY_UNAVAILABLE",()->service.get(principal,()->1L,()->{})); }
    static class Tx extends AbstractPlatformTransactionManager {
        int commits,rollbacks;protected Object doGetTransaction(){return new Object();}protected void doBegin(Object t,TransactionDefinition d){}
        protected void doCommit(DefaultTransactionStatus s){commits++;}protected void doRollback(DefaultTransactionStatus s){rollbacks++;}
    }
}
