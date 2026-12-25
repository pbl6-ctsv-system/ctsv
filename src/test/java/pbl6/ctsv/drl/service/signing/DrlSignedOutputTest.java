package pbl6.ctsv.drl.service.signing;

import java.io.ByteArrayOutputStream;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.ca.CaPdfSignatureVerifierTest;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.signing.DrlSigningFlowRepository.Step;
import pbl6.ctsv.drl.service.signing.DrlSigningPort.Certificate;
import pbl6.ctsv.drl.service.signing.DrlSigningPort.Request;
import pbl6.ctsv.drl.service.signing.DrlSigningPort.SignedPdf;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shared.ca.CaProviderDtos.DetailedReceipt;
import pbl6.ctsv.shared.ca.CaProviderDtos.Receipt;
import pbl6.ctsv.shared.documents.ManagedDocuments.Slot;
import pbl6.ctsv.shared.files.ManagedFiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class DrlSignedOutputTest {
    private final ManagedFiles files = mock(ManagedFiles.class);
    private final DrlSigningPort provider = mock(DrlSigningPort.class, CALLS_REAL_METHODS);
    private final UUID operation = UUID.randomUUID();
    private final DrlSignedOutput output = new DrlSignedOutput(files, provider);
    private byte[] input;
    private byte[] signed;
    private Step step;
    private ManagedFiles.Info stored;

    @BeforeEach
    void prepare() throws Exception {
        try (var document = new PDDocument(); var buffer = new ByteArrayOutputStream()) {
            document.addPage(new PDPage());
            document.save(buffer);
            input = buffer.toByteArray();
        }
        signed = CaPdfSignatureVerifierTest.signed(input, 71);
        var cert = new Certificate(UUID.randomUUID(), UUID.randomUUID(), "47", "Test", "test@example.test",
                java.time.Instant.EPOCH, java.time.Instant.MAX);
        var slot = new Slot(7, 1, "gvcn", 51L, 20L, 1, 20d, 20d, 100d, 40d, "prepared");
        var request = new Request(3, operation, "SIGN", UUID.randomUUID(), 51, cert.email(), cert, slot,
                CaPdfPreflight.sha256(input), OffsetDateTime.now(), null, null);
        var raw = new Receipt(UUID.randomUUID(), request.documentId(), cert.id(), cert.serial(), cert.email(),
                cert.name(), request.inputSha256(), CaPdfPreflight.sha256(signed), request.startedAt().toInstant(), "valid");
        var detail = new DetailedReceipt(raw, cert.owner(), new CaPdfPreflight.Box(1, 20, 20, 100, 40), "CTSV");
        var receipt = new SignedPdf(request.documentId(), raw.id(), cert,
                request.inputSha256(), raw.signedPdfHash(), "PENDING", "NOT_VERIFIED", detail);
        step = new Step(3, new byte[8], "PENDING_SAVE", "SAVE", request.documentId(), request, 4, "list.pdf", receipt);
        stored = new ManagedFiles.Info(12, 51L, "list.pdf", signed.length, receipt.outputSha256(), true);
    }

    @Test
    void committedOutputIsReadBackWithoutAnotherCaDownloadOrUpload() {
        when(files.committed(operation, 51, stored.sha256())).thenReturn(Optional.of(stored));
        when(files.operation("module:drl", operation, 51)).thenReturn(new ManagedFiles.Operation(operation, "ready", stored));
        when(files.read(12)).thenReturn(new ManagedFiles.Pdf(12, stored.name(), stored.sha256(), signed));
        var result = output.save(step, input, () -> { throw new AssertionError("Unexpected CA download"); });
        assertThat(result.id()).isEqualTo(12);
        verify(provider).verify(step.request(), step.receipt());
        verify(provider).verifyOutput(step.request(), step.receipt(), input, signed);
        verifyNoMoreInteractions(provider);
        verify(files).read(12);
    }

    @Test
    void committedFileWithCorruptedContentCannotBeReplacedByAnotherDownload() {
        when(files.committed(operation, 51, stored.sha256())).thenReturn(Optional.of(stored));
        when(files.operation("module:drl", operation, 51)).thenReturn(new ManagedFiles.Operation(operation, "ready", stored));
        when(files.read(12)).thenReturn(new ManagedFiles.Pdf(12, stored.name(), stored.sha256(), input));
        assertThatThrownBy(() -> output.save(step, input, () -> { throw new AssertionError("Unexpected CA download"); }))
                .isInstanceOfSatisfying(DrlProblem.class, problem ->
                        assertThat(problem.errorCode()).isEqualTo("DRL_SIGNING_INTEGRITY_CONFLICT"));
    }

    @Test
    void newDownloadIsCountedAndStoredByTheSigningOperation() {
        var count = new AtomicInteger();
        Runnable beforeGet = count::incrementAndGet;
        when(provider.download(step.request(), step.receipt(), input, beforeGet)).thenAnswer(call -> {
            call.getArgument(3, Runnable.class).run();
            return signed;
        });
        when(files.store("module:drl", operation, 51, signed, "list.pdf")).thenReturn(stored);
        var result = output.save(step, input, beforeGet);
        assertThat(result.id()).isEqualTo(12);
        assertThat(count.get()).isEqualTo(1);
        verify(provider).verifyOutput(step.request(), step.receipt(), input, signed);
    }
}
