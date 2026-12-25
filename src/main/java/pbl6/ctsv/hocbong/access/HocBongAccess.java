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
import pbl6.ctsv.foundation.api.FoundationAuthzPort;

public final class HocBongAccess {
    private static final String MODULE = "HOC_BONG";
    private static final String AUDIT_ROLE = "cv_ctsv";

    public record Actor(long userId, Long studentId, Long roleId) {}
    public record Caller(AuthAccess.Principal principal,FoundationAuthzPort.UserIdentity trustedIdentity) {}

    private final TransactionTemplate transaction;
    private final TransactionTemplate consistentRead;
    private final TransactionTemplate statisticsRead;
    private final TransactionTemplate dataRead;
    private final TransactionTemplate localAuthorization;
    private final Semaphore dataReads = new Semaphore(2);
    private final LongSupplier nanoTime;
    private final FoundationAccess identities;
    private final FoundationRoleAccess roles;
    private final FoundationAuthzPort authz;

    public HocBongAccess(PlatformTransactionManager manager, FoundationAccess identities, FoundationRoleAccess roles,FoundationAuthzPort authz) {
        this(manager, identities, roles,authz, System::nanoTime);
    }

    HocBongAccess(PlatformTransactionManager manager, FoundationAccess identities, FoundationRoleAccess roles,FoundationAuthzPort authz, LongSupplier nanoTime) {
        this.transaction = new TransactionTemplate(manager);
        this.consistentRead = new TransactionTemplate(manager);
        this.consistentRead.setReadOnly(true);
        this.consistentRead.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
        this.statisticsRead = new TransactionTemplate(manager);
        this.statisticsRead.setReadOnly(true);
        this.statisticsRead.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
        this.statisticsRead.setTimeout(15);
        this.dataRead = new TransactionTemplate(manager);
        this.dataRead.setReadOnly(true);
        this.dataRead.setTimeout(15);
        this.localAuthorization = new TransactionTemplate(manager);
        this.localAuthorization.setTimeout(2);
        this.nanoTime = nanoTime;
        this.identities = identities;
        this.roles = roles;
        this.authz=java.util.Objects.requireNonNull(authz);
    }

    public <T> T execute(Caller caller, boolean managementCommand, Function<Actor, T> action) {
        return execute(transaction, caller, managementCommand?QuyenHocBong.MANAGE:null, action);
    }

    public <T> T execute(Caller caller,String permission,Function<Actor,T> action){return execute(transaction,caller,permission,action);}
    /** Review dossiers are available to decision writers and PP confirmers, never via global round.read. */
    public <T> T executeReviewRead(Caller caller, Function<Actor,T> action) {
        return transaction.execute(status -> {
            var identity = actor(caller, null);
            var decision = authz.checkManagement(identity.userId(), FoundationAuthzPort.SubsystemCode.HOC_BONG, QuyenHocBong.DECISION);
            if (decision.allowed()) return action.apply(actor(caller, QuyenHocBong.DECISION));
            return action.apply(actor(caller, QuyenHocBong.CONFIRM));
        });
    }
    public <T> T executeConsistentRead(Caller caller, Function<Actor, T> action) {
        return execute(consistentRead, caller, QuyenHocBong.READ, action);
    }
    /** Bounded historical aggregates; never acquire a round/group write fence to read statistics. */
    public <T> T executeStatisticsRead(Caller caller, Function<Actor,T> action) {
        return execute(statisticsRead,caller,QuyenHocBong.READ,action);
    }
    public boolean hasManagementAccess(long user){return !authz.resolveManagementPermissions(user,FoundationAuthzPort.SubsystemCode.HOC_BONG).isEmpty();}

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
        var before = localAuthorization.execute(status -> actor(new Caller(principal,null), QuyenHocBong.READ));
        within(deadline);
        if (!dataReads.tryAcquire()) throw new HocBongFailure(503, "DEPENDENCY_UNAVAILABLE");
        try {
            var result = dataRead.execute(status -> action.get());
            within(deadline);
            auth.requireCtsvAccess(principal, principal.accountId());
            var after = localAuthorization.execute(status -> actor(new Caller(principal,null), QuyenHocBong.READ));
            if (!before.equals(after)) throw new HocBongFailure(403, "FORBIDDEN");
            within(deadline);
            return result;
        } finally {
            dataReads.release();
        }
    }

    /** Late download check: online Auth outside SQL; current binding and permission with exact-file check in one short TX. */
    public <T>T reauthorizeRead(AuthAccess auth,Caller caller,Actor before,Supplier<T> action){
        if(TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Download reauthorization must run outside a business transaction");
        auth.requireCtsvAccess(caller.principal(),caller.principal().accountId());
        return localAuthorization.execute(status->{var after=actor(new Caller(caller.principal(),null),QuyenHocBong.READ);
            if(before.userId()!=after.userId()||!java.util.Objects.equals(before.studentId(),after.studentId()))throw HocBongFailure.authorization(FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
            return action.get();});
    }

    private void within(long deadline) {
        if (nanoTime.getAsLong() - deadline >= 0) throw new HocBongFailure(503, "DEPENDENCY_UNAVAILABLE");
    }

    private <T> T execute(TransactionTemplate template, Caller caller,
                         String permission, Function<Actor, T> action) {
        return template.execute(status -> action.apply(actor(caller, permission)));
    }

    private Actor actor(Caller caller,String permission) {
        var trusted=caller.trustedIdentity();
        FoundationAccess.Identity identity=trusted==null?identities.identify(caller.principal(),false)
                :new FoundationAccess.Identity(trusted.userId(),trusted.studentId(),caller.principal());
        if(permission!=null){
            var decision=authz.checkManagement(identity.userId(),FoundationAuthzPort.SubsystemCode.HOC_BONG,permission);
            if(!decision.allowed())throw HocBongFailure.authorization(decision);
        }
        // Audit provenance only. Permission above is the sole L1 authorization decision.
        Long roleId = QuyenHocBong.CONFIRM.equals(permission)
                ? roles.findActiveGlobalRole(identity.userId(), MODULE, "pho_truong_phong").map(FoundationRoleAccess.ActiveRole::roleId).orElse(null)
                : (QuyenHocBong.CONFIG.equals(permission)||QuyenHocBong.MANAGE.equals(permission)||QuyenHocBong.DECISION.equals(permission))
                ? roles.findActiveGlobalRole(identity.userId(), MODULE, AUDIT_ROLE).map(FoundationRoleAccess.ActiveRole::roleId).orElse(null) : null;
        if((QuyenHocBong.CONFIRM.equals(permission)||QuyenHocBong.CONFIG.equals(permission)||QuyenHocBong.MANAGE.equals(permission)||QuyenHocBong.DECISION.equals(permission))&&roleId==null)
            throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
        return new Actor(identity.userId(), identity.studentId(), roleId);
    }
}
