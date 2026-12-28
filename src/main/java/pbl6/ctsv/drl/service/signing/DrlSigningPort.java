package pbl6.ctsv.drl.service.signing;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.shared.ca.CaProviderDtos.DetailedReceipt;
import pbl6.ctsv.shared.ca.CaSignedPdf;
import pbl6.ctsv.shared.documents.ManagedDocuments.Slot;

/** Narrow CA boundary owned by DRL. Shared owns persistence of the evidence, this port owns the provider call. */
public interface DrlSigningPort {
    String CATEGORY_CODE = "CTSV_NOI_BO";
    record Request(long attemptId, UUID correlation, String phase, UUID documentId, long actorId, String email,
                   Certificate certificate, Slot slot, String inputSha256, OffsetDateTime startedAt,
                   UUID categoryId, String title) {}

    /** Exactly one of documentId, receipt or confirmedBy is present. */
    record Evidence(String reference, UUID documentId, SignedPdf receipt, String confirmedBy, OffsetDateTime at) {
        public Evidence {
            if (reference == null || reference.isBlank() || at == null
                    || (documentId == null ? 0 : 1) + (receipt == null ? 0 : 1)
                    + (confirmedBy == null ? 0 : 1) != 1 || (confirmedBy != null && confirmedBy.isBlank())) {
                throw new IllegalArgumentException("Ambiguous signing evidence");
            }
        }
    }
    record Certificate(UUID id, UUID owner, String serial, String name, String email, Instant validFrom, Instant validTo) {}

    record SignedPdf(UUID documentId, UUID signatureId, Certificate certificate,
                     String inputSha256, String outputSha256, String signatureCheck, String trustStatus,
                     DetailedReceipt detail) {}

    boolean enabled();

    Certificate certificate(UserIdentity actor, String email);

    UUID category(String code);

    void checkCurrent(UUID documentId, String inputSha256);

    UUID upload(Request request, byte[] input);

    SignedPdf sign(Request request, byte[] input, UserIdentity actor);

    /** Only a verified outcome for this exact request may be offered for reconciliation. */
    Evidence evidence(Request request);

    default Evidence evidence(Request request, String reference) {
        var proof = evidence(request);
        return proof != null && proof.reference().equals(reference) ? proof : null;
    }

    default String recoveryStatus(Request request) { return null; }

    default void checkpointCommitted(Request request) {}

    void verify(Request request, SignedPdf receipt);

    byte[] download(Request request, SignedPdf receipt, byte[] input, Runnable beforeGet);

    default void verifyOutput(Request request, SignedPdf receipt, byte[] input, byte[] output) {
        CaSignedPdf.verify(input, output, receipt.detail().receipt());
    }
}
