package pbl6.ctsv.drl.service.signing;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.UUID;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.shared.ca.CaDutClient;
import pbl6.ctsv.shared.ca.CaFailure;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shared.ca.CaProviderDtos.DetailedReceipt;
import pbl6.ctsv.shared.ca.CaSignedPdf;

/** A single authorized DRL operation. The caller commits the intent before a POST. */
public final class CaDutDrlSigningAdapter implements DrlSigningPort {
    private static final Duration CLOCK_SKEW = Duration.ofMinutes(5);
    private final CaDutClient client;
    private final Clock clock;
    private final DrlCaCheckpoint checkpoints;

    public CaDutDrlSigningAdapter(CaDutClient client, Path directory, Clock clock) {
        this.client = client;
        this.clock = clock;
        this.checkpoints = new DrlCaCheckpoint(directory);
    }

    @Override public boolean enabled() { return client != null; }

    private CaDutClient ca() {
        if (!enabled()) throw new CaFailure("CA_DISABLED");
        return client;
    }

    @Override public Certificate certificate(UserIdentity actor, String email) {
        var signer = DrlSigner.certificate(email, ca().certificates(email), clock.instant());
        var cert = signer.certificate();
        return new Certificate(cert.id(), cert.user(), cert.serialNumber(), signer.name(), signer.email(),
                cert.validFrom(), cert.validTo());
    }

    @Override public UUID category(String code) {
        var matches = ca().categories().stream().filter(row -> row.code().equals(code)).toList();
        if (matches.size() != 1) throw new CaFailure("CA_CATEGORY_INVALID");
        return matches.getFirst().id();
    }

    @Override public void checkCurrent(UUID documentId, String inputSha256) {
        if (!CaPdfPreflight.sha256(ca().download(documentId)).equals(inputSha256))
            throw new CaFailure("CA_REVISION_MISMATCH");
    }

    private static CaPdfPreflight.Box box(Request request) {
        var slot = request.slot();
        if (!DrlSignedOutput.hasBox(slot)) throw new CaFailure("PDF_GEOMETRY_INVALID");
        return new CaPdfPreflight.Box(slot.page(), slot.x(), slot.y(), slot.width(), slot.height());
    }

    private void prepare(Request request, String phase, byte[] input) {
        if (!phase.equals(request.phase()) || "SIGN".equals(phase) != (request.documentId() != null)
                || !request.email().equals(request.certificate().email())
                || !CaPdfPreflight.sha256(input).equals(request.inputSha256()))
            throw new CaFailure("CA_BINDING_INVALID");
        checkpoints.requireUnused(request);
    }

    @Override public UUID upload(Request request, byte[] input) {
        prepare(request, "UPLOAD", input);
        var uploaded = ca().upload(CaPdfPreflight.inspect(input, box(request)), request.title(), request.categoryId());
        checkpoints.save(request, uploaded, null, clock.instant());
        return uploaded.id();
    }

    @Override public SignedPdf sign(Request request, byte[] input, UserIdentity actor) {
        prepare(request, "SIGN", input);
        if (actor.userId() != request.actorId()) throw new CaFailure("CA_BINDING_INVALID");
        var cert = request.certificate();
        var detail = ca().signDetailed(request.documentId(), cert.id(), request.email(), cert.name(), box(request));
        var signed = checked(request, detail);
        checkpoints.save(request, null, detail, detail.receipt().signedAt());
        return signed;
    }

    private SignedPdf checked(Request request, DetailedReceipt detail) {
        var cert = request.certificate();
        CaSignedPdf.verifyReceipt(detail, request.documentId(), cert.id(), cert.owner(), cert.serial(),
                request.email(), cert.name(), box(request), request.inputSha256());
        var receipt = detail.receipt();
        if (receipt.signedAt().isBefore(cert.validFrom()) || !receipt.signedAt().isBefore(cert.validTo())
                || receipt.signedAt().isBefore(request.startedAt().toInstant().minus(CLOCK_SKEW))
                || receipt.signedAt().isAfter(clock.instant().plus(CLOCK_SKEW)))
            throw new CaFailure("CA_RECEIPT_MISMATCH", 201, true);
        return new SignedPdf(receipt.document(), receipt.id(), cert, receipt.documentHash(),
                receipt.signedPdfHash(), "PENDING", "NOT_VERIFIED", detail);
    }

    @Override public void verify(Request request, SignedPdf receipt) {
        var actual = checked(request, receipt.detail());
        if (!actual.signatureId().equals(receipt.signatureId()) || !actual.documentId().equals(receipt.documentId())
                || !actual.certificate().equals(receipt.certificate()) || !actual.inputSha256().equals(receipt.inputSha256())
                || !actual.outputSha256().equals(receipt.outputSha256()))
            throw new CaFailure("CA_RECEIPT_MISMATCH", 201, true);
    }

    @Override public byte[] download(Request request, SignedPdf receipt, byte[] input, Runnable beforeGet) {
        verify(request, receipt);
        if (!CaPdfPreflight.sha256(input).equals(request.inputSha256())) throw new CaFailure("CA_REVISION_MISMATCH");
        return ca().download(request.documentId(), beforeGet);
    }

    @Override public String recoveryStatus(Request request) {
        if (!"SIGN".equals(request.phase()) || request.documentId() == null) return null;
        try {
            ca().recover(request.documentId());
            return "SUMMARY_ONLY";
        } catch (CaFailure unavailable) {
            return "UNAVAILABLE";
        }
    }

    @Override public Evidence evidence(Request request) {
        var saved = checkpoints.read(request);
        if (saved == null) return null;
        var entry = saved.entry();
        var at = entry.at().atOffset(ZoneOffset.UTC);
        var upload = entry.upload();
        if ("UPLOAD".equals(request.phase()) && upload != null && entry.signature() == null
                && upload.id() != null && !upload.signed() && request.inputSha256().equals(upload.fileHash())
                && upload.category().equals(request.categoryId()))
            return new Evidence(saved.reference(), upload.id(), null, null, at);
        if ("SIGN".equals(request.phase()) && upload == null && entry.signature() != null) {
            try {
                var signed = checked(request, entry.signature());
                if (entry.at().equals(signed.detail().receipt().signedAt()))
                    return new Evidence(saved.reference(), null, signed, null, at);
            } catch (CaFailure invalid) {
                return null;
            }
        }
        return null;
    }

    @Override public void checkpointCommitted(Request request) {
        checkpoints.committed(request);
    }
}
