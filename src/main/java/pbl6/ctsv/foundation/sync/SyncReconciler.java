package pbl6.ctsv.foundation.sync;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import pbl6.ctsv.shared.audit.AuditWriter;

/**
 * Reconciles stale {@code RUNNING} records across all 3 sync ledger tables ({@code dong_bo_goi},
 * {@code dong_bo_goi_muc}, {@code dong_bo_luot}) using cross-session
 * {@code APPLOCK_TEST} liveness under Tier 1 {@code ctsv:sync:dispatch:{sourceId}}.
 */
public final class SyncReconciler {

    private static final String NOW_SQL = "TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00')";
    private final AuditWriter auditWriter = new AuditWriter();

    public record ReconcileSummary(int groupsInterrupted, int runsInterrupted) {
        public boolean anyChanged() {
            return groupsInterrupted > 0 || runsInterrupted > 0;
        }
    }

    /** Executes reconciliation inside its own dedicated short transaction under Tier 1 dispatch lock. */
    public ReconcileSummary reconcileStandalone(DataSource dataSource, long sourceId, String trigger)
            throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            boolean originalAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                SyncLockProtocol.acquireDispatchLock(connection, sourceId);
                ReconcileSummary summary = reconcileInTransaction(connection, sourceId, trigger);
                connection.commit();
                return summary;
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            } finally {
                connection.setAutoCommit(originalAutoCommit);
            }
        }
    }

    /**
     * Reconciles dead {@code RUNNING} rows across all 3 tables inside an active transaction that already holds
     * Tier 1 {@code ctsv:sync:dispatch:{sourceId}}.
     */
    public ReconcileSummary reconcileInTransaction(Connection txConn, long sourceId, String trigger)
            throws SQLException {
        if (txConn.getAutoCommit()) {
            throw new IllegalStateException("reconcileInTransaction requires an active transaction");
        }
        String safeTrigger = trigger == null || trigger.isBlank() ? "DISPATCH" : trigger.trim();
        int groups = reconcileGroups(txConn, sourceId, safeTrigger);
        int ct26Runs = reconcileCt26Runs(txConn, sourceId);
        return new ReconcileSummary(groups, ct26Runs);
    }

    private int reconcileGroups(Connection txConn, long sourceId, String trigger) throws SQLException {
        // Tier 1 dispatchLock already serializes all reconcilers; omit UPDLOCK/HOLDLOCK on discovery
        // so live non-overlapping groups are never blocked or deadlocked under RCSI=0.
        List<UUID> runningGroups = new ArrayList<>();
        String selectSql = """
                SELECT id
                FROM dbo.dong_bo_goi
                WHERE he_thong_nguon_id = ? AND trang_thai = N'RUNNING'
                """;
        try (PreparedStatement s = txConn.prepareStatement(selectSql)) {
            s.setLong(1, sourceId);
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) {
                    runningGroups.add(UUID.fromString(r.getString(1)));
                }
            }
        }
        int reconciled = 0;
        String interruptedDetail = SyncErrors.defaultDetail("INTERRUPTED");
        for (UUID groupId : runningGroups) {
            if (SyncLockProtocol.isSessionLockAlive(txConn, SyncLockProtocol.groupLock(sourceId, groupId))) {
                continue;
            }
            List<SyncGroupStore.PreRunItem> preRunCt26Items = SyncGroupStore.findRunningCt26ItemsWithoutRun(txConn, groupId);
            String updateRunningItems = """
                    UPDATE m
                    SET m.trang_thai = N'INTERRUPTED',
                        m.so_ban_ghi = COALESCE(l.so_ban_ghi, m.so_ban_ghi),
                        m.ma_loi = COALESCE(m.ma_loi, N'INTERRUPTED'),
                        m.chi_tiet_loi = COALESCE(m.chi_tiet_loi, ?),
                        m.thoi_diem_ket_thuc = COALESCE(m.thoi_diem_ket_thuc, %s)
                    FROM dbo.dong_bo_goi_muc m
                    LEFT JOIN dbo.dong_bo_luot l ON l.id = m.dong_bo_luot_id
                    WHERE m.goi_id = ? AND m.trang_thai = N'RUNNING'
                    """.formatted(NOW_SQL);
            try (PreparedStatement s = txConn.prepareStatement(updateRunningItems)) {
                s.setNString(1, interruptedDetail);
                s.setObject(2, groupId);
                s.executeUpdate();
            }
            for (SyncGroupStore.PreRunItem item : preRunCt26Items) {
                if (!SyncLockProtocol.isSessionLockAlive(txConn, SyncLockProtocol.resourceLock(sourceId, item.resource()))) {
                    DurableSyncStore.recordPreRunReconcileErrorIfNotSuperseded(
                            txConn, sourceId, item.resource(), groupId,
                            "INTERRUPTED", interruptedDetail, item.startedAt());
                }
            }
            String updatePendingItems = """
                    UPDATE dbo.dong_bo_goi_muc
                    SET trang_thai = N'SKIPPED',
                        ma_loi = COALESCE(ma_loi, N'INTERRUPTED'),
                        chi_tiet_loi = COALESCE(chi_tiet_loi, N'Bỏ qua do nhóm đồng bộ bị gián đoạn trước khi thực thi.'),
                        thoi_diem_ket_thuc = COALESCE(thoi_diem_ket_thuc, %s)
                    WHERE goi_id = ? AND trang_thai = N'PENDING'
                    """.formatted(NOW_SQL);
            try (PreparedStatement s = txConn.prepareStatement(updatePendingItems)) {
                s.setObject(1, groupId);
                s.executeUpdate();
            }

            SyncGroupOrchestrator.GroupSummaryCounts counts = SyncGroupStore.readItemCounts(txConn, groupId);
            String updateGroupSql = """
                    UPDATE dbo.dong_bo_goi
                    SET trang_thai = N'INTERRUPTED',
                        so_muc_thanh_cong = ?,
                        so_muc_that_bai = ?,
                        so_muc_bo_qua = ?,
                        so_muc_gian_doan = ?,
                        ma_loi = N'INTERRUPTED',
                        chi_tiet_loi = ?,
                        thoi_diem_ket_thuc = %s
                    WHERE id = ? AND trang_thai = N'RUNNING'
                    """.formatted(NOW_SQL);
            try (PreparedStatement s = txConn.prepareStatement(updateGroupSql)) {
                s.setInt(1, counts.succeeded());
                s.setInt(2, counts.failed());
                s.setInt(3, counts.skipped());
                s.setInt(4, counts.interrupted());
                s.setNString(5, interruptedDetail);
                s.setObject(6, groupId);
                if (s.executeUpdate() == 1) {
                    Map<String, String> details = new LinkedHashMap<>();
                    details.put("previous_status", "RUNNING");
                    details.put("new_status", "INTERRUPTED");
                    details.put("trigger", trigger);
                    auditWriter.append(
                            txConn,
                            null,
                            sourceId,
                            null,
                            "SYNC_GROUP_RECONCILED",
                            "dong_bo_goi",
                            groupId.toString(),
                            "Reconcile stale running sync group (" + trigger + ")",
                            details);
                    reconciled++;
                }
            }
        }
        return reconciled;
    }

    private int reconcileCt26Runs(Connection txConn, long sourceId) throws SQLException {
        // Select ONLY (id, tai_nguyen) covered 100% by ix_dong_bo_luot_running without UPDLOCK/HOLDLOCK:
        // avoids any Key Lookup or PK lock on LIVE runs held by DurableSyncStore.page(), eliminating Error 1205.
        record CandidateRun(UUID id, String resource) {}
        List<CandidateRun> candidates = new ArrayList<>();
        String selectSql = """
                SELECT id, tai_nguyen
                FROM dbo.dong_bo_luot
                WHERE he_thong_nguon_id = ? AND trang_thai = 'RUNNING'
                """;
        try (PreparedStatement s = txConn.prepareStatement(selectSql)) {
            s.setLong(1, sourceId);
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) {
                    candidates.add(new CandidateRun(UUID.fromString(r.getString(1)), r.getString(2)));
                }
            }
        }
        int reconciled = 0;
        String detail = SyncErrors.defaultDetail("INTERRUPTED");
        for (CandidateRun run : candidates) {
            if (SyncLockProtocol.isSessionLockAlive(txConn, SyncLockProtocol.resourceLock(sourceId, run.resource()))) {
                continue;
            }
            String updateRunSql = """
                    UPDATE dbo.dong_bo_luot
                    SET trang_thai = 'INTERRUPTED',
                        ma_loi = COALESCE(ma_loi, N'INTERRUPTED'),
                        chi_tiet_loi = COALESCE(chi_tiet_loi, ?),
                        thoi_diem_ket_thuc = %s
                    OUTPUT inserted.the_he, inserted.goi_id
                    WHERE id = ? AND trang_thai = 'RUNNING'
                    """.formatted(NOW_SQL);
            try (PreparedStatement s = txConn.prepareStatement(updateRunSql)) {
                s.setNString(1, detail);
                s.setObject(2, run.id());
                try (ResultSet out = s.executeQuery()) {
                    if (out.next()) {
                        long generation = out.getLong(1);
                        String goiRaw = out.getString(2);
                        UUID groupId = goiRaw == null ? null : UUID.fromString(goiRaw);
                        // Only record INTERRUPTED on dong_bo_trang_thai when the crashed run matches current generation,
                        // preventing a stale older run from overwriting a newer successful run's clean error columns.
                        String updateStateSql = """
                                UPDATE dbo.dong_bo_trang_thai
                                SET ma_loi_cuoi = N'INTERRUPTED',
                                    chi_tiet_loi_cuoi = ?,
                                    thoi_diem_loi_cuoi = %s,
                                    goi_loi_cuoi_id = ?
                                WHERE he_thong_nguon_id = ? AND tai_nguyen = ? AND the_he = ?
                                """.formatted(NOW_SQL);
                        try (PreparedStatement stateStmt = txConn.prepareStatement(updateStateSql)) {
                            stateStmt.setNString(1, detail);
                            if (groupId == null) {
                                stateStmt.setNull(2, Types.VARCHAR);
                            } else {
                                stateStmt.setObject(2, groupId);
                            }
                            stateStmt.setLong(3, sourceId);
                            stateStmt.setNString(4, run.resource());
                            stateStmt.setLong(5, generation);
                            stateStmt.executeUpdate();
                        }
                        reconciled++;
                    }
                }
            }
        }
        return reconciled;
    }
}
