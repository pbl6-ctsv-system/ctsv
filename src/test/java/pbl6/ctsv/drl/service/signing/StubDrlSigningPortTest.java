package pbl6.ctsv.drl.service.signing;

import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pbl6.ctsv.drl.service.signing.DrlSigningPort.Request;
import pbl6.ctsv.drl.service.signing.StubDrlSigningPort.Scenario;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.shared.ca.CaFailure;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shared.documents.ManagedDocuments.Slot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StubDrlSigningPortTest {
    private static final UserIdentity ACTOR = new UserIdentity(41, null, 51L);
    private static final Slot SLOT = new Slot(7, 1, "lt", null, 51L, 1, 20d, 20d, 100d, 40d, "prepared");

    @Test
    void lostSignNeedsAnActualProviderRecordAndSurvivesRestart(@TempDir Path root) throws Exception {
        var port = new StubDrlSigningPort(Scenario.SIGN_LOST, root);
        byte[] input = pdf();
        var request = request(port, input, "SIGN");
        String reference = StubDrlSigningPort.reference(request.correlation());
        assertThat(port.evidence(request, reference)).isNull();
        assertThatThrownBy(() -> port.sign(request, input, ACTOR)).isInstanceOf(IllegalStateException.class);

        var reopened = new StubDrlSigningPort(root);
        assertThat(reopened.evidence(request, "arbitrary")).isNull();
        var other = request(reopened, input, "SIGN");
        assertThat(reopened.evidence(other, reference)).isNull();
        var evidence = reopened.evidence(request, reference);
        assertThat(evidence.confirmedBy()).isNull();
        assertThat(evidence.receipt().documentId()).isEqualTo(request.documentId());
        assertThat(reopened.download(request, evidence.receipt(), input)).isEqualTo(input);
        assertThatThrownBy(() -> reopened.verify(other, evidence.receipt())).isInstanceOf(IllegalArgumentException.class);
        var changed = new Request(request.attemptId() + 1, request.correlation(), "SIGN", request.documentId(),
                request.actorId(), request.email(), request.certificate(), SLOT, request.inputSha256(), request.startedAt(), null, null);
        assertThat(reopened.evidence(changed, reference)).isNull();
        assertThatThrownBy(() -> reopened.verify(changed, evidence.receipt())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void confirmedNonExecutionCannotBeConvertedIntoALateSignature(@TempDir Path root) throws Exception {
        var port = new StubDrlSigningPort(Scenario.SIGN_NOT_EXECUTED, root);
        byte[] input = pdf();
        var request = request(port, input, "SIGN");
        String reference = StubDrlSigningPort.reference(request.correlation());
        assertThatThrownBy(() -> port.sign(request, input, ACTOR)).isInstanceOf(IllegalStateException.class);
        var reopened = new StubDrlSigningPort(root);
        assertThatThrownBy(() -> reopened.sign(request, input, ACTOR)).isInstanceOf(IllegalStateException.class);
        var evidence = reopened.evidence(request, reference);
        assertThat(evidence.confirmedBy()).isNotBlank();
        assertThat(evidence.receipt()).isNull();
        assertThat(evidence.documentId()).isNull();
    }

    @Test
    void uploadProofBelongsToTheSpecificCallEvenWithIdenticalBytes(@TempDir Path root) throws Exception {
        var port = new StubDrlSigningPort(Scenario.UPLOAD_LOST, root);
        byte[] input = pdf();
        var request = request(port, input, "UPLOAD");
        assertThatThrownBy(() -> port.upload(request, input)).isInstanceOf(IllegalStateException.class);
        var reopened = new StubDrlSigningPort(root);
        String reference = StubDrlSigningPort.reference(request.correlation());
        assertThat(reopened.evidence(request, reference).documentId()).isNotNull();
        assertThat(reopened.evidence(request(reopened, input, "UPLOAD"), reference)).isNull();
    }

    private static Request request(DrlSigningPort port, byte[] input, String phase) {
        return request(port, phase, SLOT, CaPdfPreflight.sha256(input));
    }

    private static Request request(DrlSigningPort port, String phase, Slot slot, String hash) {
        String email = "staff@example.test";
        return new Request(42, UUID.randomUUID(), phase, phase.equals("UPLOAD") ? null : UUID.randomUUID(),
                ACTOR.userId(), email, port.certificate(ACTOR, email), slot, hash,
                OffsetDateTime.parse("2026-12-23T08:11:00Z"), null, null);
    }

    private static byte[] pdf() throws Exception {
        try (var document = new PDDocument(); var output = new ByteArrayOutputStream()) {
            document.addPage(new PDPage());
            document.save(output);
            return output.toByteArray();
        }
    }

    @Test
    void preservesPdfAndMarksTheProviderAsSimulated(@TempDir Path root) throws Exception {
        byte[] input = pdf();
        var port = new StubDrlSigningPort(root);
        var request = request(port, input, "SIGN");
        var signed = port.sign(request, input, ACTOR);
        var downloaded = port.download(request, signed, input);
        assertThat(downloaded).isEqualTo(input);
        assertThat(signed.inputSha256()).isEqualTo(CaPdfPreflight.sha256(input));
        assertThat(signed.outputSha256()).hasSize(64).isEqualTo(signed.inputSha256());
        assertThat(signed.signatureCheck()).isEqualTo("SIMULATED");
        assertThat(signed.trustStatus()).isEqualTo("NOT_VERIFIED");
        assertThat(signed.certificate()).isEqualTo(request.certificate());
        assertThat(CaPdfPreflight.inspect(downloaded, signed.detail().box()).pages()).isOne();

        var next = request(port, input, "SIGN");
        var repeated = port.sign(next, input, ACTOR);
        assertThat(port.download(next, repeated, input)).isEqualTo(downloaded);
    }

    @Test
    void rejectsABoxOutsideTheInputPdf(@TempDir Path root) throws Exception {
        var input = pdf();
        var port = new StubDrlSigningPort(root);
        var slot = new Slot(7, 1, "lt", null, 51L, 1, -1d, 20d, 100d, 40d, "prepared");
        var invalid = request(port, "SIGN", slot, CaPdfPreflight.sha256(input));
        assertThatThrownBy(() -> port.sign(invalid, input, ACTOR)).isInstanceOf(CaFailure.class);
    }

    @Test
    void rejectsAHashThatDoesNotDescribeTheInputPdf(@TempDir Path root) throws Exception {
        var input = pdf();
        var port = new StubDrlSigningPort(root);
        var invalid = request(port, "SIGN", SLOT, "0".repeat(64));
        assertThatThrownBy(() -> port.sign(invalid, input, ACTOR))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("hash");
    }
}
