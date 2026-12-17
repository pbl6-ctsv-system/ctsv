package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import java.sql.BatchUpdateException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Package-internal batch writer and lifecycle cleaner for {@code dong_bo_trang_tam}, {@code dong_bo_da_thay},
 * and {@code dong_bo_hien_dien} inside an active resource-fenced transaction.
 */
final class SyncStagingBatchWriter {

    private SyncStagingBatchWriter() {}

    static void applyItemsBatch(
            Connection c,
            DurableSyncStore.Lease l,
            SyncTarget target,
            List<JsonNode> items,
            List<Long> sourceIds,
            boolean parentsVerified) throws SQLException {
        List<SyncTarget.Applied> appliedList;
        try {
            if (parentsVerified) {
                appliedList = target.applyBatchWithVerifiedParents(c, l.sourceId, items);
            } else {
                appliedList = new ArrayList<>(items.size());
                for (JsonNode item : items) {
                    appliedList.add(target.applyChange(c, l.sourceId, item));
                }
            }
        } catch (SQLException conflict) {
            throw unwrapConstraintConflict(conflict);
        }
        writePresenceBatch(c, l, items, sourceIds, appliedList);
    }

    static void applyStagedPageItems(
            Connection c,
            DurableSyncStore.Lease l,
            SyncTarget target,
            JsonNode itemsNode,
            boolean parentsVerified) throws SQLException {
        if (itemsNode.isEmpty()) {
            return;
        }
        var items = new ArrayList<JsonNode>(itemsNode.size());
        var sourceIds = new ArrayList<Long>(itemsNode.size());
        for (JsonNode item : itemsNode) {
            items.add(item);
            sourceIds.add(CtSchema.number(item.path("source_id")));
        }
        applyItemsBatch(c, l, target, items, sourceIds, parentsVerified);
    }

    static void insertSeenBatch(Connection c, UUID run, List<Long> sourceIds) throws SQLException {
        var sb = new StringBuilder(sourceIds.size() * 10 + 2).append('[');
        for (int i = 0; i < sourceIds.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(sourceIds.get(i));
        }
        sb.append(']');
        try (PreparedStatement s = c.prepareStatement(
                "INSERT dbo.dong_bo_da_thay(luot_id, source_id) SELECT ?, [id] FROM OPENJSON(?) WITH ([id] bigint '$')")) {
            s.setObject(1, run);
            s.setNString(2, sb.toString());
            s.executeUpdate();
        }
    }

    static void writePresence(
            Connection c, DurableSyncStore.Lease l, long id, long local, boolean present, String itemHash)
            throws SQLException {
        String presenceSql = """
                UPDATE dbo.dong_bo_hien_dien
                SET local_id = ?, dang_hien_dien = ?, sha256 = ?
                WHERE he_thong_nguon_id = ? AND tai_nguyen = ? AND source_id = ?;
                IF @@ROWCOUNT = 0
                    INSERT dbo.dong_bo_hien_dien(
                        he_thong_nguon_id, tai_nguyen, source_id, local_id, dang_hien_dien, sha256)
                    VALUES (?, ?, ?, ?, ?, ?);
                """;
        try (PreparedStatement s = c.prepareStatement(presenceSql)) {
            s.setLong(1, local);
            s.setBoolean(2, present);
            s.setString(3, itemHash);
            s.setLong(4, l.sourceId);
            s.setNString(5, l.resource);
            s.setLong(6, id);
            s.setLong(7, l.sourceId);
            s.setNString(8, l.resource);
            s.setLong(9, id);
            s.setLong(10, local);
            s.setBoolean(11, present);
            s.setString(12, itemHash);
            s.executeUpdate();
        }
    }

    static void purgeRunStaging(Connection txConn, UUID runId) throws SQLException {
        try (PreparedStatement s = txConn.prepareStatement("""
                DELETE FROM dbo.dong_bo_trang_tam WHERE luot_id = ?;
                DELETE FROM dbo.dong_bo_da_thay WHERE luot_id = ?;
                """)) {
            s.setObject(1, runId);
            s.setObject(2, runId);
            TuitionFullPairTarget.executeAll(s);
        }
    }

    static void purgePriorGenerationsStaging(
            Connection txConn, long sourceId, String resource, long currentGeneration) throws SQLException {
        String purgeSql = """
                DELETE t
                FROM dbo.dong_bo_trang_tam t
                JOIN dbo.dong_bo_luot l ON l.id = t.luot_id
                WHERE l.he_thong_nguon_id = ? AND l.tai_nguyen = ? AND l.the_he < ?
                  AND l.trang_thai IN ('SUCCESS', 'FAILED', 'INTERRUPTED');
                DELETE d
                FROM dbo.dong_bo_da_thay d
                JOIN dbo.dong_bo_luot l ON l.id = d.luot_id
                WHERE l.he_thong_nguon_id = ? AND l.tai_nguyen = ? AND l.the_he < ?
                  AND l.trang_thai IN ('SUCCESS', 'FAILED', 'INTERRUPTED');
                """;
        try (PreparedStatement s = txConn.prepareStatement(purgeSql)) {
            s.setLong(1, sourceId);
            s.setNString(2, resource);
            s.setLong(3, currentGeneration);
            s.setLong(4, sourceId);
            s.setNString(5, resource);
            s.setLong(6, currentGeneration);
            TuitionFullPairTarget.executeAll(s);
        }
    }

    private static void writePresenceBatch(
            Connection c,
            DurableSyncStore.Lease l,
            List<JsonNode> items,
            List<Long> sourceIds,
            List<SyncTarget.Applied> appliedList) throws SQLException {
        var rows = JsonNodeFactory.instance.arrayNode();
        for (int i = 0; i < items.size(); i++) {
            SyncTarget.Applied applied = appliedList.get(i);
            if (applied != null) {
                rows.addObject()
                        .put("s", sourceIds.get(i))
                        .put("l", applied.localId())
                        .put("p", applied.present())
                        .put("h", DurableSyncStore.hash(items.get(i).toString()));
            }
        }
        if (rows.isEmpty()) {
            return;
        }
        String presenceBatchSql = """
                SET NOCOUNT ON;
                DECLARE @rows TABLE (
                    source_id bigint NOT NULL PRIMARY KEY,
                    local_id bigint NOT NULL,
                    dang_hien_dien bit NOT NULL,
                    sha256 char(64) COLLATE DATABASE_DEFAULT NOT NULL
                );
                INSERT INTO @rows(source_id, local_id, dang_hien_dien, sha256)
                SELECT source_id, local_id, dang_hien_dien, sha256
                FROM OPENJSON(?) WITH (
                    source_id bigint '$.s',
                    local_id bigint '$.l',
                    dang_hien_dien bit '$.p',
                    sha256 char(64) '$.h'
                );
                UPDATE h
                SET h.local_id = r.local_id,
                    h.dang_hien_dien = r.dang_hien_dien,
                    h.sha256 = r.sha256
                FROM dbo.dong_bo_hien_dien h
                JOIN @rows r ON r.source_id = h.source_id
                WHERE h.he_thong_nguon_id = ? AND h.tai_nguyen = ?
                  AND (h.local_id <> r.local_id OR h.dang_hien_dien <> r.dang_hien_dien OR h.sha256 <> r.sha256);
                INSERT INTO dbo.dong_bo_hien_dien(
                    he_thong_nguon_id, tai_nguyen, source_id, local_id, dang_hien_dien, sha256)
                SELECT ?, ?, r.source_id, r.local_id, r.dang_hien_dien, r.sha256
                FROM @rows r
                WHERE NOT EXISTS (
                    SELECT 1 FROM dbo.dong_bo_hien_dien h
                    WHERE h.he_thong_nguon_id = ? AND h.tai_nguyen = ? AND h.source_id = r.source_id
                );
                """;
        try (PreparedStatement s = c.prepareStatement(presenceBatchSql)) {
            s.setNString(1, rows.toString());
            s.setLong(2, l.sourceId);
            s.setNString(3, l.resource);
            s.setLong(4, l.sourceId);
            s.setNString(5, l.resource);
            s.setLong(6, l.sourceId);
            s.setNString(7, l.resource);
            TuitionFullPairTarget.executeAll(s);
        }
    }

    private static SQLException unwrapConstraintConflict(SQLException conflict) {
        SQLException driverConflict = null;
        SQLException cursor = conflict;
        while (cursor != null) {
            if ((cursor.getErrorCode() == 2601 || cursor.getErrorCode() == 2627)
                    && !(cursor instanceof BatchUpdateException)) {
                driverConflict = cursor;
                break;
            }
            if (cursor.getErrorCode() == 2601 || cursor.getErrorCode() == 2627) {
                driverConflict = cursor;
            }
            if (cursor.getCause() instanceof SQLException cause && cause != cursor) {
                cursor = cause;
            } else {
                cursor = cursor.getNextException();
            }
        }
        if (driverConflict != null) {
            return new SQLIntegrityConstraintViolationException(
                    "Conflicting target identity",
                    driverConflict.getSQLState(),
                    driverConflict.getErrorCode(),
                    driverConflict);
        }
        return conflict;
    }
}
