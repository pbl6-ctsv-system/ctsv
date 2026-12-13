package pbl6.ctsv.foundation.sync;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * Package-private fencing, group-liveness, and DAG-parent transaction guards shared by {@link DurableSyncStore}.
 */
final class SyncStoreGuards {

    private SyncStoreGuards() {}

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
        if (!SyncLockProtocol.isSessionLockAlive(c, groupLock)) {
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
}
