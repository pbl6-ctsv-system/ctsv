package pbl6.ctsv.drl.service.signing;

import java.util.UUID;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shared.documents.ManagedDocuments.Slot;

/** Deterministic provider used only by the explicitly enabled STUB profile. */
public final class StubDrlSigningPort implements DrlSigningPort {
    @Override
    public Certificate certificate(UserIdentity actor, String email) {
        if (actor == null || email == null || email.isBlank()) {
            throw new IllegalArgumentException("DRL signer identity is incomplete");
        }
        return new Certificate(UUID.nameUUIDFromBytes(("drl-stub-cert:" + email).getBytes()),
                UUID.nameUUIDFromBytes(("drl-stub-owner:" + actor.userId()).getBytes()),
                "DRL-STUB-" + actor.userId(), actor.userId() + " (STUB)", email);
    }

    @Override
    public SignedPdf sign(byte[] input, String inputSha256, Slot slot, UserIdentity actor, String email,
                          Certificate certificate) {
        if (input == null || input.length == 0 || slot == null || certificate == null
                || actor == null || email == null || email.isBlank()
                || !email.equals(certificate.email())
                || !Objects.equals(certificate.owner(), ownerId(actor))) {
            throw new IllegalArgumentException("DRL stub signing input is incomplete");
        }
        CaPdfPreflight.inspect(input, new CaPdfPreflight.Box(slot.page(), slot.x(), slot.y(), slot.width(), slot.height()));
        String actualInputSha256 = CaPdfPreflight.sha256(input);
        if (inputSha256 == null || !actualInputSha256.equalsIgnoreCase(inputSha256)) {
            throw new IllegalArgumentException("DRL stub input hash does not match PDF bytes");
        }

        // STUB never changes the PDF bytes. It records simulated evidence only.
        return new SignedPdf(UUID.randomUUID(), UUID.randomUUID(), certificate, input,
                actualInputSha256, actualInputSha256, "SIMULATED", "NOT_VERIFIED");
    }

    private static UUID ownerId(UserIdentity actor) {
        return UUID.nameUUIDFromBytes(("drl-stub-owner:" + actor.userId()).getBytes(StandardCharsets.UTF_8));
    }
}
