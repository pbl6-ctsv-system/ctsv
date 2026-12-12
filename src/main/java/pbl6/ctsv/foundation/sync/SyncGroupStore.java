package pbl6.ctsv.foundation.sync;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import pbl6.ctsv.shared.audit.AuditWriter;

/**
 * Package-private SQL persistence and row-mapping store for {@code dbo.dong_bo_goi} and {@code dbo.dong_bo_goi_muc}.
 * Separates JDBC ledger queries and audit recording from {@link SyncGroupOrchestrator}'s coordination logic.
 */
final class SyncGroupStore {

    static final String NOW_SQL = "TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00')";

    private final AuditWriter auditWriter = new AuditWriter();

    record RetryContext(List<String> origAllResources, Set<String> retryableItems) {}

    record PreRunItem(String resource, OffsetDateTime startedAt) {}

    void requireActiveSource(Connection txConn, long sourceId) throws SQLException {
        String sql = "SELECT dang_hoat_dong FROM dbo.he_thong_ngoai WHERE id = ?";
        try (PreparedStatement s = txConn.prepareStatement(sql)) {
            s.setLong(1, sourceId);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next() || !Boolean.TRUE.equals(r.getObject(1))) {
                    throw SyncErrors.sourceNotOpen("Nguồn đồng bộ Đào tạo không tồn tại hoặc đang tắt.");
                }
            }
        }
    }

    RetryContext lockAndLoadRetryContext(Connection txConn, long sourceId, UUID originalGroupId) throws SQLException {
        String groupSql = """
                SELECT trang_thai, he_thong_nguon_id
                FROM dbo.dong_bo_goi WITH (UPDLOCK, HOLDLOCK)
                WHERE id = ?
                """;
        String origStatus;
        long origSourceId;
        try (PreparedStatement s = txConn.prepareStatement(groupSql)) {
            s.setObject(1, originalGroupId);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) {
                    throw SyncErrors.notFound("Không tìm thấy nhóm đồng bộ gốc: " + originalGroupId);
                }
                origStatus = r.getString(1);
                origSourceId = r.getLong(2);
            }
        }
        if (origSourceId != sourceId) {
            throw SyncErrors.notFound("Không tìm thấy nhóm đồng bộ gốc trên nguồn hiện tại.");
        }
        if ("RUNNING".equals(origStatus) || "SUCCESS".equals(origStatus)) {
            throw SyncErrors.groupNotRetryable(
                    "Chỉ có thể chạy lại nhóm đã kết thúc ở trạng thái PARTIAL, FAILED hoặc INTERRUPTED.");
        }

        List<String> origAllResources = new ArrayList<>();
        Set<String> retryableItems = new LinkedHashSet<>();
        String itemsSql = """
                SELECT tai_nguyen, trang_thai
                FROM dbo.dong_bo_goi_muc
                WHERE goi_id = ?
                ORDER BY thu_tu ASC
                """;
        try (PreparedStatement s = txConn.prepareStatement(itemsSql)) {
            s.setObject(1, originalGroupId);
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) {
                    String res = r.getString(1);
                    String itemStatus = r.getString(2);
                    origAllResources.add(res);
                    if ("FAILED".equals(itemStatus) || "SKIPPED".equals(itemStatus) || "INTERRUPTED".equals(itemStatus)) {
                        retryableItems.add(res);
                    }
                }
            }
        }
        if (retryableItems.isEmpty() || retryableItems.stream().anyMatch(r -> !SyncResourceRegistry.contains(r))) {
            throw SyncErrors.groupNotRetryable("Nhóm gốc không có tài nguyên lỗi, bỏ qua hoặc gián đoạn để chạy lại.");
        }
        return new RetryContext(origAllResources, retryableItems);
    }

    void insertGroupAndItems(
            Connection txConn,
            UUID groupId,
            long sourceId,
            SyncResourceRegistry.Scope scope,
            List<String> orderedResources,
            UUID workerOwner,
            Long actorUserId,
            UUID parentGroupId,
            String reason) throws SQLException {
        String canonicalJson = SyncResourceRegistry.toCanonicalJson(orderedResources);
        String insertGroupSql = """
                INSERT dbo.dong_bo_goi(
                    id, he_thong_nguon_id, pham_vi, tai_nguyen_yeu_cau_json, trang_thai,
                    chu_so_huu, nguoi_kich_hoat_id, goi_goc_id, ly_do, tong_so_muc,
                    thoi_diem_tao, thoi_diem_bat_dau)
                VALUES (?, ?, ?, ?, N'RUNNING', ?, ?, ?, ?, ?, %s, %s)
                """.formatted(NOW_SQL, NOW_SQL);
        try (PreparedStatement s = txConn.prepareStatement(insertGroupSql)) {
            s.setObject(1, groupId);
            s.setLong(2, sourceId);
            s.setNString(3, scope.name());
            s.setNString(4, canonicalJson);
            s.setObject(5, workerOwner);
            if (actorUserId == null) {
                s.setNull(6, Types.BIGINT);
            } else {
                s.setLong(6, actorUserId);
            }
            if (parentGroupId == null) {
                s.setNull(7, Types.VARCHAR);
            } else {
                s.setObject(7, parentGroupId);
            }
            s.setNString(8, reason);
            s.setInt(9, orderedResources.size());
            s.executeUpdate();
        }
        String insertItemSql = """
                INSERT dbo.dong_bo_goi_muc(goi_id, tai_nguyen, thu_tu, trang_thai, so_ban_ghi)
                VALUES (?, ?, ?, N'PENDING', 0)
                """;
        try (PreparedStatement s = txConn.prepareStatement(insertItemSql)) {
            for (int i = 0; i < orderedResources.size(); i++) {
                s.setObject(1, groupId);
                s.setNString(2, orderedResources.get(i));
                s.setInt(3, i + 1);
                s.addBatch();
            }
            s.executeBatch();
        }
    }

    void appendDispatchAudit(
            Connection txConn,
            UUID groupId,
            long sourceId,
            SyncResourceRegistry.Scope scope,
            List<String> orderedResources,
            UUID parentGroupId,
            Long actorUserId,
            UUID correlationId,
            String idempotencyKey,
            String reason) throws SQLException {
        Map<String, String> details = new LinkedHashMap<>();
        details.put("scope", scope.name());
        details.put("resource_count", Integer.toString(orderedResources.size()));
        details.put("resources", SyncResourceRegistry.toCanonicalJson(orderedResources));
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            details.put("idempotency_key", idempotencyKey);
        }
        if (parentGroupId != null) {
            details.put("parent_group_id", parentGroupId.toString());
        }
        String action = parentGroupId == null ? "SYNC_GROUP_DISPATCH" : "SYNC_GROUP_RETRY";
        auditWriter.append(
                txConn, actorUserId, sourceId, correlationId, action, "dong_bo_goi", groupId.toString(), reason, details);
    }

    void updateItemRunning(Connection txConn, UUID groupId, String resource) throws SQLException {
        String sql = """
                UPDATE dbo.dong_bo_goi_muc
                SET trang_thai = N'RUNNING', thoi_diem_bat_dau = %s
                WHERE goi_id = ? AND tai_nguyen = ?
                """.formatted(NOW_SQL);
        try (PreparedStatement s = txConn.prepareStatement(sql)) {
            s.setObject(1, groupId);
            s.setNString(2, resource);
            s.executeUpdate();
        }
    }

    void linkCt26RunToItem(Connection txConn, UUID groupId, String resource, UUID runId) throws SQLException {
        try (PreparedStatement s = txConn.prepareStatement(
                "UPDATE dbo.dong_bo_goi_muc SET dong_bo_luot_id = ? WHERE goi_id = ? AND tai_nguyen = ?")) {
            s.setObject(1, runId);
            s.setObject(2, groupId);
            s.setNString(3, resource);
            s.executeUpdate();
        }
    }

    void linkUnitRunToItem(Connection txConn, UUID groupId, String resource, long unitRunId) throws SQLException {
        try (PreparedStatement s = txConn.prepareStatement(
                "UPDATE dbo.dong_bo_goi_muc SET dot_dong_bo_id = ? WHERE goi_id = ? AND tai_nguyen = ?")) {
            s.setLong(1, unitRunId);
            s.setObject(2, groupId);
            s.setNString(3, resource);
            s.executeUpdate();
        }
    }

    void updateItemSucceeded(
            Connection txConn,
            UUID groupId,
            String resource,
            UUID ct26RunId,
            Long unitRunId,
            long processedRows) throws SQLException {
        String sql = """
                UPDATE dbo.dong_bo_goi_muc
                SET trang_thai = N'SUCCESS',
                    dong_bo_luot_id = COALESCE(?, dong_bo_luot_id),
                    dot_dong_bo_id = COALESCE(?, dot_dong_bo_id),
                    so_ban_ghi = ?,
                    ma_loi = NULL,
                    chi_tiet_loi = NULL,
                    thoi_diem_ket_thuc = %s
                WHERE goi_id = ? AND tai_nguyen = ?
                """.formatted(NOW_SQL);
        try (PreparedStatement s = txConn.prepareStatement(sql)) {
            setNullableUuid(s, 1, ct26RunId);
            setNullableLong(s, 2, unitRunId);
            s.setLong(3, Math.max(0L, processedRows));
            s.setObject(4, groupId);
            s.setNString(5, resource);
            s.executeUpdate();
        }
    }

    /** Marks a failed or interrupted item while syncing committed row progress from {@code dong_bo_luot}/{@code dot_dong_bo}. */
    void updateItemFailedOrInterrupted(
            Connection txConn,
            UUID groupId,
            String resource,
            String targetStatus,
            UUID ct26RunId,
            Long unitRunId,
            String errorCode,
            String errorDetail) throws SQLException {
        long committedRows = readCommittedRowsFromRun(txConn, ct26RunId, unitRunId);
        String sql = """
                UPDATE dbo.dong_bo_goi_muc
                SET trang_thai = ?,
                    dong_bo_luot_id = COALESCE(?, dong_bo_luot_id),
                    dot_dong_bo_id = COALESCE(?, dot_dong_bo_id),
                    so_ban_ghi = CASE WHEN ? > so_ban_ghi THEN ? ELSE so_ban_ghi END,
                    ma_loi = ?,
                    chi_tiet_loi = ?,
                    thoi_diem_ket_thuc = %s
                WHERE goi_id = ? AND tai_nguyen = ?
                """.formatted(NOW_SQL);
        try (PreparedStatement s = txConn.prepareStatement(sql)) {
            s.setNString(1, targetStatus);
            setNullableUuid(s, 2, ct26RunId);
            setNullableLong(s, 3, unitRunId);
            s.setLong(4, committedRows);
            s.setLong(5, committedRows);
            s.setNString(6, SyncErrors.sanitizeCode(errorCode));
            s.setNString(7, SyncErrors.sanitizeDetail(errorDetail));
            s.setObject(8, groupId);
            s.setNString(9, resource);
            s.executeUpdate();
        }
    }

    void updateItemSkipped(
            Connection txConn,
            UUID groupId,
            String resource,
            String errorCode,
            String errorDetail) throws SQLException {
        String sql = """
                UPDATE dbo.dong_bo_goi_muc
                SET trang_thai = N'SKIPPED',
                    ma_loi = ?,
                    chi_tiet_loi = ?,
                    thoi_diem_ket_thuc = %s
                WHERE goi_id = ? AND tai_nguyen = ?
                """.formatted(NOW_SQL);
        try (PreparedStatement s = txConn.prepareStatement(sql)) {
            s.setNString(1, SyncErrors.sanitizeCode(errorCode));
            s.setNString(2, SyncErrors.sanitizeDetail(errorDetail));
            s.setObject(3, groupId);
            s.setNString(4, resource);
            s.executeUpdate();
        }
    }

    /**
     * Transitions ALL unfinished items of a group during shutdown/fatal abort so no item ever remains
     * {@code RUNNING} or {@code PENDING} under a terminal {@code INTERRUPTED} group.
     */
    void markUnfinishedItemsInterruptedOnShutdown(Connection txConn, long sourceId, UUID groupId) throws SQLException {
        String detail = SyncErrors.defaultDetail("INTERRUPTED");
        List<PreRunItem> preRunCt26Items = findRunningCt26ItemsWithoutRun(txConn, groupId);
        String updateRunningSql = """
                UPDATE m
                SET m.trang_thai = N'INTERRUPTED',
                    m.so_ban_ghi = COALESCE(l.so_ban_ghi, d.so_ban_ghi_thanh_cong, m.so_ban_ghi),
                    m.ma_loi = COALESCE(m.ma_loi, N'INTERRUPTED'),
                    m.chi_tiet_loi = COALESCE(m.chi_tiet_loi, ?),
                    m.thoi_diem_ket_thuc = COALESCE(m.thoi_diem_ket_thuc, %s)
                FROM dbo.dong_bo_goi_muc m
                LEFT JOIN dbo.dong_bo_luot l ON l.id = m.dong_bo_luot_id
                LEFT JOIN dbo.dot_dong_bo d ON d.id = m.dot_dong_bo_id
                WHERE m.goi_id = ? AND m.trang_thai = N'RUNNING'
                """.formatted(NOW_SQL);
        try (PreparedStatement s = txConn.prepareStatement(updateRunningSql)) {
            s.setNString(1, detail);
            s.setObject(2, groupId);
            s.executeUpdate();
        }
        for (PreRunItem item : preRunCt26Items) {
            DurableSyncStore.recordErrorColumnsInTransaction(
                    txConn, sourceId, item.resource(), groupId, "INTERRUPTED", detail);
        }
        String updatePendingSql = """
                UPDATE dbo.dong_bo_goi_muc
                SET trang_thai = N'SKIPPED',
                    ma_loi = N'INTERRUPTED',
                    chi_tiet_loi = N'Bỏ qua do hệ thống dừng hoặc nhóm bị gián đoạn.',
                    thoi_diem_ket_thuc = %s
                WHERE goi_id = ? AND trang_thai = N'PENDING'
                """.formatted(NOW_SQL);
        try (PreparedStatement s = txConn.prepareStatement(updatePendingSql)) {
            s.setObject(1, groupId);
            s.executeUpdate();
        }
    }

    void finalizeGroupAndAppendAudit(
            Connection txConn,
            SyncLockProtocol.GroupLease lease,
            String finalStatus,
            SyncGroupOrchestrator.GroupSummaryCounts counts,
            String groupErrCode,
            String groupErrDetail,
            Long actorUserId,
            UUID correlationId) throws SQLException {
        String updateGroupSql = """
                UPDATE dbo.dong_bo_goi
                SET trang_thai = ?,
                    so_muc_thanh_cong = ?,
                    so_muc_that_bai = ?,
                    so_muc_bo_qua = ?,
                    so_muc_gian_doan = ?,
                    ma_loi = ?,
                    chi_tiet_loi = ?,
                    thoi_diem_ket_thuc = %s
                WHERE id = ? AND he_thong_nguon_id = ? AND chu_so_huu = ? AND trang_thai = N'RUNNING'
                """.formatted(NOW_SQL);
        try (PreparedStatement s = txConn.prepareStatement(updateGroupSql)) {
            s.setNString(1, finalStatus);
            s.setInt(2, counts.succeeded());
            s.setInt(3, counts.failed());
            s.setInt(4, counts.skipped());
            s.setInt(5, counts.interrupted());
            if (groupErrCode == null) {
                s.setNull(6, Types.NVARCHAR);
                s.setNull(7, Types.NVARCHAR);
            } else {
                s.setNString(6, SyncErrors.sanitizeCode(groupErrCode));
                s.setNString(7, SyncErrors.sanitizeDetail(groupErrDetail));
            }
            s.setObject(8, lease.groupId());
            s.setLong(9, lease.sourceId());
            s.setObject(10, lease.workerOwner());
            if (s.executeUpdate() != 1) {
                throw new IllegalStateException("STALE_WORKER");
            }
        }

        Map<String, String> details = new LinkedHashMap<>();
        details.put("status", finalStatus);
        details.put("succeeded", Integer.toString(counts.succeeded()));
        details.put("failed", Integer.toString(counts.failed()));
        details.put("skipped", Integer.toString(counts.skipped()));
        details.put("interrupted", Integer.toString(counts.interrupted()));
        if (groupErrCode != null) {
            details.put("error_code", groupErrCode);
        }
        auditWriter.append(
                txConn,
                actorUserId,
                lease.sourceId(),
                correlationId,
                "SYNC_GROUP_FINISHED",
                "dong_bo_goi",
                lease.groupId().toString(),
                "Sync group finished with status " + finalStatus,
                details);
    }

    SyncGroupOrchestrator.GroupDetail readGroupDetail(Connection conn, UUID groupId) throws SQLException {
        String groupSql = """
                SELECT id, goi_goc_id, he_thong_nguon_id, pham_vi, trang_thai, ly_do, nguoi_kich_hoat_id,
                       thoi_diem_tao, thoi_diem_bat_dau, thoi_diem_ket_thuc, ma_loi, chi_tiet_loi
                FROM dbo.dong_bo_goi
                WHERE id = ?
                """;
        UUID parentGroupId;
        long sourceId;
        SyncResourceRegistry.Scope scope;
        String status;
        String reason;
        Long triggeredBy;
        OffsetDateTime createdAt;
        OffsetDateTime startedAt;
        OffsetDateTime finishedAt;
        String errCode;
        String errDetail;
        try (PreparedStatement s = conn.prepareStatement(groupSql)) {
            s.setObject(1, groupId);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()) {
                    throw SyncErrors.notFound("Không tìm thấy nhóm đồng bộ: " + groupId);
                }
                String parentRaw = r.getString(2);
                parentGroupId = parentRaw == null ? null : UUID.fromString(parentRaw);
                sourceId = r.getLong(3);
                scope = SyncResourceRegistry.Scope.valueOf(r.getString(4));
                status = r.getString(5);
                reason = r.getString(6);
                Object trigObj = r.getObject(7);
                triggeredBy = trigObj == null ? null : ((Number) trigObj).longValue();
                createdAt = r.getObject(8, OffsetDateTime.class);
                startedAt = r.getObject(9, OffsetDateTime.class);
                finishedAt = r.getObject(10, OffsetDateTime.class);
                errCode = r.getString(11);
                errDetail = r.getString(12);
            }
        }

        List<SyncGroupOrchestrator.GroupItemView> items = new ArrayList<>();
        int succeeded = 0;
        int failed = 0;
        int skipped = 0;
        int interrupted = 0;
        int pending = 0;
        int running = 0;
        String itemsSql = """
                SELECT m.tai_nguyen, m.trang_thai, m.dong_bo_luot_id, m.dot_dong_bo_id,
                       CASE WHEN m.trang_thai = N'RUNNING'
                            THEN COALESCE(l.so_ban_ghi, d.so_ban_ghi_thanh_cong, m.so_ban_ghi)
                            ELSE m.so_ban_ghi END,
                       m.ma_loi, m.chi_tiet_loi, m.thoi_diem_bat_dau, m.thoi_diem_ket_thuc
                FROM dbo.dong_bo_goi_muc m
                LEFT JOIN dbo.dong_bo_luot l ON l.id = m.dong_bo_luot_id
                LEFT JOIN dbo.dot_dong_bo d ON d.id = m.dot_dong_bo_id
                WHERE m.goi_id = ?
                ORDER BY m.thu_tu ASC
                """;
        try (PreparedStatement s = conn.prepareStatement(itemsSql)) {
            s.setObject(1, groupId);
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) {
                    String resName = r.getString(1);
                    String st = r.getString(2);
                    String luotRaw = r.getString(3);
                    Object dotObj = r.getObject(4);
                    long rows = r.getLong(5);
                    String iErrCode = r.getString(6);
                    String iErrDetail = r.getString(7);
                    OffsetDateTime iStart = r.getObject(8, OffsetDateTime.class);
                    OffsetDateTime iEnd = r.getObject(9, OffsetDateTime.class);
                    var entry = SyncResourceRegistry.historicalResource(resName);
                    items.add(new SyncGroupOrchestrator.GroupItemView(
                            entry.dagOrder(),
                            resName,
                            entry.domain(),
                            st,
                            luotRaw == null ? null : UUID.fromString(luotRaw),
                            dotObj == null ? null : ((Number) dotObj).longValue(),
                            rows,
                            iErrCode,
                            iErrDetail,
                            iStart,
                            iEnd));
                    switch (st) {
                        case "SUCCESS" -> succeeded++;
                        case "FAILED" -> failed++;
                        case "SKIPPED" -> skipped++;
                        case "INTERRUPTED" -> interrupted++;
                        case "PENDING" -> pending++;
                        case "RUNNING" -> running++;
                        default -> {
                            // CHECK-constrained
                        }
                    }
                }
            }
        }
        var summary = new SyncGroupOrchestrator.GroupSummaryCounts(
                items.size(), succeeded, failed, skipped, interrupted, pending, running);
        boolean retryable = ("PARTIAL".equals(status) || "FAILED".equals(status) || "INTERRUPTED".equals(status))
                && (failed + skipped + interrupted) > 0
                && items.stream().filter(i -> Set.of("FAILED","SKIPPED","INTERRUPTED").contains(i.status()))
                    .allMatch(i -> SyncResourceRegistry.contains(i.resource()));
        return new SyncGroupOrchestrator.GroupDetail(
                groupId, parentGroupId, sourceId, scope, status, reason, triggeredBy,
                createdAt, startedAt, finishedAt, summary, retryable, errCode, errDetail, List.copyOf(items));
    }

    static SyncGroupOrchestrator.GroupSummaryCounts readItemCounts(Connection conn, UUID groupId) throws SQLException {
        int total = 0;
        int succeeded = 0;
        int failed = 0;
        int skipped = 0;
        int interrupted = 0;
        int pending = 0;
        int running = 0;
        String sql = "SELECT trang_thai, COUNT(*) FROM dbo.dong_bo_goi_muc WHERE goi_id = ? GROUP BY trang_thai";
        try (PreparedStatement s = conn.prepareStatement(sql)) {
            s.setObject(1, groupId);
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) {
                    String st = r.getString(1);
                    int cnt = r.getInt(2);
                    total += cnt;
                    switch (st) {
                        case "SUCCESS" -> succeeded = cnt;
                        case "FAILED" -> failed = cnt;
                        case "SKIPPED" -> skipped = cnt;
                        case "INTERRUPTED" -> interrupted = cnt;
                        case "PENDING" -> pending = cnt;
                        case "RUNNING" -> running = cnt;
                        default -> {
                            // CHECK-constrained
                        }
                    }
                }
            }
        }
        return new SyncGroupOrchestrator.GroupSummaryCounts(
                total, succeeded, failed, skipped, interrupted, pending, running);
    }

    static List<PreRunItem> findRunningCt26ItemsWithoutRun(Connection conn, UUID groupId) throws SQLException {
        List<PreRunItem> items = new ArrayList<>();
        String sql = """
                SELECT m.tai_nguyen, COALESCE(m.thoi_diem_bat_dau, g.thoi_diem_bat_dau)
                FROM dbo.dong_bo_goi_muc m
                JOIN dbo.dong_bo_goi g ON g.id = m.goi_id
                WHERE m.goi_id = ? AND m.trang_thai = N'RUNNING'
                  AND m.tai_nguyen <> N'units' AND m.dong_bo_luot_id IS NULL
                """;
        try (PreparedStatement s = conn.prepareStatement(sql)) {
            s.setObject(1, groupId);
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) {
                    items.add(new PreRunItem(r.getString(1), r.getObject(2, OffsetDateTime.class)));
                }
            }
        }
        return items;
    }

    private static long readCommittedRowsFromRun(Connection txConn, UUID ct26RunId, Long unitRunId) throws SQLException {
        if (ct26RunId != null) {
            try (PreparedStatement s = txConn.prepareStatement(
                    "SELECT so_ban_ghi FROM dbo.dong_bo_luot WHERE id = ?")) {
                s.setObject(1, ct26RunId);
                try (ResultSet r = s.executeQuery()) {
                    if (r.next()) {
                        return Math.max(0L, r.getLong(1));
                    }
                }
            }
        } else if (unitRunId != null && unitRunId > 0) {
            try (PreparedStatement s = txConn.prepareStatement(
                    "SELECT so_ban_ghi_thanh_cong FROM dbo.dot_dong_bo WHERE id = ?")) {
                s.setLong(1, unitRunId);
                try (ResultSet r = s.executeQuery()) {
                    if (r.next()) {
                        return Math.max(0L, r.getLong(1));
                    }
                }
            }
        }
        return 0L;
    }

    private static void setNullableUuid(PreparedStatement s, int index, UUID value) throws SQLException {
        if (value == null) {
            s.setNull(index, Types.VARCHAR);
        } else {
            s.setObject(index, value);
        }
    }

    private static void setNullableLong(PreparedStatement s, int index, Long value) throws SQLException {
        if (value == null) {
            s.setNull(index, Types.BIGINT);
        } else {
            s.setLong(index, value);
        }
    }
}
