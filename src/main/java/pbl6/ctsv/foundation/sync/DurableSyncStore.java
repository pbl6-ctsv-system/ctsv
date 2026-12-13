package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import pbl6.ctsv.shared.audit.AuditWriter;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Durable source/resource ownership, 3-tier lock participation, page state, dirty tracking, and atomic checkpoint. */
public class DurableSyncStore {

    private static final Logger LOG = LoggerFactory.getLogger(DurableSyncStore.class);
    private static final String NOW_SQL = "TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00')";

    private final DataSource source;
    private final String database;
    private final String instance;
    private final int readGateLockTimeoutMs;
    private final ObjectMapper json = new ObjectMapper();
    private final ConcurrentHashMap<String, CtSchema> schemas = new ConcurrentHashMap<>();

    public record Checkpoint(UUID epoch, long version) {}

    public record ResourceState(Checkpoint checkpoint, boolean dirty, UUID bootstrapSourceEpoch, UUID incompleteEpoch) {
        public ResourceState(Checkpoint checkpoint, boolean dirty, UUID bootstrapSourceEpoch) {
            this(checkpoint, dirty, bootstrapSourceEpoch, null);
        }
    }

    public record Outcome(UUID run, boolean complete, long processed, UUID epoch, long version) {}

    public DurableSyncStore(DataSource source, String database, String instance) {
        this(source, database, instance, SyncLockProtocol.DEFAULT_READ_GATE_LOCK_TIMEOUT_MS);
    }

    public DurableSyncStore(DataSource source, String database, String instance, int readGateLockTimeoutMs) {
        this.source = source;
        this.database = database;
        this.instance = instance;
        this.readGateLockTimeoutMs = readGateLockTimeoutMs;
    }

    public final class Lease implements AutoCloseable {
        public final Connection connection;
        public final long sourceId;
        public final long generation;
        public final String resource;
        public final String lock;
        public final UUID owner;
        public final UUID groupId;
        private final UUID groupOwner;
        private final String groupLock;
        private BaselineApproval approval;
        private UUID confirmedRun;

        private Lease(
                Connection c,
                long s,
                String r,
                String lock,
                UUID owner,
                long gen,
                UUID groupId,
                UUID groupOwner,
                String groupLock) {
            this.connection = c;
            this.sourceId = s;
            this.resource = r;
            this.lock = lock;
            this.owner = owner;
            this.generation = gen;
            this.groupId = groupId;
            this.groupOwner = groupOwner;
            this.groupLock = groupLock;
        }

        public void beforeHttp() throws SQLException {
            if (connection.isClosed() || !connection.getAutoCommit()) {
                throw new IllegalStateException("HTTP must be outside a SQL transaction");
            }
            SyncStoreGuards.requireSession(connection, lock, groupLock);
        }

        @Override
        public void close() throws SQLException {
            SyncLockProtocol.releaseSessionLockAndClose(connection, lock);
        }
    }

    /** Standalone acquisition: Tier 0 -> Tier 1 (dispatch) -> live group overlap check -> Tier 2 (read-gate) -> Tier 3. */
    public Lease acquire(long sourceId, String resource) throws SQLException {
        return acquireInternal(sourceId, resource, null, null);
    }

    /**
     * Group-owned acquisition: takes Tier 0 resource lock FIRST, then verifies the owning {@code GroupLease}
     * is still alive and {@code dong_bo_goi} is {@code RUNNING} (Dekker ordering against Read Path 1).
     */
    public Lease acquireInGroup(long sourceId, String resource, UUID groupId) throws SQLException {
        return acquireInGroup(sourceId, resource, groupId, null);
    }

    public Lease acquireInGroup(long sourceId, String resource, UUID groupId, UUID expectedGroupOwner)
            throws SQLException {
        if (groupId == null) {
            throw new IllegalArgumentException("groupId is required for group-owned resource lease");
        }
        return acquireInternal(sourceId, resource, groupId, expectedGroupOwner);
    }

    private Lease acquireInternal(long sourceId, String resource, UUID groupId, UUID expectedGroupOwner)
            throws SQLException {
        if (sourceId < 1 || resource == null || !resource.matches("[a-z]+(?:-[a-z]+)*")) {
            throw new IllegalArgumentException("Invalid resource binding");
        }
        boolean inGroup = groupId != null;
        String groupLock = inGroup ? SyncLockProtocol.groupLock(sourceId, groupId) : null;
        Connection c = source.getConnection();
        String lock = SyncLockProtocol.resourceLock(sourceId, resource);
        UUID owner = UUID.randomUUID();
        try {
            SyncLockProtocol.verifyDedicatedTarget(c, database, instance);
            if (!c.getAutoCommit()) {
                throw new IllegalStateException("Dedicated connection required");
            }
            String lockSql = "DECLARE @r int; EXEC @r = sys.sp_getapplock @Resource = ?,"
                    + " @LockMode = 'Exclusive', @LockOwner = 'Session', @LockTimeout = 0; SELECT @r;";
            try (PreparedStatement s = c.prepareStatement(lockSql)) {
                s.setNString(1, lock);
                try (ResultSet r = s.executeQuery()) {
                    if (!r.next() || r.getInt(1) < 0) {
                        throw new IllegalStateException("SYNC_BUSY");
                    }
                }
            }
            c.setAutoCommit(false);
            UUID verifiedGroupOwner = null;
            if (!inGroup) {
                SyncLockProtocol.acquireDispatchLock(c, sourceId);
                if (!SyncLockProtocol.findLiveOverlappingGroups(c, sourceId, List.of(resource)).isEmpty()) {
                    throw SyncErrors.scopeOverlap("Tài nguyên đang thuộc một nhóm đồng bộ đang hoạt động.");
                }
                SyncLockProtocol.acquireReadGateExclusive(c, sourceId, readGateLockTimeoutMs);
            } else {
                verifiedGroupOwner = SyncStoreGuards.verifyGroupAliveAndRunning(
                        c, sourceId, resource, groupId, groupLock, expectedGroupOwner);
            }
            String upsertSql = """
                    IF NOT EXISTS (
                        SELECT 1 FROM dbo.dong_bo_trang_thai WITH (UPDLOCK, HOLDLOCK)
                        WHERE he_thong_nguon_id = ? AND tai_nguyen = ?
                    )
                        INSERT dbo.dong_bo_trang_thai(he_thong_nguon_id, tai_nguyen) VALUES (?, ?);
                    UPDATE dbo.dong_bo_trang_thai
                    SET the_he = the_he + 1, chu_so_huu = ?
                    OUTPUT inserted.the_he
                    WHERE he_thong_nguon_id = ? AND tai_nguyen = ?;
                    """;
            try (PreparedStatement s = c.prepareStatement(upsertSql)) {
                s.setLong(1, sourceId);
                s.setNString(2, resource);
                s.setLong(3, sourceId);
                s.setNString(4, resource);
                s.setObject(5, owner);
                s.setLong(6, sourceId);
                s.setNString(7, resource);
                try (ResultSet r = s.executeQuery()) {
                    r.next();
                    long generation = r.getLong(1);
                    c.commit();
                    c.setAutoCommit(true);
                    return new Lease(c, sourceId, resource, lock, owner, generation, groupId, verifiedGroupOwner, groupLock);
                }
            }
        } catch (Exception e) {
            SyncLockProtocol.abortAndCloseOnFailure(c, e);
            throw e;
        }
    }

    private void fence(Lease l) throws SQLException {
        SyncStoreGuards.requireSession(l.connection, l.lock, l.groupLock);
        if (l.groupId != null) {
            SyncStoreGuards.verifyGroupRowRunning(l.connection, l.sourceId, l.resource, l.groupId, l.groupOwner);
        }
        // Exclude child pages before modifying any target row. An update lock would still
        // allow their shared parent checks and could deadlock on conversion at commit.
        String sql = """
                SELECT the_he, chu_so_huu
                FROM dbo.dong_bo_trang_thai
                  WITH (XLOCK, HOLDLOCK, ROWLOCK, FORCESEEK (pk_dong_bo_trang_thai (he_thong_nguon_id, tai_nguyen)))
                WHERE he_thong_nguon_id = ? AND tai_nguyen = ?
                """;
        try (PreparedStatement s = l.connection.prepareStatement(sql)) {
            s.setLong(1, l.sourceId);
            s.setNString(2, l.resource);
            try (ResultSet r = s.executeQuery()) {
                if (!r.next()
                        || r.getLong(1) != l.generation
                        || !l.owner.toString().equalsIgnoreCase(r.getString(2))) {
                    throw new IllegalStateException("STALE_WORKER");
                }
            }
        }
    }

    public Checkpoint checkpoint(Lease l) throws SQLException {
        return state(l).checkpoint();
    }

    public ResourceState state(Lease l) throws SQLException {
        String sql = """
                SELECT source_epoch, ct_version, dang_ghi_do, bootstrap_source_epoch
                FROM dbo.dong_bo_trang_thai
                WHERE he_thong_nguon_id = ? AND tai_nguyen = ?
                """;
        try (PreparedStatement s = l.connection.prepareStatement(sql)) {
            s.setLong(1, l.sourceId);
            s.setNString(2, l.resource);
            try (ResultSet r = s.executeQuery()) {
                r.next();
                String epochRaw = r.getString(1);
                Long version = r.getObject(2, Long.class);
                UUID epoch = epochRaw == null ? null : UUID.fromString(epochRaw);
                Checkpoint cp = epoch == null || version == null ? null : new Checkpoint(epoch, version);
                boolean dirty = r.getBoolean(3);
                String bootRaw = r.getString(4);
                UUID bootEpoch = bootRaw == null ? null : UUID.fromString(bootRaw);
                return new ResourceState(cp, dirty, bootEpoch, cp == null ? epoch : null);
            }
        }
    }

    public UUID beginRun(Lease l, JsonNode first) throws Exception {
        return beginRun(l, first, null);
    }

    public UUID beginRun(Lease l, JsonNode first, UUID groupId) throws Exception {
        return beginRun(l, first, groupId, null);
    }

    static void checkVersion(Checkpoint cp, UUID epoch, long upper) {
        if (cp != null && cp.epoch().equals(epoch) && upper < cp.version()) {
            throw new IllegalStateException("SOURCE_LINEAGE_INVALID");
        }
    }

    UUID beginRun(Lease l, JsonNode first, UUID groupId, BaselineApproval approval) throws Exception {
        schemas.computeIfAbsent(l.resource, CtSchema::new).validate(first);
        var state = state(l);
        Checkpoint cp = state.checkpoint();
        UUID epoch = UUID.fromString(first.path("source_epoch").asText());
        long upper = CtSchema.number(first.path("to_version"));
        checkVersion(cp, epoch, upper);
        if (approval != null) {
            if (groupId != null || !"full".equals(first.path("mode").asText())) {
                throw new IllegalArgumentException("Expected standalone full export");
            }
            approval.verify(l, state, epoch);
        } else if (cp != null && !cp.epoch().equals(epoch)) {
            throw new IllegalStateException("SOURCE_EPOCH_CHANGED");
        }
        if ("incremental".equals(first.path("mode").asText())
                && (cp == null || CtSchema.number(first.path("from_version")) != cp.version())) {
            throw new IllegalArgumentException("Invalid lower checkpoint");
        }
        UUID run = UUID.randomUUID();
        ObjectNode anchor = (ObjectNode) first.deepCopy();
        anchor.remove(List.of("items", "next_cursor"));
        l.connection.setAutoCommit(false);
        try {
            fence(l);
            SyncStoreGuards.verifyDagParentsInTransaction(l.connection, l.sourceId, l.resource, epoch);
            String interruptOldSql = """
                    UPDATE dbo.dong_bo_luot
                    SET trang_thai = 'INTERRUPTED',
                        ma_loi = COALESCE(ma_loi, N'INTERRUPTED'),
                        thoi_diem_ket_thuc = COALESCE(thoi_diem_ket_thuc, TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00'))
                    WHERE he_thong_nguon_id = ? AND tai_nguyen = ? AND trang_thai = 'RUNNING' AND the_he < ?
                    """;
            try (PreparedStatement s = l.connection.prepareStatement(interruptOldSql)) {
                s.setLong(1, l.sourceId);
                s.setNString(2, l.resource);
                s.setLong(3, l.generation);
                s.executeUpdate();
            }
            String insertSql = """
                    INSERT dbo.dong_bo_luot(
                        id, he_thong_nguon_id, tai_nguyen, the_he, chu_so_huu, export_id,
                        source_epoch, che_do, tu_version, den_version, as_of, trang_thai, anchor_json, goi_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'RUNNING', ?, ?)
                    """;
            try (PreparedStatement s = l.connection.prepareStatement(insertSql)) {
                s.setObject(1, run);
                s.setLong(2, l.sourceId);
                s.setNString(3, l.resource);
                s.setLong(4, l.generation);
                s.setObject(5, l.owner);
                s.setObject(6, UUID.fromString(first.path("export_id").asText()));
                s.setObject(7, epoch);
                s.setString(8, first.path("mode").asText());
                if (first.path("from_version").isNull()) {
                    s.setNull(9, Types.BIGINT);
                } else {
                    s.setLong(9, CtSchema.number(first.path("from_version")));
                }
                s.setLong(10, upper);
                s.setObject(11, OffsetDateTime.parse(first.path("as_of").asText()));
                s.setNString(12, anchor.toString());
                if (groupId == null) {
                    s.setNull(13, Types.VARCHAR);
                } else {
                    s.setObject(13, groupId);
                }
                s.executeUpdate();
            }
            l.connection.commit();
            l.approval = approval;
            l.confirmedRun = approval == null ? null : run;
            return run;
        } catch (Exception e) {
            l.connection.rollback();
            throw e;
        } finally {
            l.connection.setAutoCommit(true);
        }
    }

    protected void fault(String point, Connection c) throws Exception {}

    public Outcome page(Lease l, UUID run, int pageNo, String usedCursor, JsonNode page, SyncTarget target)
            throws Exception {
        if (!target.resource().equals(l.resource)) {
            throw new IllegalArgumentException("Wrong resource target");
        }
        schemas.computeIfAbsent(l.resource, CtSchema::new).validate(page);
        String payloadHash = hash(page.toString());
        String cursorHash = hash(usedCursor == null ? "INITIAL" : usedCursor);
        boolean finalPage = page.path("next_cursor").isNull();
        var approval = run.equals(l.confirmedRun) ? l.approval : null;
        boolean staged = target.needsCompleteExport() || approval != null;
        UUID pageEpoch = UUID.fromString(page.path("source_epoch").asText());
        Connection c = l.connection;
        c.setAutoCommit(false);
        boolean committing = false;
        try {
            fence(l);
            boolean parentsVerified = SyncStoreGuards.verifyDagParentsInTransaction(c, l.sourceId, l.resource, pageEpoch);
            long processed;
            long previous;
            int completedPages;
            JsonNode anchor;
            String selectRunSql = """
                    SELECT so_ban_ghi, source_id_cuoi, so_trang, anchor_json, the_he, chu_so_huu, trang_thai
                    FROM dbo.dong_bo_luot WITH (UPDLOCK)
                    WHERE id = ? AND he_thong_nguon_id = ? AND tai_nguyen = ?
                    """;
            try (PreparedStatement s = c.prepareStatement(selectRunSql)) {
                s.setObject(1, run);
                s.setLong(2, l.sourceId);
                s.setNString(3, l.resource);
                try (ResultSet r = s.executeQuery()) {
                    if (!r.next()
                            || r.getLong(5) != l.generation
                            || !l.owner.toString().equalsIgnoreCase(r.getString(6))) {
                        throw new IllegalStateException("Run is not owned");
                    }
                    processed = r.getLong(1);
                    previous = r.getLong(2);
                    completedPages = r.getInt(3);
                    anchor = json.readTree(r.getString(4));
                    ObjectNode actual = (ObjectNode) page.deepCopy();
                    actual.remove(List.of("items", "next_cursor"));
                    if (!anchor.equals(actual)) {
                        throw new IllegalArgumentException("Export metadata changed");
                    }
                }
            }
            try (PreparedStatement s = c.prepareStatement(
                    "SELECT payload_hash FROM dbo.dong_bo_trang_tam WHERE luot_id = ? AND so_trang = ?")) {
                s.setObject(1, run);
                s.setInt(2, pageNo);
                try (ResultSet r = s.executeQuery()) {
                    if (r.next()) {
                        if (!payloadHash.equals(r.getString(1))) {
                            throw new IllegalArgumentException("Replay payload changed");
                        }
                        c.rollback();
                        c.setAutoCommit(true);
                        return outcome(run);
                    }
                }
            }
            if (pageNo != completedPages + 1) {
                throw new IllegalArgumentException("Page sequence changed");
            }
            try (PreparedStatement s = c.prepareStatement(
                    "INSERT dbo.dong_bo_trang_tam(luot_id, so_trang, cursor_hash, payload_hash, payload)"
                            + " VALUES (?, ?, ?, ?, ?)")) {
                s.setObject(1, run);
                s.setInt(2, pageNo);
                s.setString(3, cursorHash);
                s.setString(4, payloadHash);
                s.setNString(5, page.toString());
                s.executeUpdate();
            }
            boolean full = "full".equals(page.path("mode").asText());
            for (JsonNode item : page.path("items")) {
                long id = CtSchema.number(item.path("source_id"));
                if (id <= previous) {
                    throw new IllegalArgumentException("Source order changed across pages");
                }
                previous = id;
                if (!staged) {
                    applyItem(c, l, target, item, id, parentsVerified);
                }
                if (full) {
                    try (PreparedStatement s = c.prepareStatement(
                            "INSERT dbo.dong_bo_da_thay(luot_id, source_id) VALUES (?, ?)")) {
                        s.setObject(1, run);
                        s.setLong(2, id);
                        s.executeUpdate();
                    }
                }
            }
            fault("page.afterApply", c);
            processed += page.path("items").size();
            if (finalPage) {
                if (approval != null) {
                    approval.verify(l, state(l), pageEpoch);
                    approval.verifyAndAudit(c, run);
                    // A lost checkpoint may also mean a missing presence row.
                    for (var entry : approval.targetMappings().entrySet()) {
                        if (!approval.sourceIdentities().containsKey(entry.getKey())) {
                            long id = Long.parseLong(entry.getKey());
                            target.markAbsent(c, l.sourceId, id);
                            writePresence(c, l, id, entry.getValue(), false, hash("ABSENT:" + id));
                        }
                    }
                }
                if (full) {
                    String missingSql = """
                            SELECT h.source_id
                            FROM dbo.dong_bo_hien_dien h
                            WHERE h.he_thong_nguon_id = ? AND h.tai_nguyen = ? AND h.dang_hien_dien = 1
                              AND NOT EXISTS (
                                  SELECT 1 FROM dbo.dong_bo_da_thay v
                                  WHERE v.luot_id = ? AND v.source_id = h.source_id
                              )
                            """;
                    try (PreparedStatement s = c.prepareStatement(missingSql)) {
                        s.setLong(1, l.sourceId);
                        s.setNString(2, l.resource);
                        s.setObject(3, run);
                        s.setFetchSize(250);
                        try (ResultSet r = s.executeQuery()) {
                            while (r.next()) {
                                target.markAbsent(c, l.sourceId, r.getLong(1));
                            }
                        }
                    }
                    String absentPresenceSql = """
                            UPDATE h
                            SET dang_hien_dien = 0
                            FROM dbo.dong_bo_hien_dien h
                            WHERE h.he_thong_nguon_id = ? AND h.tai_nguyen = ?
                              AND NOT EXISTS (
                                  SELECT 1 FROM dbo.dong_bo_da_thay v
                                  WHERE v.luot_id = ? AND v.source_id = h.source_id
                              )
                            """;
                    try (PreparedStatement s = c.prepareStatement(absentPresenceSql)) {
                        s.setLong(1, l.sourceId);
                        s.setNString(2, l.resource);
                        s.setObject(3, run);
                        s.executeUpdate();
                    }
                }
                if (staged) {
                    applyCompleteExport(l, target, run, pageNo, parentsVerified);
                }
                fault("final.afterReconcile", c);
                String checkpointSql = """
                        UPDATE dbo.dong_bo_trang_thai
                        SET source_epoch = ?,
                            ct_version = ?,
                            luot_thanh_cong = ?,
                            dang_ghi_do = 0,
                            bootstrap_source_epoch = NULL,
                            thoi_diem_thanh_cong_cuoi = %s,
                            ma_loi_cuoi = NULL,
                            chi_tiet_loi_cuoi = NULL,
                            thoi_diem_loi_cuoi = NULL,
                            goi_loi_cuoi_id = NULL
                        WHERE he_thong_nguon_id = ? AND tai_nguyen = ? AND the_he = ? AND chu_so_huu = ?
                        """.formatted(NOW_SQL);
                try (PreparedStatement s = c.prepareStatement(checkpointSql)) {
                    s.setObject(1, pageEpoch);
                    s.setLong(2, CtSchema.number(page.path("to_version")));
                    s.setObject(3, run);
                    s.setLong(4, l.sourceId);
                    s.setNString(5, l.resource);
                    s.setLong(6, l.generation);
                    s.setObject(7, l.owner);
                    if (s.executeUpdate() != 1) {
                        throw new IllegalStateException("STALE_WORKER");
                    }
                }
                fault("final.afterCheckpoint", c);
            } else if (approval == null) {
                // Unconfirmed staged pages have not modified the projection. Never authorize an
                // unattended bootstrap from the epoch of a pending operator review.
                String dirtySql = """
                        UPDATE dbo.dong_bo_trang_thai
                        SET dang_ghi_do = 1,
                            bootstrap_source_epoch = CASE
                                WHEN source_epoch IS NULL AND bootstrap_source_epoch IS NULL THEN ?
                                ELSE bootstrap_source_epoch
                            END
                        WHERE he_thong_nguon_id = ? AND tai_nguyen = ? AND the_he = ? AND chu_so_huu = ?
                        """;
                try (PreparedStatement s = c.prepareStatement(dirtySql)) {
                    s.setObject(1, pageEpoch);
                    s.setLong(2, l.sourceId);
                    s.setNString(3, l.resource);
                    s.setLong(4, l.generation);
                    s.setObject(5, l.owner);
                    if (s.executeUpdate() != 1) {
                        throw new IllegalStateException("STALE_WORKER");
                    }
                }
            }
            String updateRunSql = """
                    UPDATE dbo.dong_bo_luot
                    SET so_ban_ghi = ?,
                        source_id_cuoi = ?,
                        so_trang = ?,
                        trang_thai = ?,
                        thoi_diem_ket_thuc = CASE WHEN ? = 1 THEN %s ELSE NULL END
                    WHERE id = ?
                    """.formatted(NOW_SQL);
            try (PreparedStatement s = c.prepareStatement(updateRunSql)) {
                s.setLong(1, processed);
                s.setLong(2, previous);
                s.setInt(3, pageNo);
                s.setString(4, finalPage ? "SUCCESS" : "RUNNING");
                s.setBoolean(5, finalPage);
                s.setObject(6, run);
                s.executeUpdate();
            }
            if (l.groupId != null) {
                // Re-check lock-manager liveness right before commit (0 table locks -> no AB-BA deadlock).
                SyncStoreGuards.requireSession(l.connection, l.lock, l.groupLock);
            }
            fault("page.beforeCommit", c);
            committing = true;
            c.commit();
            fault("page.afterCommit", c);
            c.setAutoCommit(true);
            return outcome(run);
        } catch (Exception e) {
            if (!c.isClosed()) {
                try {
                    c.rollback();
                    c.setAutoCommit(true);
                } catch (SQLException ignored) {
                    // Best-effort rollback on already broken connection
                }
            }
            if (committing) {
                Outcome known = outcome(run);
                if (known.complete()) {
                    return known;
                }
                throw new IllegalStateException(
                        "Commit acknowledgement unknown; checkpoint/run inspected; resume from last success", e);
            }
            throw e;
        }
    }

    private static void applyItem(
            Connection c, Lease l, SyncTarget target, JsonNode item, long id, boolean parentsVerified)
            throws SQLException {
        SyncTarget.Applied applied;
        try {
            applied = parentsVerified
                    ? target.applyChangeWithVerifiedParents(c, l.sourceId, item)
                    : target.applyChange(c, l.sourceId, item);
        } catch (SQLException conflict) {
            if (conflict.getErrorCode() == 2601 || conflict.getErrorCode() == 2627) {
                // Preserve the driver error inside persistence. The service redacts the conflicting key.
                throw new SQLIntegrityConstraintViolationException("Conflicting target identity",
                        conflict.getSQLState(), conflict.getErrorCode(), conflict);
            }
            throw conflict;
        }
        if (applied != null) {
            writePresence(c, l, id, applied.localId(), applied.present(), hash(item.toString()));
        }
    }

    private static void writePresence(Connection c, Lease l, long id, long local, boolean present, String itemHash)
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

    private void applyCompleteExport(
            Lease lease, SyncTarget target, UUID run, int pages, boolean parentsVerified) throws Exception {
        Connection connection = lease.connection;
        target.releaseChangedKeys(connection, lease.sourceId, run);
        // Read one page at a time from the guarded run. Keep memory bounded by the page limit.
        try (var read = connection.prepareStatement("""
                SELECT payload, payload_hash FROM dbo.dong_bo_trang_tam
                WHERE luot_id = ? AND so_trang = ?
                """)) {
            read.setObject(1, run);
            for (int number = 1; number <= pages; number++) {
                read.setInt(2, number);
                String payload;
                try (var row = read.executeQuery()) {
                    if (!row.next()) {
                        throw new IllegalStateException("Missing export page");
                    }
                    payload = row.getString(1);
                    if (!hash(payload).equals(row.getString(2))) {
                        throw new IllegalStateException("Changed export page");
                    }
                }
                for (JsonNode item : json.readTree(payload).path("items")) {
                    applyItem(connection, lease, target, item, CtSchema.number(item.path("source_id")), parentsVerified);
                }
            }
        }
    }

    public Outcome outcome(UUID run) throws SQLException {
        try (Connection c = source.getConnection()) {
            SyncLockProtocol.verifyDedicatedTarget(c, database, instance);
            String sql = "SELECT trang_thai, so_ban_ghi, source_epoch, den_version FROM dbo.dong_bo_luot WHERE id = ?";
            try (PreparedStatement s = c.prepareStatement(sql)) {
                s.setObject(1, run);
                try (ResultSet r = s.executeQuery()) {
                    if (!r.next()) {
                        throw new IllegalStateException("Unknown run");
                    }
                    return new Outcome(
                            run,
                            "SUCCESS".equals(r.getString(1)),
                            r.getLong(2),
                            UUID.fromString(r.getString(3)),
                            r.getLong(4));
                }
            }
        }
    }

    public void cleanupOwned(Lease l, UUID run) throws SQLException {
        l.connection.setAutoCommit(false);
        try {
            fence(l);
            String checkSql = """
                    SELECT COUNT(*)
                    FROM dbo.dong_bo_luot
                    WHERE id = ? AND he_thong_nguon_id = ? AND tai_nguyen = ?
                      AND the_he = ? AND chu_so_huu = ? AND trang_thai IN ('SUCCESS', 'FAILED')
                    """;
            try (PreparedStatement s = l.connection.prepareStatement(checkSql)) {
                s.setObject(1, run);
                s.setLong(2, l.sourceId);
                s.setNString(3, l.resource);
                s.setLong(4, l.generation);
                s.setObject(5, l.owner);
                try (ResultSet r = s.executeQuery()) {
                    r.next();
                    if (r.getInt(1) != 1) {
                        throw new IllegalStateException("Cannot clean an unowned or active run");
                    }
                }
            }
            for (String table : List.of("dong_bo_trang_tam", "dong_bo_da_thay")) {
                try (PreparedStatement s = l.connection.prepareStatement("DELETE dbo." + table + " WHERE luot_id = ?")) {
                    s.setObject(1, run);
                    s.executeUpdate();
                }
            }
            l.connection.commit();
        } catch (Exception e) {
            l.connection.rollback();
            throw e;
        } finally {
            l.connection.setAutoCommit(true);
        }
    }

    public void fail(Lease l, UUID run) {
        fail(l, run, null, "SYNC_PROVIDER_UNAVAILABLE", SyncErrors.defaultDetail("SYNC_PROVIDER_UNAVAILABLE"));
    }

    public void fail(Lease l, UUID run, UUID groupId, String errorCode, String errorDetail) {
        String code = SyncErrors.sanitizeCode(errorCode);
        String detail = SyncErrors.sanitizeDetail(errorDetail);
        try {
            if (l.connection == null || l.connection.isClosed()) {
                return;
            }
            if (!l.connection.getAutoCommit()) {
                l.connection.rollback();
                l.connection.setAutoCommit(true);
            }
            l.connection.setAutoCommit(false);
            fence(l);
            String runSql = """
                    UPDATE dbo.dong_bo_luot
                    SET trang_thai = 'FAILED',
                        ma_loi = ?,
                        chi_tiet_loi = ?,
                        thoi_diem_ket_thuc = %s
                    WHERE id = ? AND the_he = ? AND chu_so_huu = ? AND trang_thai = 'RUNNING'
                    """.formatted(NOW_SQL);
            try (PreparedStatement q = l.connection.prepareStatement(runSql)) {
                q.setNString(1, code);
                q.setNString(2, detail);
                q.setObject(3, run);
                q.setLong(4, l.generation);
                q.setObject(5, l.owner);
                q.executeUpdate();
            }
            // Preserve checkpoint, dang_ghi_do, and bootstrap_source_epoch unconditionally!
            String stateSql = """
                    UPDATE dbo.dong_bo_trang_thai
                    SET ma_loi_cuoi = ?,
                        chi_tiet_loi_cuoi = ?,
                        thoi_diem_loi_cuoi = %s,
                        goi_loi_cuoi_id = ?
                    WHERE he_thong_nguon_id = ? AND tai_nguyen = ? AND the_he = ? AND chu_so_huu = ?
                    """.formatted(NOW_SQL);
            try (PreparedStatement q = l.connection.prepareStatement(stateSql)) {
                q.setNString(1, code);
                q.setNString(2, detail);
                if (groupId == null) {
                    q.setNull(3, Types.VARCHAR);
                } else {
                    q.setObject(3, groupId);
                }
                q.setLong(4, l.sourceId);
                q.setNString(5, l.resource);
                q.setLong(6, l.generation);
                q.setObject(7, l.owner);
                q.executeUpdate();
            }
            l.connection.commit();
            l.connection.setAutoCommit(true);
        } catch (Exception ex) {
            LOG.warn("Best-effort sync failure update skipped for resource={} run={} ({})",
                    l.resource, run, ex.getClass().getSimpleName());
            try {
                if (l.connection != null && !l.connection.isClosed()) {
                    l.connection.rollback();
                    l.connection.setAutoCommit(true);
                }
            } catch (SQLException ignoredAgain) {
                // Connection already lost; worker or SyncReconciler marks INTERRUPTED via APPLOCK_TEST = 1.
            }
        }
    }

    /** Records a failure that occurred BEFORE beginRun() while holding Lease; never touches dirty/checkpoint/generation. */
    void recordPreRunFailure(Lease lease, UUID groupId, SyncErrors.Classified error,
                             String mode, int attempt, boolean retry) {
        Connection c = lease.connection;
        try {
            if (!c.getAutoCommit()) c.rollback();
            c.setAutoCommit(false);
            fence(lease);
            recordErrorColumnsInTransaction(c, lease.sourceId, lease.resource, groupId, error.code(), error.detail());
            fault("failure.beforeAudit", c);
            new AuditWriter().append(c, null, lease.sourceId, groupId, "SYNC_EXPORT_ATTEMPT_FAILED",
                    "dong_bo_trang_thai", lease.resource, null,
                    java.util.Map.of("resource", lease.resource, "error_code", SyncErrors.sanitizeCode(error.code()),
                            "mode", mode, "attempt", Integer.toString(attempt),
                            "retry", Boolean.toString(retry)));
            c.commit();
            c.setAutoCommit(true);
        } catch (Exception failure) {
            try {
                if (!c.isClosed() && !c.getAutoCommit()) {
                    c.rollback();
                    c.setAutoCommit(true);
                }
            } catch (SQLException rollback) {
                failure.addSuppressed(rollback);
            }
            throw new SyncErrors.AttemptFailure("Failed to record sync attempt", failure);
        }
    }

    /** Upserts ONLY the 4 error columns on {@code dbo.dong_bo_trang_thai}; never alters generation/owner/dirty/checkpoint. */
    public static void recordErrorColumnsInTransaction(
            Connection txConn,
            long sourceId,
            String resource,
            UUID groupId,
            String errorCode,
            String errorDetail) throws SQLException {
        recordErrorColumnsInternal(txConn, sourceId, resource, groupId, errorCode, errorDetail, null);
    }

    /**
     * Guarded pre-run reconcile error write: never overwrites a newer clean success ({@code thoi_diem_thanh_cong_cuoi})
     * or a newer error ({@code thoi_diem_loi_cuoi}) recorded at or after {@code staleStartedAt}.
     */
    public static void recordPreRunReconcileErrorIfNotSuperseded(
            Connection txConn,
            long sourceId,
            String resource,
            UUID groupId,
            String errorCode,
            String errorDetail,
            OffsetDateTime staleStartedAt) throws SQLException {
        recordErrorColumnsInternal(txConn, sourceId, resource, groupId, errorCode, errorDetail, staleStartedAt);
    }

    private static void recordErrorColumnsInternal(
            Connection txConn,
            long sourceId,
            String resource,
            UUID groupId,
            String errorCode,
            String errorDetail,
            OffsetDateTime guardNotSupersededSince) throws SQLException {
        String code = SyncErrors.sanitizeCode(errorCode);
        String detail = SyncErrors.sanitizeDetail(errorDetail);
        String whereGuard = guardNotSupersededSince == null
                ? ""
                : " AND (thoi_diem_thanh_cong_cuoi IS NULL OR thoi_diem_thanh_cong_cuoi < ?)"
                        + " AND (thoi_diem_loi_cuoi IS NULL OR thoi_diem_loi_cuoi < ?)";
        String sql = """
                IF NOT EXISTS (
                    SELECT 1 FROM dbo.dong_bo_trang_thai WITH (UPDLOCK, HOLDLOCK)
                    WHERE he_thong_nguon_id = ? AND tai_nguyen = ?
                )
                    INSERT dbo.dong_bo_trang_thai(he_thong_nguon_id, tai_nguyen) VALUES (?, ?);
                UPDATE dbo.dong_bo_trang_thai
                SET ma_loi_cuoi = ?,
                    chi_tiet_loi_cuoi = ?,
                    thoi_diem_loi_cuoi = %s,
                    goi_loi_cuoi_id = ?
                WHERE he_thong_nguon_id = ? AND tai_nguyen = ?%s;
                """.formatted(NOW_SQL, whereGuard);
        try (PreparedStatement s = txConn.prepareStatement(sql)) {
            s.setLong(1, sourceId);
            s.setNString(2, resource);
            s.setLong(3, sourceId);
            s.setNString(4, resource);
            s.setNString(5, code);
            s.setNString(6, detail);
            if (groupId == null) {
                s.setNull(7, Types.VARCHAR);
            } else {
                s.setObject(7, groupId);
            }
            s.setLong(8, sourceId);
            s.setNString(9, resource);
            if (guardNotSupersededSince != null) {
                s.setObject(10, guardNotSupersededSince);
                s.setObject(11, guardNotSupersededSince);
            }
            s.executeUpdate();
        }
    }

    public static String hash(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
