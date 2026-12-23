package pbl6.ctsv.shcn.kiennghi;

import com.fasterxml.jackson.databind.ObjectMapper;
import pbl6.ctsv.shcn.shared.access.ShcnRecommendationAccess;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.SHCN;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.kiennghi.dto.KienNghiDtos.*;
import pbl6.ctsv.shcn.kiennghi.entity.KienNghi;
import pbl6.ctsv.shcn.kiennghi.exception.KienNghiFailure;
import pbl6.ctsv.shcn.kiennghi.excel.KienNghiExcelExporter;
import pbl6.ctsv.shcn.kiennghi.reference.KienNghiUnitReferencePort;
import pbl6.ctsv.shcn.kiennghi.repository.KienNghiRepository;
import pbl6.ctsv.shcn.kiennghi.service.KienNghiService;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real service/transaction orchestration, mock identity, unit and persistence ports. */
class KienNghiServiceTest {
    final FoundationAuthzPort authz=mock(FoundationAuthzPort.class);
    final Tx tx=new Tx();
    final FoundationAccess identity=mock(FoundationAccess.class);
    final KienNghiRepository repo=mock(KienNghiRepository.class);
    final KienNghiUnitReferencePort units=mock(KienNghiUnitReferencePort.class);
    final AuthAccess.Principal principal=new AuthAccess.Principal("ctsv",UUID.randomUUID(),1);
    final FoundationAccess.Identity actor=new FoundationAccess.Identity(31,null,principal);
    final OffsetDateTime now=OffsetDateTime.parse("2026-12-15T00:00:00Z");
    final KienNghiService service=new KienNghiService(tx,identity,new ShcnRecommendationAccess(authz),repo,units,new ObjectMapper(),new KienNghiExcelExporter(),Clock.fixed(now.toInstant(),ZoneOffset.UTC));
    KienNghi first,second,summary;
    KienNghi original(long id,String faculty) {
        var row=KienNghi.original(7,100+id,faculty,"SINH_VIEN","Nguyên văn "+id,"11",now);
        ReflectionTestUtils.setField(row,"id",id);ReflectionTestUtils.setField(row,"duocChonGuiCtsv",true);return row;
    }
    @BeforeEach void setup() {
        first=original(1,"CNTT");second=original(2,"DIEN");
        summary=KienNghi.summary(7,"Tổng hợp",null,"31",now);ReflectionTestUtils.setField(summary,"id",9L);
        when(identity.identify(principal,true)).thenReturn(actor);when(authz.checkManagement(31,SHCN,"shcn.kienNghi.manage")).thenReturn(FoundationAuthzPort.AuthorizationDecision.allow());
        when(units.source()).thenReturn(5L);when(repo.round(5,7,true)).thenReturn(true);when(repo.round(5,7,false)).thenReturn(true);
        when(units.eligible(5)).thenReturn(List.of(new Unit("115","P. Đào tạo và BĐCL","PHONG_BAN"),new Unit("105","K. Điện","KHOA")));
        when(units.names(5)).thenReturn(Map.of("115","P. Đào tạo và BĐCL","105","K. Điện"));
        when(repo.find(7,1)).thenReturn(first);when(repo.find(7,2)).thenReturn(second);when(repo.find(7,9)).thenReturn(summary);
        when(repo.sources(5,7)).thenReturn(List.of(new Source("1","CNTT","CNTT","L1","Lớp 1","SINH_VIEN","Nguyên văn 1"),new Source("2","DIEN","Điện","L2","Lớp 2","SINH_VIEN","Nguyên văn 2")));
        when(repo.createSummary(eq(7L),anyString(),any(),eq(31L),eq(now))).thenReturn(9L);
        when(repo.children(7,9)).thenReturn(List.of(first,second));
    }
    void failure(String code,org.assertj.core.api.ThrowableAssert.ThrowingCallable work) {
        assertThatThrownBy(work).isInstanceOfSatisfying(KienNghiFailure.class,e->assertThat(e.code()).isEqualTo(code));
    }
    @Test void KN01_01_assignsMultipleCanonicalUnitsAndNormalizesJson() {
        service.assign(principal,()->7L,()->new Assign(List.of(1L,2L),List.of(" 115 ","105")));
        verify(repo).assign(7,1,"[\"115\",\"105\"]",31,now);verify(repo).assign(7,2,"[\"115\",\"105\"]",31,now);
        verify(repo).audit(31,1,"GAN_DON_VI_KIEN_NGHI");assertThat(tx.commits).isOne();
    }
    @Test void KN01_02_emptyUnitsRemoveAssignment() {
        service.assign(principal,()->7L,()->new Assign(List.of(1L),List.of()));verify(repo).assign(7,1,null,31,now);
    }
    @Test void KN01_03_rejectsForeignArchivedFabricatedDuplicateAndTooManyUnits() {
        for(var codes:List.of(List.of("305"),List.of("108"),List.of("fake"),List.of("115"," 115"),Collections.nCopies(11,"115")))
            failure("SHCN_DON_VI_XU_LY_KHONG_HOP_LE",()->service.assign(principal,()->7L,()->new Assign(List.of(1L),codes)));
        verify(repo,never()).assign(anyLong(),anyLong(),any(),anyLong(),any());
    }
    @Test void KN01_04_missingOrHiddenIdRejectsWholeBatchBeforeWriting() {
        failure("NOT_FOUND",()->service.assign(principal,()->7L,()->new Assign(List.of(1L,99L),List.of("115"))));
        verify(repo,never()).assign(anyLong(),anyLong(),any(),anyLong(),any());assertThat(tx.rollbacks).isOne();
    }
    @Test void KN01_05_mergeClearsUnitsAndPreservesOriginalText() {
        service.merge(principal,()->7L,()->new Merge(List.of(1L,2L),"Nội dung tổng hợp",List.of("115","105")));
        verify(repo).createSummary(7,"Nội dung tổng hợp","[\"115\",\"105\"]",31,now);
        verify(repo).mergeOriginal(7,1,9,31,now);verify(repo).mergeOriginal(7,2,9,31,now);
        assertThat(first.getNoiDung()).isEqualTo("Nguyên văn 1");assertThat(second.getNoiDung()).isEqualTo("Nguyên văn 2");
    }
    @Test void KN01_06_noNestedMergeOrWrongRoundOrAlreadyMerged() {
        failure("SHCN_KHONG_THE_GOP_KIEN_NGHI",()->service.merge(principal,()->7L,()->new Merge(List.of(1L,9L),"Tổng",null)));
        failure("SHCN_KHONG_THE_GOP_KIEN_NGHI",()->service.merge(principal,()->7L,()->new Merge(List.of(1L,99L),"Tổng",null)));
        ReflectionTestUtils.setField(first,"trangThaiPhanLoai","DA_GOP");
        failure("SHCN_KHONG_THE_GOP_KIEN_NGHI",()->service.merge(principal,()->7L,()->new Merge(List.of(1L,2L),"Tổng",null)));
        verify(repo,never()).createSummary(anyLong(),anyString(),any(),anyLong(),any());
    }
    @Test void KN01_07_splitRestoresEveryChildBeforeDeletingSummary() {
        service.split(principal,()->7L,()->9L,()->{});
        var order=inOrder(repo);order.verify(repo).restoreOriginal(7,1,9,31,now);order.verify(repo).restoreOriginal(7,2,9,31,now);
        order.verify(repo).deleteSummary(7,9);assertThat(first.getNoiDung()).isEqualTo("Nguyên văn 1");
    }
    @Test void KN01_08_originalCannotBeEditedSplitOrAssignedAfterMerge() {
        failure("SHCN_KHONG_THE_GOP_KIEN_NGHI",()->service.edit(principal,()->7L,()->1L,()->"Changed"));
        failure("SHCN_KHONG_THE_GOP_KIEN_NGHI",()->service.split(principal,()->7L,()->1L,()->{}));
        ReflectionTestUtils.setField(first,"trangThaiPhanLoai","DA_GOP");
        failure("SHCN_KHONG_THE_GOP_KIEN_NGHI",()->service.assign(principal,()->7L,()->new Assign(List.of(1L),List.of("115"))));
        verify(repo,never()).editSummary(anyLong(),anyLong(),anyString(),anyLong(),any());
    }
    @Test void KN01_09_authorizationPrecedesParsingAndLookup() {
        when(authz.checkManagement(31,SHCN,"shcn.kienNghi.manage")).thenReturn(FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
        failure("PERMISSION_DENIED",()->service.assign(principal,()->{throw new AssertionError("parsed");},()->{throw new AssertionError("parsed");}));
        verifyNoInteractions(units);verify(repo,never()).round(anyLong(),anyLong(),anyBoolean());
    }
    @Test void KN01_10_auditFailureRollsBackTransaction() {
        doThrow(new IllegalStateException("synthetic audit failure")).when(repo).audit(anyLong(),anyLong(),anyString());
        assertThatThrownBy(()->service.assign(principal,()->7L,()->new Assign(List.of(1L),List.of("115")))).isInstanceOf(IllegalStateException.class);
        assertThat(tx.rollbacks).isOne();assertThat(tx.commits).isZero();
    }
    @Test void KN01_11_duplicateIdsAndSingleOriginalCannotMerge() {
        failure("VALIDATION_FAILED",()->service.assign(principal,()->7L,()->new Assign(List.of(1L,1L),List.of("115"))));
        failure("SHCN_KHONG_THE_GOP_KIEN_NGHI",()->service.merge(principal,()->7L,()->new Merge(List.of(1L),"Tổng",null)));
    }
    @Test void KN01_12_summaryEditChangesSummaryOnly() {
        service.edit(principal,()->7L,()->9L,()->"Nội dung sửa");verify(repo).editSummary(7,9,"Nội dung sửa",31,now);
        assertThat(first.getNoiDung()).isEqualTo("Nguyên văn 1");
    }
    @Test void KN01_13_serializedUnitsCannotExceedColumn() {
        var codes=new ArrayList<String>();var available=new ArrayList<Unit>();
        for(int i=0;i<10;i++){String code="x".repeat(30)+i;codes.add(code);available.add(new Unit(code,code,"KHOA"));}
        when(units.eligible(5)).thenReturn(available);
        failure("SHCN_DON_VI_XU_LY_KHONG_HOP_LE",()->service.assign(principal,()->7L,()->new Assign(List.of(1L),codes)));
    }
    @Test void KN01_14_summaryCarriesEveryFacultyAndClassWithCanonicalUnitNames() {
        ReflectionTestUtils.setField(summary,"dsMaDonViLienQuan","[\"115\",\"105\"]");
        when(repo.parents(7)).thenReturn(Map.of("1","9","2","9"));
        when(repo.list(eq(7L),any(),eq(true))).thenReturn(List.of(summary));when(repo.count(eq(7L),any())).thenReturn(1L);
        var page=service.list(principal,()->7L,()->Query.all("105"));
        assertThat(page.items()).hasSize(1);assertThat(page.items().getFirst().nguon()).extracting(Source::maKhoa).containsExactly("CNTT","DIEN");
        assertThat(page.items().getFirst().nguon()).extracting(Source::noiDung).containsExactly("Nguyên văn 1","Nguyên văn 2");
        assertThat(page.items().getFirst().dsDonViLienQuan()).extracting(UnitName::ten).containsExactly("P. Đào tạo và BĐCL","K. Điện");
        assertThat(page.totalElements()).isEqualTo("1");
    }
    @Test void KN01_15_exportExcludesMergedOriginalAndIsRenderedAfterTransaction() throws Exception {
        ReflectionTestUtils.setField(first,"trangThaiPhanLoai","DA_GOP");when(repo.parents(7)).thenReturn(Map.of("1","9","2","9"));
        when(repo.list(eq(7L),any(),eq(false))).thenReturn(List.of(first,summary));
        byte[] bytes=service.export(principal,()->7L,()->"105");
        try(var workbook=new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(bytes))){
            assertThat(workbook.getSheetAt(0).getLastRowNum()).isOne();assertThat(workbook.getSheetAt(1).getLastRowNum()).isEqualTo(2);
        }
        assertThat(tx.commits).isOne();verify(authz).checkManagement(31,SHCN,"shcn.kienNghi.manage");verify(repo).audit(31,7,"XUAT_EXCEL_KIEN_NGHI");
    }
    @Test void KN01_16_mergeWithoutUnitsDoesNotInheritOriginalAssignments() {
        ReflectionTestUtils.setField(first,"dsMaDonViLienQuan","[\"115\"]");
        service.merge(principal,()->7L,()->new Merge(List.of(1L,2L),"Tổng",null));verify(repo).createSummary(7,"Tổng",null,31,now);
        verify(repo).mergeOriginal(7,1,9,31,now);
    }
    @Test void KN01_17_wrongSourceRoundAndMissingSummaryDoNotWrite() {
        when(repo.round(5,7,true)).thenReturn(false);
        failure("NOT_FOUND",()->service.assign(principal,()->7L,()->new Assign(List.of(1L),List.of("115"))));
        when(repo.round(5,7,true)).thenReturn(true);
        failure("NOT_FOUND",()->service.split(principal,()->7L,()->99L,()->{}));verify(repo,never()).deleteSummary(anyLong(),anyLong());
    }
    @Test void KN01_18_namesOfPreviouslyAssignedInactiveUnitsRemainCanonical() {
        ReflectionTestUtils.setField(first,"dsMaDonViLienQuan","[\"108\"]");when(units.names(5)).thenReturn(Map.of("108","Đơn vị lịch sử"));
        when(repo.list(eq(7L),any(),eq(true))).thenReturn(List.of(first));
        assertThat(service.list(principal,()->7L,()->Query.all(null)).items().getFirst().dsDonViLienQuan()).containsExactly(new UnitName("108","Đơn vị lịch sử"));
    }
    static class Tx extends AbstractPlatformTransactionManager {
        int commits,rollbacks;
        protected Object doGetTransaction(){return new Object();}protected void doBegin(Object o,TransactionDefinition d){}
        protected void doCommit(DefaultTransactionStatus s){commits++;}protected void doRollback(DefaultTransactionStatus s){rollbacks++;}
    }
}
