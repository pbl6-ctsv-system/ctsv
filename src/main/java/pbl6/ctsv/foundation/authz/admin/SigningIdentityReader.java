package pbl6.ctsv.foundation.authz.admin;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.SigningIdentityPort;
import pbl6.ctsv.foundation.authz.AdminProtectionGuard;
import pbl6.ctsv.foundation.authz.AuthzGrantReader;

public final class SigningIdentityReader implements SigningIdentityPort {
    private final JdbcTemplate jdbc;
    private final AuthzAdminSupport support;
    private final AdminProtectionGuard adminGuard;
    private final AuthzGrantReader grantReader;

    public SigningIdentityReader(JdbcTemplate jdbc, AuthzAdminSupport support,
            AdminProtectionGuard adminGuard, AuthzGrantReader grantReader) {
        this.jdbc = jdbc;
        this.support = support;
        this.adminGuard = adminGuard;
        this.grantReader = grantReader;
    }

    @Override
    public Optional<SigningIdentity> findForSigning(long userId, UUID accountId) {
        if (accountId == null || userId <= 0 || !support.hasActiveCtsvAccount(accountId)) {
            return Optional.empty();
        }
        return verifiedIdentity(userId, accountId);
    }

    @Override
    public Optional<SigningIdentity> lockForSigning(long userId, UUID accountId) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalStateException("Signing identity requires a write transaction");
        }
        if (accountId == null || userId <= 0) {
            return Optional.empty();
        }

        // Same lock order as AuthzIdentityAdminService.updateIdentity.
        var users = List.of(userId);
        var account = support.lockAccountsAndBindings(List.of(accountId), users).get(accountId);
        if (account == null || !account.active() || !account.ctsvAccess()) {
            return Optional.empty();
        }
        adminGuard.lockUsersAscending(users);
        return verifiedIdentity(userId, accountId);
    }

    private Optional<SigningIdentity> verifiedIdentity(long userId, UUID accountId) {
        var identity = grantReader.findVerifiedIdentity(support.trustedIssuer(), accountId).orElse(null);
        if (identity == null || identity.userId() != userId || !identity.active() || identity.deleted()) {
            return Optional.empty();
        }

        return jdbc.query("SELECT ho_ten, dia_chi_email FROM dbo.nguoi_dung WHERE id = ?",
                (rs, index) -> new SigningIdentity(identity.toUserIdentity(), accountId,
                        rs.getString("ho_ten"), rs.getString("dia_chi_email")), userId).stream().findFirst();
    }
}
