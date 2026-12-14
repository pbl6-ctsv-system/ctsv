package pbl6.ctsv.foundation.sync;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Set;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;

public final class JdbcFoundationSyncReadPort implements FoundationSyncReadPort {
    private final JdbcTemplate jdbc;
    private final String sourceCode;
    private final SyncReadinessInspector inspector;

    public JdbcFoundationSyncReadPort(JdbcTemplate jdbc, String sourceCode, SyncReadinessInspector inspector) {
        this.jdbc = jdbc;
        this.sourceCode = sourceCode;
        this.inspector = inspector;
    }

    @Override
    public VerifiedSourceContext acquireVerifiedSnapshotGate(Set<String> requiredResources) {
        if (requiredResources == null || requiredResources.isEmpty()
                || !requiredResources.stream().allMatch(SyncResourceRegistry::contains)) {
            throw new IllegalArgumentException("Expected a non-empty set of canonical sync resources");
        }
        requireTransaction();
        var resources = Set.copyOf(requiredResources);
        var context = jdbc.execute((ConnectionCallback<VerifiedSourceContext>) connection ->
                verify(connection, resources));
        TransactionSynchronizationManager.registerSynchronization(new VerifiedRead(context, resources));
        return context;
    }

    private VerifiedSourceContext verify(Connection connection, Set<String> resources) throws SQLException {
        long sourceId = SyncLockProtocol.activeSourceId(connection, sourceCode)
                .orElseThrow(() -> new ReadUnavailable("SYNC_BASELINE_REQUIRED",
                        "Nguồn đồng bộ chưa đăng ký hoặc đang tắt."));
        if (!SyncLockProtocol.tryAcquireReadGateShared(connection, sourceId)) {
            throw new ReadUnavailable("SYNC_IN_PROGRESS", "Nguồn đang bắt đầu một lượt đồng bộ.");
        }
        try {
            var result = inspector.evaluateSnapshotGate(connection, sourceId, resources);
            if (!result.eligible()) {
                throw new ReadUnavailable(result.errorCode(), result.detail());
            }
            return new VerifiedSourceContext(sourceId, result.sourceEpoch(), result.asOf());
        } catch (ReadUnavailable rejected) {
            try {
                SyncLockProtocol.releaseReadGateShared(connection, sourceId);
            } catch (SQLException releaseFailure) {
                releaseFailure.addSuppressed(rejected);
                throw releaseFailure;
            }
            throw rejected;
        }
    }

    // Spring suspends these markers with the transaction. An equal, reconstructed record cannot unlock a read.
    // Each acquisition has its own identity, even when the checkpoint values are identical.
    private static final class VerifiedRead implements TransactionSynchronization {
        private final VerifiedSourceContext context;
        private final Set<String> resources;

        private VerifiedRead(VerifiedSourceContext context, Set<String> resources) {
            this.context = context;
            this.resources = resources;
        }
    }

    public static long requireSource(VerifiedSourceContext context, String... resources) {
        if (context == null) {
            throw new IllegalArgumentException("Expected a verified source context");
        }
        requireTransaction();
        for (var item : TransactionSynchronizationManager.getSynchronizations()) {
            if (item instanceof VerifiedRead read && read.context == context
                    && read.resources.containsAll(Set.of(resources))) {
                return context.sourceId();
            }
        }
        throw new IllegalStateException("The current transaction has no verified snapshot for this read");
    }

    private static void requireTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("A caller-managed transaction is required");
        }
    }
}
