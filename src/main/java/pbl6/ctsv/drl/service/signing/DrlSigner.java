package pbl6.ctsv.drl.service.signing;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import pbl6.ctsv.drl.authz.DrlAccessPolicy;
import pbl6.ctsv.drl.authz.DrlAccessPolicy.Assignment;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.signing.DrlSigningLedger;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.SigningIdentityPort;
import pbl6.ctsv.foundation.api.SigningIdentityPort.SigningIdentity;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode;
import pbl6.ctsv.shared.ca.CaDutClient;
import pbl6.ctsv.shared.ca.CaFailure;
import pbl6.ctsv.shared.ca.CaProviderDtos.Certificates;
import pbl6.ctsv.shared.ca.CaSignerBinding;
import pbl6.ctsv.shared.documents.ManagedDocuments.Slot;
import pbl6.ctsv.shared.documents.ManagedSigning.Replacement;

public final class DrlSigner {
    private DrlSigner() {}

    /** Only the current signer may see a preview. Invalid identity must not block reading the document. */
    public static String previewEmail(SigningIdentityPort identities, UserIdentity actor, UUID accountId) {
        var identity = identities.findForSigning(actor.userId(), accountId).orElse(null);
        if (!matchesIdentity(identity, actor, accountId)) {
            return null;
        }
        try {
            return CaDutClient.email(identity.email());
        } catch (CaFailure invalidEmail) {
            return null;
        }
    }

    private static boolean matchesIdentity(SigningIdentity identity, UserIdentity actor, UUID accountId) {
        return identity != null && actor.equals(identity.user()) && accountId != null
                && accountId.equals(identity.accountId()) && identity.fullName() != null && !identity.fullName().isBlank();
    }

    /** For a new intent only. Replay uses the original response. */
    public static SigningIdentity lockIdentity(SigningIdentityPort identities, UserIdentity actor, UUID accountId) {
        var current = identities.lockForSigning(actor.userId(), accountId).orElseThrow(DrlSigner::invalidIdentity);
        if (!matchesIdentity(current, actor, accountId)) {
            throw invalidIdentity();
        }
        try {
            return new SigningIdentity(actor, accountId, current.fullName(), CaDutClient.email(current.email()));
        } catch (CaFailure failure) {
            throw invalidIdentity();
        }
    }

    /** The caller supplies the current assignment under the class lock. */
    public static DynamicRoleCode requireAssigned(UserIdentity actor, Assignment assignment, Slot slot) {
        var role = switch (slot.role()) {
            case "lop_truong" -> DynamicRoleCode.LOP_TRUONG;
            case "gvcn" -> DynamicRoleCode.GVCN;
            case "khoa" -> DynamicRoleCode.KHOA;
            case null, default -> throw DrlProblem.notFound();
        };
        if (!DrlAccessPolicy.resolve(actor, role.requiredScope(), assignment).roles().contains(role)) {
            throw DrlProblem.notFound();
        }
        Long expectedStaff = role == DynamicRoleCode.LOP_TRUONG ? null : actor.staffId();
        if (!matchesRecipient(slot, expectedStaff, actor.userId())) {
            throw invalidIdentity();
        }
        return role;
    }

    /** Only the login may be assigned later. A staff slot must already identify its staff member. */
    public static boolean matchesRecipient(Slot slot, Long assignedStaff, Long assignedUser) {
        boolean staffMatches = switch (slot.role()) {
            case "lop_truong" -> slot.staffId() == null;
            case "gvcn", "khoa" -> assignedStaff != null && assignedStaff.equals(slot.staffId());
            case null, default -> false;
        };
        return staffMatches && (slot.userId() == null || slot.userId().equals(assignedUser));
    }

    /** Called after authorization, replay and document checks in the caller's admission transaction. */
    public static long start(DrlSigningLedger ledger, SigningIdentity identity, Assignment assignment,
                             long versionId, long requestId, Slot slot, UUID key, String fingerprint) {
        requireAssigned(identity.user(), assignment, slot);
        var history = new DrlSigningEvidence(ledger, List.of(requestId));
        if (history.recipientChanged(slot)) {
            throw invalidIdentity();
        }
        var calls = history.assess(requestId, slot).unsignedCalls();
        if (!"prepared".equals(slot.state()) || calls.isEmpty()) {
            throw DrlProblem.conflict("DRL_SIGNING_NOT_READY", "Vị trí chưa sẵn sàng ký.");
        }
        long actorId = identity.user().userId();
        if (slot.userId() == null) {
            ledger.reassignUnsigned(List.of(new Replacement(requestId, slot, actorId, slot.staffId(), calls.getAsInt())));
        }
        return ledger.start(versionId, requestId, slot.id(), actorId, key, fingerprint, identity.email(), identity.fullName());
    }

    private static DrlProblem invalidIdentity() {
        return DrlProblem.conflict("DRL_SIGNER_IDENTITY_INVALID", "Không xác minh được danh tính người ký.");
    }

    /** The first CA owner comes from the unique eligible result of the current CTSV email lookup. */
    public static CaSignerBinding.Signer certificate(String email, Certificates response, Instant now) {
        try {
            return CaSignerBinding.bindUnique(email, response, now);
        } catch (CaFailure failure) {
            throw DrlProblem.conflict("DRL_SIGNING_CERTIFICATE_INVALID", "Cần đúng một chứng thư hợp lệ của người ký.");
        }
    }

    /** A second role held by this same CTSV user on this PDF may use a renewed certificate. */
    public static void requireSameOwner(UUID priorOwner, UUID currentOwner) {
        if (priorOwner == null || !priorOwner.equals(currentOwner)) {
            throw DrlProblem.conflict("DRL_SIGNING_CERTIFICATE_INVALID",
                    "Chủ chứng thư không khớp với lượt ký trước trên văn bản này.");
        }
    }
}
