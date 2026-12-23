package pbl6.ctsv.drl.service.signing;

import java.util.UUID;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.shared.documents.ManagedDocuments.Slot;

/** Narrow CA boundary owned by DRL. Shared owns persistence of the evidence, this port owns the provider call. */
public interface DrlSigningPort {
    record Certificate(UUID id, UUID owner, String serial, String name, String email) {}
    record SignedPdf(UUID documentId, UUID signatureId, Certificate certificate, byte[] bytes,
                     String inputSha256, String outputSha256, String signatureCheck, String trustStatus) {
        public SignedPdf {
            bytes = bytes.clone();
        }
        @Override public byte[] bytes() { return bytes.clone(); }
    }

    Certificate certificate(UserIdentity actor, String email);

    SignedPdf sign(byte[] input, String inputSha256, Slot slot, UserIdentity actor, String email,
                   Certificate certificate);
}
