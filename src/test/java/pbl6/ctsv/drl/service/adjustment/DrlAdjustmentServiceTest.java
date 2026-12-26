package pbl6.ctsv.drl.service.adjustment;

import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.util.Map;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.dto.adjustment.DrlAdjustmentResponse.Entry;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Detail;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Rating;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.adjustment.DrlAdjustmentRepository;
import pbl6.ctsv.drl.repository.adjustment.DrlAdjustmentRepository.ScoreRow;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository.Classroom;
import pbl6.ctsv.drl.repository.form.DrlFormRepository;
import pbl6.ctsv.drl.repository.review.DrlReviewRepository;
import pbl6.ctsv.drl.service.adjustment.DrlAdjustmentService.Command;
import pbl6.ctsv.drl.service.adjustment.DrlAdjustmentService.Target;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.shared.files.ManagedFiles;
import pbl6.ctsv.shared.files.PrivateFileStorage;
import pbl6.ctsv.shared.ca.CaPdfPreflight;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;

class DrlAdjustmentServiceTest {
    private final FoundationAuthzPort authz = mock(FoundationAuthzPort.class);
    private final PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
    private final DrlAdjustmentRepository store = mock(DrlAdjustmentRepository.class);
    private final DrlReviewRepository reviews = mock(DrlReviewRepository.class);
    private final DrlClassRepository classes = mock(DrlClassRepository.class);
    private final DrlFormRepository forms = mock(DrlFormRepository.class);
    private final ManagedFiles files = mock(ManagedFiles.class);
    private final DrlAdjustmentService service = new DrlAdjustmentService(
            store, reviews, classes, forms, authz, null, files, manager);

    @Test
    void approvalRevocationStillRequestsReloadWhenAdjustmentAndReviewAreOutsideRole() {
        var denied = AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED);
        when(authz.checkManagement(11, DRL, "drl.record.adjust")).thenReturn(denied);
        when(authz.checkManagement(11, DRL, "drl.record.review")).thenReturn(denied);
        when(authz.checkManagement(11, DRL, "drl.round.approve"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED));

        assertThatThrownBy(() -> service.requirePermission(11, false))
                .isInstanceOfSatisfying(DrlProblem.class, problem -> {
                    assertThat(problem.status().value()).isEqualTo(403);
                    assertThat(problem.errorCode()).isEqualTo("PERMISSION_REVOKED_OR_CHANGED");
                    assertThat(problem.authzAction()).isEqualTo("RELOAD_CAPABILITIES");
                });
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void revocationDuringFileBindingOrRevisionUpdateRejectsTheCommand(boolean duringFileBinding) {
        var revoked = new AtomicBoolean();
        when(authz.checkManagement(11, DRL, "drl.record.adjust")).thenAnswer(call -> revoked.get()
                ? AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED) : AuthorizationDecision.allow());
        var transaction = mock(TransactionStatus.class);
        when(manager.getTransaction(any())).thenReturn(transaction);
        openClassWithLockedBallot();
        when(files.forBinding("module:drl", 9)).thenAnswer(call -> {
            revoked.set(duringFileBinding);
            return new ManagedFiles.Scoped(new ManagedFiles.Info(9, 11L, "request.pdf", 100, "a".repeat(64), true),
                    "module:drl", false);
        });
        when(store.append(eq(1L), any())).thenAnswer(call -> {
            revoked.set(true);
            return new Entry("8", "3", 1, "40.0", "55.0", "Kém", "Trung bình", "Lý do",
                    "9", "11", "2026-12-01T00:00:00Z", List.of("downloadPdf"));
        });

        var command = new Command("55", "Lý do", 9, false, UUID.randomUUID());
        assertThatThrownBy(() -> service.save(11, new Target(1, 2, 3), command))
                .isInstanceOfSatisfying(DrlProblem.class, problem -> {
                    assertThat(problem.status().value()).isEqualTo(403);
                    assertThat(problem.errorCode()).isEqualTo("PERMISSION_REVOKED_OR_CHANGED");
                });
        if (duringFileBinding) {
            verify(store, never()).append(eq(1L), any());
        }
        verify(manager).rollback(transaction);
    }

    @Test
    void firstProposalUploadReturnsTheNewFileWithoutReplay() {
        var key = UUID.randomUUID();
        var pdf = new byte[]{'%', 'P', 'D', 'F'};
        var file = new ManagedFiles.Info(9, 11L, "request.pdf", pdf.length, CaPdfPreflight.sha256(pdf), true);
        when(authz.checkManagement(11, DRL, "drl.record.adjust")).thenReturn(AuthorizationDecision.allow());
        when(manager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        openClassWithLockedBallot();
        when(files.storeWithReceipt("module:drl", key, 11, pdf, file.name()))
                .thenReturn(new ManagedFiles.Uploaded(file, false));

        var receipt = service.upload(11, 1, 2, key, () -> new DrlAdjustmentService.PdfInput(file.name(), pdf));
        assertThat(receipt.file().supportingFileId()).isEqualTo("9");
        assertThat(receipt.replayed()).isFalse();
    }

    @Test
    void proposalCommittedByAnotherRequestBeforeTheLedgerLockIsReportedAsReplay() throws Exception {
        var key = UUID.randomUUID();
        byte[] pdf;
        try (var document = new PDDocument(); var bytes = new ByteArrayOutputStream()) {
            document.addPage(new PDPage());
            document.save(bytes);
            pdf = bytes.toByteArray();
        }
        var hash = CaPdfPreflight.sha256(pdf);
        when(authz.checkManagement(11, DRL, "drl.record.adjust")).thenReturn(AuthorizationDecision.allow());
        when(manager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        openClassWithLockedBallot();
        var jdbc = mock(JdbcTemplate.class);
        var remote = mock(PrivateFileStorage.class);
        when(remote.cloud()).thenReturn("test");
        when(remote.publicId(anyString())).thenReturn("key");
        var beans = new StaticListableBeanFactory();
        beans.addBean("storage", remote);
        var storage = spy(new ManagedFiles(jdbc, beans.getBeanProvider(PrivateFileStorage.class), manager));
        // The unlocked lookup sees no row. The first writer commits before the locked lookup.
        when(jdbc.queryForObject(anyString(), eq(Integer.class), anyString())).thenReturn(0);
        when(jdbc.queryForList(anyString(), eq(key.toString()))).thenReturn(List.of(Map.of(
                "owner", 11L, "cloud", "test", "objectKey", "key", "size", pdf.length,
                "hash", hash, "kind", "document", "fileId", 9L)));
        when(jdbc.queryForObject(anyString(), eq(String.class), eq(9L))).thenReturn("module:drl");
        doReturn(new ManagedFiles.Info(9, 11L, "request.pdf", pdf.length, hash, true)).when(storage).describe(9);
        var upload = new DrlAdjustmentService(store, reviews, classes, forms, authz, null, storage, manager);
        var receipt = upload.upload(11, 1, 2, key, () -> new DrlAdjustmentService.PdfInput("request.pdf", pdf));
        assertThat(receipt.file().supportingFileId()).isEqualTo("9");
        assertThat(receipt.replayed()).isTrue();
        verify(remote, never()).upload(anyString(), any(), eq((long) pdf.length));
    }

    private void openClassWithLockedBallot() {
        when(classes.find(2)).thenReturn(Optional.of(new Classroom(2, 4, 1, 5, 6, 7, 8, null, null,
                "RL", "Đợt", RoundStatus.OPEN, null, null, null, null, Instant.EPOCH, true, Instant.EPOCH)));
        when(reviews.require(1, 2)).thenReturn(new DrlReviewRepository.Row(2, 5, true, "2026-11-30T00:00:00Z", null, null, 7, 8));
        when(store.require(2, 3)).thenReturn(new ScoreRow(3, 10, "40.0", "LT_CHAM", "Kém", null, "40.0", "Kém", false));
        when(forms.load(8)).thenReturn(new Detail("8", "RL", 1, null, null, "Test", "100.0", null,
                List.of(), List.of(new Rating("0.0", "Kém"), new Rating("50.0", "Trung bình"))));
    }
}
