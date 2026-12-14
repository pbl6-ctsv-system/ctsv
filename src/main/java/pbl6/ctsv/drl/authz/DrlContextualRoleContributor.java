package pbl6.ctsv.drl.authz;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor;

/**
 * DRL outbound SPI contributor for dynamic contextual roles (SINH_VIEN, LOP_TRUONG, GVCN, KHOA).
 * Uses its own JdbcTemplate with a 2-second per-query timeout (never registers a 2nd @Bean JdbcTemplate),
 * maintains an internal 30-second RLDot lifecycle cache with invalidation hook, and executes 0 queries to RLPhieu.
 */
public final class DrlContextualRoleContributor implements SubsystemContextualRoleContributor {

    public static final int QUERY_TIMEOUT_SECONDS = 2;
    static final Duration ROUND_LIFECYCLE_TTL = Duration.ofSeconds(30);

    private static final int ROUND_STATUS_OPEN = 1;
    private static final int ROUND_STATUS_PUBLISHED = 2;

    public static final String SQL_ROUND_LIFECYCLE = """
            SELECT
                CASE WHEN EXISTS (SELECT 1 FROM dbo.RLDot WHERE TrangThai = 1) THEN 1 ELSE 0 END AS has_active,
                CASE WHEN EXISTS (SELECT 1 FROM dbo.RLDot WHERE TrangThai = 2) THEN 1 ELSE 0 END AS has_historical
            """;

    private static final String SQL_EXISTS_LOP_TRUONG = """
            SELECT CASE WHEN EXISTS (
                SELECT 1
                FROM dbo.RLLopDot l
                JOIN dbo.RLKhoaDot k ON k.ID = l.KhoaDotID
                JOIN dbo.RLDot d ON d.ID = k.DotID
                WHERE l.LopTruongID = ? AND l.LopTruongID IS NOT NULL AND d.TrangThai = ?
            ) THEN 1 ELSE 0 END
            """;

    public static final String SQL_MODE_LOP_TRUONG = """
            SELECT MAX(CASE WHEN d.TrangThai = 1 THEN 2 ELSE 1 END)
            FROM dbo.RLLopDot l
            JOIN dbo.RLKhoaDot k ON k.ID = l.KhoaDotID
            JOIN dbo.RLDot d ON d.ID = k.DotID
            WHERE l.LopTruongID = ? AND l.LopTruongID IS NOT NULL AND d.TrangThai IN (1, 2)
            """;

    private static final String SQL_EXISTS_GVCN = """
            SELECT CASE WHEN EXISTS (
                SELECT 1
                FROM dbo.RLLopDot l
                JOIN dbo.RLKhoaDot k ON k.ID = l.KhoaDotID
                JOIN dbo.RLDot d ON d.ID = k.DotID
                WHERE l.GVCNID = ? AND l.GVCNID IS NOT NULL AND d.TrangThai = ?
            ) THEN 1 ELSE 0 END
            """;

    public static final String SQL_MODE_GVCN = """
            SELECT MAX(CASE WHEN d.TrangThai = 1 THEN 2 ELSE 1 END)
            FROM dbo.RLLopDot l
            JOIN dbo.RLKhoaDot k ON k.ID = l.KhoaDotID
            JOIN dbo.RLDot d ON d.ID = k.DotID
            WHERE l.GVCNID = ? AND l.GVCNID IS NOT NULL AND d.TrangThai IN (1, 2)
            """;

    private static final String SQL_EXISTS_KHOA = """
            SELECT CASE WHEN EXISTS (
                SELECT 1
                FROM dbo.RLKhoaDot k
                JOIN dbo.RLDot d ON d.ID = k.DotID
                WHERE k.DaiDienKhoaID = ? AND k.DaiDienKhoaID IS NOT NULL AND d.TrangThai = ?
            ) THEN 1 ELSE 0 END
            """;

    public static final String SQL_MODE_KHOA = """
            SELECT MAX(CASE WHEN d.TrangThai = 1 THEN 2 ELSE 1 END)
            FROM dbo.RLKhoaDot k
            JOIN dbo.RLDot d ON d.ID = k.DotID
            WHERE k.DaiDienKhoaID = ? AND k.DaiDienKhoaID IS NOT NULL AND d.TrangThai IN (1, 2)
            """;

    private record RoundLifecycleSnapshot(boolean hasActiveRound, boolean hasHistoricalRound, Instant loadedAt) {}

    private record CacheSlot(long epoch, RoundLifecycleSnapshot snapshot) {}

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final Object lifecycleLock = new Object();
    private final AtomicReference<CacheSlot> cacheSlot = new AtomicReference<>(new CacheSlot(0L, null));

    public DrlContextualRoleContributor(DataSource dataSource, Clock clock) {
        this(createTimedJdbcTemplate(dataSource), clock);
    }

    DrlContextualRoleContributor(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc is required");
        this.clock = Objects.requireNonNull(clock, "clock is required");
    }

    private static JdbcTemplate createTimedJdbcTemplate(DataSource dataSource) {
        var template = new JdbcTemplate(Objects.requireNonNull(dataSource, "dataSource is required"));
        template.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
        return template;
    }

    @Override
    public SubsystemCode subsystem() {
        return SubsystemCode.DRL;
    }

    @Override
    public List<DynamicRolePresence> findDynamicRoles(UserIdentity identity) {
        if (identity == null || (identity.studentId() == null && identity.staffId() == null)) {
            return List.of();
        }
        var lifecycle = currentRoundLifecycle();
        if (!lifecycle.hasActiveRound() && !lifecycle.hasHistoricalRound()) {
            return List.of();
        }

        var presences = new ArrayList<DynamicRolePresence>(4);
        if (identity.studentId() != null) {
            long studentId = identity.studentId();
            var studentMode = lifecycle.hasActiveRound() ? AccessMode.ACTIVE : AccessMode.HISTORY_ONLY;
            presences.add(new DynamicRolePresence(DynamicScope.CA_NHAN, DynamicRoleCode.SINH_VIEN, studentMode));

            var monitorMode = resolveAssignmentMode(SQL_EXISTS_LOP_TRUONG, SQL_MODE_LOP_TRUONG, studentId, lifecycle);
            if (monitorMode != null) {
                presences.add(new DynamicRolePresence(DynamicScope.LOP, DynamicRoleCode.LOP_TRUONG, monitorMode));
            }
        }

        if (identity.staffId() != null) {
            long staffId = identity.staffId();
            var advisorMode = resolveAssignmentMode(SQL_EXISTS_GVCN, SQL_MODE_GVCN, staffId, lifecycle);
            if (advisorMode != null) {
                presences.add(new DynamicRolePresence(DynamicScope.LOP, DynamicRoleCode.GVCN, advisorMode));
            }

            var facultyMode = resolveAssignmentMode(SQL_EXISTS_KHOA, SQL_MODE_KHOA, staffId, lifecycle);
            if (facultyMode != null) {
                presences.add(new DynamicRolePresence(DynamicScope.DON_VI, DynamicRoleCode.KHOA, facultyMode));
            }
        }
        return List.copyOf(presences);
    }

    /** Clears the internal RLDot lifecycle cache immediately so the next bootstrap observes round transitions. */
    public void invalidate() {
        cacheSlot.updateAndGet(cur -> new CacheSlot(cur.epoch() + 1L, null));
    }

    /**
     * Hook for DRL-105 (open round 0->1) and DRL-116 (publish round 1->2): clears the RLDot cache after
     * the enclosing transaction commits, or immediately when invoked outside a synchronized transaction.
     */
    public void invalidateAfterCommit() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    invalidate();
                }
            });
            return;
        }
        invalidate();
    }

    int queryTimeoutSeconds() {
        return jdbc.getQueryTimeout();
    }

    private RoundLifecycleSnapshot currentRoundLifecycle() {
        var slot = cacheSlot.get();
        var now = clock.instant();
        if (isFresh(slot.snapshot(), now)) {
            return slot.snapshot();
        }
        synchronized (lifecycleLock) {
            slot = cacheSlot.get();
            now = clock.instant();
            if (isFresh(slot.snapshot(), now)) {
                return slot.snapshot();
            }
            var loaded = loadRoundLifecycle(now);
            cacheSlot.compareAndSet(slot, new CacheSlot(slot.epoch(), loaded));
            return loaded;
        }
    }

    private static boolean isFresh(RoundLifecycleSnapshot snapshot, Instant now) {
        return snapshot != null && now.isBefore(snapshot.loadedAt().plus(ROUND_LIFECYCLE_TTL));
    }

    private RoundLifecycleSnapshot loadRoundLifecycle(Instant loadedAt) {
        var rows = jdbc.query(
                SQL_ROUND_LIFECYCLE,
                (rs, rowNum) -> new RoundLifecycleSnapshot(rs.getInt(1) == 1, rs.getInt(2) == 1, loadedAt));
        if (rows.isEmpty()) {
            return new RoundLifecycleSnapshot(false, false, loadedAt);
        }
        return rows.getFirst();
    }

    private AccessMode resolveAssignmentMode(
            String existsSql, String combinedModeSql, long assigneeId, RoundLifecycleSnapshot lifecycle) {
        if (lifecycle.hasActiveRound() && lifecycle.hasHistoricalRound()) {
            Integer mode = jdbc.queryForObject(combinedModeSql, Integer.class, assigneeId);
            if (mode == null) {
                return null;
            }
            return mode == 2 ? AccessMode.ACTIVE : AccessMode.HISTORY_ONLY;
        }
        if (lifecycle.hasActiveRound() && existsAssignment(existsSql, assigneeId, ROUND_STATUS_OPEN)) {
            return AccessMode.ACTIVE;
        }
        if (lifecycle.hasHistoricalRound() && existsAssignment(existsSql, assigneeId, ROUND_STATUS_PUBLISHED)) {
            return AccessMode.HISTORY_ONLY;
        }
        return null;
    }

    private boolean existsAssignment(String existsSql, long assigneeId, int roundStatus) {
        Integer found = jdbc.queryForObject(existsSql, Integer.class, assigneeId, roundStatus);
        return found != null && found == 1;
    }
}
