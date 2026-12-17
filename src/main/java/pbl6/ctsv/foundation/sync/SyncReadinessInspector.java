package pbl6.ctsv.foundation.sync;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * All 27 resources share the same fenced checkpoint and error state.
 * Designed to avoid touching non-intersecting rows so non-overlapping syncs never block Read Path 1 under {@code RCSI=0}.
 */
public final class SyncReadinessInspector {

    public record ResourceSnapshot(
            SyncErrors.ResourceStatus status,
            boolean readEligible,
            String readIneligibleReason,
            boolean dirty,
            UUID sourceEpoch,
            Long ctVersion,
            OffsetDateTime lastSuccessAt,
            String lastErrorCode,
            OffsetDateTime lastErrorAt,
            UUID lastErrorGroupId,
            UUID activeGroupId,
            boolean liveLock) {

        public boolean hasCompletedCheckpoint() {
            return sourceEpoch != null && ctVersion != null;
        }
    }

    public record GateEvaluation(
            boolean eligible,
            String errorCode,
            String detail,
            UUID sourceEpoch,
            OffsetDateTime asOf) {}

    /**
     * Evaluates Read Path 1 snapshot gate conditions (contract §2.5 steps 3–4) ONLY on {@code requiredResources},
     * never touching {@code dong_bo_goi_muc}, {@code dong_bo_luot}, or unrelated resource rows.
     */
    public GateEvaluation evaluateSnapshotGate(Connection txConn, long sourceId, Set<String> requiredResources)
            throws SQLException {
        if (requiredResources == null || requiredResources.isEmpty()) {
            throw new IllegalArgumentException("requiredResources must be non-empty");
        }
        for (String resource : requiredResources) {
            if (!SyncResourceRegistry.contains(resource)) {
                throw new IllegalArgumentException("Unknown sync resource: " + resource);
            }
        }
        List<String> ordered = SyncResourceRegistry.sortByDagOrder(requiredResources);
        if (!SyncLockProtocol.findLiveOverlappingGroups(txConn, sourceId, ordered).isEmpty()
                || SyncLockProtocol.hasLiveOverlappingPerResourceLock(txConn, sourceId, ordered)) {
            return new GateEvaluation(
                    false,
                    "SYNC_IN_PROGRESS",
                    "Đang có lượt hoặc nhóm đồng bộ tác động tới tập tài nguyên yêu cầu.",
                    null,
                    null);
        }

        // Read Path 1 (RCSI=0) avoids touching dong_bo_goi_muc.
        Map<String, ResourceSnapshot> snapshots = inspectResources(txConn, sourceId, ordered, false);
        for (String resource : ordered) {
            ResourceSnapshot snap = snapshots.get(resource);
            if (snap.dirty()) {
                return new GateEvaluation(
                        false,
                        "SYNC_DATA_INCONSISTENT",
                        "Tài nguyên '" + resource + "' đang ở trạng thái ghi dở sau lỗi/gián đoạn; cần đồng bộ phục hồi.",
                        null,
                        null);
            }
        }
        Set<UUID> epochs = new LinkedHashSet<>();
        OffsetDateTime latestAsOf = null;
        for (String resource : ordered) {
            ResourceSnapshot snap = snapshots.get(resource);
            if (!snap.hasCompletedCheckpoint()) {
                return new GateEvaluation(
                        false,
                        "SYNC_BASELINE_REQUIRED",
                        "Tài nguyên '" + resource + "' chưa hoàn tất baseline đồng bộ từ nguồn Đào tạo.",
                        null,
                        null);
            }
            epochs.add(snap.sourceEpoch());
            if (snap.lastSuccessAt() != null && (latestAsOf == null || snap.lastSuccessAt().isAfter(latestAsOf))) {
                latestAsOf = snap.lastSuccessAt();
            }
        }
        if (epochs.size() > 1) {
            return new GateEvaluation(
                    false,
                    "SYNC_EPOCH_MISMATCH",
                    "Các tài nguyên đầu vào đang lệch thế hệ nguồn Đào tạo (source_epoch); cần đồng bộ lại cho thống nhất.",
                    null,
                    null);
        }
        return new GateEvaluation(true, null, null, epochs.iterator().next(), latestAsOf);
    }

    /** Verifies every transitive external ancestor is idle (not running), clean, and on a single source_epoch. */
    public void assertExternalParentsClean(Connection txConn, long sourceId, Collection<String> targetResources)
            throws SQLException {
        Set<String> externalAncestors = SyncResourceRegistry.transitiveExternalAncestors(targetResources);
        if (externalAncestors.isEmpty()) {
            return;
        }
        Map<String, ResourceSnapshot> snapshots = inspectResources(txConn, sourceId, externalAncestors, true);
        Set<UUID> parentEpochs = new LinkedHashSet<>();
        for (String parent : externalAncestors) {
            ResourceSnapshot snap = snapshots.get(parent);
            if (snap != null && (snap.liveLock() || snap.activeGroupId() != null)) {
                throw SyncErrors.parentNotReady(
                        "Tài nguyên cha '" + parent + "' đang có lượt hoặc nhóm đồng bộ hoạt động; chờ cha hoàn tất trước.");
            }
            if (snap == null || !snap.hasCompletedCheckpoint()) {
                throw SyncErrors.parentNotReady(
                        "Tài nguyên cha '" + parent + "' chưa hoàn tất checkpoint sạch trước khi chạy nhánh phụ thuộc.");
            }
            if (snap.dirty()) {
                throw SyncErrors.parentNotReady(
                        "Tài nguyên cha '" + parent + "' đang có dữ liệu ghi dở (dirty); cần đồng bộ phục hồi cha trước.");
            }
            parentEpochs.add(snap.sourceEpoch());
        }
        if (parentEpochs.size() > 1) {
            throw SyncErrors.parentNotReady(
                    "Các tài nguyên cha ngoài nhóm đang lệch thế hệ nguồn (source_epoch); cần đồng bộ thống nhất trước.");
        }
    }

    /** Inspects the requested subset (or all 27) resources in exact DAG order. */
    public Map<String, ResourceSnapshot> inspectResources(
            Connection conn,
            long sourceId,
            Collection<String> requestedResources,
            boolean checkLiveGroupOverlap) throws SQLException {
        List<String> ordered = SyncResourceRegistry.sortByDagOrder(requestedResources);
        Map<String, UUID> activeGroupByResource = checkLiveGroupOverlap
                ? SyncLockProtocol.findLiveActiveGroupByResource(conn, sourceId, ordered)
                : Map.of();
        Set<String> livePerResourceLocks = checkLiveGroupOverlap
                ? SyncLockProtocol.livePerResourceLocks(conn, sourceId, ordered)
                : Set.of();

        var ct26Rows = ordered.isEmpty() ? Map.<String, Ct26Row>of() : readCt26StateRows(conn, sourceId, ordered);
        Map<String, ResourceSnapshot> result = new LinkedHashMap<>();
        for (String resource : ordered) {
            UUID activeGroupId = activeGroupByResource.get(resource);
            boolean liveLock = checkLiveGroupOverlap && (activeGroupId != null
                    || livePerResourceLocks.contains(resource));
            var row = ct26Rows.get(resource);
            boolean interrupted = checkLiveGroupOverlap && !liveLock && row != null && row.dirty()
                    && row.lastErrorCode() == null && hasUnfinishedRun(conn, sourceId, resource);
            result.put(resource, buildSnapshot(row, activeGroupId, liveLock, interrupted));
        }
        return result;
    }

    /** Read-only probe (0 DB writes) detecting whether any stale dead {@code RUNNING} record exists. */
    public boolean hasDeadRunningRecords(Connection conn, long sourceId) throws SQLException {
        String groupSql = "SELECT id FROM dbo.dong_bo_goi WHERE he_thong_nguon_id = ? AND trang_thai = N'RUNNING'";
        try (PreparedStatement s = conn.prepareStatement(groupSql)) {
            s.setLong(1, sourceId);
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) {
                    UUID groupId = UUID.fromString(r.getString(1));
                    if (!SyncLockProtocol.isSessionLockAlive(conn, SyncLockProtocol.groupLock(sourceId, groupId))) {
                        return true;
                    }
                }
            }
        }
        String ctSql = "SELECT DISTINCT tai_nguyen FROM dbo.dong_bo_luot WHERE he_thong_nguon_id = ? AND trang_thai = 'RUNNING'";
        try (PreparedStatement s = conn.prepareStatement(ctSql)) {
            s.setLong(1, sourceId);
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) {
                    String resource = r.getString(1);
                    if (!SyncLockProtocol.isSessionLockAlive(conn, SyncLockProtocol.resourceLock(sourceId, resource))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Verifies all direct DAG parents of a registered CT-26 resource are clean ({@code dang_ghi_do = 0}),
     * have a completed checkpoint ({@code ct_version IS NOT NULL}), and match {@code childEpoch} in a single
     * batched {@code FORCESEEK} query. Hold shared locks through page commit or rollback so
     * siblings can validate the same parent but no writer can invalidate that decision.
     *
     * @return {@code true} iff {@code resource} is registered in {@link SyncResourceRegistry} and its direct DAG
     *         parents were verified; {@code false} for non-registry synthetic targets so callers stay fail-closed.
     */
    static boolean verifyDagParentsInTransaction(
            Connection c, long sourceId, String resource, UUID childEpoch) throws SQLException {
        if (!SyncResourceRegistry.contains(resource)) {
            return false;
        }
        List<String> parents = SyncResourceRegistry.entry(resource).parents();
        if (parents.isEmpty()) {
            return true;
        }
        String tuples = String.join(",", Collections.nCopies(parents.size(), "(?)"));
        String sql = """
                SELECT t.tai_nguyen, t.source_epoch, t.ct_version, t.dang_ghi_do
                FROM (VALUES %s) AS req(tai_nguyen)
                INNER LOOP JOIN dbo.dong_bo_trang_thai AS t
                  WITH (HOLDLOCK, ROWLOCK, FORCESEEK (pk_dong_bo_trang_thai (he_thong_nguon_id, tai_nguyen)))
                  ON t.he_thong_nguon_id = ? AND t.tai_nguyen = req.tai_nguyen
                """.formatted(tuples);
        int matchedClean = 0;
        try (PreparedStatement s = c.prepareStatement(sql)) {
            for (int i = 0; i < parents.size(); i++) {
                s.setNString(i + 1, parents.get(i));
            }
            s.setLong(parents.size() + 1, sourceId);
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) {
                    String epochRaw = r.getString(2);
                    Object ctVersion = r.getObject(3);
                    boolean dirty = r.getBoolean(4);
                    if (epochRaw == null || ctVersion == null || dirty
                            || !childEpoch.toString().equalsIgnoreCase(epochRaw)) {
                        throw new IllegalStateException("FK_MAPPING_REQUIRED: parent dirty/checkpoint/epoch");
                    }
                    matchedClean++;
                }
            }
        }
        if (matchedClean != parents.size()) {
            throw new IllegalStateException("FK_MAPPING_REQUIRED: parent dirty/checkpoint/epoch");
        }
        return true;
    }

    private record Ct26Row(
            UUID sourceEpoch,
            Long ctVersion,
            boolean dirty,
            OffsetDateTime lastSuccessAt,
            String lastErrorCode,
            OffsetDateTime lastErrorAt,
            UUID lastErrorGroupId) {}

    private Map<String, Ct26Row> readCt26StateRows(Connection conn, long sourceId, List<String> ct26Names)
            throws SQLException {
        // Under RCSI=0, IN (...) on a small single-page table degrades to a range seek on he_thong_nguon_id,
        // touching unrelated X-locked rows (e.g. a non-overlapping running sync). Force exact 2-column PK seeks.
        String valueTuples = String.join(",", Collections.nCopies(ct26Names.size(), "(?)"));
        String sql = """
                SELECT t.tai_nguyen, t.source_epoch, t.ct_version, t.dang_ghi_do,
                       t.thoi_diem_thanh_cong_cuoi, t.ma_loi_cuoi, t.thoi_diem_loi_cuoi, t.goi_loi_cuoi_id
                FROM (VALUES %s) AS req(tai_nguyen)
                INNER LOOP JOIN dbo.dong_bo_trang_thai AS t WITH (FORCESEEK (pk_dong_bo_trang_thai (he_thong_nguon_id, tai_nguyen)))
                  ON t.he_thong_nguon_id = ? AND t.tai_nguyen = req.tai_nguyen
                """.formatted(valueTuples);
        Map<String, Ct26Row> rows = new HashMap<>();
        try (PreparedStatement s = conn.prepareStatement(sql)) {
            for (int i = 0; i < ct26Names.size(); i++) {
                s.setNString(i + 1, ct26Names.get(i));
            }
            s.setLong(ct26Names.size() + 1, sourceId);
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) {
                    String resource = r.getString(1);
                    String epochRaw = r.getString(2);
                    Object verObj = r.getObject(3);
                    boolean dirty = r.getBoolean(4);
                    OffsetDateTime lastSuccessAt = r.getObject(5, OffsetDateTime.class);
                    String errCode = r.getString(6);
                    OffsetDateTime errAt = r.getObject(7, OffsetDateTime.class);
                    String errGroupRaw = r.getString(8);
                    rows.put(resource, new Ct26Row(
                            epochRaw == null ? null : UUID.fromString(epochRaw),
                            verObj == null ? null : ((Number) verObj).longValue(),
                            dirty,
                            lastSuccessAt,
                            errCode,
                            errAt,
                            errGroupRaw == null ? null : UUID.fromString(errGroupRaw)));
                }
            }
        }
        return rows;
    }

    private boolean hasUnfinishedRun(Connection conn, long sourceId, String resource) throws SQLException {
        try (var statement = conn.prepareStatement("""
                SELECT 1 FROM dbo.dong_bo_luot
                WHERE he_thong_nguon_id=? AND tai_nguyen=? AND trang_thai='RUNNING'
                """)) {
            statement.setLong(1, sourceId);
            statement.setNString(2, resource);
            try (var rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    private static ResourceSnapshot buildSnapshot(
            Ct26Row row, UUID activeGroupId, boolean liveLock, boolean interrupted) {
        UUID epoch = row == null ? null : row.sourceEpoch();
        Long version = row == null ? null : row.ctVersion();
        boolean dirty = row != null && row.dirty();
        OffsetDateTime lastSuccessAt = row == null ? null : row.lastSuccessAt();
        String errCode = row == null ? null : row.lastErrorCode();
        // A partial commit without a live writer is already unsafe before the reconciler runs.
        if (interrupted) errCode = "INTERRUPTED";
        boolean hasCheckpoint = epoch != null && version != null;
        boolean hasOpenError = errCode != null && !errCode.isBlank();

        // Priority rules matching contract.md §3.2(1)
        SyncErrors.ResourceStatus status;
        if (liveLock || activeGroupId != null) {
            status = SyncErrors.ResourceStatus.RUNNING;
        } else if (hasOpenError) {
            status = SyncErrors.statusForErrorCode(errCode);
        } else if (dirty) {
            status = SyncErrors.ResourceStatus.TRANSIENT_ERROR;
        } else if (!hasCheckpoint) {
            status = SyncErrors.ResourceStatus.UNINITIALIZED;
        } else {
            status = SyncErrors.ResourceStatus.READY;
        }

        boolean readEligible;
        String ineligibleReason;
        if (liveLock || activeGroupId != null) {
            readEligible = false;
            ineligibleReason = "SYNC_IN_PROGRESS";
        } else if (dirty) {
            readEligible = false;
            ineligibleReason = "SYNC_DATA_INCONSISTENT";
        } else if (!hasCheckpoint) {
            readEligible = false;
            ineligibleReason = "SYNC_BASELINE_REQUIRED";
        } else {
            readEligible = true;
            ineligibleReason = null;
        }

        return new ResourceSnapshot(status, readEligible, ineligibleReason, dirty, epoch, version, lastSuccessAt,
                errCode, row == null ? null : row.lastErrorAt(), row == null ? null : row.lastErrorGroupId(),
                activeGroupId, liveLock);
    }
}
