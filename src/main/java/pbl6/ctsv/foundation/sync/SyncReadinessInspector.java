package pbl6.ctsv.foundation.sync;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import pbl6.ctsv.foundation.units.service.UnitSyncService;

/**
 * Neutral state & readiness inspector across all 25 resources (24 CT-26 from {@code dbo.dong_bo_trang_thai}
 * + {@code units} exclusively from {@code dbo.dot_dong_bo} via {@code ix_dot_dong_bo_units_state}).
 * Designed to avoid touching non-intersecting rows so non-overlapping syncs never block Read Path 1 under {@code RCSI=0}.
 */
public final class SyncReadinessInspector {

    public record ResourceSnapshot(
            String resource,
            SyncResourceRegistry.Domain domain,
            int dagOrder,
            List<String> parents,
            SyncErrors.ResourceStatus status,
            boolean readEligible,
            String readIneligibleReason,
            boolean dirty,
            UUID sourceEpoch,
            Long ctVersion,
            OffsetDateTime lastSuccessAt,
            UUID bootstrapSourceEpoch,
            String lastErrorCode,
            String lastErrorDetail,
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

        // Read Path 1 (RCSI=0): includeDiagnostics=false avoids touching dong_bo_goi_muc.
        Map<String, ResourceSnapshot> snapshots = inspectResourcesInternal(txConn, sourceId, ordered, false, false);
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
        Map<String, ResourceSnapshot> snapshots = inspectResourcesInternal(txConn, sourceId, externalAncestors, true, false);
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

    /** Inspects the requested subset (or all 25) resources in exact DAG order. */
    public Map<String, ResourceSnapshot> inspectResources(
            Connection conn,
            long sourceId,
            Collection<String> requestedResources,
            boolean checkLiveGroupOverlap) throws SQLException {
        return inspectResourcesInternal(conn, sourceId, requestedResources, checkLiveGroupOverlap, true);
    }

    private Map<String, ResourceSnapshot> inspectResourcesInternal(
            Connection conn,
            long sourceId,
            Collection<String> requestedResources,
            boolean checkLiveGroupOverlap,
            boolean includeDiagnostics) throws SQLException {
        List<String> ordered = SyncResourceRegistry.sortByDagOrder(requestedResources);
        Map<String, UUID> activeGroupByResource = checkLiveGroupOverlap
                ? findActiveGroupByResource(conn, sourceId, ordered)
                : Map.of();

        List<String> ct26Names = new ArrayList<>();
        boolean includeUnits = false;
        for (String name : ordered) {
            if ("units".equals(name)) {
                includeUnits = true;
            } else {
                ct26Names.add(name);
            }
        }

        Map<String, Ct26Row> ct26Rows = ct26Names.isEmpty()
                ? Map.of()
                : readCt26StateRows(conn, sourceId, ct26Names);
        boolean unitsLiveLock = includeUnits && checkLiveGroupOverlap
                && (activeGroupByResource.containsKey("units")
                || SyncLockProtocol.isSessionLockAlive(conn, SyncLockProtocol.unitsLock(sourceId)));
        UnitsStateRow unitsRow = includeUnits
                ? readUnitsStateRow(conn, sourceId, unitsLiveLock, includeDiagnostics)
                : null;

        Map<String, ResourceSnapshot> result = new LinkedHashMap<>();
        for (String resource : ordered) {
            SyncResourceRegistry.Entry entry = SyncResourceRegistry.entry(resource);
            UUID activeGroupId = activeGroupByResource.get(resource);
            boolean liveLock = entry.isUnits()
                    ? unitsLiveLock
                    : (checkLiveGroupOverlap
                    && (activeGroupId != null
                    || SyncLockProtocol.isSessionLockAlive(conn, SyncLockProtocol.resourceLock(sourceId, resource))));

            if (entry.isUnits()) {
                result.put(resource, buildSnapshot(entry, unitsRow, activeGroupId, liveLock));
            } else {
                result.put(resource, buildSnapshot(entry, ct26Rows.get(resource), activeGroupId, liveLock));
            }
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
                    if (!SyncLockProtocol.isSessionLockAlive(conn, SyncLockProtocol.ct26Lock(sourceId, resource))) {
                        return true;
                    }
                }
            }
        }
        String unitsSql = """
                SELECT TOP (1) 1
                FROM dbo.dot_dong_bo
                WHERE he_thong_nguon_id = ? AND loai_doi_tuong = N'units' AND trang_thai = N'running'
                """;
        try (PreparedStatement s = conn.prepareStatement(unitsSql)) {
            s.setLong(1, sourceId);
            try (ResultSet r = s.executeQuery()) {
                if (r.next() && !SyncLockProtocol.isSessionLockAlive(conn, SyncLockProtocol.unitsLock(sourceId))) {
                    return true;
                }
            }
        }
        return false;
    }

    private Map<String, UUID> findActiveGroupByResource(Connection conn, long sourceId, List<String> ordered)
            throws SQLException {
        Set<String> targetSet = Set.copyOf(ordered);
        Map<String, UUID> active = new HashMap<>();
        String sql = """
                SELECT id, tai_nguyen_yeu_cau_json
                FROM dbo.dong_bo_goi
                WHERE he_thong_nguon_id = ? AND trang_thai = N'RUNNING'
                """;
        try (PreparedStatement s = conn.prepareStatement(sql)) {
            s.setLong(1, sourceId);
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) {
                    UUID groupId = UUID.fromString(r.getString(1));
                    List<String> groupResources = SyncResourceRegistry.parseCanonicalJson(r.getString(2));
                    boolean intersects = groupResources.stream().anyMatch(targetSet::contains);
                    if (intersects && SyncLockProtocol.isSessionLockAlive(conn, SyncLockProtocol.groupLock(sourceId, groupId))) {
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

    private record Ct26Row(
            UUID sourceEpoch,
            Long ctVersion,
            boolean dirty,
            UUID bootstrapSourceEpoch,
            OffsetDateTime lastSuccessAt,
            String lastErrorCode,
            String lastErrorDetail,
            OffsetDateTime lastErrorAt,
            UUID lastErrorGroupId) {}

    private record UnitsStateRow(
            UUID sourceEpoch,
            Long ctVersion,
            boolean dirty,
            UUID bootstrapSourceEpoch,
            OffsetDateTime lastSuccessAt,
            String lastErrorCode,
            String lastErrorDetail,
            OffsetDateTime lastErrorAt,
            UUID lastErrorGroupId) {}

    private Map<String, Ct26Row> readCt26StateRows(Connection conn, long sourceId, List<String> ct26Names)
            throws SQLException {
        // Under RCSI=0, IN (...) on a small single-page table degrades to a range seek on he_thong_nguon_id,
        // touching unrelated X-locked rows (e.g. a non-overlapping running sync). Force exact 2-column PK seeks.
        String valueTuples = String.join(",", Collections.nCopies(ct26Names.size(), "(?)"));
        String sql = """
                SELECT t.tai_nguyen, t.source_epoch, t.ct_version, t.dang_ghi_do, t.bootstrap_source_epoch,
                       t.thoi_diem_thanh_cong_cuoi, t.ma_loi_cuoi, t.chi_tiet_loi_cuoi, t.thoi_diem_loi_cuoi, t.goi_loi_cuoi_id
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
                    String bootRaw = r.getString(5);
                    OffsetDateTime lastSuccessAt = r.getObject(6, OffsetDateTime.class);
                    String errCode = r.getString(7);
                    String errDetail = r.getString(8);
                    OffsetDateTime errAt = r.getObject(9, OffsetDateTime.class);
                    String errGroupRaw = r.getString(10);
                    rows.put(resource, new Ct26Row(
                            epochRaw == null ? null : UUID.fromString(epochRaw),
                            verObj == null ? null : ((Number) verObj).longValue(),
                            dirty,
                            bootRaw == null ? null : UUID.fromString(bootRaw),
                            lastSuccessAt,
                            errCode,
                            errDetail,
                            errAt,
                            errGroupRaw == null ? null : UUID.fromString(errGroupRaw)));
                }
            }
        }
        return rows;
    }

    private UnitsStateRow readUnitsStateRow(
            Connection conn,
            long sourceId,
            boolean unitsLiveLock,
            boolean includeDiagnostics) throws SQLException {
        long lastSuccessId = 0L;
        UUID epoch = null;
        Long version = null;
        OffsetDateTime lastSuccessAt = null;

        String successSql = """
                SELECT TOP (1) id, con_tro_sau, thoi_diem_ket_thuc
                FROM dbo.dot_dong_bo
                WHERE he_thong_nguon_id = ? AND loai_doi_tuong = N'units'
                  AND trang_thai = N'success' AND con_tro_sau IS NOT NULL
                ORDER BY id DESC
                """;
        try (PreparedStatement s = conn.prepareStatement(successSql)) {
            s.setLong(1, sourceId);
            try (ResultSet r = s.executeQuery()) {
                if (r.next()) {
                    lastSuccessId = r.getLong(1);
                    UnitSyncService.Checkpoint cp = UnitSyncService.Checkpoint.parse(r.getString(2));
                    epoch = cp.epoch();
                    version = cp.version();
                    lastSuccessAt = r.getObject(3, OffsetDateTime.class);
                }
            }
        }

        // Include N'running' so a crashed units multi-page run (dead Session lock, before reconcile)
        // never leaks past Read Path 1 or child FK checks; live runs are already caught by SYNC_IN_PROGRESS.
        boolean dirty = false;
        UUID bootstrapEpoch = null;
        String dirtySql = """
                SELECT TOP (1) bootstrap_source_epoch
                FROM dbo.dot_dong_bo
                WHERE he_thong_nguon_id = ? AND loai_doi_tuong = N'units' AND id > ?
                  AND trang_thai IN (N'running', N'failed', N'interrupted') AND so_ban_ghi_thanh_cong > 0
                ORDER BY id DESC
                """;
        try (PreparedStatement s = conn.prepareStatement(dirtySql)) {
            s.setLong(1, sourceId);
            s.setLong(2, lastSuccessId);
            try (ResultSet r = s.executeQuery()) {
                if (r.next()) {
                    dirty = true;
                    String bootRaw = r.getString(1);
                    bootstrapEpoch = bootRaw == null ? null : UUID.fromString(bootRaw);
                }
            }
        }

        String lastErrCode = null;
        String lastErrDetail = null;
        OffsetDateTime lastErrAt = null;
        UUID lastErrGroupId = null;
        if (includeDiagnostics) {
            String errStatuses = unitsLiveLock
                    ? "N'failed', N'interrupted'"
                    : "N'running', N'failed', N'interrupted'";
            String errSql = """
                    SELECT TOP (1) d.trang_thai, d.noi_dung_loi,
                           COALESCE(d.thoi_diem_ket_thuc, d.thoi_diem_bat_dau),
                           (SELECT TOP (1) m.goi_id FROM dbo.dong_bo_goi_muc m WHERE m.dot_dong_bo_id = d.id)
                    FROM dbo.dot_dong_bo d
                    WHERE d.he_thong_nguon_id = ? AND d.loai_doi_tuong = N'units' AND d.id > ?
                      AND d.trang_thai IN (%s)
                    ORDER BY d.id DESC
                    """.formatted(errStatuses);
            try (PreparedStatement s = conn.prepareStatement(errSql)) {
                s.setLong(1, sourceId);
                s.setLong(2, lastSuccessId);
                try (ResultSet r = s.executeQuery()) {
                    if (r.next()) {
                        String rowStatus = r.getString(1);
                        String rawErr = r.getString(2);
                        SyncErrors.Classified classified;
                        if ("running".equalsIgnoreCase(rowStatus)
                                || ("interrupted".equalsIgnoreCase(rowStatus)
                                        && (rawErr == null || rawErr.startsWith("Interrupted")))) {
                            classified = SyncErrors.classifyCode("INTERRUPTED", null);
                        } else {
                            classified = SyncErrors.classifyCode(rawErr, null);
                        }
                        lastErrCode = classified.code();
                        lastErrDetail = classified.detail();
                        lastErrAt = r.getObject(3, OffsetDateTime.class);
                        String groupRaw = r.getString(4);
                        lastErrGroupId = groupRaw == null ? null : UUID.fromString(groupRaw);
                    }
                }
            }

            // Also surface pre-run failures / crashes before UnitSyncRepository.startRun() (dot_dong_bo_id IS NULL),
            // strictly inside includeDiagnostics so Read Path 1 (RCSI=0) never touches dong_bo_goi_muc.
            String preRunStatuses = unitsLiveLock
                    ? "N'FAILED', N'INTERRUPTED'"
                    : "N'RUNNING', N'FAILED', N'INTERRUPTED'";
            String preRunSql = """
                    SELECT TOP (1) m.trang_thai, m.ma_loi, m.chi_tiet_loi,
                           COALESCE(m.thoi_diem_ket_thuc, m.thoi_diem_bat_dau, g.thoi_diem_bat_dau) AS err_at,
                           m.goi_id
                    FROM dbo.dong_bo_goi_muc m
                    JOIN dbo.dong_bo_goi g ON g.id = m.goi_id
                    WHERE g.he_thong_nguon_id = ?
                      AND m.tai_nguyen = N'units'
                      AND m.dot_dong_bo_id IS NULL
                      AND m.trang_thai IN (%s)
                    ORDER BY COALESCE(m.thoi_diem_ket_thuc, m.thoi_diem_bat_dau, g.thoi_diem_bat_dau) DESC
                    """.formatted(preRunStatuses);
            try (PreparedStatement s = conn.prepareStatement(preRunSql)) {
                s.setLong(1, sourceId);
                try (ResultSet r = s.executeQuery()) {
                    if (r.next()) {
                        OffsetDateTime preRunAt = r.getObject(4, OffsetDateTime.class);
                        boolean newerThanSuccess = lastSuccessAt == null
                                || (preRunAt != null && preRunAt.isAfter(lastSuccessAt));
                        boolean newerThanDotErr = lastErrAt == null
                                || (preRunAt != null && preRunAt.isAfter(lastErrAt));
                        if (newerThanSuccess && newerThanDotErr) {
                            String itemStatus = r.getString(1);
                            String rawCode = r.getString(2);
                            String rawDetail = r.getString(3);
                            SyncErrors.Classified classified = "RUNNING".equals(itemStatus)
                                    || ("INTERRUPTED".equals(itemStatus) && (rawCode == null || rawCode.isBlank()))
                                    ? SyncErrors.classifyCode("INTERRUPTED", null)
                                    : SyncErrors.classifyCode(rawCode, rawDetail);
                            lastErrCode = classified.code();
                            lastErrDetail = classified.detail();
                            lastErrAt = preRunAt;
                            String groupRaw = r.getString(5);
                            lastErrGroupId = groupRaw == null ? null : UUID.fromString(groupRaw);
                        }
                    }
                }
            }
        }
        return new UnitsStateRow(
                epoch, version, dirty, bootstrapEpoch, lastSuccessAt,
                lastErrCode, lastErrDetail, lastErrAt, lastErrGroupId);
    }

    private ResourceSnapshot buildSnapshot(
            SyncResourceRegistry.Entry entry,
            Ct26Row row,
            UUID activeGroupId,
            boolean liveLock) {
        UUID epoch = row == null ? null : row.sourceEpoch();
        Long version = row == null ? null : row.ctVersion();
        boolean dirty = row != null && row.dirty();
        UUID bootEpoch = row == null ? null : row.bootstrapSourceEpoch();
        OffsetDateTime lastSuccessAt = row == null ? null : row.lastSuccessAt();
        String errCode = row == null ? null : row.lastErrorCode();
        String errDetail = row == null ? null : row.lastErrorDetail();
        OffsetDateTime errAt = row == null ? null : row.lastErrorAt();
        UUID errGroupId = row == null ? null : row.lastErrorGroupId();
        return classifySnapshot(
                entry, epoch, version, dirty, bootEpoch, lastSuccessAt, errCode, errDetail, errAt, errGroupId,
                activeGroupId, liveLock);
    }

    private ResourceSnapshot buildSnapshot(
            SyncResourceRegistry.Entry entry,
            UnitsStateRow row,
            UUID activeGroupId,
            boolean liveLock) {
        UUID epoch = row == null ? null : row.sourceEpoch();
        Long version = row == null ? null : row.ctVersion();
        boolean dirty = row != null && row.dirty();
        UUID bootEpoch = row == null ? null : row.bootstrapSourceEpoch();
        OffsetDateTime lastSuccessAt = row == null ? null : row.lastSuccessAt();
        String errCode = row == null ? null : row.lastErrorCode();
        String errDetail = row == null ? null : row.lastErrorDetail();
        OffsetDateTime errAt = row == null ? null : row.lastErrorAt();
        UUID errGroupId = row == null ? null : row.lastErrorGroupId();
        return classifySnapshot(
                entry, epoch, version, dirty, bootEpoch, lastSuccessAt, errCode, errDetail, errAt, errGroupId,
                activeGroupId, liveLock);
    }

    private ResourceSnapshot classifySnapshot(
            SyncResourceRegistry.Entry entry,
            UUID epoch,
            Long version,
            boolean dirty,
            UUID bootEpoch,
            OffsetDateTime lastSuccessAt,
            String errCode,
            String errDetail,
            OffsetDateTime errAt,
            UUID errGroupId,
            UUID activeGroupId,
            boolean liveLock) {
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

        return new ResourceSnapshot(
                entry.resource(),
                entry.domain(),
                entry.dagOrder(),
                entry.parents(),
                status,
                readEligible,
                ineligibleReason,
                dirty,
                epoch,
                version,
                lastSuccessAt,
                bootEpoch,
                errCode,
                errDetail,
                errAt,
                errGroupId,
                activeGroupId,
                liveLock);
    }
}
