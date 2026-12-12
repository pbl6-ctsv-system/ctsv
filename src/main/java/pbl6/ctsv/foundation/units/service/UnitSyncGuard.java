package pbl6.ctsv.foundation.units.service;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import javax.sql.DataSource;
import pbl6.ctsv.foundation.sync.SyncErrors;
import pbl6.ctsv.foundation.sync.SyncLockProtocol;

/** A dedicated physical SQL connection owns both the Session applock and all page writes. */
public final class UnitSyncGuard {

    private final DataSource source;
    private final String database;
    private final String instance;
    private final int readGateLockTimeoutMs;

    public UnitSyncGuard(DataSource source, String database, String instance) {
        this(source, database, instance, SyncLockProtocol.DEFAULT_READ_GATE_LOCK_TIMEOUT_MS);
    }

    public UnitSyncGuard(DataSource source, String database, String instance, int readGateLockTimeoutMs) {
        this.source = source;
        this.database = database;
        this.instance = instance;
        this.readGateLockTimeoutMs = readGateLockTimeoutMs;
    }

    /** Standalone acquisition: Tier 0 -> Tier 1 (dispatch) -> live group overlap check -> Tier 2 (read-gate). */
    public Handle acquire(long sourceId) throws SQLException {
        return acquireInternal(sourceId, false);
    }

    /** Group-owned acquisition: Tier 0 ONLY (Group Dispatch TX already passed Tier 1/2 and holds GroupLease). */
    public Handle acquireInGroup(long sourceId) throws SQLException {
        return acquireInternal(sourceId, true);
    }

    private Handle acquireInternal(long sourceId, boolean inGroup) throws SQLException {
        if (sourceId < 1) {
            throw new IllegalArgumentException("Source system is required");
        }
        Connection c = source.getConnection();
        try {
            if (!c.getAutoCommit()) {
                throw new IllegalStateException("Dedicated sync connection must start outside a transaction");
            }
            SyncLockProtocol.verifyDedicatedTarget(c, database, instance);
            String resource = SyncLockProtocol.unitsLock(sourceId);
            String lockSql = "DECLARE @r int; EXEC @r = sys.sp_getapplock @Resource = ?,"
                    + " @LockMode = 'Exclusive', @LockOwner = 'Session', @LockTimeout = 0; SELECT @r;";
            try (PreparedStatement s = c.prepareStatement(lockSql)) {
                s.setNString(1, resource);
                try (ResultSet r = s.executeQuery()) {
                    if (!r.next() || r.getInt(1) < 0) {
                        throw new BusyException();
                    }
                }
            }
            if (!inGroup) {
                c.setAutoCommit(false);
                SyncLockProtocol.acquireDispatchLock(c, sourceId);
                if (!SyncLockProtocol.findLiveOverlappingGroups(c, sourceId, List.of("units")).isEmpty()) {
                    throw SyncErrors.scopeOverlap("Tài nguyên units đang thuộc một nhóm đồng bộ đang hoạt động.");
                }
                SyncLockProtocol.acquireReadGateExclusive(c, sourceId, readGateLockTimeoutMs);
                c.commit();
                c.setAutoCommit(true);
            }
            return new Handle(c, resource);
        } catch (SQLException | RuntimeException e) {
            SyncLockProtocol.abortAndCloseOnFailure(c, e);
            throw e;
        }
    }

    public static final class BusyException extends IllegalStateException {
        public BusyException() {
            super("Units sync is already running");
        }
    }

    public static final class Handle implements AutoCloseable {
        private final Connection connection;
        private final String resource;

        private Handle(Connection connection, String resource) {
            this.connection = connection;
            this.resource = resource;
        }

        public Connection connection() {
            return connection;
        }

        public void beforeHttp() throws SQLException {
            if (connection.isClosed() || !connection.getAutoCommit()) {
                throw new IllegalStateException("Sync connection unavailable or transaction open before HTTP");
            }
            try (PreparedStatement s = connection.prepareStatement(
                    "SELECT APPLOCK_MODE('public', ?, 'Session'), @@TRANCOUNT")) {
                s.setNString(1, resource);
                try (ResultSet r = s.executeQuery()) {
                    if (!r.next() || !"Exclusive".equals(r.getString(1)) || r.getInt(2) != 0) {
                        throw new IllegalStateException("Sync lock lost or transaction open before HTTP");
                    }
                }
            }
        }

        public void begin() throws SQLException {
            if (!connection.getAutoCommit()) {
                throw new IllegalStateException("Previous sync transaction is still open");
            }
            connection.setAutoCommit(false);
            try (PreparedStatement s = connection.prepareStatement(
                    "SELECT APPLOCK_MODE('public', ?, 'Session')")) {
                s.setNString(1, resource);
                try (ResultSet r = s.executeQuery()) {
                    if (!r.next() || !"Exclusive".equals(r.getString(1))) {
                        throw new IllegalStateException("Sync lock was lost");
                    }
                }
            }
        }

        @Override
        public void close() throws SQLException {
            SyncLockProtocol.releaseSessionLockAndClose(connection, resource);
        }
    }
}
