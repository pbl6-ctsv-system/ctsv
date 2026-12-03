package pbl6.ctsv.hocbong.access;

import pbl6.ctsv.hocbong.exception.HocBongFailure;

import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.LongSupplier;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.foundation.api.FoundationRoleAccess;

public final class HocBongAccess {
    private static final String MODULE = "HOC_BONG";
    private static final String SPECIALIST_ROLE = "hoc_bong_chuyen_vien";

    public record Actor(long userId, Long studentId, Long roleId) {}

    private final TransactionTemplate transaction;
    private final TransactionTemplate consistentRead;
    private final TransactionTemplate dataRead;
    private final TransactionTemplate localAuthorization;
    private final Semaphore dataReads = new Semaphore(2);
    private final LongSupplier nanoTime;
    private final FoundationAccess identities;
    private final FoundationRoleAccess roles;

    public HocBongAccess(PlatformTransactionManager manager, FoundationAccess identities, FoundationRoleAccess roles) {
        this(manager, identities, roles, System::nanoTime);
    }

    HocBongAccess(PlatformTransactionManager manager, FoundationAccess identities, FoundationRoleAccess roles, LongSupplier nanoTime) {
        this.transaction = new TransactionTemplate(manager);
        this.consistentRead = new TransactionTemplate(manager);
        this.consistentRead.setReadOnly(true);
        this.consistentRead.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
        this.dataRead = new TransactionTemplate(manager);
        this.dataRead.setReadOnly(true);
        this.dataRead.setTimeout(15);
        this.localAuthorization = new TransactionTemplate(manager);
        this.localAuthorization.setTimeout(2);
        this.nanoTime = nanoTime;
        this.identities = identities;
        this.roles = roles;
    }

    public <T> T execute(AuthAccess.Principal principal, boolean specialistRequired, Function<Actor, T> action) {
        return execute(transaction, principal, specialistRequired, action);
    }

    public <T> T executeConsistentRead(AuthAccess.Principal principal, Function<Actor, T> action) {
        return execute(consistentRead, principal, true, action);
    }

    /** Heavy, read-only period diagnostics. No identity/grant lock crosses the source read.
     * Online Auth runs outside the local TX to avoid nested connection acquisition.
     * Source fences and HOLDLOCKs still share one TX; commit it before reauthorization.
     * The SQL timeout bounds the read TX, not connection acquisition or total HTTP latency.
     */
    public <T> T docDuLieu(AuthAccess auth, AuthAccess.Principal principal, Supplier<T> action) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Period diagnostics must own its transaction boundaries");
        }
        long deadline = nanoTime.getAsLong() + TimeUnit.SECONDS.toNanos(19);
        auth.requireCtsvAccess(principal, principal.accountId());
        var before = localAuthorization.execute(status -> actor(principal, true, false));
        within(deadline);
        if (!dataReads.tryAcquire()) throw new HocBongFailure(503, "DEPENDENCY_UNAVAILABLE");
        try {
            var result = dataRead.execute(status -> action.get());
            within(deadline);
            auth.requireCtsvAccess(principal, principal.accountId());
            var after = localAuthorization.execute(status -> actor(principal, true, false));
            if (!before.equals(after)) throw new HocBongFailure(403, "FORBIDDEN");
            within(deadline);
            return result;
        } finally {
            dataReads.release();
        }
    }

    private void within(long deadline) {
        if (nanoTime.getAsLong() - deadline >= 0) throw new HocBongFailure(503, "DEPENDENCY_UNAVAILABLE");
    }

    private <T> T execute(TransactionTemplate template, AuthAccess.Principal principal,
                         boolean specialistRequired, Function<Actor, T> action) {
        return template.execute(status -> action.apply(actor(principal, specialistRequired, true)));
    }

    private Actor actor(AuthAccess.Principal principal, boolean specialistRequired, boolean online) {
        var identity = identities.identify(principal, online);
        Long roleId = roles.findActiveGlobalRole(identity.userId(), MODULE, SPECIALIST_ROLE)
                .map(FoundationRoleAccess.ActiveRole::roleId)
                .orElse(null);
        if (specialistRequired && roleId == null) {
            throw new HocBongFailure(403, "FORBIDDEN");
        }
        return new Actor(identity.userId(), identity.studentId(), roleId);
    }
}
