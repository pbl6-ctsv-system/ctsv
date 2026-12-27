package pbl6.ctsv.shcn.phancongtonghop;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.*;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shared.files.ManagedFiles;
import pbl6.ctsv.shcn.phancongtonghop.dto.PhanCongTongHopDtos.*;
import pbl6.ctsv.shcn.phancongtonghop.entity.DanhSachPhanCongTongHop;
import pbl6.ctsv.shcn.phancongtonghop.exception.PhanCongTongHopFailure;
import pbl6.ctsv.shcn.phancongtonghop.pdf.PhanCongTongHopPdfGenerator;
import pbl6.ctsv.shcn.phancongtonghop.reference.PhanCongTongHopReferencePort;
import pbl6.ctsv.shcn.phancongtonghop.reference.PhanCongTongHopReferencePort.*;
import pbl6.ctsv.shcn.phancongtonghop.repository.PhanCongTongHopRepository;
import pbl6.ctsv.shcn.phancongtonghop.repository.PhanCongTongHopRepository.Document;
import pbl6.ctsv.shcn.phancongtonghop.service.*;
import pbl6.ctsv.shcn.phancongtonghop.signing.*;
import pbl6.ctsv.shcn.phancongtonghop.validation.PhanCongTongHopRequests.*;
import pbl6.ctsv.shcn.shared.signing.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Real Spring transaction demarcation; persistence, identity and storage are mocked. Not SQL evidence. */
class PhanCongTongHopWorkflowTest {
    static final Clock CLOCK=Clock.fixed(Instant.parse("2026-12-03T02:00:00Z"),ZoneOffset.UTC);
    final byte[] token=new byte[8];
    final AuthAccess.Principal principal=new AuthAccess.Principal("synthetic",UUID.randomUUID(),0);
    final Actor writer=new Actor(5,"synthetic-cv",true,true,true,false,false);
    final Actor deputy=new Actor(6,"synthetic-pp",true,false,false,true,false);
    final FoundationAccess identity=mock(FoundationAccess.class);
    final PhanCongTongHopReferencePort ref=mock(PhanCongTongHopReferencePort.class,CALLS_REAL_METHODS);
    final PhanCongTongHopRepository repo=mock(PhanCongTongHopRepository.class);
    final ManagedFiles files=mock(ManagedFiles.class);
    final PhanCongTongHopPdfGenerator pdf=mock(PhanCongTongHopPdfGenerator.class);
    final TongHopSigningInitRepository signing=mock(TongHopSigningInitRepository.class);
    final DanhSachPhanCongTongHop root=mock(DanhSachPhanCongTongHop.class);
    final AtomicReference<String> state=new AtomicReference<>("NHAP");
    final MockEnvironment env=new MockEnvironment().withProperty("ctsv.shcn.signing.enabled","true").withProperty("ctsv.shcn.signing.mode","PRODUCTION")
        .withProperty("ctsv.shcn.signing.provider-id","8").withProperty("ctsv.shcn.signing.category-id",UUID.randomUUID().toString());
    final List<NguonKhoaDTO> sources=List.of(new NguonKhoaDTO("10","A",null,1,"DA_GUI_CHUYEN_VIEN",null,false));
    final List<DongTongHopLopDTO> lines=List.of(new DongTongHopLopDTO("11","A","Khoa A","L1","Lớp 1","GV1","Giảng viên thử",null));
    PhanCongTongHopService service;
    PhanCongTongHopApprovalService approval;
    final MemoryTransactions manager=new MemoryTransactions();
    static class MemoryTransactions extends AbstractPlatformTransactionManager {
        int committed,rolledBack;
        @Override protected Object doGetTransaction(){return new Object();}
        @Override protected void doBegin(Object t,TransactionDefinition d){}
        @Override protected void doCommit(DefaultTransactionStatus s){committed++;}
        @Override protected void doRollback(DefaultTransactionStatus s){rolledBack++;}
    }
    Lenh cmd(){return new Lenh(token,null,null,null);}
    void previewDocument(){
        when(repo.createDocument(eq(root),eq(5L),eq(90L),anyString(),any())).thenAnswer(a->{
            var code=UUID.randomUUID();when(root.getMaHoSoTaiLieu()).thenReturn(code.toString());
            when(repo.document(root)).thenReturn(Optional.of(new Document(20,21,90L,a.getArgument(3,String.class))));return code;
        });
        service.xemTruoc(principal,1,this::cmd);
    }
    @BeforeEach void setup(){
        var who=new FoundationAccess.Identity(5,null,principal);when(identity.identify(principal,true)).thenReturn(who);when(ref.quyen(who)).thenReturn(writer);
        when(root.getId()).thenReturn(1L);when(root.getNamHoc()).thenReturn("2026-2027");when(root.getPhienBan()).thenReturn(1);when(root.getPhienBanGhi()).thenReturn(token);
        // Mockito defaults boxed Long to zero; this initial version has no predecessor in the real schema.
        when(root.getMaDanhSachTruoc()).thenReturn(null);
        when(root.getTrangThai()).thenAnswer(a->state.get());when(root.getMaNguoiTongHop()).thenReturn(writer.accountId());when(root.getNgayTao()).thenReturn(OffsetDateTime.now(CLOCK));when(root.getNgayCapNhat()).thenReturn(OffsetDateTime.now(CLOCK));
        when(repo.lock(1)).thenReturn(Optional.of(root));when(repo.currentSources(anyString())).thenReturn(sources);when(repo.sources(1)).thenReturn(sources);
        when(ref.lopTheoHocKy(anyString(),nullable(String.class))).thenReturn(List.of(new LopThamChieu("L1","Lớp 1","A","Khoa A")));
        when(repo.lines(anyCollection())).thenReturn(lines);when(ref.boSungTen(anyList())).thenAnswer(a->a.getArgument(0));
        when(repo.document(root)).thenReturn(Optional.empty());when(pdf.render(any())).thenAnswer(a->{assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();return new byte[]{1,2,3};});
        when(files.store(any(),eq(5L),any(),any())).thenAnswer(a->{assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();return new ManagedFiles.Info(90,5L,"test.pdf",3,"hash",true);});
        when(files.describe(90)).thenAnswer(a->{assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();return new ManagedFiles.Info(90,5L,"test.pdf",3,"hash",true);});
        doAnswer(a->{state.set("CHO_PHO_PHONG_XAC_NHAN");return null;}).when(repo).submit(eq(1L),any(),any(),any());
        service=new PhanCongTongHopService(manager,identity,ref,repo,files,pdf,CLOCK,new ObjectMapper());
        approval=new PhanCongTongHopApprovalService(service,repo,signing,new PhanCongSigningOptions(env),files,CLOCK);
    }
    @Test void pdfExcludesRowsOutsideTheSelectedClassScope(){
        when(root.getNamHoc()).thenReturn("2025-2026");
        when(root.getMaHocKy()).thenReturn("2520");
        when(repo.lines(anyCollection())).thenReturn(List.of(lines.getFirst(),new DongTongHopLopDTO("12","A","Khoa A","FUTURE","Lớp kỳ khác","GV2","Giảng viên 2",null)));
        service.xemTruoc(principal,1,this::cmd);
        verify(pdf).render(argThat(spec->spec.maHocKy().equals("2520")&&spec.rows().size()==1&&spec.rows().getFirst().maLop().equals("L1")));
    }
    @Test void detailPassesSavedSemesterToSourceScope(){
        when(root.getNamHoc()).thenReturn("2025-2026");when(root.getMaHocKy()).thenReturn("2520");
        var result=service.chiTiet(writer,1);
        assertThat(result.tongSoLopToanTruong()).isEqualTo(1);assertThat(result.cacLopThieu()).isEmpty();
        verify(ref).lopTheoHocKy("2025-2026","2520");
    }
    @Test void aSourceClassWithoutAShcnAssignmentRemainsMissingInSelectedSemester(){
        when(ref.lopTheoHocKy("2025-2026","2520")).thenReturn(List.of(new LopThamChieu("L1","Lớp 1","A","Khoa A"),new LopThamChieu("L2","Chưa có GVCN","A","Khoa A")));
        var result=service.tinhHinh("2025-2026","2520");
        assertThat(result.tongSoLopToanTruong()).isEqualTo(2);assertThat(result.soLopDaPhanCong()).isEqualTo(1);
        assertThat(result.cacKhoa().getFirst().cacLopThieu()).containsExactly("L2");assertThat(result.duDieuKienTrinh()).isFalse();
    }
    @Test void emptySemesterNeverFallsBackToCurrentClassCatalogOrAnnualAssignments(){
        when(ref.lopTheoHocKy("2025-2026","2521")).thenReturn(List.of());
        var result=service.tinhHinh("2025-2026","2521");
        assertThat(result.tongSoLopToanTruong()).isZero();assertThat(result.soLopDaPhanCong()).isZero();assertThat(result.duDieuKienTrinh()).isFalse();
    }
    @Test void changingDraftSemesterResynchronizesOnlyItsRelevantFaculties(){
        service.luu(writer,1,new Lenh(token,"2620",null,null));
        verify(ref).lopTheoHocKy("2026-2027","2620");verify(repo).sync(1,sources);
    }
    void waiting(){
        state.set("CHO_PHO_PHONG_XAC_NHAN");when(ref.quyen(any())).thenReturn(deputy);
        when(repo.document(root)).thenReturn(Optional.of(new Document(20,21,90L,"dataset")));
        doAnswer(a->{assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();state.set(a.getArgument(3,Boolean.class)?"CHO_BGH_KY":"BI_TRA_LAI");return null;}).when(repo).approve(anyLong(),any(),anyString(),anyBoolean(),nullable(String.class),any());
    }
    @Test void previewCommitsOnlyAfterRenderingAndUploadOutsideTransaction(){
        assertThat(service.xemTruoc(principal,1,this::cmd).trangThai()).isEqualTo("NHAP");
        verify(repo).createDocument(eq(root),eq(5L),eq(90L),matches("[a-f0-9]{64}"),any());verify(repo).audit(5,"SHCN_TONG_HOP_PREVIEW_PDF",1,null);
        assertThat(manager.committed).isEqualTo(2);verify(identity,times(2)).identify(principal,true);
    }
    @Test void uploadFailureLeavesDraftAndDoesNotCreateDocument(){when(files.store(any(),anyLong(),any(),any())).thenThrow(new IllegalStateException("synthetic timeout"));assertThatThrownBy(()->service.xemTruoc(principal,1,this::cmd)).hasMessage("synthetic timeout");assertThat(state.get()).isEqualTo("NHAP");verify(repo,never()).createDocument(any(),anyLong(),anyLong(),any(),any());}
    @Test void submitRequiresPreviewBeforeAnyStorageOrStateChange(){assertThatThrownBy(()->service.trinh(principal,1,this::cmd)).hasMessage("SHCN_CAN_XEM_TRUOC_PDF");verifyNoInteractions(pdf,files);verify(repo,never()).submit(anyLong(),any(),any(),any());}
    @Test void confirmationUsesExactlyThePreviewFileWithoutRegenerationOrUpload(){
        previewDocument();assertThat(state.get()).isEqualTo("NHAP");
        assertThat(service.trinh(principal,1,this::cmd).trangThai()).isEqualTo("CHO_PHO_PHONG_XAC_NHAN");
        verify(pdf,times(1)).render(any());verify(files,times(1)).store(any(),anyLong(),any(),any());
        verify(repo,times(1)).createDocument(any(),anyLong(),eq(90L),any(),any());
        var document=UUID.fromString(root.getMaHoSoTaiLieu());verify(repo).submit(eq(1L),any(),eq(document),any());
    }
    @Test void changedDisplayNameInvalidatesPreviewAndRequiresReviewAgain(){
        previewDocument();when(ref.boSungTen(anyList())).thenReturn(List.of(new DongTongHopLopDTO("11","A","Khoa A","L1","Lớp 1","GV1","Tên mới",null)));
        assertThat(service.thucHien(principal,Quyen.READ,a->service.chiTiet(a,1)).tepGoc()).isNull();
        assertThatThrownBy(()->service.trinh(principal,1,this::cmd)).hasMessage("SHCN_CAN_XEM_TRUOC_PDF");verify(repo,never()).submit(anyLong(),any(),any(),any());
    }
    @Test void authorizationIsCheckedAgainBeforeConfirmingPreview(){
        previewDocument();when(files.describe(90)).thenAnswer(a->{when(ref.quyen(any())).thenReturn(deputy);return new ManagedFiles.Info(90,5L,"test.pdf",3,"hash",true);});
        assertThatThrownBy(()->service.trinh(principal,1,this::cmd)).hasMessage("PERMISSION_DENIED");verify(repo,never()).submit(anyLong(),any(),any(),any());
    }
    @Test void changedDataDuringFileCheckBlocksConfirmation(){
        previewDocument();when(files.describe(90)).thenAnswer(a->{when(root.getGhiChu()).thenReturn("Nội dung mới");return new ManagedFiles.Info(90,5L,"test.pdf",3,"hash",true);});
        assertThatThrownBy(()->service.trinh(principal,1,this::cmd)).hasMessage("VERSION_CONFLICT");verify(repo,never()).submit(anyLong(),any(),any(),any());
    }
    @Test void newActiveClassDuringUploadBlocksCommit(){when(files.store(any(),anyLong(),any(),any())).thenAnswer(a->{when(ref.lopTheoHocKy(anyString(),nullable(String.class))).thenReturn(List.of(new LopThamChieu("L1","Lớp 1","A","Khoa A"),new LopThamChieu("L2","Lớp 2","A","Khoa A")));return new ManagedFiles.Info(90,5L,"test.pdf",3,"hash",true);});assertThatThrownBy(()->service.xemTruoc(principal,1,this::cmd)).isInstanceOf(PhanCongTongHopFailure.class);verify(repo,never()).createDocument(any(),anyLong(),anyLong(),any(),any());}
    @Test void changedTeacherDisplayNameDuringRenderRejectsMismatchedPdf(){when(pdf.render(any())).thenAnswer(a->{when(ref.boSungTen(anyList())).thenReturn(List.of(new DongTongHopLopDTO("11","A","Khoa A","L1","Lớp 1","GV1","Tên đã cập nhật",null)));return new byte[]{1};});assertThatThrownBy(()->service.xemTruoc(principal,1,this::cmd)).hasMessage("VERSION_CONFLICT");verify(repo,never()).submit(anyLong(),any(),any(),any());}
    @Test void capabilityRevokedDuringUploadIsRechecked(){when(files.store(any(),anyLong(),any(),any())).thenAnswer(a->{when(ref.quyen(any())).thenReturn(deputy);return new ManagedFiles.Info(90,5L,"test.pdf",3,"hash",true);});assertThatThrownBy(()->service.xemTruoc(principal,1,this::cmd)).hasMessage("PERMISSION_DENIED");verify(repo,never()).submit(anyLong(),any(),any(),any());}
    @Test void staleTokenDoesNotRenderOrUpload(){when(root.getPhienBanGhi()).thenReturn(new byte[]{1,0,0,0,0,0,0,0});assertThatThrownBy(()->service.xemTruoc(principal,1,this::cmd)).hasMessage("VERSION_CONFLICT");verifyNoInteractions(pdf,files);}
    @Test void replacedSourceBlocksRendering(){when(repo.sources(1)).thenReturn(List.of(new NguonKhoaDTO("9","A",null,1,"DA_THAY_THE",null,false)));assertThatThrownBy(()->service.xemTruoc(principal,1,this::cmd)).hasMessage("SHCN_NGUON_KHOA_DA_THAY_THE");verifyNoInteractions(pdf,files);}
    @Test void unauthorizedCallerCannotParseOrInspectObject(){when(ref.quyen(any())).thenReturn(new Actor(1,"no",false,false,false,false,false));assertThatThrownBy(()->service.xemTruoc(principal,1,()->{throw new AssertionError("must not parse");})).hasMessage("PERMISSION_DENIED");verify(repo,never()).lock(anyLong());}
    @Test void sourceInheritanceMustBeSameYearAndImmutable(){when(repo.nextVersion(anyString())).thenReturn(2);assertThatThrownBy(()->service.thucHien(principal,Quyen.PREPARE,a->service.tao(a,new TaoNhap("2026-2027",null,1L,null)))).hasMessage("SHCN_NGUON_KE_THUA_KHONG_HOP_LE");verify(repo,never()).create(any());}
    @Test void returnedVersionCannotBeEdited(){state.set("BI_TRA_LAI");assertThatThrownBy(()->service.thucHien(principal,Quyen.PREPARE,a->service.luu(a,1,cmd()))).hasMessage("SHCN_TRANG_THAI_KHONG_HOP_LE");verify(repo,never()).save(anyLong(),any(),any(),any(),any());}
    @Test void deputyApprovalCreatesReviewAndSigningWithinOneTransaction(){waiting();assertThat(approval.xacNhan(principal,1,this::cmd).trangThai()).isEqualTo("CHO_BGH_KY");verify(signing).prepare(eq(21L),eq(6L),any(),any());verify(repo).review(eq(21L),eq(6L),eq(true),isNull(),any());verify(repo).audit(6,"SHCN_TONG_HOP_DEPUTY_CONFIRM",1,null);}
    @Test void missingSigningConfigurationRollsBackAndDoesNotAdvance(){waiting();env.setProperty("ctsv.shcn.signing.enabled","false");assertThatThrownBy(()->approval.xacNhan(principal,1,this::cmd)).hasMessage("SIGNING_CONFIGURATION_REQUIRED");assertThat(state.get()).isEqualTo("CHO_PHO_PHONG_XAC_NHAN");assertThat(manager.rolledBack).isEqualTo(1);verifyNoInteractions(signing);verify(repo,never()).review(anyLong(),anyLong(),anyBoolean(),any(),any());}
    @Test void productionPreparationDoesNotNeedUnknownBghEmail(){waiting();approval.xacNhan(principal,1,this::cmd);verify(signing).prepare(eq(21L),eq(6L),argThat(p->p.mode().equals("PRODUCTION")),any());}
    @Test void fileNotReadyBlocksApproval(){waiting();when(files.describe(90)).thenReturn(new ManagedFiles.Info(90,5L,"test.pdf",3,"hash",false));assertThatThrownBy(()->approval.xacNhan(principal,1,this::cmd)).hasMessage("FILE_NOT_READY");verifyNoInteractions(signing);verify(repo,never()).approve(anyLong(),any(),any(),anyBoolean(),any(),any());}
    @Test void returnRecordsReasonWithoutSigningOrReopening(){waiting();var cmd=new Lenh(token,null,null,"Thiếu thông tin khoa");assertThat(approval.traLai(principal,1,()->cmd).trangThai()).isEqualTo("BI_TRA_LAI");verify(repo).review(eq(21L),eq(6L),eq(false),eq(cmd.lyDoTraLai()),any());verifyNoInteractions(signing);}
    @Test void replayAfterConfirmIsRejected(){waiting();approval.xacNhan(principal,1,this::cmd);assertThatThrownBy(()->approval.traLai(principal,1,this::cmd)).hasMessage("SHCN_TRANG_THAI_KHONG_HOP_LE");verify(repo,times(1)).approve(anyLong(),any(),any(),anyBoolean(),any(),any());}
    @Test void writerCannotConfirmOrReturn(){assertThatThrownBy(()->approval.xacNhan(principal,1,this::cmd)).hasMessage("PERMISSION_DENIED");assertThatThrownBy(()->approval.traLai(principal,1,this::cmd)).hasMessage("PERMISSION_DENIED");verifyNoInteractions(signing);}
    @Test void filePolicyRequiresSchoolReadAndExactBusinessLink(){var policy=new ShcnTongHopFileReadPolicy(ref,repo);when(repo.ownsFile(90)).thenReturn(true);when(repo.fileStates(90)).thenReturn(List.of("NHAP"));var who=new FoundationAccess.Identity(5,null,principal);assertThat(policy.canRead(90,who)).isTrue();assertThat(policy.canRead(91,who)).isFalse();when(ref.quyen(who)).thenReturn(new Actor(1,"head",false,false,false,false,false));assertThatThrownBy(()->policy.canRead(90,who)).isInstanceOf(FoundationAccess.Failure.class).hasMessage("NOT_FOUND");}
    @Test void fileMetadataReadNeverRunsUnderBusinessLocks(){waiting();approval.xacNhan(principal,1,this::cmd);verify(files,times(2)).describe(90);}
    @Test void deputyCannotReadDraftThroughDetailOrResolveItsFile(){
        when(ref.quyen(any())).thenReturn(deputy);
        assertThatThrownBy(()->service.thucHien(principal,Quyen.READ,a->service.chiTiet(a,1))).hasMessage("NOT_FOUND");
        verify(repo,never()).document(any());verifyNoInteractions(files);
    }
    @Test void bghCannotReadDraftDeputyQueueOrReturnedVersion(){
        when(ref.quyen(any())).thenReturn(new Actor(7,"bgh",true,false,false,false,true));
        for(String hidden:List.of("NHAP","CHO_PHO_PHONG_XAC_NHAN","BI_TRA_LAI")){
            state.set(hidden);assertThatThrownBy(()->service.thucHien(principal,Quyen.READ,a->service.chiTiet(a,1))).hasMessage("NOT_FOUND");
        }
        verify(repo,never()).document(any());
    }
    @Test void coveragePublishesServerCreationEligibility(){
        var result=new ObjectMapper().valueToTree(service.thucHien(principal,Quyen.READ,a->service.tinhHinh("2026-2027")));
        assertThat(result.has("banDangXuLy")).isTrue();assertThat(result.path("duDieuKienTaoMoi").asBoolean()).isTrue();
        assertThat(result.path("coThayDoiSoVoiBanHieuLuc").asBoolean()).isTrue();assertThat(result.path("lyDoChanTaoMoi").isNull()).isTrue();
        assertThat(result.path("cacKhoa").get(0).path("coBanCapNhatMoi").isBoolean()).isTrue();
        assertThat(result.path("cacKhoa").get(0).path("coBanCapNhatMoi").asBoolean()).isFalse();
    }
    @Test void intakeMarksOnlyFacultyVersionsNewerThanTheEffectiveSnapshot(){
        when(repo.effective("2026-2027")).thenReturn(Optional.of(9L));when(repo.sources(9)).thenReturn(sources);
        var same=new ObjectMapper().valueToTree(service.thucHien(principal,Quyen.READ,a->service.tinhHinh("2026-2027")));
        assertThat(same.path("cacKhoa").get(0).path("coBanCapNhatMoi").asBoolean()).isFalse();
        when(repo.currentSources("2026-2027")).thenReturn(List.of(new NguonKhoaDTO("12","A",null,2,"DA_GUI_CHUYEN_VIEN",null,false)));
        var updated=new ObjectMapper().valueToTree(service.thucHien(principal,Quyen.READ,a->service.tinhHinh("2026-2027")));
        assertThat(updated.path("cacKhoa").get(0).path("coBanCapNhatMoi").asBoolean()).isTrue();
        assertThat(updated.path("cacKhoa").get(0).path("daGui").asBoolean()).isTrue();
        // A newly active faculty has no source in the effective snapshot; its first submission is new data.
        when(repo.sources(9)).thenReturn(List.of());
        assertThat(new ObjectMapper().valueToTree(service.thucHien(principal,Quyen.READ,a->service.tinhHinh("2026-2027")))
            .path("cacKhoa").get(0).path("coBanCapNhatMoi").asBoolean()).isTrue();
        when(repo.currentSources("2026-2027")).thenReturn(List.of());
        assertThat(new ObjectMapper().valueToTree(service.thucHien(principal,Quyen.READ,a->service.tinhHinh("2026-2027")))
            .path("cacKhoa").get(0).path("coBanCapNhatMoi").asBoolean()).isFalse();
    }
    @Test void unchangedEffectiveSourcesBlockCreatePreviewAndSubmitWithoutFileIO(){
        when(repo.effective("2026-2027")).thenReturn(Optional.of(9L));when(repo.sources(9)).thenReturn(sources);
        assertThatThrownBy(()->service.thucHien(principal,Quyen.PREPARE,a->service.tao(a,new TaoNhap("2026-2027",null,null,null)))).hasMessage("SHCN_KHONG_CO_THAY_DOI_TU_CAC_KHOA");
        assertThatThrownBy(()->service.xemTruoc(principal,1,this::cmd)).hasMessage("SHCN_KHONG_CO_THAY_DOI_TU_CAC_KHOA");
        assertThatThrownBy(()->service.trinh(principal,1,this::cmd)).hasMessage("SHCN_KHONG_CO_THAY_DOI_TU_CAC_KHOA");
        verify(repo,never()).create(any());verifyNoInteractions(files,pdf);
        var gate=service.thucHien(principal,Quyen.READ,a->service.tinhHinh("2026-2027"));assertThat(gate.duDieuKienTaoMoi()).isFalse();assertThat(gate.coThayDoiSoVoiBanHieuLuc()).isFalse();
    }
    @Test void explicitReturnedPredecessorAllowsPreviewWithUnchangedEffectiveSources(){
        when(repo.effective("2026-2027")).thenReturn(Optional.of(9L));when(repo.sources(9)).thenReturn(sources);
        var previous=mock(DanhSachPhanCongTongHop.class);when(previous.getNamHoc()).thenReturn("2026-2027");when(previous.getTrangThai()).thenReturn("BI_TRA_LAI");when(repo.lock(8)).thenReturn(Optional.of(previous));when(root.getMaDanhSachTruoc()).thenReturn(8L);
        assertThat(service.xemTruoc(principal,1,this::cmd).trangThai()).isEqualTo("NHAP");verify(files).store(any(),eq(5L),any(),any());
    }
    @Test void pendingVersionDisablesCreationEvenWhenCurrentFilteredListIsEmpty(){
        for(String pending:List.of("NHAP","CHO_PHO_PHONG_XAC_NHAN","CHO_BGH_KY")){
            when(repo.processing("2026-2027")).thenReturn(Optional.of(new BanDangXuLyDTO("8",2,pending)));
            var gate=service.thucHien(principal,Quyen.READ,a->service.tinhHinh("2026-2027"));assertThat(gate.duDieuKienTaoMoi()).isFalse();assertThat(gate.banDangXuLy().id()).isEqualTo("8");assertThat(gate.lyDoChanTaoMoi()).isEqualTo("SHCN_DA_CO_BAN_DANG_XU_LY");
        }
    }
    @Test void changedFacultySourceEnablesCreationAndIsRecheckedDuringPreview(){
        when(repo.effective("2026-2027")).thenReturn(Optional.of(9L));when(repo.sources(9)).thenReturn(List.of(new NguonKhoaDTO("7","A",null,1,"DA_THAY_THE",null,false)));
        assertThat(service.thucHien(principal,Quyen.READ,a->service.tinhHinh("2026-2027")).coThayDoiSoVoiBanHieuLuc()).isTrue();
        when(files.store(any(),eq(5L),any(),any())).thenAnswer(a->{when(repo.sources(9)).thenReturn(sources);return new ManagedFiles.Info(90,5L,"test.pdf",3,"hash",true);});
        assertThatThrownBy(()->service.xemTruoc(principal,1,this::cmd)).hasMessage("SHCN_KHONG_CO_THAY_DOI_TU_CAC_KHOA");verify(repo,never()).attachPreview(anyLong(),any(),any(),any());
    }
    @Test void fileCannotBypassRoleVisibilityEvenForTheUploader(){
        when(repo.ownsFile(90)).thenReturn(true);when(repo.fileStates(90)).thenReturn(List.of("NHAP"));when(ref.quyen(any())).thenReturn(deputy);
        assertThatThrownBy(()->new ShcnTongHopFileReadPolicy(ref,repo).canRead(90,new FoundationAccess.Identity(5,null,principal))).hasMessage("NOT_FOUND");
    }
    @Test void intakeLocksProcessingAggregateBeforeFacultyReads(){
        service.thucHien(principal,Quyen.READ,a->service.tinhHinh("2026-2027"));
        var ordered=inOrder(repo);ordered.verify(repo).processing("2026-2027");ordered.verify(repo).effective("2026-2027");ordered.verify(repo).currentSources("2026-2027");
    }
    @Test void newFacultyVersionAllowsCreateAndAutomaticallyPinsSources(){
        when(repo.nextVersion("2026-2027")).thenReturn(2);when(repo.create(any())).thenReturn(root);
        when(repo.effective("2026-2027")).thenReturn(Optional.of(9L));when(repo.sources(9)).thenReturn(List.of(new NguonKhoaDTO("7","A",null,1,"DA_THAY_THE",null,false)));
        service.thucHien(principal,Quyen.PREPARE,a->service.tao(a,new TaoNhap("2026-2027",null,null,null)));
        verify(repo).create(argThat(value->value.getPhienBan()==2&&value.getNamHoc().equals("2026-2027")));verify(repo).sync(1,sources);
    }
    @Test void returnedInheritanceAllowsCreateWithoutChangingPublishedSourceIds(){
        when(repo.nextVersion("2026-2027")).thenReturn(3);when(repo.create(any())).thenReturn(root);
        when(repo.effective("2026-2027")).thenReturn(Optional.of(9L));when(repo.sources(9)).thenReturn(sources);
        var previous=mock(DanhSachPhanCongTongHop.class);when(previous.getNamHoc()).thenReturn("2026-2027");when(previous.getTrangThai()).thenReturn("BI_TRA_LAI");when(repo.lock(8)).thenReturn(Optional.of(previous));
        service.thucHien(principal,Quyen.PREPARE,a->service.tao(a,new TaoNhap("2026-2027",null,8L,"Rà soát")));
        verify(repo).create(argThat(value->value.getMaDanhSachTruoc().equals(8L)));verify(repo).sync(1,sources);
    }
}

