package pbl6.ctsv.shcn.phancongtonghop;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.time.*;
import java.util.*;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.pdfbox.pdmodel.*;
import org.junit.jupiter.api.*;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shared.files.ManagedFiles;
import pbl6.ctsv.shcn.phancongtonghop.entity.DanhSachPhanCongTongHop;
import pbl6.ctsv.shcn.phancongtonghop.pdf.PhanCongTongHopPdfGenerator;
import pbl6.ctsv.shcn.phancongtonghop.reference.PhanCongTongHopReferencePort;
import pbl6.ctsv.shcn.phancongtonghop.reference.PhanCongTongHopReferencePort.Actor;
import pbl6.ctsv.shcn.phancongtonghop.repository.PhanCongTongHopRepository;
import pbl6.ctsv.shcn.phancongtonghop.repository.PhanCongTongHopRepository.Document;
import pbl6.ctsv.shcn.phancongtonghop.service.PhanCongTongHopService;
import pbl6.ctsv.shcn.phancongtonghop.signing.*;
import pbl6.ctsv.shcn.phancongtonghop.signing.BghSigningRepository.*;
import pbl6.ctsv.shcn.phancongtonghop.validation.PhanCongTongHopRequests.*;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningOptions;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** BGH-SVC: real orchestration/transactions/PDF preflight; SQL, IAM and storage are doubles. */
class BghSigningServiceTest {
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-03T02:00:00Z"), ZoneOffset.UTC);
    static final UUID CATEGORY = UUID.fromString("8ca7cfbc-5a41-40da-9e4e-cbe0555f67d0");
    static final CaPdfPreflight.Box BOX = new CaPdfPreflight.Box(1, 20, 30, 200, 60);
    final AuthAccess.Principal principal = new AuthAccess.Principal("synthetic", UUID.randomUUID(), 0);
    final Actor bgh = new Actor(7, principal.accountId().toString(), true, false, false, false, true);
    final FoundationAccess identities = mock(FoundationAccess.class);
    final PhanCongTongHopReferencePort ref = mock(PhanCongTongHopReferencePort.class,CALLS_REAL_METHODS);
    final PhanCongTongHopRepository roots = mock(PhanCongTongHopRepository.class);
    final BghSigningRepository repo = mock(BghSigningRepository.class);
    final ManagedFiles files = mock(ManagedFiles.class);
    final DanhSachPhanCongTongHop root = mock(DanhSachPhanCongTongHop.class);
    final PhanCongTongHopWorkflowTest.MemoryTransactions manager = new PhanCongTongHopWorkflowTest.MemoryTransactions();
    final List<Long> triggered = new ArrayList<>();
    final AtomicReference<String> state = new AtomicReference<>("CHO_BGH_KY");
    final AtomicReference<RequestRow> request = new AtomicReference<>();
    final AtomicReference<StepRow> step = new AtomicReference<>();
    final MockEnvironment env = new MockEnvironment().withProperty("ctsv.shcn.signing.enabled", "true")
        .withProperty("ctsv.shcn.signing.mode", "TEST").withProperty("ctsv.shcn.signing.provider-id", "8")
        .withProperty("ctsv.shcn.signing.category-id", CATEGORY.toString()).withProperty("ctsv.shcn.signing.test-signer-email", "staff.c@dut.udn.vn");
    byte[] bytes;
    String hash;
    PhanCongTongHopService business;
    BghSigningService service;

    static byte[] pdf() throws Exception {
        try (var doc = new PDDocument(); var out = new ByteArrayOutputStream()) {
            doc.addPage(new PDPage()); doc.save(out); return out.toByteArray();
        }
    }
    RequestRow request(String status, UUID external, String error) { return new RequestRow(30, 21, 8, "TEST", external, CATEGORY, status, error); }
    StepRow step(String status) { return new StepRow(40, 7L, "Lãnh đạo mẫu", "staff.c@dut.udn.vn", null, null, BOX, status); }
    KySo signCommand() { return new KySo(new byte[8], BOX); }
    @Test void bghDossierCannotRevealVersionsBeforeBghStage(){
        for(String hidden:List.of("NHAP","CHO_PHO_PHONG_XAC_NHAN","BI_TRA_LAI")){
            state.set(hidden);assertThatThrownBy(()->service.hoSo(principal,()->1L)).hasMessage("NOT_FOUND");
        }
        verifyNoInteractions(files);verify(repo,never()).history(anyLong());
    }
    DoiSoat reconcileCommand() { return new DoiSoat(new byte[8], "Đối soát lỗi lưu PDF"); }
    BghSigningService newService(java.util.function.LongConsumer trigger) { return new BghSigningService(business, roots, repo, ref, new PhanCongSigningOptions(env), files, trigger, () -> true); }
    @BeforeEach void setup() throws Exception {
        bytes = pdf(); hash = CaPdfPreflight.sha256(bytes);
        var identity = new FoundationAccess.Identity(7, null, principal);
        when(identities.identify(principal, true)).thenReturn(identity); when(identities.identify(principal, false)).thenReturn(identity);
        when(ref.quyen(identity)).thenReturn(bgh);
        when(ref.nguoiDung(7)).thenReturn(Optional.of(new PhanCongSigningOptions.SignerProfile("Lãnh đạo mẫu", "bgh@example.test")));
        when(root.getId()).thenReturn(1L); when(root.getNamHoc()).thenReturn("2026-2027"); when(root.getPhienBanGhi()).thenReturn(new byte[8]);
        when(root.getTrangThai()).thenAnswer(a -> state.get()); when(root.getMaHoSoTaiLieu()).thenReturn(UUID.randomUUID().toString());
        when(roots.lock(1)).thenReturn(Optional.of(root)); when(roots.document(root)).thenReturn(Optional.of(new Document(20, 21, 90L, "dataset")));
        when(repo.docVersion(21)).thenReturn(new DocVersionRow(21, "Danh sách GVCN", 90, hash));
        request.set(request("prepared", null, null)); step.set(step("waiting"));
        when(repo.requestByVersion(21)).thenAnswer(a -> Optional.of(request.get())); when(repo.lockRequest(30)).thenAnswer(a -> request.get());
        when(repo.singleStep(30)).thenAnswer(a -> step.get()); when(repo.latestWork(30)).thenReturn(Optional.empty());
        when(repo.verifiedOutput(30)).thenReturn(Optional.empty()); when(repo.history(1)).thenReturn(List.of());
        when(files.describe(90)).thenAnswer(a -> { outside(); return new ManagedFiles.Info(90, 5L, "tong-hop.pdf", bytes.length, hash, true); });
        when(files.read(90)).thenAnswer(a -> { outside(); return new ManagedFiles.Pdf(90, "tong-hop.pdf", hash, bytes); });
        doAnswer(a -> { request.set(request("queued", null, null)); step.set(step("queued")); return null; }).when(repo)
            .enqueue(eq(1L), any(), eq(30L), eq(40L), eq(7L), any(), any(), eq(principal), eq(90L), eq(hash));
        business = new PhanCongTongHopService(manager, identities, ref, roots, files, mock(PhanCongTongHopPdfGenerator.class), CLOCK, new ObjectMapper());
        service = newService(id -> { outside(); triggered.add(id); });
    }
    static void outside() { assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse(); }
    @Test void confirmsConsentAndQueuesOnlyAfterTwoAuthorizedTransactions() {
        var result = service.kySo(principal, () -> 1L, this::signCommand);
        assertThat(result.yeuCauKy().status()).isEqualTo("queued"); assertThat(result.yeuCauKy().mode()).isEqualTo("TEST");
        assertThat(result.yeuCauKy().canSign()).isFalse(); assertThat(result.tepGoc().sha256()).isEqualTo(hash);
        assertThat(triggered).containsExactly(30L); assertThat(manager.committed).isEqualTo(2);
        verify(roots).audit(7, "SHCN_TONG_HOP_BGH_SIGN_CONFIRM", 1, null); verify(identities, times(2)).identify(principal, true);
    }
    @Test void cropBoxOverflowFailsBeforeEnqueueOrTrigger() {
        assertThatThrownBy(() -> service.kySo(principal, () -> 1L, () -> new KySo(new byte[8], new CaPdfPreflight.Box(1, 600, 10, 200, 60))))
            .hasMessage("VALIDATION_ERROR");
        verify(repo, never()).enqueue(anyLong(), any(), anyLong(), anyLong(), anyLong(), any(), any(), any(), anyLong(), any());
        assertThat(triggered).isEmpty();
    }
    @Test void permissionIsCheckedBeforeParsingOrObjectLookup() {
        when(ref.quyen(any())).thenReturn(new Actor(5, "cv", true, true, true, false, false));
        assertThatThrownBy(() -> service.kySo(principal, () -> 999L, () -> { throw new AssertionError("must not parse"); })).hasMessage("PERMISSION_DENIED");
        assertThatThrownBy(() -> service.doiSoat(principal, () -> 999L, () -> { throw new AssertionError("must not parse"); })).hasMessage("PERMISSION_DENIED");
        verifyNoInteractions(roots, repo, files);
    }
    @Test void staleVersionDoesNotDownload() {
        when(root.getPhienBanGhi()).thenReturn(new byte[]{1,0,0,0,0,0,0,0});
        assertThatThrownBy(() -> service.kySo(principal, () -> 1L, this::signCommand)).hasMessage("VERSION_CONFLICT"); verifyNoInteractions(files);
    }
    @Test void revokedGrantDuringPreflightPreventsConsent() {
        when(files.read(90)).thenAnswer(a -> { when(ref.quyen(any())).thenReturn(new Actor(7, "bgh", true, false, false, false, false)); return new ManagedFiles.Pdf(90, "x.pdf", hash, bytes); });
        assertThatThrownBy(() -> service.kySo(principal, () -> 1L, this::signCommand)).hasMessage("PERMISSION_DENIED"); assertThat(triggered).isEmpty();
    }
    @Test void changedOriginalHashDuringPreflightPreventsConsent() {
        when(files.read(90)).thenAnswer(a -> { when(repo.docVersion(21)).thenReturn(new DocVersionRow(21, "Danh sách GVCN", 90, "0".repeat(64))); return new ManagedFiles.Pdf(90, "x.pdf", hash, bytes); });
        assertThatThrownBy(() -> service.kySo(principal, () -> 1L, this::signCommand)).hasMessage("VERSION_CONFLICT"); assertThat(triggered).isEmpty();
    }
    @Test void missingCaConfigurationReturns503WithoutDownloading() {
        env.setProperty("ctsv.shcn.signing.enabled", "false");
        assertThatThrownBy(() -> service.kySo(principal, () -> 1L, this::signCommand)).hasMessage("SIGNING_CONFIGURATION_REQUIRED"); verifyNoInteractions(files);
    }
    @Test void configuredModeCannotDriftFromPreparedRequest() {
        env.setProperty("ctsv.shcn.signing.mode", "PRODUCTION");
        assertThatThrownBy(() -> service.kySo(principal, () -> 1L, this::signCommand)).hasMessage("SIGNING_CONFIGURATION_REQUIRED"); assertThat(triggered).isEmpty();
    }
    @Test void productionConsentUsesActualBghEmailRatherThanTestAlias() {
        env.setProperty("ctsv.shcn.signing.mode", "PRODUCTION");
        request.set(new RequestRow(30,21,8,"PRODUCTION",null,CATEGORY,"prepared",null));
        service.kySo(principal,()->1L,this::signCommand);
        verify(repo).enqueue(eq(1L),any(),eq(30L),eq(40L),eq(7L),argThat(p->p.mode().equals("PRODUCTION")&&p.signerEmail().equals("bgh@example.test")),eq(BOX),eq(principal),eq(90L),eq(hash));
    }
    @Test void missingSharedCaBeanReturns503EvenIfSigningOptionsExist() {
        service=new BghSigningService(business,roots,repo,ref,new PhanCongSigningOptions(env),files,triggered::add,()->false);
        assertThatThrownBy(()->service.kySo(principal,()->1L,this::signCommand)).hasMessage("SIGNING_CONFIGURATION_REQUIRED");
        verifyNoInteractions(files);assertThat(triggered).isEmpty();
    }
    @Test void queueRemainsAcceptedIfImmediateExecutorIsSaturated() {
        service = newService(id -> { throw new RejectedExecutionException("synthetic saturation"); });
        assertThat(service.kySo(principal, () -> 1L, this::signCommand).yeuCauKy().status()).isEqualTo("queued");
    }
    @Test void schoolReadersCanInspectButCannotSignOrReconcile() {
        when(ref.quyen(any())).thenReturn(new Actor(5, "cv", true, true, true, false, false));
        var result = service.hoSo(principal, () -> 1L);
        assertThat(result.yeuCauKy().canSign()).isFalse(); assertThat(result.yeuCauKy().canReconcile()).isFalse();
        assertThat(result.tepGoc().ready()).isTrue(); assertThat(triggered).isEmpty();
    }
    @Test void reconcilePreDispatchReleasesConsentWithoutStartingCa() {
        var work = work("failed", "CA_CERTIFICATE_SELECTION_REQUIRED");
        when(repo.latestWork(30)).thenReturn(Optional.of(work)); when(repo.canReconcile(work)).thenReturn(true); when(repo.safePreDispatch(work)).thenReturn(true);
        service.doiSoat(principal, () -> 1L, this::reconcileCommand);
        verify(repo).releaseForNewConsent(eq(1L), any(), eq(work)); verify(repo, never()).resumePostReceipt(anyLong(), any(), any());
        assertThat(triggered).isEmpty(); verify(roots).audit(7, "SHCN_TONG_HOP_BGH_SIGN_RECONCILE", 1, reconcileCommand().reason());
    }
    @Test void reconcileReceiptResumesOnlyExistingAttempt() {
        var work = work("storage", "STORAGE_UNAVAILABLE"); when(repo.latestWork(30)).thenReturn(Optional.of(work));
        when(repo.canReconcile(work)).thenReturn(true); when(repo.safePreDispatch(work)).thenReturn(false);
        service.doiSoat(principal, () -> 1L, this::reconcileCommand);
        verify(repo).resumePostReceipt(eq(1L), any(), eq(work)); assertThat(triggered).containsExactly(30L);
    }
    @Test void unknownWithoutReceiptCannotBeReplayed() {
        var work = work("unknown", "SIGNING_RESULT_UNKNOWN"); when(repo.latestWork(30)).thenReturn(Optional.of(work));
        assertThatThrownBy(() -> service.doiSoat(principal, () -> 1L, this::reconcileCommand)).hasMessage("RECONCILIATION_UNAVAILABLE"); assertThat(triggered).isEmpty();
    }
    @Test void differentBghUserCannotAdoptAcceptedConsent(){
        var work=work("storage","STORAGE_UNAVAILABLE");when(repo.latestWork(30)).thenReturn(Optional.of(work));when(repo.canReconcile(work)).thenReturn(true);
        when(ref.quyen(any())).thenReturn(new Actor(99,principal.accountId().toString(),true,false,false,false,true));
        assertThat(service.hoSo(principal,()->1L).yeuCauKy().canReconcile()).isFalse();
        assertThatThrownBy(()->service.doiSoat(principal,()->1L,this::reconcileCommand)).hasMessage("PERMISSION_DENIED");
        verify(repo,never()).resumePostReceipt(anyLong(),any(),any());verify(repo,never()).releaseForNewConsent(anyLong(),any(),any());
    }
    WorkRow work(String phase, String error) { return new WorkRow(50, 30, 40, UUID.randomUUID(), 90, hash, phase, "unknown".equals(phase), null, null, principal, error); }
}
