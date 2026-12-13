package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static pbl6.ctsv.foundation.sync.SyncTargetSchemaAndMappingIT.unit;
import static pbl6.ctsv.foundation.sync.SyncTargetTestSupport.*;

class UnitsBaselineIT {
    @TempDir Path temp;
    private final CtHttpClient client = mock(CtHttpClient.class);
    private final UUID old = UUID.randomUUID();
    private final UUID epoch = UUID.randomUUID();
    private JdbcTemplate db;
    private long source;
    private DurableSyncStore store;
    private CtSyncService engine;
    private ObjectNode first;
    private ObjectNode last;

    @BeforeEach
    void setup() throws Exception {
        SyncTargetTestDatabase.ensureLatestSchema();
        var ds = SyncTargetTestDatabase.dataSource();
        db = new JdbcTemplate(ds);
        source = db.queryForObject("""
                SET NOCOUNT ON;
                INSERT dbo.he_thong_ngoai(ma, ten) VALUES (?, N'CT baseline');
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """, Long.class, "B-" + UUID.randomUUID().toString().substring(0, 10));
        store = new DurableSyncStore(ds, "ctsv_sync_test", "DEV2022");
        engine = service(store);
        applyFull(store, source, "units", old, 10,
                upsertItem(1, null, unit("A" + source, "Old", null, true)),
                upsertItem(3, null, unit("C" + source, "Absent", null, true)));
        first = ResourceSchemaTest.page(unit("A" + source, "New", "D", false))
                .put("source_epoch", epoch.toString()).put("next_cursor", "a".repeat(64));
        last = first.deepCopy().putNull("next_cursor");
        last.withArray("items").removeAll().add(upsertItem(2, null, unit("B" + source, "Added", null, true)));
        when(client.firstPage(isNull(), any(), notNull())).thenReturn(first);
        when(client.next(eq("a".repeat(64)), notNull())).thenReturn(last);
    }

    private CtSyncService service(DurableSyncStore backend) {
        return new CtSyncService(backend, client, new JdbcFoundationTarget("units"), source, 1, 10_000);
    }

    private BaselineApproval approve() throws Exception {
        var preview = engine.preview();
        Path file = temp.resolve(UUID.randomUUID() + ".json");
        preview.write(file);
        assertThatThrownBy(() -> preview.write(file)).isInstanceOf(java.nio.file.FileAlreadyExistsException.class);
        assertThatThrownBy(() -> BaselineApproval.read(file)).isInstanceOf(IllegalArgumentException.class);
        var json = (ObjectNode) ResourceSchemaTest.JSON.readTree(Files.readAllBytes(file));
        json.put("approvedBy", "integration").put("reason", "reviewed").put("approvedAt", Instant.now().toString());
        ResourceSchemaTest.JSON.writeValue(file.toFile(), json);
        return BaselineApproval.read(file);
    }

    @Test
    void lostCheckpointRequiresScopeAndReconcilesEvenMissingPresenceWithoutReplacingPk() throws Exception {
        var id = scalar("SELECT id FROM dbo.don_vi WHERE he_thong_nguon_id=? AND ma_dinh_danh_ben_ngoai='1'");
        db.update("DELETE dbo.dong_bo_hien_dien WHERE he_thong_nguon_id=?", source);
        db.update("UPDATE dbo.dong_bo_trang_thai SET source_epoch=NULL, ct_version=NULL, luot_thanh_cong=NULL WHERE he_thong_nguon_id=?", source);
        assertThatThrownBy(engine::sync).hasMessage("BASELINE_CONFIRMATION_REQUIRED");
        var approval = approve();
        assertThat(approval.sourceIdentities()).containsEntry("2", "B" + source).hasSize(2);
        assertThat(approval.targetMappings()).containsEntry("1", id).containsKey("3");
        assertThat(audits()).isZero();
        assertThat(engine.sync(approval).epoch()).isEqualTo(epoch);
        assertThat(scalar("SELECT id FROM dbo.don_vi WHERE he_thong_nguon_id=? AND ma_dinh_danh_ben_ngoai='1'")).isEqualTo(id);
        assertThat(scalar("SELECT COUNT(*) FROM dbo.don_vi WHERE he_thong_nguon_id=? AND dang_hien_dien_nguon=0")).isEqualTo(2);
        assertThat(scalar("SELECT COUNT(*) FROM dbo.dong_bo_hien_dien WHERE he_thong_nguon_id=? AND dang_hien_dien=0")).isEqualTo(2);
        assertThat(audits()).isOne();
        assertThatThrownBy(() -> engine.sync(approval)).hasMessage("BASELINE_CONFIRMATION_SCOPE_CHANGED");
        verify(client, times(4)).completeBestEffort(any(), any());
    }

    @Test
    void latePageIdentityAndNewMappingInvalidateApproval() throws Exception {
        var approval = approve();
        ObjectNode data = (ObjectNode) last.path("items").get(0).path("data");
        data.put("unit_code", "b" + source);
        assertThatThrownBy(() -> engine.sync(approval)).hasMessage("BASELINE_CONFIRMATION_SCOPE_CHANGED");
        data.put("unit_code", "B" + source);
        db.update("INSERT dbo.don_vi(he_thong_nguon_id, ma_dinh_danh_ben_ngoai, ma) VALUES (?, '4', ?)", source, "D"+source);
        assertThatThrownBy(() -> engine.sync(approval)).hasMessage("BASELINE_CONFIRMATION_SCOPE_CHANGED");
        unchanged();
    }

    @Test
    void crashAfterCheckpointRollsBackProjectionAndAuditAndAllowsConfirmedRetry() throws Exception {
        var approval = approve();
        var failing = service(new DurableSyncStore(db.getDataSource(), "ctsv_sync_test", "DEV2022") {
            @Override protected void fault(String point, Connection c) {
                if (point.equals("final.afterCheckpoint")) throw new IllegalStateException("injected");
            }
        });
        assertThatThrownBy(() -> failing.sync(approval)).hasMessage("injected");
        unchanged();
        assertThat(engine.sync(approval).epoch()).isEqualTo(epoch);
        assertThat(audits()).isOne();
    }

    @Test
    void evenExplicitReviewCannotAuthorizeRollbackWithinAnEpoch() {
        first.put("source_epoch", old.toString()).put("to_version", "9");
        assertThatThrownBy(engine::preview).hasMessage("SOURCE_LINEAGE_INVALID");
        unchanged();
    }

    @Test
    void recoveredPreRunFailuresHaveAuditButNoFictitiousRun() {
        first.put("source_epoch", old.toString());
        last.put("source_epoch", old.toString());
        when(client.firstPage(notNull(), any(), notNull())).thenThrow(new CtHttpClient.RemoteFailure(409, "FULL_SYNC_REQUIRED"));
        when(client.firstPage(isNull(), any(), notNull())).thenThrow(new CtHttpClient.RemoteFailure(409, "EXPORT_EXPIRED")).thenReturn(first);
        assertThat(engine.sync().version()).isEqualTo(12);
        assertThat(scalar("SELECT COUNT(*) FROM dbo.dong_bo_luot WHERE he_thong_nguon_id=?")).isEqualTo(2);
        assertThat(db.queryForList("""
                SELECT d.chuoi_moi FROM dbo.nhat_ky_thao_tac a
                JOIN dbo.chi_tiet_nhat_ky_thao_tac d ON a.id=d.nhat_ky_id
                WHERE a.he_thong_ngoai_id=? AND a.hanh_dong=N'SYNC_EXPORT_ATTEMPT_FAILED'
                  AND a.doi_tuong_id=N'units' AND d.ten_truong=N'error_code'
                ORDER BY a.id
                """, String.class, source)).containsExactly("FULL_SYNC_REQUIRED", "EXPORT_EXPIRED");
        assertThat(scalar("SELECT COUNT(*) FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id=? AND ma_loi_cuoi IS NULL"))
                .isOne();
    }

    @Test
    void auditFailureBlocksRetryAndPreservesCheckpoint() {
        when(client.firstPage(notNull(), any(), notNull())).thenThrow(new CtHttpClient.RemoteFailure(409, "FULL_SYNC_REQUIRED"));
        var fault = service(new DurableSyncStore(db.getDataSource(), "ctsv_sync_test", "DEV2022") {
            @Override protected void fault(String point, Connection c) {
                if (point.equals("failure.beforeAudit")) throw new IllegalStateException("injected");
            }
        });
        assertThatThrownBy(fault::sync).hasMessage("Failed to record sync attempt");
        verify(client, never()).firstPage(isNull(), any(), any());
        unchanged();
    }

    @Test
    void dirtyBootstrapOnlyReplaysWithinItsOwnEpochAndNeverCallsHttpInTransaction() throws Exception {
        source = db.queryForObject("""
                SET NOCOUNT ON;
                INSERT dbo.he_thong_ngoai(ma, ten) VALUES (?, N'Dirty bootstrap');
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """, Long.class, "D-" + source);
        var observed = new java.util.concurrent.atomic.AtomicReference<Connection>();
        engine = service(new DurableSyncStore(db.getDataSource(), "ctsv_sync_test", "DEV2022") {
            @Override protected void fault(String point, Connection c) {
                if (point.equals("page.afterApply")) observed.set(c);
            }
        });
        ((ObjectNode) first.path("items").get(0).path("data")).put("unit_code", "X" + source);
        when(client.next(any(), notNull())).thenAnswer(invocation -> {
            assertThat(observed.get().getAutoCommit()).isTrue();
            throw new CtHttpClient.RemoteFailure(503, "SOURCE_UNAVAILABLE");
        }).thenReturn(last);
        assertThatThrownBy(engine::sync).isInstanceOf(CtHttpClient.RemoteFailure.class);
        assertThat(scalar("""
                SELECT COUNT(*) FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id=?
                AND dang_ghi_do=1 AND bootstrap_source_epoch IS NOT NULL AND ct_version IS NULL
                """)).isOne();
        first.put("source_epoch", old.toString());
        assertThatThrownBy(engine::sync).hasMessage("SOURCE_EPOCH_CHANGED");
        first.put("source_epoch", epoch.toString());
        assertThat(engine.sync().version()).isEqualTo(12);
        assertThat(scalar("SELECT COUNT(*) FROM dbo.dong_bo_luot WHERE he_thong_nguon_id=? AND trang_thai='FAILED'"))
                .isOne();
        assertThat(scalar("SELECT COUNT(*) FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id=? AND dang_ghi_do=0"))
                .isOne();
    }

    @Test
    void checkpointReadFailureIsAuditedBeforeAnyRequestWithoutGuessingTheMode() {
        var broken = new DurableSyncStore(db.getDataSource(), "ctsv_sync_test", "DEV2022") {
            @Override public ResourceState state(Lease lease) throws java.sql.SQLException {
                throw new java.sql.SQLException("Synthetic checkpoint read failure");
            }
        };
        assertThatThrownBy(service(broken)::sync).hasRootCauseInstanceOf(java.sql.SQLException.class);
        verifyNoInteractions(client);
        assertThat(scalar("SELECT COUNT(*) FROM dbo.dong_bo_luot WHERE he_thong_nguon_id=?")).isOne();
        assertThat(db.queryForObject("SELECT ma_loi_cuoi FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id=?",
                String.class, source)).isEqualTo("SYNC_PROVIDER_UNAVAILABLE");
        assertThat(db.queryForList("""
                SELECT CONCAT(d.ten_truong, '=', d.chuoi_moi)
                FROM dbo.nhat_ky_thao_tac a
                JOIN dbo.chi_tiet_nhat_ky_thao_tac d ON a.id=d.nhat_ky_id
                WHERE a.he_thong_ngoai_id=? AND a.hanh_dong=N'SYNC_EXPORT_ATTEMPT_FAILED'
                  AND a.doi_tuong_id=N'units'
                """, String.class, source)).containsExactlyInAnyOrder("resource=units",
                        "error_code=SYNC_PROVIDER_UNAVAILABLE", "mode=unknown", "attempt=1", "retry=false");
        unchanged();
    }

    @Test
    void collidingUnitCodeCannotMergeIdentitiesOrAdvanceVersion() {
        var delta = first.deepCopy().put("source_epoch", old.toString()).putNull("next_cursor")
                .put("mode", "incremental").put("from_version", "10");
        delta.withArray("items").removeAll()
                .add(upsertItem(1, 11L, unit("A" + source, "Changed", null, true)))
                .add(upsertItem(2, 12L, unit("C" + source, "Conflict", null, true)));
        when(client.firstPage(notNull(), any(), notNull())).thenReturn(delta);
        assertThatThrownBy(() -> serviceWithPageSize(2).sync())
                .hasRootCauseInstanceOf(java.sql.SQLException.class)
                .satisfies(failure -> {
                    var cause = (java.sql.SQLIntegrityConstraintViolationException) failure.getCause();
                    assertThat(cause.getErrorCode()).isIn(2601, 2627);
                    assertThat(cause.getMessage()).isEqualTo("NORMALIZATION_FAILED");
                    assertThat(cause.getCause()).isNull();
                });
        assertThat(db.queryForObject("SELECT ma_loi_cuoi FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id=?",
                String.class, source)).isEqualTo("NORMALIZATION_FAILED");
        unchanged();
    }

    private CtSyncService serviceWithPageSize(int limit) {
        return new CtSyncService(store, client, new JdbcFoundationTarget("units"), source, limit, 10_000);
    }

    @Test
    void readinessAndLiveLocksUseTheSameLedgerAsOtherResources() throws Exception {
        var inspector = new SyncReadinessInspector();
        try (var connection = db.getDataSource().getConnection()) {
            var names = java.util.List.of("units");
            var snapshot = inspector.inspectResources(connection, source, names, true).get("units");
            assertThat(snapshot.ctVersion()).isEqualTo(10L);
            assertThat(snapshot.readEligible()).isTrue();
            try (var lease = store.acquire(source, "units")) {
                assertThat(inspector.inspectResources(connection, source, names, true).get("units").liveLock()).isTrue();
                assertThatThrownBy(() -> store.acquire(source, "units")).hasMessage("SYNC_BUSY");
            }
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void firstPageTransportRetriesRequireDurableAudit(boolean rejectAudit) throws Exception {
        var requests = new java.util.concurrent.atomic.AtomicInteger();
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/dao-tao/don-vi", exchange -> {
            if (requests.incrementAndGet() == 1) {
                SyncOrchestrationSchemaAndLifecycleIT.sendProblem(exchange, 503, "SOURCE_UNAVAILABLE");
            } else {
                SyncOrchestrationSchemaAndLifecycleIT.sendJson(exchange, 200,
                        SyncOrchestrationSchemaAndLifecycleIT.ctIncrementalPage(old, 10, 11, null));
            }
        });
        var audited = new DurableSyncStore(db.getDataSource(), "ctsv_sync_test", "DEV2022") {
            @Override protected void fault(String point, Connection c) {
                if (rejectAudit && point.equals("failure.beforeAudit")) throw new IllegalStateException("injected");
            }
        };
        server.start();
        try (var http = SyncOrchestrationSchemaAndLifecycleIT.fastCtClient(
                java.net.URI.create("http://127.0.0.1:" + server.getAddress().getPort()), "units", 1)) {
            var service = new CtSyncService(audited, http, new JdbcFoundationTarget("units"), source, 1, 10000);
            if (rejectAudit) {
                assertThatThrownBy(service::sync).hasMessage("Failed to record sync attempt");
                assertThat(requests.get()).isOne();
                unchanged();
            } else {
                assertThat(service.sync().version()).isEqualTo(11);
                assertThat(requests.get()).isEqualTo(2);
                assertThat(scalar("""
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
        db.update("UPDATE dbo.dong_bo_trang_thai SET ct_version=NULL WHERE he_thong_nguon_id=?", source);
        assertThatThrownBy(engine::sync).hasMessage("BASELINE_CONFIRMATION_REQUIRED");
        assertThat(engine.sync(approve()).epoch()).isEqualTo(epoch);
        db.update("UPDATE dbo.dong_bo_trang_thai SET ct_version=0 WHERE he_thong_nguon_id=?", source);
        try (var lease = store.acquire(source, "units")) {
            assertThat(store.checkpoint(lease)).isEqualTo(new DurableSyncStore.Checkpoint(epoch, 0));
        }
    }

    @Test
    void incompleteEpochBlocksEvenWithoutAnyTargetMappings() {
        long emptySource = db.queryForObject("""
                SET NOCOUNT ON;
                INSERT dbo.he_thong_ngoai(ma, ten) VALUES (?, N'Empty incomplete epoch');
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """, Long.class, "IE-" + UUID.randomUUID().toString().substring(0, 10));
        db.update("INSERT dbo.dong_bo_trang_thai(he_thong_nguon_id, tai_nguyen, source_epoch, ct_version, dang_ghi_do)"
                + " VALUES (?, N'units', ?, NULL, 0)", emptySource, old.toString());
        var emptyEngine = new CtSyncService(store, client, new JdbcFoundationTarget("units"), emptySource, 1, 10_000);
        assertThatThrownBy(emptyEngine::sync).hasMessage("BASELINE_CONFIRMATION_REQUIRED");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM dbo.don_vi WHERE he_thong_nguon_id=?",
                Long.class, emptySource)).isZero();
    }

    @Test
    void consecutiveExportExpiredStopsAfterSingleBoundedRetry() {
        db.update("DELETE dbo.don_vi WHERE he_thong_nguon_id=?", source);
        db.update("DELETE dbo.dong_bo_hien_dien WHERE he_thong_nguon_id=?", source);
        db.update("UPDATE dbo.dong_bo_trang_thai SET source_epoch=NULL, ct_version=NULL, luot_thanh_cong=NULL, dang_ghi_do=0"
                + " WHERE he_thong_nguon_id=?", source);
        when(client.firstPage(isNull(), any(), notNull()))
                .thenThrow(new CtHttpClient.RemoteFailure(409, "EXPORT_EXPIRED"))
                .thenThrow(new CtHttpClient.RemoteFailure(409, "EXPORT_EXPIRED"))
                .thenReturn(first);
        assertThatThrownBy(engine::sync)
                .isInstanceOfSatisfying(CtHttpClient.RemoteFailure.class,
                        f -> assertThat(f.code).isEqualTo("EXPORT_EXPIRED"));
        verify(client, times(2)).firstPage(isNull(), any(), notNull());
        assertThat(db.queryForList("""
                SELECT CONCAT(att.chuoi_moi, ':', ret.chuoi_moi)
                FROM dbo.nhat_ky_thao_tac a
                JOIN dbo.chi_tiet_nhat_ky_thao_tac att ON att.nhat_ky_id=a.id AND att.ten_truong=N'attempt'
                JOIN dbo.chi_tiet_nhat_ky_thao_tac ret ON ret.nhat_ky_id=a.id AND ret.ten_truong=N'retry'
                WHERE a.he_thong_ngoai_id=? AND a.hanh_dong=N'SYNC_EXPORT_ATTEMPT_FAILED'
                  AND a.doi_tuong_id=N'units'
                ORDER BY a.id
                """, String.class, source)).containsExactly("1:true", "2:false");
    }

    @Test
    void droppedUnitBetweenPreviewAndConfirmAndInvalidOperatorMetadataAreRejected() throws Exception {
        var approval = approve();
        var droppedLast = first.deepCopy().putNull("next_cursor");
        droppedLast.withArray("items").removeAll();
        when(client.next(eq("a".repeat(64)), notNull())).thenReturn(droppedLast);
        assertThatThrownBy(() -> engine.sync(approval)).hasMessage("BASELINE_CONFIRMATION_SCOPE_CHANGED");
        unchanged();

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
            ResourceSchemaTest.JSON.writeValue(bad.toFile(), badCases[i]);
            assertThatThrownBy(() -> BaselineApproval.read(bad)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    private static ObjectNode mutateApproval(byte[] raw, String by, String reason, String at) throws Exception {
        var node = (ObjectNode) ResourceSchemaTest.JSON.readTree(raw);
        return node.put("approvedBy", by).put("reason", reason).put("approvedAt", at);
    }

    private void unchanged() {
        assertThat(audits()).isZero();
        assertThat(scalar("SELECT ct_version FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id=? AND dang_ghi_do=0")).isEqualTo(10);
        assertThat(scalar("SELECT COUNT(*) FROM dbo.don_vi WHERE he_thong_nguon_id=? AND ten=N'Old'")).isOne();
    }

    private long audits() {
        return scalar("SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE he_thong_ngoai_id=? AND hanh_dong='CONFIRM_BASELINE'");
    }

    private long scalar(String sql) {
        return db.queryForObject(sql, Long.class, source);
    }
}
