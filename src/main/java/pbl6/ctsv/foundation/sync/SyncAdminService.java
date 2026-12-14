package pbl6.ctsv.foundation.sync;

import java.sql.Connection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.ActorSession;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.AdminResult;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminSupport;
import pbl6.ctsv.foundation.sync.SyncAdminDtos.Accepted;
import pbl6.ctsv.foundation.sync.SyncGroupOrchestrator.DispatchCommand;
import pbl6.ctsv.foundation.sync.SyncGroupOrchestrator.DispatchReceiptHook;
import pbl6.ctsv.foundation.sync.SyncGroupOrchestrator.RetryCommand;

@Service
@ConditionalOnProperty(name = {"ctsv.foundation.enabled", "ctsv.auth.enabled"}, havingValue = "true")
final class SyncAdminService {
    private static final String PERMISSION = AuthzAdminSupport.SYNC_MANAGE_PERMISSION;
    private final AuthzAdminSupport support;
    private final SyncAdminQueries queries;
    private final Optional<SyncGroupOrchestrator> worker;
    private final TransactionTemplate read;
    private final TransactionTemplate recovery;

    SyncAdminService(AuthzAdminSupport support, SyncAdminQueries queries,
                     Optional<SyncGroupOrchestrator> worker, PlatformTransactionManager manager) {
        this.support = support;
        this.queries = queries;
        this.worker = worker;
        read = new TransactionTemplate(manager);
        read.setReadOnly(true);
        recovery = new TransactionTemplate(manager);
        recovery.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    void precheck(ActorSession actor) {
        support.precheckLivePlatformPermission(actor, PERMISSION);
    }

    SyncAdminDtos.Overview overview(ActorSession actor) {
        return inspect(actor, queries::overview);
    }

    SyncAdminDtos.Detail detail(ActorSession actor, UUID id) {
        return inspect(actor, source -> queries.detail(source, id));
    }

    SyncAdminDtos.History history(ActorSession actor, SyncAdminController.RunsFilter filter) {
        return inspect(actor, source -> queries.history(source, filter));
    }

    private <T> T inspect(ActorSession actor, Function<SyncAdminQueries.SourceRow, T> projection) {
        // Finish the probe before opening the recovery transaction, even with a single free connection.
        T result = read.execute(status -> {
            requirePermission(actor);
            var source = queries.source();
            return source.id() != null && queries.hasDeadRuns(source.id()) ? null : projection.apply(source);
        });
        if (result != null) {
            return result;
        }
        recovery.executeWithoutResult(status -> {
            requirePermission(actor);
            var source = queries.source();
            if (source.id() != null) {
                queries.reconcile(source.id());
            }
        });
        return read.execute(status -> {
            requirePermission(actor);
            return projection.apply(queries.source());
        });
    }

    AdminResult<Accepted> dispatch(ActorSession actor, UUID key, SyncAdminController.DispatchInput input) {
        return submit(actor, key, SyncAdminController.DISPATCH, Map.of(), input, receipt -> {
            var command = new DispatchCommand(activeSource(), input.scope(), input.resources(), input.reason(),
                    actor.userId(), UUID.randomUUID(), key.toString());
            return worker.orElseThrow().dispatchWithReceipt(command, receipt).payload();
        });
    }

    AdminResult<Accepted> retry(ActorSession actor, UUID key, UUID parent, String reason) {
        return submit(actor, key, SyncAdminController.RETRY, Map.of("groupId", parent.toString()), Map.of("reason", reason),
                receipt -> {
                    var command = new RetryCommand(activeSource(), parent, reason, actor.userId(),
                            UUID.randomUUID(), key.toString());
                    return worker.orElseThrow().retryGroupWithReceipt(command, receipt).payload();
                });
    }

    private long activeSource() {
        if (worker.isEmpty()) {
            throw SyncErrors.sourceNotOpen("Cấu hình kết nối đồng bộ chưa bật.");
        }
        return queries.activeSourceId();
    }

    private void requirePermission(ActorSession actor) {
        support.requireLivePlatformPermission(actor, PERMISSION);
    }

    private AdminResult<Accepted> submit(
            ActorSession actor, UUID key, String path, Map<String, String> pathIds, Object body,
            Function<DispatchReceiptHook<AdminResult<Accepted>>, AdminResult<Accepted>> dispatch) {
        String hash = support.http().computeRequestFingerprint("POST", path, pathIds, Map.of(), body);
        var receipt = new DispatchReceiptHook<AdminResult<Accepted>>() {
            private Optional<AdminResult<Accepted>> find() {
                requirePermission(actor);
                return support.lookupReceipt(actor.userId(), "POST", path, key, hash, Accepted.class);
            }

            @Override
            public Optional<AdminResult<Accepted>> lookup(Connection txConn) {
                // Recheck under the dispatch lock if another request won the race.
                return find();
            }

            @Override
            public AdminResult<Accepted> storeCompleted(Connection txConn, SyncGroupOrchestrator.GroupDetail group) {
                // The read gate can take up to 30s. A revocation during that wait must roll back the entire dispatch.
                requirePermission(actor);
                String location = SyncAdminController.DISPATCH + "/" + group.groupId();
                var response = Accepted.from(group);
                support.storeCompletedReceipt(actor.userId(), "POST", path, key, hash, 202, null, location, response);
                return new AdminResult<>(202, response, null, location, false, null);
            }
        };
        // A committed response survives a disabled worker or source. End the read TX before dispatch.
        var replay = read.execute(status -> receipt.find());
        return replay.orElseGet(() -> dispatch.apply(receipt));
    }
}
