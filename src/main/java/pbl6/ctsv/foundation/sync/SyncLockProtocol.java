package pbl6.ctsv.foundation.sync;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import javax.sql.DataSource;

/**
 * Neutral 3-tier SQL Server applock protocol ({@code RCSI=0}, deadlock-free) and {@link GroupLease}
 * enforcing 0 ms startup/shutdown windows and cross-session {@code APPLOCK_TEST} liveness.
 *
 * <ul>
 *   <li>Tier 0 (Session, Exclusive, timeout=0): group / resource locks.</li>
 *   <li>Tier 1 (Transaction, Exclusive, timeout=10000ms): {@code ctsv:sync:dispatch:{sourceId}}.</li>
 *   <li>Tier 2 (Transaction, Shared timeout=0 / Exclusive timeout=configured): {@code ctsv:sync:read-gate:{sourceId}}.</li>
 * </ul>
 */
public final class SyncLockProtocol {

    public static final int DEFAULT_DISPATCH_LOCK_TIMEOUT_MS = 10_000;
    public static final int DEFAULT_READ_GATE_LOCK_TIMEOUT_MS = 30_000;
    static final String NOW_SQL = "TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00')";

    private static final Pattern CONNECT_RETRY_ZERO =
            Pattern.compile("(?i)(?:^|;)connectretrycount=0(?:;|$)");

    private SyncLockProtocol() {}

    static OptionalLong activeSourceId(Connection connection, String sourceCode) throws SQLException {
        String sql = "SELECT id, dang_hoat_dong FROM dbo.he_thong_ngoai WHERE ma = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setNString(1, sourceCode);
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next() || !Boolean.TRUE.equals(rows.getObject(2))) {
                    return OptionalLong.empty();
                }
                return OptionalLong.of(rows.getLong(1));
            }
        }
    }

    public static String groupLock(long sourceId, UUID groupId) {
        return "ctsv:sync:group:" + sourceId + ":" + groupId;
    }

    public static String resourceLock(long sourceId, String resource) {
        return "ctsv.foundation.ct26:" + sourceId + ":" + resource;
    }

    public static String dispatchLock(long sourceId) {
        return "ctsv:sync:dispatch:" + sourceId;
    }

    public static String readGateLock(long sourceId) {
        return "ctsv:sync:read-gate:" + sourceId;
    }

    public static boolean hasConnectRetryDisabled(String jdbcUrl) {
        return jdbcUrl != null && CONNECT_RETRY_ZERO.matcher(jdbcUrl).find();
    }

    public static void verifyDedicatedTarget(Connection connection, String expectedDatabase, String expectedInstance)
            throws SQLException {
        boolean demo = "default@sqlserver".equals(expectedInstance);
        String sql = demo ? """
                SELECT DB_NAME(), SERVERPROPERTY('InstanceName'), CONVERT(sysname,SERVERPROPERTY('MachineName')),
                    CONVERT(sysname,SERVERPROPERTY('ServerName')), @@SERVICENAME,
                    (SELECT CONVERT(sysname,value) FROM sys.extended_properties WHERE class=0 AND name=N'D2Synthetic'),
                    ORIGINAL_LOGIN()
                """ : "SELECT DB_NAME(), CONVERT(nvarchar(128), SERVERPROPERTY('InstanceName'))";
        try (var s = connection.createStatement();
             var r = s.executeQuery(sql)) {
            if (!r.next()
                    || !expectedDatabase.equals(r.getString(1))
                    || expectedInstance == null || expectedInstance.isBlank()
                    || (demo ? !("ctsv_demo".equals(expectedDatabase) && r.getString(2) == null
                            && "sqlserver".equals(r.getString(3)) && "sqlserver".equals(r.getString(4))
                            && "MSSQLSERVER".equals(r.getString(5)) && "ctsv_demo".equals(r.getString(6))
                            && "ctsv_runtime".equals(r.getString(7)))
                            : !expectedInstance.equalsIgnoreCase(r.getString(2)))) {
                throw new IllegalStateException("Unexpected sync database target");
            }
        }
        if (!hasConnectRetryDisabled(connection.getMetaData().getURL())) {
            throw new IllegalStateException("SQL idle reconnect must be disabled for the guarded connection");
        }
    }

    /** Tier 1 lock — acquired only by Group Dispatch TX, reconcileStaleRuns(), and Standalone acquire(). */
    public static void acquireDispatchLock(Connection txConnection, long sourceId) throws SQLException {
        requireExplicitTransaction(txConnection);
        int rc = executeGetAppLock(txConnection, dispatchLock(sourceId), "Exclusive", "Transaction", DEFAULT_DISPATCH_LOCK_TIMEOUT_MS);
        if (rc < 0) {
            throw SyncErrors.providerUnavailable("Không thể lấy khóa điều phối đồng bộ trong thời gian chờ.", null);
        }
    }

    /** Tier 2 Exclusive lock — waits for active Read Path 1 transactions up to {@code timeoutMs}. */
    public static void acquireReadGateExclusive(Connection txConnection, long sourceId, int timeoutMs) throws SQLException {
        requireExplicitTransaction(txConnection);
        int rc = executeGetAppLock(txConnection, readGateLock(sourceId), "Exclusive", "Transaction", timeoutMs);
        if (rc < 0) {
            throw SyncErrors.readerBusy("Đường đọc nhất quán đang hoạt động vượt quá thời gian chờ cổng đọc.");
        }
    }

    /** Tier 2 Shared lock (timeout = 0) — used by Read Path 1; returns false immediately if blocked. */
    public static boolean tryAcquireReadGateShared(Connection txConnection, long sourceId) throws SQLException {
        requireExplicitTransaction(txConnection);
        return executeGetAppLock(txConnection, readGateLock(sourceId), "Shared", "Transaction", 0) >= 0;
    }

    /** Balance only the failed verification's acquisition, preserving earlier reads in this transaction. */
    static void releaseReadGateShared(Connection txConnection, long sourceId) throws SQLException {
        requireExplicitTransaction(txConnection);
        try (var statement = txConnection.prepareStatement("""
                DECLARE @rc int;
                EXEC @rc = sys.sp_releaseapplock @Resource = ?, @LockOwner = 'Transaction';
                SELECT @rc;
                """)) {
            statement.setNString(1, readGateLock(sourceId));
            try (var result = statement.executeQuery()) {
                if (!result.next() || result.getInt(1) < 0 || result.wasNull()) {
                    throw new SQLException("Could not release the rejected snapshot read gate");
                }
            }
        }
    }

    /**
     * Cross-session liveness check using {@code APPLOCK_TEST('public', ?, 'Exclusive', 'Session')}.
     * Returns {@code true} if ANY live session (another connection OR the current connection) holds the lock.
     */
    public static boolean isSessionLockAlive(Connection connection, String lockResource) throws SQLException {
        String sql = """
                SELECT CASE
                    WHEN APPLOCK_TEST('public', ?, 'Exclusive', 'Session') = 0
                         OR APPLOCK_MODE('public', ?, 'Session') = 'Exclusive'
                    THEN 1 ELSE 0 END
                """;
        try (PreparedStatement s = connection.prepareStatement(sql)) {
            s.setNString(1, lockResource);
            s.setNString(2, lockResource);
            try (ResultSet r = s.executeQuery()) {
                return r.next() && r.getInt(1) == 1;
            }
        }
    }

    public static boolean isSessionLockHeldBySelf(Connection connection, String lockResource) throws SQLException {
        try (PreparedStatement s = connection.prepareStatement("SELECT APPLOCK_MODE('public', ?, 'Session')")) {
            s.setNString(1, lockResource);
            try (ResultSet r = s.executeQuery()) {
                return r.next() && "Exclusive".equals(r.getString(1));
            }
        }
    }

    /**
     * Seeks covering filtered index {@code ix_dong_bo_goi_active} (no touch on {@code dong_bo_goi_muc} or run tables)
     * and maps each intersecting resource in {@code targetResources} to its LIVE {@code RUNNING} group ID.
     */
    static Map<String, UUID> findLiveActiveGroupByResource(
            Connection connection,
            long sourceId,
            Collection<String> targetResources) throws SQLException {
        Set<String> targetSet = Set.copyOf(targetResources);
        Map<String, UUID> active = new HashMap<>();
        String sql = """
                SELECT id, tai_nguyen_yeu_cau_json
                FROM dbo.dong_bo_goi
                WHERE he_thong_nguon_id = ?
                  AND trang_thai = N'RUNNING'
                """;
        try (PreparedStatement s = connection.prepareStatement(sql)) {
            s.setLong(1, sourceId);
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) {
                    UUID groupId = UUID.fromString(r.getString(1));
                    List<String> groupResources = SyncResourceRegistry.parseCanonicalJson(r.getString(2));
                    if (intersects(groupResources, targetSet)
                            && isSessionLockAlive(connection, groupLock(sourceId, groupId))) {
                        for (String item : groupResources) {
                            if (targetSet.contains(item)) {
                                active.put(item, groupId);
                            }
                        }
                    }
                }
            }
        }
        return active;
    }

    /**
     * Returns IDs of LIVE {@code RUNNING} groups whose immutable {@code tai_nguyen_yeu_cau_json} intersects
     * {@code targetResources}.
     */
    public static Set<UUID> findLiveOverlappingGroups(
            Connection connection,
            long sourceId,
            Collection<String> targetResources) throws SQLException {
        return new LinkedHashSet<>(findLiveActiveGroupByResource(connection, sourceId, targetResources).values());
    }

    /**
     * Checks {@code GroupLease} lock-manager liveness BEFORE reading {@code dbo.dong_bo_goi} so a dead group fails
     * immediately with 0 table locks, then verifies the group row is {@code RUNNING}, owned as expected, and includes
     * {@code resource} in its immutable {@code tai_nguyen_yeu_cau_json} scope.
     */
    static UUID verifyGroupAliveAndRunning(
            Connection c,
            long sourceId,
            String resource,
            UUID groupId,
            String groupLock,
            UUID expectedGroupOwner) throws SQLException {
        if (!isSessionLockAlive(c, groupLock)) {
            throw new IllegalStateException("STALE_WORKER");
        }
        return verifyGroupRowRunning(c, sourceId, resource, groupId, expectedGroupOwner);
    }

    /**
     * Verifies {@code dbo.dong_bo_goi} is {@code RUNNING}, matches {@code expectedGroupOwner} (when supplied),
     * and includes {@code resource} in its immutable scope JSON. Callers must already have checked group-lock liveness.
     */
    static UUID verifyGroupRowRunning(
            Connection c,
            long sourceId,
            String resource,
            UUID groupId,
            UUID expectedGroupOwner) throws SQLException {
        String sql = """
                SELECT chu_so_huu, trang_thai, tai_nguyen_yeu_cau_json
                FROM dbo.dong_bo_goi
                WHERE id = ? AND he_thong_nguon_id = ?
                """;
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setObject(1, groupId);
            s.setLong(2, sourceId);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next() || !"RUNNING".equals(r.getString(2))) {
                    throw new IllegalStateException("STALE_WORKER");
                }
                UUID actualOwner = UUID.fromString(r.getString(1));
                if (expectedGroupOwner != null && !expectedGroupOwner.equals(actualOwner)) {
                    throw new IllegalStateException("STALE_WORKER");
                }
                if (!SyncResourceRegistry.parseCanonicalJson(r.getString(3)).contains(resource)) {
                    throw new IllegalStateException("STALE_WORKER");
                }
                return actualOwner;
            }
        }
    }

    /**
     * Verifies in a single SQL round-trip that this connection still holds its per-resource Session applock,
     * has no leaked transaction when outside a TX, and (when group-owned) that the owning {@code GroupLease}
     * Session applock is still alive.
     */
    static void requireSession(Connection c, String resourceLock, String groupLock) throws SQLException {
        if (groupLock == null) {
            String sql = "SELECT APPLOCK_MODE('public', ?, 'Session'), @@TRANCOUNT";
            try (PreparedStatement s = c.prepareStatement(sql)) {
                s.setNString(1, resourceLock);
                try (ResultSet r = s.executeQuery()) {
                    if (!r.next() || !"Exclusive".equals(r.getString(1))) {
                        throw new IllegalStateException("STALE_WORKER");
                    }
                    if (c.getAutoCommit() && r.getInt(2) != 0) {
                        throw new IllegalStateException("SQL transaction open before HTTP");
                    }
                }
            }
            return;
        }
        String sql = """
                SELECT APPLOCK_MODE('public', ?, 'Session'),
                       @@TRANCOUNT,
                       CASE WHEN APPLOCK_TEST('public', ?, 'Exclusive', 'Session') = 0
                              OR APPLOCK_MODE('public', ?, 'Session') = 'Exclusive'
                            THEN 1 ELSE 0 END
                """;
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setNString(1, resourceLock);
            s.setNString(2, groupLock);
            s.setNString(3, groupLock);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next() || !"Exclusive".equals(r.getString(1)) || r.getInt(3) != 1) {
                    throw new IllegalStateException("STALE_WORKER");
                }
                if (c.getAutoCommit() && r.getInt(2) != 0) {
                    throw new IllegalStateException("SQL transaction open before HTTP");
                }
            }
        }
    }

    public static Set<String> livePerResourceLocks(
            Connection connection,
            long sourceId,
            Collection<String> targetResources) throws SQLException {
        if (targetResources == null || targetResources.isEmpty()) {
            return Set.of();
        }
        List<String> distinct = List.copyOf(new LinkedHashSet<>(targetResources));
        String tuples = String.join(",", java.util.Collections.nCopies(distinct.size(), "(?, ?)"));
        String sql = """
                SELECT req.tai_nguyen
                FROM (VALUES %s) AS req(tai_nguyen, lock_name)
                WHERE APPLOCK_TEST('public', req.lock_name, 'Exclusive', 'Session') = 0
                   OR APPLOCK_MODE('public', req.lock_name, 'Session') = 'Exclusive'
                """.formatted(tuples);
        Set<String> live = new LinkedHashSet<>();
        try (PreparedStatement s = connection.prepareStatement(sql)) {
            int idx = 1;
            for (String resource : distinct) {
                s.setNString(idx++, resource);
                s.setNString(idx++, resourceLock(sourceId, resource));
            }
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) {
                    live.add(r.getString(1));
                }
            }
        }
        return live;
    }

    public static boolean hasLiveOverlappingPerResourceLock(
            Connection connection,
            long sourceId,
            Collection<String> targetResources) throws SQLException {
        return !livePerResourceLocks(connection, sourceId, targetResources).isEmpty();
    }

    public static GroupLease acquireGroupLease(
            DataSource dedicatedSyncDataSource,
            String expectedDatabase,
            String expectedInstance,
            long sourceId,
            UUID groupId,
            UUID workerOwner) throws SQLException {
        Objects.requireNonNull(dedicatedSyncDataSource, "dedicatedSyncDataSource");
        Objects.requireNonNull(groupId, "groupId");
        Objects.requireNonNull(workerOwner, "workerOwner");
        Connection connection = dedicatedSyncDataSource.getConnection();
        String lockName = groupLock(sourceId, groupId);
        try {
            if (!connection.getAutoCommit()) {
                throw new IllegalStateException("Dedicated group lease connection must start outside a transaction");
            }
            verifyDedicatedTarget(connection, expectedDatabase, expectedInstance);
            int rc = executeGetAppLock(connection, lockName, "Exclusive", "Session", 0);
            if (rc < 0) {
                throw SyncErrors.scopeOverlap("Nhóm đồng bộ đã được giữ bởi phiên khác.");
            }
            return new GroupLease(connection, sourceId, groupId, workerOwner, lockName);
        } catch (SQLException | RuntimeException e) {
            abortAndCloseOnFailure(connection, e);
            throw e;
        }
    }

    /**
     * Releases a SQL Server Session applock safely even when backed by a HikariCP pool: verifies
     * {@code sp_releaseapplock >= 0} (clearing/restoring interrupt flag), and forces {@link Connection#abort}
     * before {@link Connection#close} on any failure so a locked physical session is NEVER recycled to the pool.
     */
    public static void releaseSessionLockAndClose(Connection connection, String lockName) throws SQLException {
        if (connection == null) {
            return;
        }
        boolean mustAbort = false;
        SQLException failure = null;
        boolean interrupted = Thread.interrupted();
        try {
            if (!connection.isClosed()) {
                if (!connection.getAutoCommit()) {
                    connection.rollback();
                    connection.setAutoCommit(true);
                }
                String sql = """
                        IF APPLOCK_MODE('public', ?, 'Session') = 'Exclusive'
                        BEGIN
                            DECLARE @r int;
                            EXEC @r = sys.sp_releaseapplock @Resource = ?, @LockOwner = 'Session';
                            SELECT @r;
                        END
                        ELSE SELECT 0;
                        """;
                try (PreparedStatement s = connection.prepareStatement(sql)) {
                    s.setNString(1, lockName);
                    s.setNString(2, lockName);
                    try (ResultSet r = s.executeQuery()) {
                        if (!r.next() || r.getInt(1) < 0) {
                            mustAbort = true;
                        }
                    }
                }
            }
        } catch (SQLException e) {
            mustAbort = true;
            failure = e;
        } catch (RuntimeException e) {
            mustAbort = true;
            failure = new SQLException("Failed to release SQL Server session applock", e);
        } finally {
            try {
                if (mustAbort) {
                    try {
                        connection.abort(Runnable::run);
                    } catch (SQLException | RuntimeException abortEx) {
                        if (failure != null) {
                            failure.addSuppressed(abortEx);
                        }
                    }
                }
                connection.close();
            } catch (SQLException closeEx) {
                if (failure != null) {
                    failure.addSuppressed(closeEx);
                } else {
                    failure = closeEx;
                }
            } finally {
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    /** Rolls back, aborts (evicting physical session from HikariCP), and closes without masking {@code primary}. */
    public static void abortAndCloseOnFailure(Connection connection, Throwable primary) {
        if (connection == null) {
            return;
        }
        boolean interrupted = Thread.interrupted();
        try {
            try {
                if (!connection.isClosed() && !connection.getAutoCommit()) {
                    connection.rollback();
                }
            } catch (Throwable t) {
                primary.addSuppressed(t);
            }
            try {
                connection.abort(Runnable::run);
            } catch (Throwable t) {
                primary.addSuppressed(t);
            }
            try {
                connection.close();
            } catch (Throwable t) {
                primary.addSuppressed(t);
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** Dedicated SQL connection owning the Tier 0 Session applock across the full lifetime of a sync group. */
    public static final class GroupLease implements AutoCloseable {
        private final Connection connection;
        private final long sourceId;
        private final UUID groupId;
        private final UUID workerOwner;
        private final String lockName;

        private GroupLease(Connection connection, long sourceId, UUID groupId, UUID workerOwner, String lockName) {
            this.connection = connection;
            this.sourceId = sourceId;
            this.groupId = groupId;
            this.workerOwner = workerOwner;
            this.lockName = lockName;
        }

        public Connection connection() {
            return connection;
        }

        public long sourceId() {
            return sourceId;
        }

        public UUID groupId() {
            return groupId;
        }

        public UUID workerOwner() {
            return workerOwner;
        }

        public String lockName() {
            return lockName;
        }

        /** Self-fence inside an active transaction: verifies both Session applock AND RUNNING owner row. */
        public void fenceInTransaction() throws SQLException {
            if (connection.isClosed() || connection.getAutoCommit()) {
                throw new IllegalStateException("STALE_WORKER");
            }
            if (!isSessionLockHeldBySelf(connection, lockName)) {
                throw new IllegalStateException("STALE_WORKER");
            }
            String sql = """
                    SELECT chu_so_huu, trang_thai
                    FROM dbo.dong_bo_goi
                    WHERE id = ? AND he_thong_nguon_id = ?
                    """;
            try (PreparedStatement s = connection.prepareStatement(sql)) {
                s.setObject(1, groupId);
                s.setLong(2, sourceId);
                try (ResultSet r = s.executeQuery()) {
                    if (!r.next()
                            || !workerOwner.toString().equalsIgnoreCase(r.getString(1))
                            || !"RUNNING".equals(r.getString(2))) {
                        throw new IllegalStateException("STALE_WORKER");
                    }
                }
            }
        }

        @Override
        public void close() throws SQLException {
            releaseSessionLockAndClose(connection, lockName);
        }
    }

    private static int executeGetAppLock(
            Connection connection,
            String resource,
            String mode,
            String owner,
            int timeoutMs) throws SQLException {
        // Under mssql-jdbc setAutoCommit(false) (SET IMPLICIT_TRANSACTIONS ON), @@TRANCOUNT stays 0 until a
        // qualifying statement runs; explicitly begin the transaction before a Transaction-owned sp_getapplock.
        String beginPrefix = "Transaction".equals(owner) ? "IF @@TRANCOUNT = 0 BEGIN TRANSACTION; " : "";
        String sql = beginPrefix
                + "DECLARE @r int; EXEC @r = sys.sp_getapplock @Resource = ?, @LockMode = ?, @LockOwner = ?, @LockTimeout = ?; SELECT @r;";
        try (PreparedStatement s = connection.prepareStatement(sql)) {
            s.setNString(1, resource);
            s.setString(2, mode);
            s.setString(3, owner);
            s.setInt(4, timeoutMs);
            try (ResultSet r = s.executeQuery()) {
                return r.next() ? r.getInt(1) : -999;
            }
        }
    }

    private static void requireExplicitTransaction(Connection txConnection) throws SQLException {
        if (txConnection == null || txConnection.isClosed() || txConnection.getAutoCommit()) {
            throw new IllegalStateException("Transaction-scoped applock requires an active SQL transaction");
        }
    }

    private static boolean intersects(List<String> left, Set<String> right) {
        for (String item : left) {
            if (right.contains(item)) {
                return true;
            }
        }
        return false;
    }
}
