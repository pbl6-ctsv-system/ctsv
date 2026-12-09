package pbl6.ctsv.auth;

import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Optional hook invoked inside AuthAdministration's root transaction when Foundation AUTHZ is enabled. */
public interface AuthAdminGuardHook {

    enum Violation {
        SELF_LOCKOUT_FORBIDDEN,
        LAST_ADMIN_PROTECTED,
        DEPENDENCY_UNAVAILABLE
    }

    /** Pre-mutation snapshot captured under lock before L0 DML so post-check never false-positives on standby users. */
    record PreMutationSnapshot(
            Set<Long> validIndefiniteAdminUserIds,
            Set<Long> activeAdminUserIds) {

        public PreMutationSnapshot {
            validIndefiniteAdminUserIds = validIndefiniteAdminUserIds == null ? Set.of() : Set.copyOf(validIndefiniteAdminUserIds);
            activeAdminUserIds = activeAdminUserIds == null ? Set.of() : Set.copyOf(activeAdminUserIds);
        }
    }

    /**
     * Materializes physical SQL TX (@@TRANCOUNT > 0) and acquires the shared admin coordination applock.
     * Returns false instead of throwing Foundation exceptions so AuthAdministration stays on AuthFailure.
     */
    boolean tryAcquireAdminGuardLock();

    /** Captures pre-mutation valid admin_ctsv sets inside the same root transaction after locking. */
    PreMutationSnapshot captureAdminCtsvSnapshotBeforeAuthMutation();

    /** Verifies Foundation admin_ctsv invariants after an L0 mutation in the same root transaction. */
    Optional<Violation> verifyAdminCtsvAfterAuthMutation(
            UUID actorAccountId, Collection<UUID> affectedAccountIds, PreMutationSnapshot before);
}
