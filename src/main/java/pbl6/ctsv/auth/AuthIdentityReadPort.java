package pbl6.ctsv.auth;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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

    /** Reads live Auth account state inside the caller's active transaction without starting REQUIRES_NEW. */
    Optional<AccountAuthState> findAccountStateInCurrentTx(UUID accountId, boolean lock);

    /**
     * Locks accounts in deterministic Java UUID.compareTo ascending order and returns live active + ctsv.access state
     * within the caller's active transaction.
     */
    Map<UUID, AccountAuthState> lockAndReadAccountsInCurrentTx(Collection<UUID> accountIds);
}
