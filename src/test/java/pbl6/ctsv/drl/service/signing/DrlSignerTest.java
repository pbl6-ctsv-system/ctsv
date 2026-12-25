package pbl6.ctsv.drl.service.signing;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.authz.DrlAccessPolicy.Assignment;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.SigningIdentityPort;
import pbl6.ctsv.foundation.api.SigningIdentityPort.SigningIdentity;
import pbl6.ctsv.shared.documents.ManagedDocuments.Slot;
import pbl6.ctsv.shared.ca.CaProviderDtos.Certificate;
import pbl6.ctsv.shared.ca.CaProviderDtos.Certificates;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DrlSignerTest {
    private static final Instant NOW = Instant.parse("2026-12-23T00:00:00Z");
    private static final UUID OWNER = UUID.randomUUID();
    private static final String EMAIL = "signer@example.test";

    private static final UserIdentity ACTOR = new UserIdentity(15, 18L, 24L);
    private static final UUID ACCOUNT = UUID.randomUUID();
    private static final Assignment BOTH = new Assignment(RoundStatus.OPEN, null, 18L, 24L, 24L);

    @Test
    void confirmationOnlyShowsTheVerifiedCurrentAccountsEmailWithoutTakingAWriteLock() {
        var identities = new SigningIdentityPort() {
            @Override public Optional<SigningIdentity> findForSigning(long userId, UUID accountId) {
                return Optional.of(new SigningIdentity(ACTOR, ACCOUNT, "Người dùng CTSV", "Signer@example.test"));
            }
            @Override public Optional<SigningIdentity> lockForSigning(long userId, UUID accountId) {
                throw new AssertionError("Viewing a document must not take signing locks");
            }
        };
        assertThat(DrlSigner.previewEmail(identities, ACTOR, ACCOUNT)).isEqualTo(EMAIL);
        assertThat(DrlSigner.previewEmail(identities, ACTOR, UUID.randomUUID())).isNull();
        assertThat(DrlSigner.previewEmail(identities, new UserIdentity(16, 18L, 24L), ACCOUNT)).isNull();
        assertThat(DrlSigner.previewEmail((id, account) -> Optional.empty(), ACTOR, ACCOUNT)).isNull();
    }

    @Test
    void requiresTheSameVerifiedLoginAndCurrentProfileBeforeUsingTheSnapshot() {
        var verified = new SigningIdentity(ACTOR, ACCOUNT, "Signer", "Signer@example.test");
        assertThat(DrlSigner.lockIdentity((id, account) -> Optional.of(verified), ACTOR, ACCOUNT).email())
                .isEqualTo(EMAIL);
        assertThrows(DrlProblem.class, () -> DrlSigner.lockIdentity((id, account) -> Optional.empty(), ACTOR, ACCOUNT));
        for (var invalid : List.of(
                new SigningIdentity(ACTOR, UUID.randomUUID(), "Signer", EMAIL),
                new SigningIdentity(new UserIdentity(15, 18L, 25L), ACCOUNT, "Signer", EMAIL),
                new SigningIdentity(ACTOR, ACCOUNT, " ", EMAIL),
                new SigningIdentity(ACTOR, ACCOUNT, "Signer", null),
                new SigningIdentity(ACTOR, ACCOUNT, "Signer", "invalid"))) {
            var failure = assertThrows(DrlProblem.class,
                    () -> DrlSigner.lockIdentity((id, account) -> Optional.of(invalid), ACTOR, ACCOUNT));
            assertThat(failure.errorCode()).isEqualTo("DRL_SIGNER_IDENTITY_INVALID");
            assertThat(failure.status().value()).isEqualTo(409);
        }
    }

    @Test
    void checksTheExactAssignmentAndExistingRecipientEvenWhenOnePersonHoldsTwoRoles() {
        var advisor = slot("gvcn", null, 24L);
        var faculty = slot("khoa", 15L, 24L);
        DrlSigner.requireAssigned(ACTOR, BOTH, advisor);
        DrlSigner.requireAssigned(ACTOR, BOTH, faculty);
        DrlSigner.requireAssigned(ACTOR, BOTH, slot("lop_truong", 15L, null));
        var replaced = new Assignment(RoundStatus.OPEN, null, 18L, 24L, 99L);
        assertThat(assertThrows(DrlProblem.class, () -> DrlSigner.requireAssigned(ACTOR, replaced, faculty))
                .status().value()).isEqualTo(404);
        for (var stale : List.of(slot("gvcn", 16L, 24L), slot("khoa", null, 99L), slot("lop_truong", 15L, 24L))) {
            assertThat(assertThrows(DrlProblem.class, () -> DrlSigner.requireAssigned(ACTOR, BOTH, stale))
                    .errorCode()).isEqualTo("DRL_SIGNER_IDENTITY_INVALID");
        }
    }

    private static Slot slot(String role, Long userId, Long staffId) {
        return new Slot(1, 1, role, userId, staffId, 1, 0d, 0d, 20d, 20d, "prepared");
    }

    private static Certificate certificate(String status, Instant start, Instant end, boolean valid, boolean key) {
        return new Certificate(UUID.randomUUID(), OWNER, "Signer", "SERIAL", status, start, end, valid, key);
    }

    private static final Certificate ACTIVE = certificate("active", NOW, NOW.plusSeconds(10), true, true);

    @Test
    void firstSignatureUsesTheOnlyEligibleOwnersCertificateWithoutAnIndependentMapping() {
        var response = new Certificates(EMAIL, List.of(ACTIVE));
        var signer = DrlSigner.certificate(EMAIL, response, NOW);
        assertThat(signer.certificate().user()).isEqualTo(OWNER);
        assertThat(signer.name()).isEqualTo("Signer");
        assertThat(signer.email()).isEqualTo(EMAIL);
    }

    @Test
    void selectsTheOnlyReadyCertificateAtThisInstantWithoutTemplates() {
        var response = new Certificates(EMAIL, List.of(
                certificate("revoked", NOW, NOW.plusSeconds(1), true, true),
                certificate("active", NOW.plusSeconds(1), NOW.plusSeconds(2), true, true),
                certificate("active", NOW.minusSeconds(1), NOW, true, true),
                certificate("active", NOW, NOW.plusSeconds(1), false, true),
                certificate("active", NOW, NOW.plusSeconds(1), true, false),
                ACTIVE));
        var signer = DrlSigner.certificate(EMAIL, response, NOW);
        assertThat(signer.certificate()).isEqualTo(ACTIVE);
        assertThat(signer.template()).isNull();
        rejected(EMAIL, response, NOW.plusSeconds(10));
    }

    @Test
    void rejectsEmptyDuplicateOrAmbiguousResultsAndCrossEmailBindings() {
        rejected(EMAIL, new Certificates(EMAIL, List.of()), NOW);
        rejected(EMAIL, null, NOW);
        rejected(EMAIL, new Certificates(EMAIL, List.of(ACTIVE, ACTIVE)), NOW);
        rejected(EMAIL, new Certificates(EMAIL, List.of(ACTIVE,
                certificate("active", NOW, NOW.plusSeconds(1), true, true))), NOW);
        var single = new Certificates(EMAIL, List.of(ACTIVE));
        rejected("other@example.test", single, NOW);
        var noOwner = new Certificate(ACTIVE.id(), null, "Signer", "SERIAL", "active", NOW,
                NOW.plusSeconds(10), true, true);
        rejected(EMAIL, new Certificates(EMAIL, List.of(noOwner)), NOW);
    }

    @Test
    void renewalForTheSamePersonOnTheSameDocumentRequiresTheSameCaOwner() {
        var replacement = new Certificate(UUID.randomUUID(), OWNER, "Tên mới của CA", "NEW-SERIAL",
                "active", NOW, NOW.plusSeconds(10), true, true);
        var renewed = DrlSigner.certificate(EMAIL, new Certificates(EMAIL, List.of(replacement)), NOW);
        assertThat(renewed.certificate().id()).isNotEqualTo(ACTIVE.id());
        DrlSigner.requireSameOwner(ACTIVE.user(), renewed.certificate().user());
        var mismatch = assertThrows(DrlProblem.class, () -> DrlSigner.requireSameOwner(OWNER, UUID.randomUUID()));
        assertThat(mismatch.errorCode()).isEqualTo("DRL_SIGNING_CERTIFICATE_INVALID");
        assertThrows(DrlProblem.class, () -> DrlSigner.requireSameOwner(null, OWNER));
        assertThrows(DrlProblem.class, () -> DrlSigner.requireSameOwner(OWNER, null));
    }

    private static void rejected(String email, Certificates certificates, Instant now) {
        var problem = assertThrows(DrlProblem.class, () -> DrlSigner.certificate(email, certificates, now));
        assertThat(problem.status().value()).isEqualTo(409);
        assertThat(problem.errorCode()).isEqualTo("DRL_SIGNING_CERTIFICATE_INVALID");
        assertThat(problem.getMessage()).doesNotContain(EMAIL, "SERIAL");
    }
}
