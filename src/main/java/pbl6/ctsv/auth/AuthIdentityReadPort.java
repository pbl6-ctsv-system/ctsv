package pbl6.ctsv.auth;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Public minimal same-transaction read port over Auth accounts and live functions (never opens REQUIRES_NEW). */
public interface AuthIdentityReadPort {

    record AccountAuthState(
            UUID accountId,
            String username,
            boolean active,
            long tokenVersion,
            boolean ctsvAccess,
            List<String> functions) {

        public AccountAuthState {
            functions = functions == null ? List.of() : List.copyOf(functions);
        }
    }

    /** Active admin-verified source profile link owned by Auth (dbo.LienKetHoSo). */
    record VerifiedProfileLink(String sourceSystem, String profileType, String sourceId) {}

    /** Minimal Auth account projection for L1A activation picker (never includes password, hash, tokens, or full RBAC). */
    record AccountActivationSummary(
            UUID accountId,
            String username,
            boolean active,
            boolean ctsvAccess,
            List<VerifiedProfileLink> verifiedProfileLinks) {

        public AccountActivationSummary {
            verifiedProfileLinks = verifiedProfileLinks == null ? List.of() : List.copyOf(verifiedProfileLinks);
        }
    }

    /** Assigned AUTH_ADMIN accounts, including disabled and dual-role accounts. */
    Set<UUID> rootAccountsInCurrentTx();

    /** Reads live Auth account state inside the caller's active transaction without starting REQUIRES_NEW. */
    Optional<AccountAuthState> findAccountStateInCurrentTx(UUID accountId, boolean lock);

    /**
     * Locks accounts in deterministic Java UUID.compareTo ascending order and returns live active + ctsv.access state
     * within the caller's active transaction.
     */
    Map<UUID, AccountAuthState> lockAndReadAccountsInCurrentTx(Collection<UUID> accountIds);

    /** Reads active verified source-profile links (dbo.LienKetHoSo) for 1 account within the caller's active TX. */
    List<VerifiedProfileLink> findVerifiedProfileLinksInCurrentTx(UUID accountId);

    /** Reads a deterministic slice of Auth accounts for the L1A activation picker within the caller's active TX. */
    List<AccountActivationSummary> searchAccountsForActivationInCurrentTx(String keywordPrefix, int offset, int limit);
}
