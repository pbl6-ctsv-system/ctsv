package pbl6.ctsv.drl.service.signing;

import java.time.OffsetDateTime;
import java.util.UUID;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.shared.documents.ManagedDocuments.Slot;

/** Narrow CA boundary owned by DRL. Shared owns persistence of the evidence, this port owns the provider call. */
public interface DrlSigningPort {
    record Request(long attemptId, UUID correlation, String phase, UUID documentId, long actorId, String email,
                   Certificate certificate, Slot slot, String inputSha256, OffsetDateTime startedAt) {}

    /** Exactly one of documentId, receipt or confirmedBy is present. */
    record Evidence(UUID documentId, SignedPdf receipt, String confirmedBy, OffsetDateTime at) {
        public Evidence {
            if (at == null || (documentId == null ? 0 : 1) + (receipt == null ? 0 : 1)
                    + (confirmedBy == null ? 0 : 1) != 1 || (confirmedBy != null && confirmedBy.isBlank())) {
                throw new IllegalArgumentException("Ambiguous signing evidence");
            }
        }
    }
    record Certificate(UUID id, UUID owner, String serial, String name, String email) {}
    record SignedPdf(UUID documentId, UUID signatureId, Certificate certificate, byte[] bytes,
                     String inputSha256, String outputSha256, String signatureCheck, String trustStatus) {
        public SignedPdf {
            bytes = bytes.clone();
        }
        @Override public byte[] bytes() { return bytes.clone(); }
    }

    Certificate certificate(UserIdentity actor, String email);

    UUID correlation(String phase);

    UUID upload(Request request, byte[] input);

    SignedPdf sign(Request request, byte[] input, UserIdentity actor);

    /** Returns null if the reference cannot prove an outcome for this request. */
    Evidence evidence(Request request, String reference);

    OffsetDateTime signedAt(Request request);

    void verify(Request request, SignedPdf receipt);

    byte[] download(Request request, SignedPdf receipt, byte[] input);

    SignedPdf sign(byte[] input, String inputSha256, Slot slot, UserIdentity actor, String email,
                   Certificate certificate);
}
