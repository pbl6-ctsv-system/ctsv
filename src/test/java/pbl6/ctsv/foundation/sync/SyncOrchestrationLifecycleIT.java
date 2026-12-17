package pbl6.ctsv.foundation.sync;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.ReadUnavailable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.INSTANCE;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.SERVICE_KEY;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.applyFull;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.awaitTerminalGroup;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.ctIncrementalPage;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.ctItem;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.ctPage;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.fastCtClient;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.handleCompleteIfPost;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.insertActiveSource;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.insertUser;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.localId;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.nationalMajorData;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.planData;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.programData;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.sendJson;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.sendProblem;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.shortId;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.staffData;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.testProperties;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.unitItem;

/**
 * Consolidated SQL Server ITs for SyncGroupOrchestrator lifecycle, DAG skipping, retry/recovery,
 * graceful close, Hikari lock cleanup, snapshot-lag recovery, and empty-export parent audit.
 */
class SyncOrchestrationLifecycleIT {

    private static DataSource ds;

    @BeforeAll
    static void initSchema() throws SQLException {
        ds = SyncTargetTestDatabase.ensureLatestSchema();
    }

    @Test
    void groupOrchestratorRunsDagAcrossUnitsAndCt26SkipsFailedDescendantsRetriesWithDirtyParentAndAudits()
            throws Exception {
        var jdbc = new JdbcTemplate(ds);
        long sourceId = insertActiveSource(jdbc, "SYNC05-DAG-" + shortId());
        long actorId = insertUser(jdbc, "sync05.operator." + shortId() + "@dut.udn.vn");
        UUID epoch = UUID.randomUUID();
        String tag = shortId();
        var failNationalMajors = new AtomicBoolean(true);

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/dao-tao/don-vi", ex -> sendJson(ex, 200, ctPage(
                epoch, 10, null, unitItem("1001", "DV-" + tag, "Khoa CNTT " + tag))));
        server.createContext("/api/dao-tao/dan-toc", ex -> {
            if (handleCompleteIfPost(ex)) return;
            sendJson(ex, 200, ctPage(epoch, 10, null, ctItem("2001", Map.of("code", "DT-" + tag, "name", "Kinh"))));
        });
        server.createContext("/api/dao-tao/ke-hoach", ex -> {
            if (handleCompleteIfPost(ex)) return;
            String q = ex.getRequestURI().getQuery();
            if (q != null && q.contains("since_version=10")) {
                sendJson(ex, 200, ctIncrementalPage(epoch, 10, 11, null));
            } else {
                sendJson(ex, 200, ctPage(epoch, 10, null,
                        ctItem("3001", planData("2610-" + sourceId, "Học kỳ 1 2026-2027", "2026-2027"))));
            }
        });
        server.createContext("/api/dao-tao/can-bo", ex -> {
            if (handleCompleteIfPost(ex)) return;
            sendJson(ex, 200, ctPage(epoch, 10, null, ctItem("4001", staffData("CB-" + tag, "1001", "Nguyễn Văn A"))));
        });
        server.createContext("/api/dao-tao/nganh-quoc-gia", ex -> {
            if (handleCompleteIfPost(ex)) return;
            if (failNationalMajors.get()) {
                sendProblem(ex, 503, "EXPORT_CAPACITY_EXCEEDED");
            } else {
                sendJson(ex, 200, ctPage(epoch, 10, null, ctItem("5001", nationalMajorData("NQG-" + tag, "CNTT"))));
            }
        });
        server.createContext("/api/dao-tao/chuong-trinh-dao-tao", ex -> {
            if (handleCompleteIfPost(ex)) return;
            sendJson(ex, 200, ctPage(epoch, 10, null, ctItem("7001", programData("CT-" + tag, "3001", "5001"))));
        });
        server.start();

        var props = testProperties(server, "SYNC05-DAG", 5000);
        try (var dedicated = SyncDedicatedDataSource.wrapExternal(ds);
             var orchestrator = new SyncGroupOrchestrator(
                     ds, new DataSourceTransactionManager(ds), dedicated, props,
                     new SyncReconciler(), new SyncReadinessInspector())) {
            var group1Created = orchestrator.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    sourceId, SyncResourceRegistry.Scope.CUSTOM,
                    List.of("programs", "staff", "national-majors", "plans", "ethnicities", "units"),
                    "Đồng bộ thử nghiệm DAG hỗn hợp có nhánh lỗi",
                    actorId, UUID.randomUUID(), UUID.randomUUID().toString()));
            assertThat(group1Created.items().stream().map(SyncGroupOrchestrator.GroupItemView::resource).toList())
                    .containsExactly("units", "ethnicities", "plans", "national-majors", "staff", "programs");

            var group1Done = awaitTerminalGroup(orchestrator, group1Created.groupId(), Duration.ofSeconds(20));
            assertThat(group1Done.status()).isEqualTo("PARTIAL");
            assertThat(group1Done.retryable()).isTrue();
            assertThat(group1Done.summary().succeeded()).isEqualTo(4);
            assertThat(group1Done.summary().failed()).isEqualTo(1);
            assertThat(group1Done.summary().skipped()).isOne();

            Map<String, SyncGroupOrchestrator.GroupItemView> items1 = group1Done.items().stream()
                    .collect(Collectors.toMap(SyncGroupOrchestrator.GroupItemView::resource, i -> i));
            assertThat(items1.get("units").status()).isEqualTo("SUCCESS");
            assertThat(items1.get("units").runId()).isNotNull();
            assertThat(items1.get("staff").status()).isEqualTo("SUCCESS");
            assertThat(items1.get("staff").runId()).isNotNull();
            assertThat(items1.get("national-majors").status()).isEqualTo("FAILED");
            assertThat(items1.get("national-majors").errorCode()).isEqualTo("EXPORT_CAPACITY_EXCEEDED");
            assertThat(items1.get("national-majors").runId()).isNull();
            assertThat(items1.get("programs").status()).isEqualTo("SKIPPED");
            assertThat(items1.get("programs").errorCode()).isEqualTo("PARENT_FAILED");

            Map<String, Object> nmState = jdbc.queryForMap(
                    "SELECT ma_loi_cuoi, goi_loi_cuoi_id FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ? AND tai_nguyen = N'national-majors'",
                    sourceId);
            assertThat(nmState.get("ma_loi_cuoi")).isEqualTo("EXPORT_CAPACITY_EXCEEDED");
            assertThat(nmState.get("goi_loi_cuoi_id").toString()).isEqualToIgnoringCase(group1Done.groupId().toString());
            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM dbo.dong_bo_luot WHERE he_thong_nguon_id = ? AND tai_nguyen = N'programs'",
                    Integer.class, sourceId)).isZero();

            Long staffUnitId = jdbc.queryForObject(
                    "SELECT don_vi_nguon_id FROM dbo.can_bo WHERE he_thong_nguon_id = ? AND ma_dinh_danh_ben_ngoai = N'4001'",
                    Long.class, sourceId);
            assertThat(staffUnitId).isNotNull();

            jdbc.update(
                    "UPDATE dbo.dong_bo_trang_thai SET dang_ghi_do = 1 WHERE he_thong_nguon_id = ? AND tai_nguyen = N'plans'",
                    sourceId);
            assertThatThrownBy(() -> orchestrator.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    sourceId, SyncResourceRegistry.Scope.CUSTOM, List.of("programs"),
                    "Kiểm tra chặn cha bẩn ngoài nhóm", actorId, UUID.randomUUID(), UUID.randomUUID().toString())))
                    .isInstanceOf(SyncErrors.SyncException.class)
                    .satisfies(ex -> assertThat(((SyncErrors.SyncException) ex).errorCode()).isEqualTo("SYNC_PARENT_NOT_READY"));

            failNationalMajors.set(false);
            var group2Created = orchestrator.retryGroup(new SyncGroupOrchestrator.RetryCommand(
                    sourceId, group1Done.groupId(), "Chạy lại phần chưa đạt và cha dirty của nhóm 1",
                    actorId, UUID.randomUUID(), UUID.randomUUID().toString()));
            assertThat(group2Created.parentGroupId()).isEqualTo(group1Done.groupId());
            assertThat(group2Created.items().stream().map(SyncGroupOrchestrator.GroupItemView::resource).toList())
                    .containsExactly("plans", "national-majors", "programs");

            var group2Done = awaitTerminalGroup(orchestrator, group2Created.groupId(), Duration.ofSeconds(20));
            assertThat(group2Done.status()).isEqualTo("SUCCESS");
            assertThat(group2Done.retryable()).isFalse();
            assertThat(group2Done.summary().succeeded()).isEqualTo(3);

            assertThat(orchestrator.getGroupDetail(group1Done.groupId()).status()).isEqualTo("PARTIAL");
            assertThat(jdbc.queryForObject(
                    "SELECT dang_ghi_do FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ? AND tai_nguyen = N'plans'",
                    Boolean.class, sourceId)).isFalse();
            assertThat(jdbc.queryForObject(
                    "SELECT ma_loi_cuoi FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ? AND tai_nguyen = N'national-majors'",
                    String.class, sourceId)).isNull();

            assertThatThrownBy(() -> orchestrator.retryGroup(new SyncGroupOrchestrator.RetryCommand(
                    sourceId, group2Done.groupId(), "Thử chạy lại nhóm đã thành công",
                    actorId, UUID.randomUUID(), UUID.randomUUID().toString())))
                    .isInstanceOf(SyncErrors.SyncException.class)
                    .satisfies(ex -> assertThat(((SyncErrors.SyncException) ex).errorCode()).isEqualTo("SYNC_GROUP_NOT_RETRYABLE"));

            List<String> actions = jdbc.queryForList(
                    "SELECT hanh_dong FROM dbo.nhat_ky_thao_tac WHERE he_thong_ngoai_id = ? ORDER BY id ASC",
                    String.class, sourceId);
            assertThat(actions).containsExactly(
                    "SYNC_GROUP_DISPATCH",
                    "SYNC_EXPORT_ATTEMPT_FAILED",
                    "SYNC_EXPORT_ATTEMPT_FAILED",
                    "SYNC_EXPORT_ATTEMPT_FAILED",
                    "SYNC_GROUP_FINISHED",
                    "SYNC_GROUP_RETRY",
                    "SYNC_GROUP_FINISHED");
            assertThat(jdbc.queryForList("""
                    SELECT CONCAT(n.chuoi_moi, '/', r.chuoi_moi)
                    FROM dbo.nhat_ky_thao_tac a
                    JOIN dbo.chi_tiet_nhat_ky_thao_tac n ON n.nhat_ky_id=a.id AND n.ten_truong=N'attempt'
                    JOIN dbo.chi_tiet_nhat_ky_thao_tac r ON r.nhat_ky_id=a.id AND r.ten_truong=N'retry'
                    WHERE a.he_thong_ngoai_id=? AND a.hanh_dong=N'SYNC_EXPORT_ATTEMPT_FAILED'
                      AND a.doi_tuong_id=N'national-majors'
                    ORDER BY a.id
                    """, String.class, sourceId)).containsExactly("1/true", "2/true", "3/false");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void firstMultiPageBootstrapRecoveryWorksForCt26AndUnitsWhilePreservingBaselineAndEpochGuards() throws Exception {
        var jdbc = new JdbcTemplate(ds);
        long sourceId = insertActiveSource(jdbc, "SYNC05-BOOT-" + shortId());
        String tag = shortId();
        UUID epoch1 = UUID.randomUUID();
        UUID epoch2 = UUID.randomUUID();

        long unbootSourceId = insertActiveSource(jdbc, "SYNC05-UNBOOT-" + shortId());
        jdbc.update("INSERT dbo.don_vi(ma, ten, he_thong_nguon_id, ma_dinh_danh_ben_ngoai) VALUES (?, N'Legacy Unit', ?, N'9901')",
                "DV-UNBOOT-" + tag, unbootSourceId);
        jdbc.update("INSERT dbo.dan_toc(ma, ten, he_thong_nguon_id, ma_dinh_danh_ben_ngoai) VALUES (?, N'Legacy Eth', ?, N'9902')",
                "DT-UNBOOT-" + tag, unbootSourceId);

        var ethMode = new AtomicReference<>("FAIL_PAGE2");
        var unitsMode = new AtomicReference<>("FAIL_PAGE2");
        var ethEpoch = new AtomicReference<>(epoch1);
        var unitsEpoch = new AtomicReference<>(epoch1);
        var ethExportId = new AtomicReference<>(UUID.randomUUID());
        var unitsExportId = new AtomicReference<>(UUID.randomUUID());
        var ethPage2Counter = new AtomicInteger();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/dao-tao/dan-toc", ex -> {
            if (handleCompleteIfPost(ex)) return;
            String query = ex.getRequestURI().getQuery();
            UUID ep = ethEpoch.get();
            if (query != null && query.contains("cursor=c2")) {
                String mode = ethMode.get();
                if ("FAIL_PAGE2".equals(mode)) {
                    sendProblem(ex, 503, "EXPORT_CAPACITY_EXCEEDED");
                } else if ("EXPIRE_ONCE_THEN_OK".equals(mode) && ethPage2Counter.incrementAndGet() == 1) {
                    sendProblem(ex, 409, "EXPORT_EXPIRED");
                } else {
                    sendJson(ex, 200, ctPage(ep, ethExportId.get(), 20, null,
                            ctItem("202", Map.of("code", "DT2-" + tag, "name", "Tày"))));
                }
            } else {
                UUID exportId = UUID.randomUUID();
                ethExportId.set(exportId);
                sendJson(ex, 200, ctPage(ep, exportId, 20, "c2",
                        ctItem("201", Map.of("code", "DT1-" + tag, "name", "Kinh"))));
            }
        });
        server.createContext("/api/dao-tao/don-vi", ex -> {
            String query = ex.getRequestURI().getQuery();
            UUID ep = unitsEpoch.get();
            if ("FAIL_PAGE1".equals(unitsMode.get())) {
                sendProblem(ex, 503, "EXPORT_CAPACITY_EXCEEDED");
                return;
            }
            if (query != null && query.contains("cursor=u2")) {
                if ("FAIL_PAGE2".equals(unitsMode.get())) {
                    sendProblem(ex, 503, "EXPORT_CAPACITY_EXCEEDED");
                } else {
                    sendJson(ex, 200, ctPage(ep, unitsExportId.get(), 20, null,
                            unitItem("102", "DV2-" + tag, "Khoa Điện")));
                }
            } else {
                UUID exportId = UUID.randomUUID();
                unitsExportId.set(exportId);
                sendJson(ex, 200, ctPage(ep, exportId, 20, "u2",
                        unitItem("101", "DV1-" + tag, "Khoa CNTT")));
            }
        });
        server.start();

        URI baseUrl = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        try {
            var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 5000);
            try (var ethClient = fastCtClient(baseUrl, "ethnicities", 1);
                 var unitsClient = fastCtClient(baseUrl, "units", 1)) {
                assertThatThrownBy(() -> new CtSyncService(store, ethClient, new JdbcFoundationTarget("ethnicities"),
                        unbootSourceId, 1, 1000).sync())
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("BASELINE_CONFIRMATION_REQUIRED");
                assertThatThrownBy(() -> new CtSyncService(store, unitsClient, new JdbcFoundationTarget("units"),
                        unbootSourceId, 1, 10000).sync())
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("BASELINE_CONFIRMATION_REQUIRED");

                assertThatThrownBy(() -> new CtSyncService(store, ethClient, new JdbcFoundationTarget("ethnicities"),
                        sourceId, 1, 1000).sync()).isInstanceOf(CtHttpClient.RemoteFailure.class);
                assertThatThrownBy(() -> new CtSyncService(store, unitsClient, new JdbcFoundationTarget("units"),
                        sourceId, 1, 10000).sync()).isInstanceOf(CtHttpClient.RemoteFailure.class);

                unitsMode.set("FAIL_PAGE1");
                assertThatThrownBy(() -> new CtSyncService(store, unitsClient, new JdbcFoundationTarget("units"),
                        sourceId, 1, 10000).sync()).isInstanceOf(CtHttpClient.RemoteFailure.class);

                var inspector = new SyncReadinessInspector();
                try (Connection c = ds.getConnection()) {
                    assertThat(inspector.evaluateSnapshotGate(c, sourceId, Set.of("ethnicities")).errorCode())
                            .isEqualTo("SYNC_DATA_INCONSISTENT");
                    assertThat(inspector.evaluateSnapshotGate(c, sourceId, Set.of("units")).errorCode())
                            .isEqualTo("SYNC_DATA_INCONSISTENT");
                }

                ethEpoch.set(epoch2);
                unitsEpoch.set(epoch2);
                ethMode.set("OK");
                unitsMode.set("OK");
                assertThatThrownBy(() -> new CtSyncService(store, ethClient, new JdbcFoundationTarget("ethnicities"),
                        sourceId, 1, 1000).sync())
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("SOURCE_EPOCH_CHANGED");
                assertThatThrownBy(() -> new CtSyncService(store, unitsClient, new JdbcFoundationTarget("units"),
                        sourceId, 1, 10000).sync())
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("SOURCE_EPOCH_CHANGED");

                ethEpoch.set(epoch1);
                unitsEpoch.set(epoch1);
                ethMode.set("EXPIRE_ONCE_THEN_OK");
                unitsMode.set("OK");
                var ethOutcome = new CtSyncService(store, ethClient, new JdbcFoundationTarget("ethnicities"),
                        sourceId, 1, 1000).sync();
                var unitOutcome = new CtSyncService(store, unitsClient, new JdbcFoundationTarget("units"),
                        sourceId, 1, 10000).sync();
                assertThat(ethOutcome.complete()).isTrue();
                assertThat(ethOutcome.processed()).isEqualTo(2L);
                assertThat(unitOutcome.processed()).isEqualTo(2);

                try (Connection c = ds.getConnection()) {
                    var gate = inspector.evaluateSnapshotGate(c, sourceId, Set.of("units", "ethnicities"));
                    assertThat(gate.eligible()).isTrue();
                    assertThat(gate.sourceEpoch()).isEqualTo(epoch1);
                }
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    void dispatchReceiptHookRollsBackAtomicallyAndSupportsIdempotentReplayWithoutLeakingLease() throws Exception {
        var jdbc = new JdbcTemplate(ds);
        long sourceId = insertActiveSource(jdbc, "SYNC05-HOOK-" + shortId());

        var props = new SyncOrchestratorProperties(
                true, "SYNC05-HOOK", URI.create("http://127.0.0.1:18081"), SERVICE_KEY,
                SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, null, 5000, 1, 120000);
        try (var dedicated = SyncDedicatedDataSource.wrapExternal(ds);
             var orchestrator = new SyncGroupOrchestrator(
                     ds, new DataSourceTransactionManager(ds), dedicated, props,
                     new SyncReconciler(), new SyncReadinessInspector(),
                     (src, res, gid, ctCb) -> new SyncGroupOrchestrator.ResourceExecutionResult(null, 0))) {
            var cmd = new SyncGroupOrchestrator.DispatchCommand(
                    sourceId, SyncResourceRegistry.Scope.CUSTOM, List.of("ethnicities"),
                    "Kiểm tra tính nguyên tử của DispatchReceiptHook",
                    null, UUID.randomUUID(), UUID.randomUUID().toString());

            assertThatThrownBy(() -> orchestrator.dispatchWithReceipt(cmd, new SyncGroupOrchestrator.DispatchReceiptHook<String>() {
                @Override public Optional<String> lookup(Connection txConn) { return Optional.empty(); }
                @Override public String storeCompleted(Connection txConn, SyncGroupOrchestrator.GroupDetail detail) {
                    throw new IllegalStateException("Simulated receipt store failure");
                }
            })).hasMessageContaining("Simulated receipt store failure");

            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM dbo.dong_bo_goi WHERE he_thong_nguon_id = ?", Integer.class, sourceId)).isZero();

            var replayed = orchestrator.dispatchWithReceipt(cmd, new SyncGroupOrchestrator.DispatchReceiptHook<String>() {
                @Override public Optional<String> lookup(Connection txConn) { return Optional.of("REPLAYED-202"); }
                @Override public String storeCompleted(Connection txConn, SyncGroupOrchestrator.GroupDetail detail) {
                    throw new AssertionError("Should not store on replay");
                }
            });
            assertThat(replayed.replayed()).isTrue();
            assertThat(replayed.payload()).isEqualTo("REPLAYED-202");
            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM dbo.dong_bo_goi WHERE he_thong_nguon_id = ?", Integer.class, sourceId)).isZero();

            var real = orchestrator.dispatch(cmd);
            var done = awaitTerminalGroup(orchestrator, real.groupId(), Duration.ofSeconds(10));
            assertThat(done.status()).isEqualTo("SUCCESS");
        }
    }

    @Test
    void nonContiguousCustomTransitiveSkipLiveParentGuardEpochChecksAndOrphanCleanup() throws Exception {
        var jdbc = new JdbcTemplate(ds);
        long sourceId = insertActiveSource(jdbc, "SYNC05-TRANS-" + shortId());
        UUID epoch1 = UUID.randomUUID();
        UUID epoch2 = UUID.randomUUID();
        var inspector = new SyncReadinessInspector();

        try (Connection c = ds.getConnection()) {
            assertThatThrownBy(() -> inspector.evaluateSnapshotGate(c, sourceId, Set.of("non-existent-resource")))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThat(inspector.evaluateSnapshotGate(c, sourceId, Set.of("ethnicities")).errorCode())
                    .isEqualTo("SYNC_BASELINE_REQUIRED");
        }

        for (String r : List.of("units", "plans", "cohorts", "national-majors", "programs")) {
            jdbc.update("""
                    INSERT dbo.dong_bo_trang_thai(he_thong_nguon_id, tai_nguyen, source_epoch, ct_version, dang_ghi_do, thoi_diem_thanh_cong_cuoi)
                    VALUES (?, ?, ?, 10, 0, SYSUTCDATETIME())
                    """, sourceId, r, epoch1);
        }
        jdbc.update("UPDATE dbo.dong_bo_trang_thai SET source_epoch = ? WHERE he_thong_nguon_id = ? AND tai_nguyen = N'cohorts'",
                epoch2, sourceId);
        try (Connection c = ds.getConnection()) {
            assertThat(inspector.evaluateSnapshotGate(c, sourceId, Set.of("plans", "cohorts")).errorCode())
                    .isEqualTo("SYNC_EPOCH_MISMATCH");
            assertThatThrownBy(() -> inspector.assertExternalParentsClean(c, sourceId, List.of("classes")))
                    .isInstanceOf(SyncErrors.SyncException.class)
                    .satisfies(ex -> assertThat(((SyncErrors.SyncException) ex).errorCode()).isEqualTo("SYNC_PARENT_NOT_READY"));
        }
        jdbc.update("UPDATE dbo.dong_bo_trang_thai SET source_epoch = ? WHERE he_thong_nguon_id = ? AND tai_nguyen = N'cohorts'",
                epoch1, sourceId);

        UUID orphanRunId = UUID.randomUUID();
        var props = new SyncOrchestratorProperties(
                true, "SYNC05-TRANS", URI.create("http://127.0.0.1:18081"), SERVICE_KEY,
                SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, null, 5000, 2, 120000);
        try (var dedicated = SyncDedicatedDataSource.wrapExternal(ds);
             var orchestrator = new SyncGroupOrchestrator(
                     ds, new DataSourceTransactionManager(ds), dedicated, props,
                     new SyncReconciler(), inspector,
                     (src, res, gid, ctCb) -> {
                         if ("national-majors".equals(res)) {
                             jdbc.update("""
                                     INSERT dbo.dong_bo_luot(id, he_thong_nguon_id, tai_nguyen, the_he, chu_so_huu, export_id,
                                         source_epoch, che_do, tu_version, den_version, as_of, trang_thai, so_ban_ghi, goi_id)
                                     VALUES (?, ?, N'national-majors', 1, ?, ?, ?, 'full', NULL, 11, SYSUTCDATETIME(), 'RUNNING', 7, ?)
                                     """, orphanRunId, src, UUID.randomUUID(), UUID.randomUUID(), epoch1, gid);
                             ctCb.accept(orphanRunId);
                             throw new IllegalStateException("Simulated TCP drop on per-resource connection");
                         }
                         throw new AssertionError("Transitive descendant " + res + " must never execute when ancestor failed");
                     })) {
            var created = orchestrator.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    sourceId, SyncResourceRegistry.Scope.CUSTOM, List.of("national-majors", "classes"),
                    "Kiểm tra skip bắc cầu và dọn orphan run", null, null, null));
            var done = awaitTerminalGroup(orchestrator, created.groupId(), Duration.ofSeconds(10));
            assertThat(done.status()).isEqualTo("FAILED");
            Map<String, SyncGroupOrchestrator.GroupItemView> byRes = done.items().stream()
                    .collect(Collectors.toMap(SyncGroupOrchestrator.GroupItemView::resource, i -> i));
            assertThat(byRes.get("national-majors").status()).isEqualTo("FAILED");
            assertThat(byRes.get("national-majors").processedRows()).isEqualTo(7L);
            assertThat(byRes.get("classes").status()).isEqualTo("SKIPPED");
            assertThat(byRes.get("classes").errorCode()).isEqualTo("PARENT_FAILED");

            assertThat(jdbc.queryForObject("SELECT trang_thai FROM dbo.dong_bo_luot WHERE id = ?", String.class, orphanRunId))
                    .isEqualTo("INTERRUPTED");
            assertThat(jdbc.queryForObject(
                    "SELECT goi_loi_cuoi_id FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ? AND tai_nguyen = N'national-majors'",
                    String.class, sourceId)).isEqualToIgnoringCase(created.groupId().toString());
        }

        CountDownLatch unitsStarted = new CountDownLatch(1);
        CountDownLatch releaseUnits = new CountDownLatch(1);
        try (var dedicated = SyncDedicatedDataSource.wrapExternal(ds);
             var orchestrator = new SyncGroupOrchestrator(
                     ds, new DataSourceTransactionManager(ds), dedicated, props,
                     new SyncReconciler(), inspector,
                     (src, res, gid, ctCb) -> {
                         if ("units".equals(res)) {
                             unitsStarted.countDown();
                             try {
                                 releaseUnits.await(10, TimeUnit.SECONDS);
                             } catch (InterruptedException e) {
                                 Thread.currentThread().interrupt();
                             }
                         }
                         return new SyncGroupOrchestrator.ResourceExecutionResult(null, 1);
                     })) {
            var parentGroup = orchestrator.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    sourceId, SyncResourceRegistry.Scope.CUSTOM, List.of("units"),
                    "Giữ tài nguyên cha units đang chạy", null, null, null));
            assertThat(unitsStarted.await(5, TimeUnit.SECONDS)).isTrue();

            assertThatThrownBy(() -> orchestrator.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    sourceId, SyncResourceRegistry.Scope.CUSTOM, List.of("staff"),
                    "Không được chạy con khi cha units đang chạy", null, null, null)))
                    .isInstanceOf(SyncErrors.SyncException.class)
                    .satisfies(ex -> assertThat(((SyncErrors.SyncException) ex).errorCode()).isEqualTo("SYNC_PARENT_NOT_READY"));

            releaseUnits.countDown();
            assertThat(awaitTerminalGroup(orchestrator, parentGroup.groupId(), Duration.ofSeconds(10)).status())
                    .isEqualTo("SUCCESS");
        }
    }

    @Test
    void gracefulCloseInterruptsInFlightGroupCleanlyAndCapacityAndPostCloseRejectWhileReplayStillWins() throws Exception {
        var jdbc = new JdbcTemplate(ds);
        long sourceId = insertActiveSource(jdbc, "SYNC05-CLOSE-" + shortId());

        CountDownLatch inFlightStarted = new CountDownLatch(1);
        CountDownLatch holdInFlight = new CountDownLatch(1);
        var storedPayload = new AtomicReference<String>();
        var props = new SyncOrchestratorProperties(
                true, "SYNC05-CLOSE", URI.create("http://127.0.0.1:18081"), SERVICE_KEY,
                SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, null, 5000, 1, 120000);
        try (var dedicated = SyncDedicatedDataSource.wrapExternal(ds)) {
            var orchestrator = new SyncGroupOrchestrator(
                    ds, new DataSourceTransactionManager(ds), dedicated, props,
                    new SyncReconciler(), new SyncReadinessInspector(),
                    (src, res, gid, ctCb) -> {
                        inFlightStarted.countDown();
                        try {
                            holdInFlight.await(15, TimeUnit.SECONDS);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException("Sync interrupted", e);
                        }
                        return new SyncGroupOrchestrator.ResourceExecutionResult(null, 1);
                    });

            var hook = new SyncGroupOrchestrator.DispatchReceiptHook<String>() {
                @Override public Optional<String> lookup(Connection txConn) { return Optional.ofNullable(storedPayload.get()); }
                @Override public String storeCompleted(Connection txConn, SyncGroupOrchestrator.GroupDetail detail) {
                    String token = "RECEIPT:" + detail.groupId();
                    storedPayload.set(token);
                    return token;
                }
            };

            var cmd1 = new SyncGroupOrchestrator.DispatchCommand(
                    sourceId, SyncResourceRegistry.Scope.CUSTOM, List.of("ethnicities", "nationalities"),
                    "Kiểm tra tranh chấp idempotency và trần slot", null, null, "IDEM-CONCURRENT-1");
            ExecutorService racers = Executors.newFixedThreadPool(2);
            try {
                CountDownLatch startRace = new CountDownLatch(1);
                Future<SyncGroupOrchestrator.DispatchOutcome<String>> f1 = racers.submit(() -> {
                    startRace.await(5, TimeUnit.SECONDS);
                    return orchestrator.dispatchWithReceipt(cmd1, hook);
                });
                Future<SyncGroupOrchestrator.DispatchOutcome<String>> f2 = racers.submit(() -> {
                    startRace.await(5, TimeUnit.SECONDS);
                    return orchestrator.dispatchWithReceipt(cmd1, hook);
                });
                startRace.countDown();
                var o1 = f1.get(10, TimeUnit.SECONDS);
                var o2 = f2.get(10, TimeUnit.SECONDS);
                assertThat(List.of(o1.replayed(), o2.replayed())).containsExactlyInAnyOrder(false, true);
                assertThat(o1.payload()).isEqualTo(o2.payload());
            } finally {
                racers.shutdownNow();
            }

            assertThat(inFlightStarted.await(5, TimeUnit.SECONDS)).isTrue();
            UUID runningGroupId = jdbc.queryForObject(
                    "SELECT id FROM dbo.dong_bo_goi WHERE he_thong_nguon_id = ?", UUID.class, sourceId);

            assertThatThrownBy(() -> orchestrator.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    sourceId, SyncResourceRegistry.Scope.CUSTOM, List.of("localities"),
                    "Vượt trần maxConcurrentGroups phải bị chặn 503", null, null, null)))
                    .isInstanceOf(SyncErrors.SyncException.class)
                    .satisfies(ex -> assertThat(((SyncErrors.SyncException) ex).httpStatus()).isEqualTo(503));
            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM dbo.dong_bo_goi WHERE he_thong_nguon_id = ?", Integer.class, sourceId))
                    .isEqualTo(1);
            assertThat(orchestrator.dispatchWithReceipt(cmd1, hook).replayed()).isTrue();

            orchestrator.close();
            var interrupted = orchestrator.getGroupDetail(runningGroupId);
            assertThat(interrupted.status()).isEqualTo("INTERRUPTED");
            assertThat(interrupted.retryable()).isTrue();
            assertThat(interrupted.summary().running()).isZero();
            assertThat(interrupted.summary().pending()).isZero();
            assertThat(interrupted.summary().interrupted()).isEqualTo(1);
            assertThat(interrupted.summary().skipped()).isEqualTo(1);

            assertThatThrownBy(() -> orchestrator.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    sourceId, SyncResourceRegistry.Scope.CUSTOM, List.of("localities"),
                    "Gọi dispatch sau khi orchestrator đã đóng", null, null, null)))
                    .isInstanceOf(SyncErrors.SyncException.class)
                    .satisfies(ex -> assertThat(((SyncErrors.SyncException) ex).httpStatus()).isEqualTo(503));
            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM dbo.dong_bo_goi WHERE he_thong_nguon_id = ?", Integer.class, sourceId))
                    .isEqualTo(1);
        }
    }

    @Test
    void dedicatedHikariPoolReleasesSessionLocksCleanlyAndAbortsOnFailure() throws Exception {
        var jdbc = new JdbcTemplate(ds);
        long sourceId = insertActiveSource(jdbc, "SYNC05-HIKARI-" + shortId());
        String port = SyncTargetTestDatabase.resolvePort(System.getProperty("sync.sql.port"), System.getenv("P00_SQL_PORT"));
        String baseJdbcUrl = "jdbc:sqlserver://localhost:" + port
                + ";databaseName=" + SyncTargetTestDatabase.DATABASE_NAME
                + ";integratedSecurity=true;encrypt=true;trustServerCertificate=true;";

        try (var ownedPool = SyncDedicatedDataSource.createOwnedPool(baseJdbcUrl, null, null, 2, 120000)) {
            DataSource poolDs = ownedPool.dataSource();
            var store = new DurableSyncStore(poolDs, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 200);

            for (int i = 0; i < 3; i++) {
                UUID gid = UUID.randomUUID();
                UUID owner = UUID.randomUUID();
                jdbc.update("""
                        INSERT dbo.dong_bo_goi(id, he_thong_nguon_id, pham_vi, tai_nguyen_yeu_cau_json,
                            trang_thai, chu_so_huu, tong_so_muc)
                        VALUES (?, ?, N'CUSTOM', N'["units","ethnicities"]', N'RUNNING', ?, 2)
                        """, gid, sourceId, owner);
                try (var gLease = SyncLockProtocol.acquireGroupLease(
                        poolDs, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, sourceId, gid, owner);
                     var ctLease = store.acquireInGroup(sourceId, "ethnicities", gid, owner);
                     var uHandle = store.acquireInGroup(sourceId, "units", gid, owner)) {
                    assertThat(ctLease.generation).isPositive();
                    assertThat(uHandle.connection.isClosed()).isFalse();
                }
                jdbc.update(
                        "UPDATE dbo.dong_bo_goi SET trang_thai = N'SUCCESS', so_muc_thanh_cong = 2, thoi_diem_ket_thuc = SYSUTCDATETIME() WHERE id = ?",
                        gid);
                try (Connection probe = ds.getConnection()) {
                    assertThat(SyncLockProtocol.isSessionLockAlive(probe, SyncLockProtocol.groupLock(sourceId, gid))).isFalse();
                    assertThat(SyncLockProtocol.isSessionLockAlive(probe, SyncLockProtocol.resourceLock(sourceId, "ethnicities"))).isFalse();
                    assertThat(SyncLockProtocol.isSessionLockAlive(probe, SyncLockProtocol.resourceLock(sourceId, "units"))).isFalse();
                }
            }

            try (Connection reader = ds.getConnection()) {
                reader.setAutoCommit(false);
                assertThat(SyncLockProtocol.tryAcquireReadGateShared(reader, sourceId)).isTrue();
                assertThatThrownBy(() -> store.acquire(sourceId, "ethnicities"))
                        .isInstanceOf(SyncErrors.SyncException.class)
                        .satisfies(ex -> assertThat(((SyncErrors.SyncException) ex).errorCode()).isEqualTo("SYNC_READER_BUSY"));
                assertThatThrownBy(() -> store.acquire(sourceId, "units"))
                        .isInstanceOf(SyncErrors.SyncException.class)
                        .satisfies(ex -> assertThat(((SyncErrors.SyncException) ex).errorCode()).isEqualTo("SYNC_READER_BUSY"));
                reader.commit();
            }
            try (Connection probe = ds.getConnection()) {
                assertThat(SyncLockProtocol.isSessionLockAlive(probe, SyncLockProtocol.resourceLock(sourceId, "ethnicities"))).isFalse();
                assertThat(SyncLockProtocol.isSessionLockAlive(probe, SyncLockProtocol.resourceLock(sourceId, "units"))).isFalse();
            }
            try (var ctLease = store.acquire(sourceId, "ethnicities");
                 var uHandle = store.acquire(sourceId, "units")) {
                assertThat(ctLease.generation).isPositive();
                assertThat(uHandle.connection.isClosed()).isFalse();
            }
        }
    }

    @Test
    void unitsPreRunFailureSurfacesInInspectorAndClearsAfterSuccess() throws Exception {
        var jdbc = new JdbcTemplate(ds);
        long sourceId = insertActiveSource(jdbc, "SYNC05-UPRERUN-" + shortId());
        var inspector = new SyncReadinessInspector();
        var props = new SyncOrchestratorProperties(
                true, "SYNC05-UPRERUN", URI.create("http://127.0.0.1:18081"), SERVICE_KEY,
                SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, null, 5000, 2, 120000);

        try (var dedicated = SyncDedicatedDataSource.wrapExternal(ds);
             var orchestrator = new SyncGroupOrchestrator(
                     ds, new DataSourceTransactionManager(ds), dedicated, props,
                     new SyncReconciler(), inspector,
                     (src, res, gid, ctCb) -> {
                         throw SyncErrors.sourceNotOpen("Nguồn Đào tạo chưa mở.");
                     })) {
            var created = orchestrator.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    sourceId, SyncResourceRegistry.Scope.CUSTOM, List.of("units"),
                    "Kiểm tra lỗi trước lượt của units", null, null, null));
            var done = awaitTerminalGroup(orchestrator, created.groupId(), Duration.ofSeconds(10));
            assertThat(done.status()).isEqualTo("FAILED");
            assertThat(done.items().getFirst().runId()).isNull();

            try (Connection c = ds.getConnection()) {
                var snap = inspector.inspectResources(c, sourceId, List.of("units"), true).get("units");
                assertThat(snap.status()).isNotEqualTo(SyncErrors.ResourceStatus.UNINITIALIZED);
                assertThat(snap.lastErrorCode()).isEqualTo("SYNC_SOURCE_NOT_OPEN");
                assertThat(snap.lastErrorGroupId()).isEqualTo(created.groupId());
            }

            Thread.sleep(30);
            UUID epoch = UUID.randomUUID();
            var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE);
            applyFull(store, sourceId, "units", epoch, 5);
            try (Connection c = ds.getConnection()) {
                var snap = inspector.inspectResources(c, sourceId, List.of("units"), true).get("units");
                assertThat(snap.status()).isEqualTo(SyncErrors.ResourceStatus.READY);
                assertThat(snap.lastErrorCode()).isNull();
                assertThat(snap.lastErrorGroupId()).isNull();
            }
        }
    }

    @Test
    void queuedTaskDroppedByCloseIsFinalizedInterruptedAndReleasesGroupLease() throws Exception {
        var jdbc = new JdbcTemplate(ds);
        long sourceId = insertActiveSource(jdbc, "SYNC05-QUEUE-" + shortId());

        CountDownLatch group1Running = new CountDownLatch(1);
        CountDownLatch holdGroup1 = new CountDownLatch(1);
        var props = new SyncOrchestratorProperties(
                true, "SYNC05-QUEUE", URI.create("http://127.0.0.1:18081"), SERVICE_KEY,
                SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, null, 5000, 2, 120000);
        ExecutorService singleWorker = Executors.newSingleThreadExecutor();
        try (var dedicated = SyncDedicatedDataSource.wrapExternal(ds)) {
            var orchestrator = new SyncGroupOrchestrator(
                    ds, new DataSourceTransactionManager(ds), dedicated, props,
                    new SyncReconciler(), new SyncReadinessInspector(),
                    (src, res, gid, ctCb) -> {
                        if ("ethnicities".equals(res)) {
                            group1Running.countDown();
                            try {
                                holdGroup1.await(15, TimeUnit.SECONDS);
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                                throw new IllegalStateException("Sync interrupted", e);
                            }
                        }
                        return new SyncGroupOrchestrator.ResourceExecutionResult(null, 1);
                    }, singleWorker);

            var g1 = orchestrator.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    sourceId, SyncResourceRegistry.Scope.CUSTOM, List.of("ethnicities"),
                    "Giữ worker duy nhất bận để nhóm 2 nằm trong queue", null, null, null));
            assertThat(group1Running.await(5, TimeUnit.SECONDS)).isTrue();

            var g2 = orchestrator.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    sourceId, SyncResourceRegistry.Scope.CUSTOM, List.of("nationalities"),
                    "Nhóm 2 nằm trong queue trước khi close()", null, null, null));

            orchestrator.close();

            var g1Final = orchestrator.getGroupDetail(g1.groupId());
            var g2Final = orchestrator.getGroupDetail(g2.groupId());
            assertThat(g1Final.status()).isEqualTo("INTERRUPTED");
            assertThat(g1Final.summary().running()).isZero();
            assertThat(g2Final.status()).isEqualTo("INTERRUPTED");
            assertThat(g2Final.summary().pending()).isZero();
            assertThat(g2Final.summary().running()).isZero();
            assertThat(g2Final.retryable()).isTrue();

            try (Connection probe = ds.getConnection()) {
                assertThat(SyncLockProtocol.isSessionLockAlive(probe, SyncLockProtocol.groupLock(sourceId, g1.groupId())))
                        .isFalse();
                assertThat(SyncLockProtocol.isSessionLockAlive(probe, SyncLockProtocol.groupLock(sourceId, g2.groupId())))
                        .isFalse();
            }
        } finally {
            singleWorker.shutdownNow();
        }
    }

    @Test
    void retryGroupPullsInCleanAncestorsWhenTheirSourceEpochsDiverge() throws Exception {
        var jdbc = new JdbcTemplate(ds);
        long sourceId = insertActiveSource(jdbc, "SYNC05-RETRYEP-" + shortId());
        UUID epoch1 = UUID.randomUUID();
        UUID epoch2 = UUID.randomUUID();

        jdbc.update("""
                INSERT dbo.dong_bo_trang_thai(he_thong_nguon_id, tai_nguyen, source_epoch, ct_version, dang_ghi_do, thoi_diem_thanh_cong_cuoi)
                VALUES (?, N'units', ?, 10, 0, SYSUTCDATETIME()),
                       (?, N'plans', ?, 10, 0, SYSUTCDATETIME()),
                       (?, N'national-majors', ?, 10, 0, SYSUTCDATETIME())
                """, sourceId, epoch1, sourceId, epoch1, sourceId, epoch2);

        UUID origGroupId = UUID.randomUUID();
        jdbc.update("""
                INSERT dbo.dong_bo_goi(
                    id, he_thong_nguon_id, pham_vi, tai_nguyen_yeu_cau_json, trang_thai, chu_so_huu,
                    tong_so_muc, so_muc_thanh_cong, so_muc_that_bai, thoi_diem_ket_thuc)
                VALUES (?, ?, N'CUSTOM', N'["plans","national-majors","programs"]', N'PARTIAL', ?, 3, 2, 1, SYSUTCDATETIME())
                """, origGroupId, sourceId, UUID.randomUUID());
        jdbc.update("""
                INSERT dbo.dong_bo_goi_muc(goi_id, tai_nguyen, thu_tu, trang_thai, thoi_diem_ket_thuc)
                VALUES (?, N'plans', 1, N'SUCCESS', SYSUTCDATETIME()),
                       (?, N'national-majors', 2, N'SUCCESS', SYSUTCDATETIME()),
                       (?, N'programs', 3, N'FAILED', SYSUTCDATETIME())
                """, origGroupId, origGroupId, origGroupId);

        var props = new SyncOrchestratorProperties(
                true, "SYNC05-RETRYEP", URI.create("http://127.0.0.1:18081"), SERVICE_KEY,
                SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, null, 5000, 2, 120000);
        try (var dedicated = SyncDedicatedDataSource.wrapExternal(ds);
             var orchestrator = new SyncGroupOrchestrator(
                     ds, new DataSourceTransactionManager(ds), dedicated, props,
                     new SyncReconciler(), new SyncReadinessInspector(),
                     (src, res, gid, ctCb) -> new SyncGroupOrchestrator.ResourceExecutionResult(null, 1))) {
            var retried = orchestrator.retryGroup(new SyncGroupOrchestrator.RetryCommand(
                    sourceId, origGroupId, "Kéo lại toàn bộ cha trong nhóm khi lệch source_epoch", null, null, null));
            assertThat(retried.items().stream().map(SyncGroupOrchestrator.GroupItemView::resource).toList())
                    .containsExactly("plans", "national-majors", "programs");
            assertThat(awaitTerminalGroup(orchestrator, retried.groupId(), Duration.ofSeconds(10)).status())
                    .isEqualTo("SUCCESS");
        }
    }

    // ---- End-to-end empty child export parent audit & retry gating ----

    @Test
    void emptyChildExportThroughServiceAndOrchestratorWritesParentMissingAuditAndBlocksRetryUntilParentClean()
            throws Exception {
        var jdbc = new JdbcTemplate(ds);
        var fixture = SyncReadFixture.create(jdbc, Set.of("units", "plans", "national-majors"));
        long sourceId = fixture.sourceId();
        UUID epoch = fixture.epoch();

        AtomicBoolean dirtyParentBeforeBeginRun = new AtomicBoolean(true);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/dao-tao/chuong-trinh-dao-tao", exchange -> {
            if (dirtyParentBeforeBeginRun.compareAndSet(true, false)) {
                jdbc.update(
                        "UPDATE dbo.dong_bo_trang_thai SET dang_ghi_do = 1 WHERE he_thong_nguon_id = ? AND tai_nguyen = N'national-majors'",
                        sourceId);
            }
            sendJson(exchange, 200, ctPage(epoch, 10L, null));
        });
        server.start();
        URI baseUrl = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 5000);
        var props = new SyncOrchestratorProperties(
                true, fixture.code(), baseUrl, "TEST-KEY",
                SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, null, 5000, 2, 120000);

        try (var dedicated = SyncDedicatedDataSource.wrapExternal(ds);
             var orchestrator = new SyncGroupOrchestrator(
                     ds, new DataSourceTransactionManager(ds), dedicated, props,
                     new SyncReconciler(), new SyncReadinessInspector(),
                     (src, res, gid, cb) -> {
                         try (var client = fastCtClient(baseUrl, res, 10)) {
                             var out = new CtSyncService(store, client, new JdbcFoundationTarget(res), src, 10, 1000)
                                     .syncInGroup(gid, cb);
                             return new SyncGroupOrchestrator.ResourceExecutionResult(out.run(), out.processed());
                         }
                     })) {
            var created = orchestrator.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    sourceId, SyncResourceRegistry.Scope.CUSTOM, List.of("programs"),
                    "08B.2 kiểm chứng end-to-end export rỗng khi cha bẩn", null, null, null));
            var failed = awaitTerminalGroup(orchestrator, created.groupId(), Duration.ofSeconds(15));
            assertThat(failed.status()).isEqualTo("FAILED");
            assertThat(failed.items()).singleElement().satisfies(item -> {
                assertThat(item.resource()).isEqualTo("programs");
                assertThat(item.status()).isEqualTo("FAILED");
                assertThat(item.errorCode()).isEqualTo("PARENT_MISSING");
                assertThat(item.runId()).isNull();
            });
            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM dbo.dong_bo_luot WHERE he_thong_nguon_id = ? AND tai_nguyen = N'programs'",
                    Integer.class, sourceId)).isZero();
            assertThat(jdbc.queryForObject(
                    "SELECT ma_loi_cuoi FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ? AND tai_nguyen = N'programs'",
                    String.class, sourceId)).isEqualTo("PARENT_MISSING");
            assertThat(jdbc.queryForObject(
                    "SELECT ct_version FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ? AND tai_nguyen = N'programs'",
                    Long.class, sourceId)).isNull();
            assertThat(jdbc.queryForObject("""
                    SELECT COUNT(*)
                    FROM dbo.nhat_ky_thao_tac n
                    JOIN dbo.chi_tiet_nhat_ky_thao_tac d ON d.nhat_ky_id = n.id
                    WHERE n.he_thong_ngoai_id = ?
                      AND n.hanh_dong = N'SYNC_EXPORT_ATTEMPT_FAILED'
                      AND n.doi_tuong_id = N'programs'
                      AND d.ten_truong = N'error_code'
                      AND d.chuoi_moi = N'PARENT_MISSING'
                    """, Integer.class, sourceId)).isEqualTo(1);

            assertThatThrownBy(() -> orchestrator.retryGroup(new SyncGroupOrchestrator.RetryCommand(
                    sourceId, created.groupId(), "08B.2 retry khi cha còn bẩn", null, null, null)))
                    .isInstanceOfSatisfying(SyncErrors.SyncException.class, ex -> {
                        assertThat(ex.httpStatus()).isEqualTo(409);
                        assertThat(ex.errorCode()).isEqualTo("SYNC_PARENT_NOT_READY");
                    });

            jdbc.update(
                    "UPDATE dbo.dong_bo_trang_thai SET dang_ghi_do = 0 WHERE he_thong_nguon_id = ? AND tai_nguyen = N'national-majors'",
                    sourceId);
            var retried = orchestrator.retryGroup(new SyncGroupOrchestrator.RetryCommand(
                    sourceId, created.groupId(), "08B.2 retry sau khi cha sạch", null, null, null));
            var done = awaitTerminalGroup(orchestrator, retried.groupId(), Duration.ofSeconds(15));
            assertThat(done.status()).isEqualTo("SUCCESS");
            assertThat(jdbc.queryForObject(
                    "SELECT ct_version FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ? AND tai_nguyen = N'programs'",
                    Long.class, sourceId)).isEqualTo(10L);
            assertThat(jdbc.queryForObject(
                    "SELECT ma_loi_cuoi FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ? AND tai_nguyen = N'programs'",
                    String.class, sourceId)).isNull();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void cleanButOlderUnitSnapshotNeedsCustomRefreshBeforeStaffRetry() throws Exception {
        var jdbc = new JdbcTemplate(ds);
        String tag = shortId();
        String code = "LAG-" + tag;
        long source = insertActiveSource(jdbc, code);
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE);
        UUID epoch = UUID.randomUUID();
        applyFull(store, source, "units", epoch, 9, unitItem("1001", "A-" + tag, "Unit A"));
        for (String resource : List.of("plans", "national-majors", "cohorts", "programs", "classes")) {
            applyFull(store, source, resource, epoch, 9);
        }

        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/dao-tao/don-vi", ex -> {
            if (handleCompleteIfPost(ex)) return;
            if (ex.getRequestURI().getQuery().contains("since_version=9")) {
                sendJson(ex, 200, ctIncrementalPage(epoch, 9, 10, null));
            } else {
                var newUnit = unitItem("1002", "B-" + tag, "Unit B").put("change_version", "11");
                sendJson(ex, 200, ctIncrementalPage(epoch, 10, 11, null, newUnit));
            }
        });
        var export = new AtomicReference<UUID>();
        server.createContext("/api/dao-tao/can-bo", ex -> {
            if (handleCompleteIfPost(ex)) return;
            String query = ex.getRequestURI().getQuery();
            if (query != null && query.contains("cursor=c2")) {
                sendJson(ex, 200, ctPage(epoch, export.get(), 11, null,
                        ctItem("4002", staffData("B-" + tag, "1002", "Staff B"))));
            } else {
                export.set(UUID.randomUUID());
                sendJson(ex, 200, ctPage(epoch, export.get(), 11, "c2",
                        ctItem("4001", staffData("A-" + tag, "1001", "Staff A"))));
            }
        });
        server.createContext("/api/dao-tao/co-van-lop", ex -> sendJson(ex, 200, ctPage(epoch, 11, null)));
        server.start();
        var timeout = Duration.ofSeconds(20);
        var scope = List.of("units", "staff", "class-advisors");
        try (var worker = new SyncGroupOrchestrator(ds, new DataSourceTransactionManager(ds),
                SyncDedicatedDataSource.wrapExternal(ds), testProperties(server, code, 5000),
                new SyncReconciler(), new SyncReadinessInspector())) {
            var initial = worker.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    source, SyncResourceRegistry.Scope.CUSTOM, scope, "Snapshot lag", null, null, null));
            var failed = awaitTerminalGroup(worker, initial.groupId(), timeout);
            assertThat(failed.status()).isEqualTo("PARTIAL");
            assertThat(failed.items()).extracting(SyncGroupOrchestrator.GroupItemView::status)
                    .containsExactly("SUCCESS", "FAILED", "SKIPPED");
            assertThat(failed.items().get(1).errorCode()).isEqualTo("PARENT_MISSING");
            assertThat(failed.items().get(1).runId()).isNotNull();
            assertThat(failed.items().get(2).errorCode()).isEqualTo("PARENT_FAILED");
            assertThat(failed.items().get(2).runId()).isNull();
            assertThatThrownBy(() -> SyncReadFixture.read(jdbc, source, Set.copyOf(scope)))
                    .isInstanceOf(ReadUnavailable.class)
                    .extracting("errorCode").isEqualTo("SYNC_DATA_INCONSISTENT");

            var refresh = worker.dispatch(new SyncGroupOrchestrator.DispatchCommand(source,
                    SyncResourceRegistry.Scope.CUSTOM, List.of("units"), "Refresh units", null, null, null));
            assertThat(awaitTerminalGroup(worker, refresh.groupId(), timeout).status()).isEqualTo("SUCCESS");
            var retry = worker.retryGroup(new SyncGroupOrchestrator.RetryCommand(
                    source, failed.groupId(), "Retry after refresh", null, null, null));
            var recovered = awaitTerminalGroup(worker, retry.groupId(), timeout);
            assertThat(recovered.parentGroupId()).isEqualTo(failed.groupId());
            assertThat(recovered.items()).extracting(SyncGroupOrchestrator.GroupItemView::resource)
                    .containsExactly("staff", "class-advisors");
            assertThat(recovered.status()).isEqualTo("SUCCESS");
            assertThat(SyncReadFixture.read(jdbc, source, Set.copyOf(scope)).sourceEpoch()).isEqualTo(epoch);
            assertThat(jdbc.queryForObject("""
                    SELECT don_vi_nguon_id FROM dbo.can_bo
                    WHERE he_thong_nguon_id=? AND ma_dinh_danh_ben_ngoai=N'4002'
                    """, Long.class, source)).isEqualTo(localId(jdbc, "don_vi", source, "1002"));
        } finally {
            server.stop(0);
        }
    }
}
