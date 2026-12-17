package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.notNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.INSTANCE;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.JSON;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.applyFull;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.ctIncrementalPage;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.ctPage;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.emptyData;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.ethnicityChange;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.fastCtClient;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.fullPage;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.insertActiveSource;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.scalar;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.sendJson;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.sendProblem;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.shortId;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.unitData;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.upsertItem;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.wirePage;

/** Consolidated SQL Server ITs for DurableSyncStore crash/rollback/fencing invariants and Baseline preview/approval/audit rules. */
class SyncDurableStoreAndBaselineIT {

    private static DataSource ds;
    private static JdbcTemplate jdbc;
    private static DurableSyncStore store;

    @BeforeAll
    static void initSchema() throws Exception {
        ds = SyncTargetTestDatabase.ensureLatestSchema();
        jdbc = new JdbcTemplate(ds);
        store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE);
        ensureProjectionTable(ds);
    }

    // ---- Low-level DurableSyncStore invariants (staging, rollback, fencing, lost ack, DAG gating, presence no-op) ----

    @Test
    void durableSeenStagingReplayAndAbsenceAreScopedToOneCompletedExport() throws Exception {
        long source = insertActiveSource(jdbc, "P02-" + UUID.randomUUID());
        try (var lease = store.acquire(source, "ethnicities")) {
            UUID baseline = seedProjectionBaseline(store, lease);
            long original = scalar(ds, "SELECT id FROM dbo.p02_fixture_projection WHERE source_id=" + source + " AND external_id=10");
            try (var c = ds.getConnection(); var q = c.createStatement()) {
                q.execute("UPDATE dbo.p02_fixture_projection SET local_note=N'LOCAL' WHERE id=" + original
                        + ";INSERT dbo.p02_fixture_projection(code,parent_id) VALUES(N'LOCAL-" + UUID.randomUUID() + "'," + original + ")");
            }
            UUID export = UUID.randomUUID();
            var p1 = fullPage(export, 20, "next", ethnicityChange(2, "A-new"));
            var run = store.beginRun(lease, p1);
            assertThat(store.page(lease, run, 1, null, p1, new ProjectionTarget()).complete()).isFalse();
            assertThat(store.checkpoint(lease).version()).isEqualTo(10);
            assertThat(scalar(ds, "SELECT COUNT(*) FROM dbo.dong_bo_da_thay WHERE luot_id='" + run + "'")).isEqualTo(1);
            assertThat(store.page(lease, run, 1, null, p1, new ProjectionTarget()).processed()).isEqualTo(1);
            assertThat(scalar(ds, "SELECT COUNT(*) FROM dbo.p02_fixture_projection WHERE source_id=" + source)).isEqualTo(2);

            var p2 = fullPage(export, 20, null, ethnicityChange(11, "C"));
            var broken = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE) {
                @Override
                protected void fault(String point, Connection c) throws Exception {
                    if ("final.afterReconcile".equals(point)) {
                        throw new SQLException("Injected final rollback");
                    }
                }
            };
            assertThatThrownBy(() -> broken.page(lease, run, 2, "next", p2, new ProjectionTarget()))
                    .isInstanceOf(SQLException.class);
            assertThat(store.checkpoint(lease).version()).isEqualTo(10);
            assertThat(scalar(ds, "SELECT present FROM dbo.p02_fixture_projection WHERE id=" + original)).isEqualTo(1);
            assertThat(scalar(ds, "SELECT COUNT(*) FROM dbo.p02_fixture_projection WHERE source_id=" + source + " AND external_id=11"))
                    .isZero();

            assertThat(store.page(lease, run, 2, "next", p2, new ProjectionTarget()).complete()).isTrue();
            assertThat(store.checkpoint(lease).version()).isEqualTo(20);
            assertThat(scalar(ds, "SELECT COUNT(*) FROM dbo.p02_fixture_projection WHERE id=" + original + " AND present=0 AND local_note=N'LOCAL'"))
                    .isEqualTo(1);
            assertThat(scalar(ds, "SELECT COUNT(*) FROM dbo.p02_fixture_projection WHERE parent_id=" + original)).isEqualTo(1);
            store.cleanupOwned(lease, run);
            assertThat(scalar(ds, "SELECT COUNT(*) FROM dbo.dong_bo_da_thay WHERE luot_id='" + run + "'")).isZero();
            assertThat(scalar(ds, "SELECT COUNT(*) FROM dbo.dong_bo_da_thay WHERE luot_id='" + baseline + "'")).isEqualTo(2);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"page.afterApply", "final.afterCheckpoint"})
    void pageAndFinalConnectionLossRollBackWithoutAdvancingCheckpoint(String point) throws Exception {
        long source = insertActiveSource(jdbc, "P02-" + UUID.randomUUID());
        try (var lease = store.acquire(source, "ethnicities")) {
            seedProjectionBaseline(store, lease);
            var p = fullPage(UUID.randomUUID(), 20, null, ethnicityChange(2, "CHANGED"), ethnicityChange(11, "NEW"));
            var run = store.beginRun(lease, p);
            var broken = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE) {
                @Override
                protected void fault(String pt, Connection c) throws Exception {
                    if (pt.equals(point)) {
                        c.close();
                        throw new SQLException("Injected lost connection before commit");
                    }
                }
            };
            assertThatThrownBy(() -> broken.page(lease, run, 1, null, p, new ProjectionTarget()))
                    .isInstanceOf(SQLException.class);
        }
        try (var lease = store.acquire(source, "ethnicities")) {
            assertThat(store.checkpoint(lease).version()).isEqualTo(10);
            assertThat(scalar(ds, "SELECT COUNT(*) FROM dbo.p02_fixture_projection WHERE source_id=" + source + " AND external_id=11"))
                    .isZero();
            var p = fullPage(UUID.randomUUID(), 30, null, ethnicityChange(2, "REPLAY"));
            UUID run = store.beginRun(lease, p);
            assertThat(store.page(lease, run, 1, null, p, new ProjectionTarget()).complete()).isTrue();
        }
    }

    @Test
    void sessionGuardAndGenerationRejectStaleWorkerAndForeignCleanup() throws Exception {
        long source = insertActiveSource(jdbc, "P02-" + UUID.randomUUID());
        try (var old = store.acquire(source, "ethnicities")) {
            var p = fullPage(UUID.randomUUID(), 10, null, ethnicityChange(2, "A"));
            UUID run = store.beginRun(old, p);
            assertThatThrownBy(() -> store.acquire(source, "ethnicities")).hasMessage("SYNC_BUSY");
            try (var q = old.connection.prepareStatement("EXEC sys.sp_releaseapplock @Resource=?,@LockOwner='Session'")) {
                q.setString(1, old.lock);
                q.execute();
            }
            try (var next = store.acquire(source, "ethnicities")) {
                assertThat(next.generation).isGreaterThan(old.generation);
                assertThatThrownBy(() -> store.page(old, run, 1, null, p, new ProjectionTarget())).hasMessage("STALE_WORKER");
                assertThatThrownBy(() -> store.cleanupOwned(next, run)).isInstanceOf(IllegalStateException.class);
                assertThat(scalar(ds, "SELECT COUNT(*) FROM dbo.p02_fixture_projection WHERE source_id=" + source)).isZero();
            }
        }
    }

    @Test
    void lostFinalAcknowledgementReadsCommittedOutcomeInsteadOfRepeatingWrites() throws Exception {
        long source = insertActiveSource(jdbc, "P02-" + UUID.randomUUID());
        var faulty = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE) {
            @Override
            protected void fault(String point, Connection c) throws Exception {
                if ("page.afterCommit".equals(point)) {
                    c.close();
                    throw new SQLException("Lost final acknowledgement");
                }
            }
        };
        try (var lease = faulty.acquire(source, "ethnicities")) {
            var p = fullPage(UUID.randomUUID(), 10, null, ethnicityChange(2, "A"));
            UUID run = faulty.beginRun(lease, p);
            assertThat(faulty.page(lease, run, 1, null, p, new ProjectionTarget()).complete()).isTrue();
            assertThat(faulty.outcome(run).complete()).isTrue();
        }
        assertThat(scalar(ds, "SELECT COUNT(*) FROM dbo.p02_fixture_projection WHERE source_id=" + source)).isEqualTo(1);
    }

    @Test
    void uniquenessFailureRollsBackWholePageAndPreservesPriorCheckpoint() throws Exception {
        long source = insertActiveSource(jdbc, "P02-" + UUID.randomUUID());
        try (var lease = store.acquire(source, "ethnicities")) {
            seedProjectionBaseline(store, lease);
            var p = fullPage(UUID.randomUUID(), 20, null, ethnicityChange(11, "NEW"), ethnicityChange(12, "B"));
            UUID run = store.beginRun(lease, p);
            assertThatThrownBy(() -> store.page(lease, run, 1, null, p, new ProjectionTarget()))
                    .isInstanceOfSatisfying(SQLException.class, ex -> {
                        assertThat(ex.getCause()).isInstanceOf(com.microsoft.sqlserver.jdbc.SQLServerException.class);
                        assertThat(ex.getErrorCode()).isIn(2601, 2627);
                        assertThat(SyncErrors.classify(ex).code()).isEqualTo("NORMALIZATION_FAILED");
                    });
            assertThat(store.checkpoint(lease).version()).isEqualTo(10);
            assertThat(scalar(ds, "SELECT COUNT(*) FROM dbo.p02_fixture_projection WHERE source_id=" + source + " AND external_id=11"))
                    .isZero();
            assertThat(scalar(ds, "SELECT COUNT(*) FROM dbo.dong_bo_da_thay WHERE luot_id='" + run + "'")).isZero();
        }
    }

    @Test
    void httpBoundaryRejectsManualSqlTransactionEvenWhenJdbcAutoCommitIsTrue() throws Exception {
        long source = insertActiveSource(jdbc, "P02-" + UUID.randomUUID());
        try (var lease = store.acquire(source, "ethnicities")) {
            try (var q = lease.connection.createStatement()) {
                q.execute("BEGIN TRANSACTION");
            }
            try {
                assertThat(lease.connection.getAutoCommit()).isTrue();
                assertThatThrownBy(lease::beforeHttp).isInstanceOf(IllegalStateException.class);
            } finally {
                try (var q = lease.connection.createStatement()) {
                    q.execute("IF @@TRANCOUNT>0 ROLLBACK TRANSACTION");
                }
            }
        }
    }

    @Test
    void repeatedEmptyFullReconcileDoesNotRewriteAlreadyAbsentPresenceRows() throws Exception {
        long source = insertActiveSource(jdbc, "P02-" + UUID.randomUUID());
        var presenceUpdates = new ArrayList<Integer>();
        var markAbsentCounts = new ArrayList<Integer>();
        var markAbsentCounter = new AtomicInteger();
        var delegate = new ProjectionTarget();
        SyncTarget trackingTarget = new SyncTarget() {
            @Override public String resource() { return delegate.resource(); }
            @Override public boolean hasMappings(Connection c, long s) throws SQLException { return delegate.hasMappings(c, s); }
            @Override public Applied applyChange(Connection c, long s, JsonNode item) throws SQLException {
                return delegate.applyChange(c, s, item);
            }
            @Override public void markAbsent(Connection c, long s, long id) throws SQLException {
                markAbsentCounter.incrementAndGet();
                delegate.markAbsent(c, s, id);
            }
        };
        var countingStore = new DurableSyncStore(countingAbsentPresenceUpdates(ds, presenceUpdates),
                SyncTargetTestDatabase.DATABASE_NAME, INSTANCE);
        try (var lease = countingStore.acquire(source, "ethnicities")) {
            var first = fullPage(UUID.randomUUID(), 10, null, ethnicityChange(2, "A"));
            var run1 = countingStore.beginRun(lease, first);
            assertThat(countingStore.page(lease, run1, 1, null, first, trackingTarget).complete()).isTrue();
            markAbsentCounts.add(markAbsentCounter.getAndSet(0));

            var empty1 = fullPage(UUID.randomUUID(), 20, null);
            var run2 = countingStore.beginRun(lease, empty1);
            assertThat(countingStore.page(lease, run2, 1, null, empty1, trackingTarget).complete()).isTrue();
            markAbsentCounts.add(markAbsentCounter.getAndSet(0));

            var empty2 = fullPage(UUID.randomUUID(), 30, null);
            var run3 = countingStore.beginRun(lease, empty2);
            assertThat(countingStore.page(lease, run3, 1, null, empty2, trackingTarget).complete()).isTrue();
            markAbsentCounts.add(markAbsentCounter.getAndSet(0));
        }
        assertThat(markAbsentCounts).containsExactly(0, 1, 0);
        assertThat(presenceUpdates).containsExactly(0, 1, 0);
    }

    @Test
    void emptyAndAllNullFkChildExportsCannotCommitWhenDagParentMissingDirtyOrMismatchedEpoch() throws Exception {
        var dagStore = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 5000);
        long sourceId = insertActiveSource(jdbc, "SYNC08B2-" + shortId());
        String tag = shortId();
        UUID epoch1 = UUID.randomUUID();
        UUID epoch2 = UUID.randomUUID();

        applyFull(dagStore, sourceId, "units", epoch1, 10L);
        applyFull(dagStore, sourceId, "plans", epoch1, 10L,
                upsertItem(61001L, null, emptyData("plans").put("code", "HK-08B2-" + tag)));
        var emptyProgramsE1 = JSON.readTree(ctPage(epoch1, 10L, null));
        try (var lease = dagStore.acquire(sourceId, "programs")) {
            assertThatThrownBy(() -> dagStore.beginRun(lease, emptyProgramsE1))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("FK_MAPPING_REQUIRED");
            assertThat(dagStore.checkpoint(lease)).isNull();
        }
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.dong_bo_luot WHERE he_thong_nguon_id = ? AND tai_nguyen = N'programs'",
                Integer.class, sourceId)).isZero();

        applyFull(dagStore, sourceId, "national-majors", epoch1, 10L,
                upsertItem(62001L, null, emptyData("national-majors").put("code", "QG-08B2-" + tag)));
        var emptyProgramsE2 = JSON.readTree(ctPage(epoch2, 10L, null));
        try (var lease = dagStore.acquire(sourceId, "programs")) {
            assertThatThrownBy(() -> dagStore.beginRun(lease, emptyProgramsE2))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("FK_MAPPING_REQUIRED");
            assertThat(dagStore.checkpoint(lease)).isNull();
        }

        jdbc.update(
                "UPDATE dbo.dong_bo_trang_thai SET dang_ghi_do = 1 WHERE he_thong_nguon_id = ? AND tai_nguyen = N'national-majors'",
                sourceId);
        var nullFkProgram = emptyData("programs").put("code", "CT-NULLFK-" + tag).put("name", "All Null FKs");
        var nullFkPageE1 = JSON.readTree(ctPage(epoch1, 10L, null, upsertItem(63001L, null, nullFkProgram)));
        try (var lease = dagStore.acquire(sourceId, "programs")) {
            assertThatThrownBy(() -> dagStore.beginRun(lease, nullFkPageE1))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("FK_MAPPING_REQUIRED");
            assertThat(dagStore.checkpoint(lease)).isNull();
        }
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.chuong_trinh_dao_tao WHERE he_thong_nguon_id = ? AND ma = ?",
                Integer.class, sourceId, "CT-NULLFK-" + tag)).isZero();

        jdbc.update(
                "UPDATE dbo.dong_bo_trang_thai SET dang_ghi_do = 0 WHERE he_thong_nguon_id = ? AND tai_nguyen = N'national-majors'",
                sourceId);
        UUID multiExportId = UUID.randomUUID();
        var page1 = JSON.readTree(ctPage(epoch1, multiExportId, 11L, "p2", upsertItem(63001L, null, nullFkProgram)));
        var page2 = JSON.readTree(ctPage(epoch1, multiExportId, 11L, null,
                upsertItem(63002L, null, emptyData("programs").put("code", "CT-NULLFK-P2-" + tag))));
        var target = new JdbcFoundationTarget("programs");
        try (var lease = dagStore.acquire(sourceId, "programs")) {
            UUID runId = dagStore.beginRun(lease, page1);
            assertThat(dagStore.page(lease, runId, 1, null, page1, target).complete()).isFalse();
            jdbc.update(
                    "UPDATE dbo.dong_bo_trang_thai SET dang_ghi_do = 1 WHERE he_thong_nguon_id = ? AND tai_nguyen = N'national-majors'",
                    sourceId);
            assertThatThrownBy(() -> dagStore.page(lease, runId, 2, "p2", page2, target))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("FK_MAPPING_REQUIRED");
            assertThat(dagStore.checkpoint(lease)).isNull();
            assertThat(dagStore.state(lease).dirty()).isTrue();
        }
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.chuong_trinh_dao_tao WHERE he_thong_nguon_id = ? AND ma = ?",
                Integer.class, sourceId, "CT-NULLFK-P2-" + tag)).isZero();

        jdbc.update(
                "UPDATE dbo.dong_bo_trang_thai SET dang_ghi_do = 0 WHERE he_thong_nguon_id = ? AND tai_nguyen = N'national-majors'",
                sourceId);
        applyFull(dagStore, sourceId, "programs", epoch1, 12L, upsertItem(63001L, null, nullFkProgram));
        try (var lease = dagStore.acquire(sourceId, "programs")) {
            assertThat(dagStore.checkpoint(lease)).isEqualTo(new DurableSyncStore.Checkpoint(epoch1, 12L));
            assertThat(dagStore.state(lease).dirty()).isFalse();
        }
    }

    // ---- Baseline confirmation, pre-run failure auditing, dirty bootstrap, and retry bounds ----

    @Nested
    class BaselineConfirmationTests {

        @TempDir
        Path temp;
        private CtHttpClient client;
        private UUID oldEpoch;
        private UUID newEpoch;
        private long unitSource;
        private CtSyncService engine;
        private ObjectNode firstUnitPage;
        private ObjectNode lastUnitPage;

        @BeforeEach
        void initBaselineFixture() throws Exception {
            client = mock(CtHttpClient.class);
            oldEpoch = UUID.randomUUID();
            newEpoch = UUID.randomUUID();
            unitSource = insertActiveSource(jdbc, "B-" + UUID.randomUUID().toString().substring(0, 10));
            engine = unitService(store);
            applyFull(store, unitSource, "units", oldEpoch, 10,
                    upsertItem(1, null, unitData("A" + unitSource, "Old", null, true)),
                    upsertItem(3, null, unitData("C" + unitSource, "Absent", null, true)));
            firstUnitPage = wirePage(unitData("A" + unitSource, "New", "D", false))
                    .put("source_epoch", newEpoch.toString())
                    .put("next_cursor", "a".repeat(64));
            lastUnitPage = firstUnitPage.deepCopy().putNull("next_cursor");
            lastUnitPage.withArray("items").removeAll()
                    .add(upsertItem(2, null, unitData("B" + unitSource, "Added", null, true)));
            when(client.firstPage(isNull(), any(), notNull())).thenReturn(firstUnitPage);
            when(client.next(eq("a".repeat(64)), notNull())).thenReturn(lastUnitPage);
        }

    @Test
    void lostCheckpointRequiresScopeAndReconcilesEvenMissingPresenceWithoutReplacingPk() throws Exception {
        var id = unitScalar("SELECT id FROM dbo.don_vi WHERE he_thong_nguon_id=? AND ma_dinh_danh_ben_ngoai='1'");
        jdbc.update("DELETE dbo.dong_bo_hien_dien WHERE he_thong_nguon_id=?", unitSource);
        jdbc.update("UPDATE dbo.dong_bo_trang_thai SET source_epoch=NULL, ct_version=NULL, luot_thanh_cong=NULL WHERE he_thong_nguon_id=?", unitSource);
        assertThatThrownBy(engine::sync).hasMessage("BASELINE_CONFIRMATION_REQUIRED");
        var approval = approveBaseline();
        assertThat(approval.sourceIdentities()).containsEntry("2", "B" + unitSource).hasSize(2);
        assertThat(approval.targetMappings()).containsEntry("1", id).containsKey("3");
        assertThat(baselineAudits()).isZero();
        assertThat(engine.sync(approval).epoch()).isEqualTo(newEpoch);
        assertThat(unitScalar("SELECT id FROM dbo.don_vi WHERE he_thong_nguon_id=? AND ma_dinh_danh_ben_ngoai='1'")).isEqualTo(id);
        assertThat(unitScalar("SELECT COUNT(*) FROM dbo.don_vi WHERE he_thong_nguon_id=? AND dang_hien_dien_nguon=0")).isEqualTo(2);
        assertThat(unitScalar("SELECT COUNT(*) FROM dbo.dong_bo_hien_dien WHERE he_thong_nguon_id=? AND dang_hien_dien=0")).isEqualTo(2);
        assertThat(baselineAudits()).isOne();
        assertThatThrownBy(() -> engine.sync(approval)).hasMessage("BASELINE_CONFIRMATION_SCOPE_CHANGED");
        verify(client, times(4)).completeBestEffort(any(), any());
    }

    @Test
    void latePageIdentityAndNewMappingInvalidateApproval() throws Exception {
        var approval = approveBaseline();
        ObjectNode data = (ObjectNode) lastUnitPage.path("items").get(0).path("data");
        data.put("unit_code", "b" + unitSource);
        assertThatThrownBy(() -> engine.sync(approval)).hasMessage("BASELINE_CONFIRMATION_SCOPE_CHANGED");
        data.put("unit_code", "B" + unitSource);
        jdbc.update("INSERT dbo.don_vi(he_thong_nguon_id, ma_dinh_danh_ben_ngoai, ma) VALUES (?, '4', ?)",
                unitSource, "D" + unitSource);
        assertThatThrownBy(() -> engine.sync(approval)).hasMessage("BASELINE_CONFIRMATION_SCOPE_CHANGED");
        assertBaselineUnchanged();
    }

    @Test
    void crashAfterCheckpointRollsBackProjectionAndAuditAndAllowsConfirmedRetry() throws Exception {
        var approval = approveBaseline();
        var failing = unitService(new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE) {
            @Override
            protected void fault(String point, Connection c) {
                if ("final.afterCheckpoint".equals(point)) {
                    throw new IllegalStateException("injected");
                }
            }
        });
        assertThatThrownBy(() -> failing.sync(approval)).hasMessage("injected");
        assertBaselineUnchanged();
        assertThat(engine.sync(approval).epoch()).isEqualTo(newEpoch);
        assertThat(baselineAudits()).isOne();
    }

    @Test
    void evenExplicitReviewCannotAuthorizeRollbackWithinAnEpoch() {
        firstUnitPage.put("source_epoch", oldEpoch.toString()).put("to_version", "9");
        assertThatThrownBy(engine::preview).hasMessage("SOURCE_LINEAGE_INVALID");
        assertBaselineUnchanged();
    }

    @Test
    void recoveredPreRunFailuresHaveAuditButNoFictitiousRun() {
        firstUnitPage.put("source_epoch", oldEpoch.toString());
        lastUnitPage.put("source_epoch", oldEpoch.toString());
        when(client.firstPage(notNull(), any(), notNull())).thenThrow(new CtHttpClient.RemoteFailure(409, "FULL_SYNC_REQUIRED"));
        when(client.firstPage(isNull(), any(), notNull())).thenThrow(new CtHttpClient.RemoteFailure(409, "EXPORT_EXPIRED"))
                .thenReturn(firstUnitPage);
        assertThat(engine.sync().version()).isEqualTo(12);
        assertThat(unitScalar("SELECT COUNT(*) FROM dbo.dong_bo_luot WHERE he_thong_nguon_id=?")).isEqualTo(2);
        assertThat(jdbc.queryForList("""
                SELECT d.chuoi_moi FROM dbo.nhat_ky_thao_tac a
                JOIN dbo.chi_tiet_nhat_ky_thao_tac d ON a.id=d.nhat_ky_id
                WHERE a.he_thong_ngoai_id=? AND a.hanh_dong=N'SYNC_EXPORT_ATTEMPT_FAILED'
                  AND a.doi_tuong_id=N'units' AND d.ten_truong=N'error_code'
                ORDER BY a.id
                """, String.class, unitSource)).containsExactly("FULL_SYNC_REQUIRED", "EXPORT_EXPIRED");
        assertThat(unitScalar("SELECT COUNT(*) FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id=? AND ma_loi_cuoi IS NULL"))
                .isOne();
    }

    @Test
    void auditFailureBlocksRetryAndPreservesCheckpoint() {
        when(client.firstPage(notNull(), any(), notNull())).thenThrow(new CtHttpClient.RemoteFailure(409, "FULL_SYNC_REQUIRED"));
        var fault = unitService(new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE) {
            @Override
            protected void fault(String point, Connection c) {
                if ("failure.beforeAudit".equals(point)) {
                    throw new IllegalStateException("injected");
                }
            }
        });
        assertThatThrownBy(fault::sync).hasMessage("Failed to record sync attempt");
        verify(client, never()).firstPage(isNull(), any(), any());
        assertBaselineUnchanged();
    }

    @Test
    void dirtyBootstrapOnlyReplaysWithinItsOwnEpochAndNeverCallsHttpInTransaction() {
        unitSource = insertActiveSource(jdbc, "D-" + unitSource);
        var observed = new AtomicReference<Connection>();
        engine = unitService(new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE) {
            @Override
            protected void fault(String point, Connection c) {
                if ("page.afterApply".equals(point)) {
                    observed.set(c);
                }
            }
        });
        ((ObjectNode) firstUnitPage.path("items").get(0).path("data")).put("unit_code", "X" + unitSource);
        when(client.next(any(), notNull())).thenAnswer(invocation -> {
            assertThat(observed.get().getAutoCommit()).isTrue();
            throw new CtHttpClient.RemoteFailure(503, "SOURCE_UNAVAILABLE");
        }).thenReturn(lastUnitPage);
        assertThatThrownBy(engine::sync).isInstanceOf(CtHttpClient.RemoteFailure.class);
        assertThat(unitScalar("""
                SELECT COUNT(*) FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id=?
                AND dang_ghi_do=1 AND bootstrap_source_epoch IS NOT NULL AND ct_version IS NULL
                """)).isOne();
        firstUnitPage.put("source_epoch", oldEpoch.toString());
        assertThatThrownBy(engine::sync).hasMessage("SOURCE_EPOCH_CHANGED");
        firstUnitPage.put("source_epoch", newEpoch.toString());
        assertThat(engine.sync().version()).isEqualTo(12);
        assertThat(unitScalar("SELECT COUNT(*) FROM dbo.dong_bo_luot WHERE he_thong_nguon_id=? AND trang_thai='FAILED'"))
                .isOne();
        assertThat(unitScalar("SELECT COUNT(*) FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id=? AND dang_ghi_do=0"))
                .isOne();
    }

    @Test
    void checkpointReadFailureIsAuditedBeforeAnyRequestWithoutGuessingTheMode() {
        var broken = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE) {
            @Override
            public ResourceState state(Lease lease) throws SQLException {
                throw new SQLException("Synthetic checkpoint read failure");
            }
        };
        assertThatThrownBy(unitService(broken)::sync).hasRootCauseInstanceOf(SQLException.class);
        verifyNoInteractions(client);
        assertThat(unitScalar("SELECT COUNT(*) FROM dbo.dong_bo_luot WHERE he_thong_nguon_id=?")).isOne();
        assertThat(jdbc.queryForObject("SELECT ma_loi_cuoi FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id=?",
                String.class, unitSource)).isEqualTo("SYNC_PROVIDER_UNAVAILABLE");
        assertThat(jdbc.queryForList("""
                SELECT CONCAT(d.ten_truong, '=', d.chuoi_moi)
                FROM dbo.nhat_ky_thao_tac a
                JOIN dbo.chi_tiet_nhat_ky_thao_tac d ON a.id=d.nhat_ky_id
                WHERE a.he_thong_ngoai_id=? AND a.hanh_dong=N'SYNC_EXPORT_ATTEMPT_FAILED'
                  AND a.doi_tuong_id=N'units'
                """, String.class, unitSource)).containsExactlyInAnyOrder(
                "resource=units", "error_code=SYNC_PROVIDER_UNAVAILABLE", "mode=unknown", "attempt=1", "retry=false");
        assertBaselineUnchanged();
    }

    @Test
    void collidingUnitCodeCannotMergeIdentitiesOrAdvanceVersion() {
        var delta = firstUnitPage.deepCopy().put("source_epoch", oldEpoch.toString()).putNull("next_cursor")
                .put("mode", "incremental").put("from_version", "10");
        delta.withArray("items").removeAll()
                .add(upsertItem(1, 11L, unitData("A" + unitSource, "Changed", null, true)))
                .add(upsertItem(2, 12L, unitData("C" + unitSource, "Conflict", null, true)));
        when(client.firstPage(notNull(), any(), notNull())).thenReturn(delta);
        var svc = new CtSyncService(store, client, new JdbcFoundationTarget("units"), unitSource, 2, 10_000);
        assertThatThrownBy(svc::sync)
                .hasRootCauseInstanceOf(SQLException.class)
                .satisfies(failure -> {
                    var cause = (SQLIntegrityConstraintViolationException) failure.getCause();
                    assertThat(cause.getErrorCode()).isIn(2601, 2627);
                    assertThat(cause.getMessage()).isEqualTo("NORMALIZATION_FAILED");
                    assertThat(cause.getCause()).isNull();
                });
        assertThat(jdbc.queryForObject("SELECT ma_loi_cuoi FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id=?",
                String.class, unitSource)).isEqualTo("NORMALIZATION_FAILED");
        assertBaselineUnchanged();
    }

    @Test
    void readinessAndLiveLocksUseTheSameLedgerAsOtherResources() throws Exception {
        var inspector = new SyncReadinessInspector();
        try (var connection = ds.getConnection()) {
            var names = List.of("units");
            var snapshot = inspector.inspectResources(connection, unitSource, names, true).get("units");
            assertThat(snapshot.ctVersion()).isEqualTo(10L);
            assertThat(snapshot.readEligible()).isTrue();
            try (var lease = store.acquire(unitSource, "units")) {
                assertThat(inspector.inspectResources(connection, unitSource, names, true).get("units").liveLock()).isTrue();
                assertThatThrownBy(() -> store.acquire(unitSource, "units")).hasMessage("SYNC_BUSY");
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void firstPageTransportRetriesRequireDurableAudit(boolean rejectAudit) throws Exception {
        var requests = new AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/dao-tao/don-vi", exchange -> {
            if (requests.incrementAndGet() == 1) {
                sendProblem(exchange, 503, "SOURCE_UNAVAILABLE");
            } else {
                sendJson(exchange, 200, ctIncrementalPage(oldEpoch, 10, 11, null));
            }
        });
        var audited = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE) {
            @Override
            protected void fault(String point, Connection c) {
                if (rejectAudit && "failure.beforeAudit".equals(point)) {
                    throw new IllegalStateException("injected");
                }
            }
        };
        server.start();
        try (var http = fastCtClient(URI.create("http://127.0.0.1:" + server.getAddress().getPort()), "units", 1)) {
            var service = new CtSyncService(audited, http, new JdbcFoundationTarget("units"), unitSource, 1, 10_000);
            if (rejectAudit) {
                assertThatThrownBy(service::sync).hasMessage("Failed to record sync attempt");
                assertThat(requests.get()).isOne();
                assertBaselineUnchanged();
            } else {
                assertThat(service.sync().version()).isEqualTo(11);
                assertThat(requests.get()).isEqualTo(2);
                assertThat(unitScalar("""
                        SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac a
                        JOIN dbo.chi_tiet_nhat_ky_thao_tac d ON d.nhat_ky_id=a.id
                        WHERE a.he_thong_ngoai_id=? AND a.hanh_dong='SYNC_EXPORT_ATTEMPT_FAILED'
                          AND d.ten_truong='error_code' AND d.chuoi_moi='SOURCE_UNAVAILABLE'
                        """)).isOne();
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    void nullableVersionWithRetainedEpochIsNotCheckpointZero() throws Exception {
        jdbc.update("UPDATE dbo.dong_bo_trang_thai SET ct_version=NULL WHERE he_thong_nguon_id=?", unitSource);
        assertThatThrownBy(engine::sync).hasMessage("BASELINE_CONFIRMATION_REQUIRED");
        assertThat(engine.sync(approveBaseline()).epoch()).isEqualTo(newEpoch);
        jdbc.update("UPDATE dbo.dong_bo_trang_thai SET ct_version=0 WHERE he_thong_nguon_id=?", unitSource);
        try (var lease = store.acquire(unitSource, "units")) {
            assertThat(store.checkpoint(lease)).isEqualTo(new DurableSyncStore.Checkpoint(newEpoch, 0));
        }
    }

    @Test
    void incompleteEpochBlocksEvenWithoutAnyTargetMappings() {
        long emptySource = insertActiveSource(jdbc, "IE-" + UUID.randomUUID().toString().substring(0, 10));
        jdbc.update("""
                INSERT dbo.dong_bo_trang_thai(he_thong_nguon_id, tai_nguyen, source_epoch, ct_version, dang_ghi_do)
                VALUES (?, N'units', ?, NULL, 0)
                """, emptySource, oldEpoch.toString());
        var emptyEngine = new CtSyncService(store, client, new JdbcFoundationTarget("units"), emptySource, 1, 10_000);
        assertThatThrownBy(emptyEngine::sync).hasMessage("BASELINE_CONFIRMATION_REQUIRED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.don_vi WHERE he_thong_nguon_id=?",
                Long.class, emptySource)).isZero();
    }

    @Test
    void consecutiveExportExpiredStopsAfterSingleBoundedRetry() {
        jdbc.update("DELETE dbo.don_vi WHERE he_thong_nguon_id=?", unitSource);
        jdbc.update("DELETE dbo.dong_bo_hien_dien WHERE he_thong_nguon_id=?", unitSource);
        jdbc.update("""
                UPDATE dbo.dong_bo_trang_thai SET source_epoch=NULL, ct_version=NULL, luot_thanh_cong=NULL, dang_ghi_do=0
                WHERE he_thong_nguon_id=?
                """, unitSource);
        when(client.firstPage(isNull(), any(), notNull()))
                .thenThrow(new CtHttpClient.RemoteFailure(409, "EXPORT_EXPIRED"))
                .thenThrow(new CtHttpClient.RemoteFailure(409, "EXPORT_EXPIRED"))
                .thenReturn(firstUnitPage);
        assertThatThrownBy(engine::sync)
                .isInstanceOfSatisfying(CtHttpClient.RemoteFailure.class, f -> assertThat(f.code).isEqualTo("EXPORT_EXPIRED"));
        verify(client, times(2)).firstPage(isNull(), any(), notNull());
        assertThat(jdbc.queryForList("""
                SELECT CONCAT(att.chuoi_moi, ':', ret.chuoi_moi)
                FROM dbo.nhat_ky_thao_tac a
                JOIN dbo.chi_tiet_nhat_ky_thao_tac att ON att.nhat_ky_id=a.id AND att.ten_truong=N'attempt'
                JOIN dbo.chi_tiet_nhat_ky_thao_tac ret ON ret.nhat_ky_id=a.id AND ret.ten_truong=N'retry'
                WHERE a.he_thong_ngoai_id=? AND a.hanh_dong=N'SYNC_EXPORT_ATTEMPT_FAILED'
                  AND a.doi_tuong_id=N'units'
                ORDER BY a.id
                """, String.class, unitSource)).containsExactly("1:true", "2:false");
    }

    @Test
    void droppedUnitBetweenPreviewAndConfirmAndInvalidOperatorMetadataAreRejected() throws Exception {
        var approval = approveBaseline();
        var droppedLast = firstUnitPage.deepCopy().putNull("next_cursor");
        droppedLast.withArray("items").removeAll();
        when(client.next(eq("a".repeat(64)), notNull())).thenReturn(droppedLast);
        assertThatThrownBy(() -> engine.sync(approval)).hasMessage("BASELINE_CONFIRMATION_SCOPE_CHANGED");
        assertBaselineUnchanged();

        var preview = engine.preview();
        Path validTemplate = temp.resolve("operator-meta-template.json");
        preview.write(validTemplate);
        byte[] raw = Files.readAllBytes(validTemplate);
        ObjectNode[] badCases = {
                mutateApproval(raw, "   ", "reviewed", Instant.now().toString()),
                mutateApproval(raw, "operator", "   ", Instant.now().toString()),
                mutateApproval(raw, "a".repeat(129), "reviewed", Instant.now().toString()),
                mutateApproval(raw, "operator", "r".repeat(513), Instant.now().toString()),
                mutateApproval(raw, "operator", "reviewed", Instant.now().plusSeconds(3600).toString())
        };
        for (int i = 0; i < badCases.length; i++) {
            Path bad = temp.resolve("bad-approval-" + i + ".json");
            JSON.writeValue(bad.toFile(), badCases[i]);
            assertThatThrownBy(() -> BaselineApproval.read(bad)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    // ---- Helpers ----

    private CtSyncService unitService(DurableSyncStore backend) {
        return new CtSyncService(backend, client, new JdbcFoundationTarget("units"), unitSource, 1, 10_000);
    }

    private BaselineApproval approveBaseline() throws Exception {
        var preview = engine.preview();
        Path file = temp.resolve(UUID.randomUUID() + ".json");
        preview.write(file);
        assertThatThrownBy(() -> preview.write(file)).isInstanceOf(FileAlreadyExistsException.class);
        assertThatThrownBy(() -> BaselineApproval.read(file)).isInstanceOf(IllegalArgumentException.class);
        var json = (ObjectNode) JSON.readTree(Files.readAllBytes(file));
        json.put("approvedBy", "integration").put("reason", "reviewed").put("approvedAt", Instant.now().toString());
        JSON.writeValue(file.toFile(), json);
        return BaselineApproval.read(file);
    }

    private static ObjectNode mutateApproval(byte[] raw, String by, String reason, String at) throws Exception {
        var node = (ObjectNode) JSON.readTree(raw);
        return node.put("approvedBy", by).put("reason", reason).put("approvedAt", at);
    }

    private void assertBaselineUnchanged() {
        assertThat(baselineAudits()).isZero();
        assertThat(unitScalar("SELECT ct_version FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id=? AND dang_ghi_do=0"))
                .isEqualTo(10);
        assertThat(unitScalar("SELECT COUNT(*) FROM dbo.don_vi WHERE he_thong_nguon_id=? AND ten=N'Old'")).isOne();
    }

    private long baselineAudits() {
        return unitScalar("SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE he_thong_ngoai_id=? AND hanh_dong='CONFIRM_BASELINE'");
    }

    private long unitScalar(String sql) {
        return jdbc.queryForObject(sql, Long.class, unitSource);
    }
    }

    private static void ensureProjectionTable(DataSource ds) throws SQLException {
        try (var c = ds.getConnection(); var s = c.createStatement()) {
            s.execute("""
                    IF OBJECT_ID('dbo.p02_fixture_projection') IS NULL
                    CREATE TABLE dbo.p02_fixture_projection(
                        id bigint IDENTITY PRIMARY KEY,
                        source_id bigint NULL,
                        external_id bigint NULL,
                        code nvarchar(128) NOT NULL,
                        name nvarchar(512) NULL,
                        present bit NOT NULL DEFAULT 1,
                        local_note nvarchar(128) NULL,
                        parent_id bigint NULL REFERENCES dbo.p02_fixture_projection(id),
                        UNIQUE(source_id, code)
                    )""");
            s.execute("""
                    DECLARE @name sysname=(
                        SELECT TOP(1) i.name FROM sys.indexes i
                        JOIN sys.index_columns ic ON ic.object_id=i.object_id AND ic.index_id=i.index_id
                        JOIN sys.columns x ON x.object_id=ic.object_id AND x.column_id=ic.column_id
                        WHERE i.object_id=OBJECT_ID('dbo.p02_fixture_projection')
                          AND i.is_unique_constraint=1 AND x.name=N'external_id');
                    IF @name IS NOT NULL BEGIN
                        DECLARE @drop nvarchar(max)=N'ALTER TABLE dbo.p02_fixture_projection DROP CONSTRAINT '+QUOTENAME(@name);
                        EXEC sys.sp_executesql @drop;
                    END;
                    IF NOT EXISTS(SELECT 1 FROM sys.indexes
                                  WHERE object_id=OBJECT_ID('dbo.p02_fixture_projection') AND name=N'uq_p02_source')
                        CREATE UNIQUE INDEX uq_p02_source ON dbo.p02_fixture_projection(source_id,external_id)
                        WHERE source_id IS NOT NULL AND external_id IS NOT NULL;
                    """);
        }
    }

    private static UUID seedProjectionBaseline(DurableSyncStore store, DurableSyncStore.Lease lease) throws Exception {
        var p = fullPage(UUID.randomUUID(), 10, null, ethnicityChange(2, "A"), ethnicityChange(10, "B"));
        var id = store.beginRun(lease, p);
        store.page(lease, id, 1, null, p, new ProjectionTarget());
        return id;
    }

    private static final class ProjectionTarget implements SyncTarget {
        @Override
        public String resource() {
            return "ethnicities";
        }

        @Override
        public boolean hasMappings(Connection c, long source) throws SQLException {
            return scalar(c, "SELECT COUNT(*) FROM dbo.p02_fixture_projection WHERE source_id=" + source) > 0;
        }

        @Override
        public Applied applyChange(Connection c, long source, JsonNode item) throws SQLException {
            long id = CtSchema.number(item.path("source_id"));
            Long local = null;
            try (var s = c.prepareStatement(
                    "SELECT id FROM dbo.p02_fixture_projection WITH(UPDLOCK,HOLDLOCK) WHERE source_id=? AND external_id=?")) {
                s.setLong(1, source);
                s.setLong(2, id);
                try (var r = s.executeQuery()) {
                    if (r.next()) {
                        local = r.getLong(1);
                    }
                }
            }
            if ("delete".equals(item.path("operation").asText())) {
                markAbsent(c, source, id);
                return local == null ? null : new Applied(local, false);
            }
            if (local == null) {
                try (var s = c.prepareStatement(
                        "INSERT dbo.p02_fixture_projection(source_id,external_id,code,name) VALUES(?,?,?,?);SELECT CAST(SCOPE_IDENTITY() AS bigint)")) {
                    s.setLong(1, source);
                    s.setLong(2, id);
                    s.setString(3, item.path("data").path("code").asText());
                    s.setString(4, item.path("data").path("name").asText());
                    try (var r = s.executeQuery()) {
                        r.next();
                        return new Applied(r.getLong(1), true);
                    }
                }
            }
            try (var s = c.prepareStatement("UPDATE dbo.p02_fixture_projection SET code=?,name=?,present=1 WHERE id=?")) {
                s.setString(1, item.path("data").path("code").asText());
                s.setString(2, item.path("data").path("name").asText());
                s.setLong(3, local);
                s.executeUpdate();
            }
            return new Applied(local, true);
        }

        @Override
        public void markAbsent(Connection c, long source, long id) throws SQLException {
            try (var s = c.prepareStatement("UPDATE dbo.p02_fixture_projection SET present=0 WHERE source_id=? AND external_id=?")) {
                s.setLong(1, source);
                s.setLong(2, id);
                s.executeUpdate();
            }
        }
    }

    private static DataSource countingAbsentPresenceUpdates(DataSource target, List<Integer> updates) {
        ClassLoader cl = SyncDurableStoreAndBaselineIT.class.getClassLoader();
        return (DataSource) Proxy.newProxyInstance(cl, new Class<?>[]{DataSource.class}, (proxy, method, args) -> {
            Object result = invokeUnwrapped(target, method, args);
            if (!"getConnection".equals(method.getName()) || !(result instanceof Connection realConn)) {
                return result;
            }
            return Proxy.newProxyInstance(cl, new Class<?>[]{Connection.class}, (cProxy, cMethod, cArgs) -> {
                Object cResult = invokeUnwrapped(realConn, cMethod, cArgs);
                if ("prepareStatement".equals(cMethod.getName())
                        && cArgs != null && cArgs.length > 0 && cArgs[0] instanceof String sql
                        && sql.contains("dbo.dong_bo_hien_dien") && sql.contains("SET dang_hien_dien = 0")
                        && cResult instanceof PreparedStatement realPs) {
                    return Proxy.newProxyInstance(cl, new Class<?>[]{PreparedStatement.class}, (pProxy, pMethod, pArgs) -> {
                        Object pResult = invokeUnwrapped(realPs, pMethod, pArgs);
                        if ("executeUpdate".equals(pMethod.getName()) && pResult instanceof Integer count) {
                            updates.add(count);
                        }
                        return pResult;
                    });
                }
                return cResult;
            });
        });
    }

    private static Object invokeUnwrapped(Object target, Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException ex) {
            throw ex.getTargetException();
        }
    }

    @Test
    void ctSyncServiceAndReconcilerPurgeTemporaryStagingRowsOnSuccessFailureAndInterruption() throws Exception {
        long source = insertActiveSource(jdbc, "P02-CLEAN-" + UUID.randomUUID());
        UUID export1 = UUID.randomUUID();
        UUID export2 = UUID.randomUUID();
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/dao-tao/dan-toc", exchange -> {
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath();
            String query = exchange.getRequestURI().getQuery();
            if ("POST".equals(method) && path.endsWith("/complete")) {
                SyncTestSupport.sendJson(exchange, 200, "{\"export_id\":\"" + export1 + "\",\"status\":\"completed\",\"released\":true}");
            } else if (query != null && query.contains("cursor=c2")) {
                SyncTestSupport.sendJson(exchange, 200, fullPage(export1, 10, null, ethnicityChange(2, "Kinh")).toString());
            } else {
                SyncTestSupport.sendJson(exchange, 200, fullPage(export1, 10, "c2", ethnicityChange(1, "Tay")).toString());
            }
        });
        server.start();
        try (var client = SyncTestSupport.fastCtClient(
                java.net.URI.create("http://127.0.0.1:" + server.getAddress().getPort()), "ethnicities", 1)) {
            var service = new CtSyncService(store, client, new JdbcFoundationTarget("ethnicities"), source, 1, 100);
            var okOutcome = service.sync();
            assertThat(okOutcome.complete()).isTrue();
            assertThat(scalar(ds, "SELECT COUNT(*) FROM dbo.dong_bo_trang_tam WHERE luot_id='" + okOutcome.run() + "'")).isZero();
            assertThat(scalar(ds, "SELECT COUNT(*) FROM dbo.dong_bo_da_thay WHERE luot_id='" + okOutcome.run() + "'")).isZero();
        } finally {
            server.stop(0);
        }

        // Verify failed run (including with Thread interrupt flag set), beginRun old-generation sweep, and SyncReconciler purge staging rows
        long sourceFail = insertActiveSource(jdbc, "P02-CLEAN-FAIL-" + UUID.randomUUID());
        var failServer = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        failServer.createContext("/api/dao-tao/dan-toc", exchange -> {
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath();
            String query = exchange.getRequestURI().getQuery();
            if ("POST".equals(method) && path.endsWith("/complete")) {
                SyncTestSupport.sendJson(exchange, 200, "{\"export_id\":\"" + export2 + "\",\"status\":\"completed\",\"released\":true}");
            } else if (query != null && query.contains("cursor=bad")) {
                var tooLong = SyncTestSupport.JSON.createObjectNode()
                        .put("source_id", 2).put("operation", "upsert");
                tooLong.putObject("data").put("source_id", 2).put("code", "DT".repeat(80)).put("name", "Quá dài");
                var page2 = SyncTestSupport.JSON.createObjectNode()
                        .put("mode", "full").put("source_epoch", SyncTestSupport.DEFAULT_EPOCH.toString()).put("export_id", export2.toString())
                        .putNull("from_version").put("to_version", 20).put("as_of", "2026-11-12T00:00:00Z").putNull("next_cursor");
                page2.putArray("items").add(tooLong);
                SyncTestSupport.sendJson(exchange, 200, page2.toString());
            } else {
                SyncTestSupport.sendJson(exchange, 200, fullPage(export2, 20, "bad", ethnicityChange(1, "Tay")).toString());
            }
        });
        failServer.start();
        try (var client = SyncTestSupport.fastCtClient(
                java.net.URI.create("http://127.0.0.1:" + failServer.getAddress().getPort()), "ethnicities", 1)) {
            var service = new CtSyncService(store, client, new JdbcFoundationTarget("ethnicities"), sourceFail, 1, 100);
            assertThatThrownBy(service::sync).isInstanceOf(RuntimeException.class);
            assertThat(scalar(ds, "SELECT COUNT(*) FROM dbo.dong_bo_trang_tam t JOIN dbo.dong_bo_luot l ON l.id=t.luot_id WHERE l.he_thong_nguon_id=" + sourceFail)).isZero();
            assertThat(scalar(ds, "SELECT COUNT(*) FROM dbo.dong_bo_da_thay d JOIN dbo.dong_bo_luot l ON l.id=d.luot_id WHERE l.he_thong_nguon_id=" + sourceFail)).isZero();
        } finally {
            failServer.stop(0);
        }

        // Verify beginRun() sweeps staging rows from interrupted prior-generation runs even without SyncReconciler
        long sourceGenSweep = insertActiveSource(jdbc, "P02-CLEAN-GEN-" + UUID.randomUUID());
        UUID orphanGen1;
        try (var lease1 = store.acquire(sourceGenSweep, "ethnicities")) {
            var p1 = fullPage(UUID.randomUUID(), 10, "c2", ethnicityChange(1, "Tay"));
            orphanGen1 = store.beginRun(lease1, p1);
            assertThat(store.page(lease1, orphanGen1, 1, null, p1, new ProjectionTarget()).complete()).isFalse();
        }
        try (var lease2 = store.acquire(sourceGenSweep, "ethnicities")) {
            var pNext = fullPage(UUID.randomUUID(), 15, null, ethnicityChange(1, "Tay"));
            UUID gen2Run = store.beginRun(lease2, pNext);
            assertThat(scalar(ds, "SELECT COUNT(*) FROM dbo.dong_bo_trang_tam WHERE luot_id='" + orphanGen1 + "'")).isZero();
            assertThat(scalar(ds, "SELECT COUNT(*) FROM dbo.dong_bo_da_thay WHERE luot_id='" + orphanGen1 + "'")).isZero();
            assertThat(store.page(lease2, gen2Run, 1, null, pNext, new ProjectionTarget()).complete()).isTrue();
            Thread.currentThread().interrupt();
            try {
                store.cleanupOwned(lease2, gen2Run);
                assertThat(Thread.currentThread().isInterrupted()).isTrue();
            } finally {
                Thread.interrupted();
            }
            assertThat(scalar(ds, "SELECT COUNT(*) FROM dbo.dong_bo_trang_tam WHERE luot_id='" + gen2Run + "'")).isZero();
        }

        long sourceCrash = insertActiveSource(jdbc, "P02-CLEAN-CRASH-" + UUID.randomUUID());
        UUID crashedRun;
        try (var lease = store.acquire(sourceCrash, "ethnicities")) {
            var p1 = fullPage(UUID.randomUUID(), 10, "c2", ethnicityChange(1, "Tay"));
            crashedRun = store.beginRun(lease, p1);
            assertThat(store.page(lease, crashedRun, 1, null, p1, new ProjectionTarget()).complete()).isFalse();
            assertThat(scalar(ds, "SELECT COUNT(*) FROM dbo.dong_bo_trang_tam WHERE luot_id='" + crashedRun + "'")).isEqualTo(1);
            assertThat(scalar(ds, "SELECT COUNT(*) FROM dbo.dong_bo_da_thay WHERE luot_id='" + crashedRun + "'")).isEqualTo(1);
        }
        var summary = new SyncReconciler().reconcileStandalone(ds, sourceCrash, "TEST");
        assertThat(summary.runsInterrupted()).isEqualTo(1);
        assertThat(scalar(ds, "SELECT COUNT(*) FROM dbo.dong_bo_trang_tam WHERE luot_id='" + crashedRun + "'")).isZero();
        assertThat(scalar(ds, "SELECT COUNT(*) FROM dbo.dong_bo_da_thay WHERE luot_id='" + crashedRun + "'")).isZero();
    }
}
