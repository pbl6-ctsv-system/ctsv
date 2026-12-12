package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.LinkedHashMap;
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
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import pbl6.ctsv.foundation.units.client.SisUnitsClient;
import pbl6.ctsv.foundation.units.mapper.UnitSourceMapper;
import pbl6.ctsv.foundation.units.repository.UnitSyncRepository;
import pbl6.ctsv.foundation.units.service.UnitSyncGuard;
import pbl6.ctsv.foundation.units.service.UnitSyncService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Real SQL Server 2022 integration tests on dedicated {@code ctsv_sync_test} ({@code RCSI=0}) for SYNC-05:
 * V84 -> V85 upgrade + Hibernate {@code ddl-auto=validate}, full DAG orchestration across {@code units} + CT-26,
 * {@code PARENT_FAILED} skipping, pre-run error persistence, {@code retryGroup} with dirty-ancestor pull-in,
 * first multi-page bootstrap recovery for both CT-26 and {@code units}, and atomic {@code DispatchReceiptHook}.
 */
class SyncOrchestrationSchemaAndLifecycleIT {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String SERVICE_KEY = "sync05-it-service-key";
    private static final String INSTANCE = "DEV2022";

    @Test
    void upgradeV84ToV85CreatesOrchestrationTablesFilteredIndexesAndPassesHibernateValidate() throws Exception {
        SyncTargetTestDatabase.resetAndMigrate("84");
        DataSource ds = SyncTargetTestDatabase.dataSource();
        var jdbc = new JdbcTemplate(ds);

        long sourceId = insertActiveSource(jdbc, "SYNC05-UPG-" + shortId());
        UUID epoch = UUID.randomUUID();
        UUID oldRun = UUID.randomUUID();
        jdbc.update(
                "INSERT dbo.dong_bo_trang_thai(he_thong_nguon_id, tai_nguyen, source_epoch, ct_version, luot_thanh_cong)"
                        + " VALUES (?, N'ethnicities', ?, 12, ?)",
                sourceId, epoch, oldRun);
        jdbc.update(
                "INSERT dbo.dong_bo_luot(id, he_thong_nguon_id, tai_nguyen, the_he, chu_so_huu, export_id,"
                        + " source_epoch, che_do, tu_version, den_version, as_of, trang_thai)"
                        + " VALUES (?, ?, N'ethnicities', 1, ?, ?, ?, 'full', NULL, 12, SYSUTCDATETIME(), 'SUCCESS')",
                oldRun, sourceId, UUID.randomUUID(), UUID.randomUUID(), epoch);
        jdbc.update(
                "INSERT dbo.dot_dong_bo(he_thong_nguon_id, loai_doi_tuong, che_do_dong_bo, con_tro_sau, trang_thai)"
                        + " VALUES (?, N'units', N'full', ?, N'success')",
                sourceId, epoch + ":5");

        var flyway = SyncTargetTestDatabase.migrateTo("85");
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("85");

        // Pre-existing state preserved with dang_ghi_do defaulting to 0.
        assertThat(jdbc.queryForObject(
                "SELECT dang_ghi_do FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ? AND tai_nguyen = N'ethnicities'",
                Boolean.class, sourceId)).isFalse();
        assertThat(jdbc.queryForObject(
                "SELECT goi_id FROM dbo.dong_bo_luot WHERE id = ?", String.class, oldRun)).isNull();
        assertThat(jdbc.queryForObject(
                "SELECT bootstrap_source_epoch FROM dbo.dot_dong_bo WHERE he_thong_nguon_id = ? AND loai_doi_tuong = N'units'",
                String.class, sourceId)).isNull();

        // All 5 required SYNC-M2 Part 1 indexes exist.
        Integer indexCount = jdbc.queryForObject(
                """
                SELECT COUNT(*)
                FROM sys.indexes
                WHERE name IN (
                    N'ix_dong_bo_goi_active',
                    N'ix_dong_bo_goi_history',
                    N'ix_dong_bo_goi_muc_dot',
                    N'ix_dong_bo_luot_running',
                    N'ix_dot_dong_bo_units_state'
                )
                """,
                Integer.class);
        assertThat(indexCount).isEqualTo(5);

        // CHECK constraint rejects RUNNING group with non-null finished_at AND terminal group with incomplete item counts.
        SyncTargetTestDatabase.assertRootSqlError(() -> jdbc.update(
                """
                INSERT dbo.dong_bo_goi(
                    id, he_thong_nguon_id, pham_vi, tai_nguyen_yeu_cau_json, trang_thai,
                    chu_so_huu, tong_so_muc, thoi_diem_ket_thuc)
                VALUES (?, ?, N'CUSTOM', N'["units"]', N'RUNNING', ?, 1, SYSUTCDATETIME())
                """,
                UUID.randomUUID(), sourceId, UUID.randomUUID()), 547);
        SyncTargetTestDatabase.assertRootSqlError(() -> jdbc.update(
                """
                INSERT dbo.dong_bo_goi(
                    id, he_thong_nguon_id, pham_vi, tai_nguyen_yeu_cau_json, trang_thai,
                    chu_so_huu, tong_so_muc, so_muc_thanh_cong, thoi_diem_ket_thuc)
                VALUES (?, ?, N'CUSTOM', N'["units","ethnicities"]', N'INTERRUPTED', ?, 2, 1, SYSUTCDATETIME())
                """,
                UUID.randomUUID(), sourceId, UUID.randomUUID()), 547);

        assertHibernateValidate(ds);
    }

    @Test
    void groupOrchestratorRunsDagAcrossUnitsAndCt26SkipsFailedDescendantsRetriesWithDirtyParentAndAudits()
            throws Exception {
        DataSource ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        long sourceId = insertActiveSource(jdbc, "SYNC05-DAG-" + shortId());
        long actorId = insertUser(jdbc, "sync05.operator." + shortId() + "@dut.udn.vn");
        UUID epoch = UUID.randomUUID();
        String tag = shortId();
        var failNationalMajors = new AtomicBoolean(true);

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/dao-tao/don-vi", ex -> sendJson(ex, 200, unitsPage(
                epoch, 10, null,
                unitItem("1001", "DV-" + tag, "Khoa CNTT " + tag))));
        server.createContext("/api/dao-tao/dan-toc", ex -> {
            if (handleCompleteIfPost(ex)) {
                return;
            }
            sendJson(ex, 200, ctPage(epoch, 10, null,
                    ctItem("2001", Map.of("code", "DT-" + tag, "name", "Kinh"))));
        });
        server.createContext("/api/dao-tao/ke-hoach", ex -> {
            if (handleCompleteIfPost(ex)) {
                return;
            }
            String q = ex.getRequestURI().getQuery();
            if (q != null && q.contains("since_version=10")) {
                sendJson(ex, 200, ctIncrementalPage(epoch, 10, 11, null));
            } else {
                sendJson(ex, 200, ctPage(epoch, 10, null,
                        ctItem("3001", planData("2610", "Học kỳ 1 2026-2027", "2026-2027"))));
            }
        });
        server.createContext("/api/dao-tao/can-bo", ex -> {
            if (handleCompleteIfPost(ex)) {
                return;
            }
            sendJson(ex, 200, ctPage(epoch, 10, null,
                    ctItem("4001", staffData("CB-" + tag, "1001", "Nguyễn Văn A"))));
        });
        server.createContext("/api/dao-tao/nganh-quoc-gia", ex -> {
            if (handleCompleteIfPost(ex)) {
                return;
            }
            if (failNationalMajors.get()) {
                sendProblem(ex, 503, "EXPORT_CAPACITY_EXCEEDED");
            } else {
                sendJson(ex, 200, ctPage(epoch, 10, null,
                        ctItem("5001", nationalMajorData("NQG-" + tag, "CNTT"))));
            }
        });
        server.createContext("/api/dao-tao/nganh-noi-bo", ex -> {
            if (handleCompleteIfPost(ex)) {
                return;
            }
            sendJson(ex, 200, ctPage(epoch, 10, null,
                    ctItem("6001", internalMajorData("NNB-" + tag, "CNTT Nội bộ", "5001"))));
        });
        server.createContext("/api/dao-tao/chuong-trinh-dao-tao", ex -> {
            if (handleCompleteIfPost(ex)) {
                return;
            }
            sendJson(ex, 200, ctPage(epoch, 10, null,
                    ctItem("7001", programData("CT-" + tag, "3001", "5001", "6001"))));
        });
        server.start();

        var props = testProperties(server, "SYNC05-DAG", 5000);
        try (var dedicated = SyncDedicatedDataSource.wrapExternal(ds);
             var orchestrator = new SyncGroupOrchestrator(
                     ds,
                     new DataSourceTransactionManager(ds),
                     dedicated,
                     props,
                     new SyncReconciler(),
                     new SyncReadinessInspector())) {
            // 1. Dispatch CUSTOM group in unordered list -> must sort by DAG and run units before staff!
            var group1Created = orchestrator.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    sourceId,
                    SyncResourceRegistry.Scope.CUSTOM,
                    List.of("programs", "staff", "internal-majors", "national-majors", "plans", "ethnicities", "units"),
                    "Đồng bộ thử nghiệm DAG hỗn hợp có nhánh lỗi",
                    actorId,
                    UUID.randomUUID(),
                    UUID.randomUUID().toString()));
            assertThat(group1Created.items().stream().map(SyncGroupOrchestrator.GroupItemView::resource).toList())
                    .containsExactly("units", "ethnicities", "plans", "national-majors", "internal-majors", "staff", "programs");

            var group1Done = awaitTerminalGroup(orchestrator, group1Created.groupId(), Duration.ofSeconds(20));
            assertThat(group1Done.status()).isEqualTo("PARTIAL");
            assertThat(group1Done.retryable()).isTrue();
            assertThat(group1Done.summary().succeeded()).isEqualTo(4);
            assertThat(group1Done.summary().failed()).isEqualTo(1);
            assertThat(group1Done.summary().skipped()).isEqualTo(2);

            Map<String, SyncGroupOrchestrator.GroupItemView> items1 = group1Done.items().stream()
                    .collect(Collectors.toMap(SyncGroupOrchestrator.GroupItemView::resource, i -> i));
            assertThat(items1.get("units").status()).isEqualTo("SUCCESS");
            assertThat(items1.get("units").unitRunId()).isNotNull();
            assertThat(items1.get("staff").status()).isEqualTo("SUCCESS");
            assertThat(items1.get("staff").runId()).isNotNull();
            assertThat(items1.get("national-majors").status()).isEqualTo("FAILED");
            assertThat(items1.get("national-majors").errorCode()).isEqualTo("EXPORT_CAPACITY_EXCEEDED");
            assertThat(items1.get("national-majors").runId()).isNull();
            assertThat(items1.get("internal-majors").status()).isEqualTo("SKIPPED");
            assertThat(items1.get("internal-majors").errorCode()).isEqualTo("PARENT_FAILED");
            assertThat(items1.get("programs").status()).isEqualTo("SKIPPED");
            assertThat(items1.get("programs").errorCode()).isEqualTo("PARENT_FAILED");

            // Pre-run failure persisted onto dong_bo_trang_thai with group reference, zero fake dong_bo_luot for skipped items.
            Map<String, Object> nmState = jdbc.queryForMap(
                    "SELECT ma_loi_cuoi, goi_loi_cuoi_id FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ? AND tai_nguyen = N'national-majors'",
                    sourceId);
            assertThat(nmState.get("ma_loi_cuoi")).isEqualTo("EXPORT_CAPACITY_EXCEEDED");
            assertThat(nmState.get("goi_loi_cuoi_id").toString()).isEqualToIgnoringCase(group1Done.groupId().toString());
            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM dbo.dong_bo_luot WHERE he_thong_nguon_id = ? AND tai_nguyen IN (N'internal-majors', N'programs')",
                    Integer.class, sourceId)).isZero();

            // Verify staff FK resolved to synced unit!
            Long staffUnitId = jdbc.queryForObject(
                    "SELECT don_vi_nguon_id FROM dbo.can_bo WHERE he_thong_nguon_id = ? AND ma_dinh_danh_ben_ngoai = N'4001'",
                    Long.class, sourceId);
            assertThat(staffUnitId).isNotNull();

            // 2. Mark plans dirty -> CUSTOM dispatch for ["programs"] alone must fail with 409 SYNC_PARENT_NOT_READY,
            //    while retryGroup(group1) MUST automatically pull dirty ancestor "plans" back into retry scope!
            jdbc.update(
                    "UPDATE dbo.dong_bo_trang_thai SET dang_ghi_do = 1 WHERE he_thong_nguon_id = ? AND tai_nguyen = N'plans'",
                    sourceId);
            assertThatThrownBy(() -> orchestrator.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    sourceId,
                    SyncResourceRegistry.Scope.CUSTOM,
                    List.of("programs"),
                    "Kiểm tra chặn cha bẩn ngoài nhóm",
                    actorId,
                    UUID.randomUUID(),
                    UUID.randomUUID().toString())))
                    .isInstanceOf(SyncErrors.SyncException.class)
                    .satisfies(ex -> assertThat(((SyncErrors.SyncException) ex).errorCode()).isEqualTo("SYNC_PARENT_NOT_READY"));

            failNationalMajors.set(false);
            var group2Created = orchestrator.retryGroup(new SyncGroupOrchestrator.RetryCommand(
                    sourceId,
                    group1Done.groupId(),
                    "Chạy lại phần chưa đạt và cha dirty của nhóm 1",
                    actorId,
                    UUID.randomUUID(),
                    UUID.randomUUID().toString()));
            assertThat(group2Created.parentGroupId()).isEqualTo(group1Done.groupId());
            assertThat(group2Created.items().stream().map(SyncGroupOrchestrator.GroupItemView::resource).toList())
                    .containsExactly("plans", "national-majors", "internal-majors", "programs");

            var group2Done = awaitTerminalGroup(orchestrator, group2Created.groupId(), Duration.ofSeconds(20));
            assertThat(group2Done.status()).isEqualTo("SUCCESS");
            assertThat(group2Done.retryable()).isFalse();
            assertThat(group2Done.summary().succeeded()).isEqualTo(4);

            // Original group 1 remains immutable PARTIAL; plans.dang_ghi_do and national-majors.ma_loi_cuoi cleared!
            assertThat(orchestrator.getGroupDetail(group1Done.groupId()).status()).isEqualTo("PARTIAL");
            assertThat(jdbc.queryForObject(
                    "SELECT dang_ghi_do FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ? AND tai_nguyen = N'plans'",
                    Boolean.class, sourceId)).isFalse();
            assertThat(jdbc.queryForObject(
                    "SELECT ma_loi_cuoi FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ? AND tai_nguyen = N'national-majors'",
                    String.class, sourceId)).isNull();

            // Retrying an already-SUCCESS group must fail with 409 SYNC_GROUP_NOT_RETRYABLE.
            assertThatThrownBy(() -> orchestrator.retryGroup(new SyncGroupOrchestrator.RetryCommand(
                    sourceId,
                    group2Done.groupId(),
                    "Thử chạy lại nhóm đã thành công",
                    actorId,
                    UUID.randomUUID(),
                    UUID.randomUUID().toString())))
                    .isInstanceOf(SyncErrors.SyncException.class)
                    .satisfies(ex -> assertThat(((SyncErrors.SyncException) ex).errorCode()).isEqualTo("SYNC_GROUP_NOT_RETRYABLE"));

            // Verify atomic audit events in dbo.nhat_ky_thao_tac!
            List<String> actions = jdbc.queryForList(
                    "SELECT hanh_dong FROM dbo.nhat_ky_thao_tac WHERE he_thong_ngoai_id = ? ORDER BY id ASC",
                    String.class, sourceId);
            assertThat(actions).containsExactly(
                    "SYNC_GROUP_DISPATCH",
                    "SYNC_GROUP_FINISHED",
                    "SYNC_GROUP_RETRY",
                    "SYNC_GROUP_FINISHED");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void firstMultiPageBootstrapRecoveryWorksForCt26AndUnitsWhilePreservingBaselineAndEpochGuards() throws Exception {
        DataSource ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        long sourceId = insertActiveSource(jdbc, "SYNC05-BOOT-" + shortId());
        String tag = shortId();
        UUID epoch1 = UUID.randomUUID();
        UUID epoch2 = UUID.randomUUID();

        // 1. Pre-existing unbootstrapped mapping (dirty = 0) -> BASELINE_CONFIRMATION_REQUIRED for BOTH units & CT-26!
        long unbootSourceId = insertActiveSource(jdbc, "SYNC05-UNBOOT-" + shortId());
        jdbc.update(
                "INSERT dbo.don_vi(ma, ten, he_thong_nguon_id, ma_dinh_danh_ben_ngoai) VALUES (?, N'Legacy Unit', ?, N'9901')",
                "DV-UNBOOT-" + tag, unbootSourceId);
        jdbc.update(
                "INSERT dbo.dan_toc(ma, ten, he_thong_nguon_id, ma_dinh_danh_ben_ngoai) VALUES (?, N'Legacy Eth', ?, N'9902')",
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
            if (handleCompleteIfPost(ex)) {
                return;
            }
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
                    sendJson(ex, 200, unitsPage(ep, unitsExportId.get(), 20, null,
                            unitItem("102", "DV2-" + tag, "Khoa Điện")));
                }
            } else {
                UUID exportId = UUID.randomUUID();
                unitsExportId.set(exportId);
                sendJson(ex, 200, unitsPage(ep, exportId, 20, "u2",
                        unitItem("101", "DV1-" + tag, "Khoa CNTT")));
            }
        });
        server.start();

        URI baseUrl = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        try {
            var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 5000);
            var guard = new UnitSyncGuard(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 5000);
            var unitRepo = new UnitSyncRepository(new UnitSourceMapper());

            // 1. Non-dirty existing mappings still trigger BASELINE_CONFIRMATION_REQUIRED!
            try (var ethClient = fastCtClient(baseUrl, "ethnicities", 1);
                 var unitsClient = fastUnitsClient(baseUrl, 1)) {
                assertThatThrownBy(() -> new CtSyncService(store, ethClient, new JdbcFoundationTarget("ethnicities"),
                        unbootSourceId, 1, 1000).sync())
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("BASELINE_CONFIRMATION_REQUIRED");
                assertThatThrownBy(() -> new UnitSyncService(guard, unitRepo, unitsClient, unbootSourceId, 1).sync())
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("BASELINE_CONFIRMATION_REQUIRED");
            }

            // 2. First multi-page bootstrap commits Page 1 then fails Page 2 -> dirty=true + bootstrap_source_epoch=E1!
            try (var ethClient = fastCtClient(baseUrl, "ethnicities", 1);
                 var unitsClient = fastUnitsClient(baseUrl, 1)) {
                assertThatThrownBy(() -> new CtSyncService(store, ethClient, new JdbcFoundationTarget("ethnicities"),
                        sourceId, 1, 1000).sync())
                        .isInstanceOf(CtHttpClient.RemoteFailure.class);
                assertThatThrownBy(() -> new UnitSyncService(guard, unitRepo, unitsClient, sourceId, 1).sync())
                        .isInstanceOf(SisUnitsClient.RemoteFailure.class);

                // A 0-row page-1 failure on units MUST NOT mask the prior dirty state or bootstrap_source_epoch!
                unitsMode.set("FAIL_PAGE1");
                assertThatThrownBy(() -> new UnitSyncService(guard, unitRepo, unitsClient, sourceId, 1).sync())
                        .isInstanceOf(SisUnitsClient.RemoteFailure.class);

                var inspector = new SyncReadinessInspector();
                try (Connection c = ds.getConnection()) {
                    assertThat(inspector.evaluateSnapshotGate(c, sourceId, Set.of("ethnicities")).errorCode())
                            .isEqualTo("SYNC_DATA_INCONSISTENT");
                    assertThat(inspector.evaluateSnapshotGate(c, sourceId, Set.of("units")).errorCode())
                            .isEqualTo("SYNC_DATA_INCONSISTENT");
                }

                // 3. Re-running with DIFFERENT source_epoch E2 MUST be rejected with SOURCE_EPOCH_CHANGED!
                ethEpoch.set(epoch2);
                unitsEpoch.set(epoch2);
                ethMode.set("OK");
                unitsMode.set("OK");
                assertThatThrownBy(() -> new CtSyncService(store, ethClient, new JdbcFoundationTarget("ethnicities"),
                        sourceId, 1, 1000).sync())
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("SOURCE_EPOCH_CHANGED");
                assertThatThrownBy(() -> new UnitSyncService(guard, unitRepo, unitsClient, sourceId, 1).sync())
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("SOURCE_EPOCH_CHANGED");

                // 4. Re-running with SAME source_epoch E1 (including EXPORT_EXPIRED inside retry loop!) recovers cleanly!
                ethEpoch.set(epoch1);
                unitsEpoch.set(epoch1);
                ethMode.set("EXPIRE_ONCE_THEN_OK");
                unitsMode.set("OK");
                var ethOutcome = new CtSyncService(store, ethClient, new JdbcFoundationTarget("ethnicities"),
                        sourceId, 1, 1000).sync();
                var unitOutcome = new UnitSyncService(guard, unitRepo, unitsClient, sourceId, 1).sync();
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
        DataSource ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        long sourceId = insertActiveSource(jdbc, "SYNC05-HOOK-" + shortId());

        var props = new SyncOrchestratorProperties(
                true, "SYNC05-HOOK", URI.create("http://127.0.0.1:18081"), SERVICE_KEY,
                SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, null, 5000, 1, 120000, 100);
        try (var dedicated = SyncDedicatedDataSource.wrapExternal(ds);
             var orchestrator = new SyncGroupOrchestrator(
                     ds,
                     new DataSourceTransactionManager(ds),
                     dedicated,
                     props,
                     new SyncReconciler(),
                     new SyncReadinessInspector(),
                     (src, res, gid, ctCb, uCb) -> new SyncGroupOrchestrator.ResourceExecutionResult(null, null, 0))) {
            var cmd = new SyncGroupOrchestrator.DispatchCommand(
                    sourceId,
                    SyncResourceRegistry.Scope.CUSTOM,
                    List.of("ethnicities"),
                    "Kiểm tra tính nguyên tử của DispatchReceiptHook",
                    null,
                    UUID.randomUUID(),
                    UUID.randomUUID().toString());

            // 1. Failure inside storeCompleted rolls back dong_bo_goi + items + audit and releases slot & lease.
            assertThatThrownBy(() -> orchestrator.dispatchWithReceipt(cmd, new SyncGroupOrchestrator.DispatchReceiptHook<String>() {
                @Override
                public Optional<String> lookup(Connection txConn) {
                    return Optional.empty();
                }

                @Override
                public String storeCompleted(Connection txConn, SyncGroupOrchestrator.GroupDetail detail) {
                    throw new IllegalStateException("Simulated receipt store failure");
                }
            })).hasMessageContaining("Simulated receipt store failure");

            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM dbo.dong_bo_goi WHERE he_thong_nguon_id = ?", Integer.class, sourceId)).isZero();

            // 2. Idempotent replay returns cached payload with 0 new rows and releases slot & lease cleanly!
            var replayed = orchestrator.dispatchWithReceipt(cmd, new SyncGroupOrchestrator.DispatchReceiptHook<String>() {
                @Override
                public Optional<String> lookup(Connection txConn) {
                    return Optional.of("REPLAYED-202");
                }

                @Override
                public String storeCompleted(Connection txConn, SyncGroupOrchestrator.GroupDetail detail) {
                    throw new AssertionError("Should not store on replay");
                }
            });
            assertThat(replayed.replayed()).isTrue();
            assertThat(replayed.payload()).isEqualTo("REPLAYED-202");
            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM dbo.dong_bo_goi WHERE he_thong_nguon_id = ?", Integer.class, sourceId)).isZero();

            // 3. Concurrency slot (max=1) was properly released -> real dispatch now succeeds!
            var real = orchestrator.dispatch(cmd);
            var done = awaitTerminalGroup(orchestrator, real.groupId(), Duration.ofSeconds(10));
            assertThat(done.status()).isEqualTo("SUCCESS");
        }
    }

    @Test
    void nonContiguousCustomTransitiveSkipLiveParentGuardEpochChecksAndOrphanCleanup() throws Exception {
        DataSource ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        long sourceId = insertActiveSource(jdbc, "SYNC05-TRANS-" + shortId());
        UUID epoch1 = UUID.randomUUID();
        UUID epoch2 = UUID.randomUUID();
        var inspector = new SyncReadinessInspector();

        // 1. Verify evaluateSnapshotGate rejects unknown resource with IllegalArgumentException,
        //    missing baseline with SYNC_BASELINE_REQUIRED, and epoch divergence with SYNC_EPOCH_MISMATCH!
        try (Connection c = ds.getConnection()) {
            assertThatThrownBy(() -> inspector.evaluateSnapshotGate(c, sourceId, Set.of("non-existent-resource")))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThat(inspector.evaluateSnapshotGate(c, sourceId, Set.of("ethnicities")).errorCode())
                    .isEqualTo("SYNC_BASELINE_REQUIRED");
        }

        // Seed clean checkpoints for ancestors of ["national-majors", "classes"] on epoch1.
        jdbc.update(
                "INSERT dbo.dot_dong_bo(he_thong_nguon_id, loai_doi_tuong, che_do_dong_bo, con_tro_sau, trang_thai, thoi_diem_ket_thuc)"
                        + " VALUES (?, N'units', N'full', ?, N'success', SYSUTCDATETIME())",
                sourceId, epoch1 + ":10");
        for (String r : List.of("plans", "cohorts", "national-majors", "internal-majors", "programs")) {
            jdbc.update(
                    "INSERT dbo.dong_bo_trang_thai(he_thong_nguon_id, tai_nguyen, source_epoch, ct_version, dang_ghi_do, thoi_diem_thanh_cong_cuoi)"
                            + " VALUES (?, ?, ?, 10, 0, SYSUTCDATETIME())",
                    sourceId, r, epoch1);
        }
        // Temporarily diverge cohorts to epoch2 -> snapshot gate returns SYNC_EPOCH_MISMATCH AND CUSTOM ["classes"] rejects SYNC_PARENT_NOT_READY!
        jdbc.update(
                "UPDATE dbo.dong_bo_trang_thai SET source_epoch = ? WHERE he_thong_nguon_id = ? AND tai_nguyen = N'cohorts'",
                epoch2, sourceId);
        try (Connection c = ds.getConnection()) {
            assertThat(inspector.evaluateSnapshotGate(c, sourceId, Set.of("plans", "cohorts")).errorCode())
                    .isEqualTo("SYNC_EPOCH_MISMATCH");
            assertThatThrownBy(() -> inspector.assertExternalParentsClean(c, sourceId, List.of("classes")))
                    .isInstanceOf(SyncErrors.SyncException.class)
                    .satisfies(ex -> assertThat(((SyncErrors.SyncException) ex).errorCode()).isEqualTo("SYNC_PARENT_NOT_READY"));
        }
        jdbc.update(
                "UPDATE dbo.dong_bo_trang_thai SET source_epoch = ? WHERE he_thong_nguon_id = ? AND tai_nguyen = N'cohorts'",
                epoch1, sourceId);

        // 2. Non-contiguous CUSTOM ["national-majors", "classes"]: national-majors fails (and leaves an orphan RUNNING
        //    dong_bo_luot with dead lock) -> orphan run must be reconciled to INTERRUPTED AND classes must be SKIPPED (PARENT_FAILED)!
        UUID orphanRunId = UUID.randomUUID();
        var props = new SyncOrchestratorProperties(
                true, "SYNC05-TRANS", URI.create("http://127.0.0.1:18081"), SERVICE_KEY,
                SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, null, 5000, 2, 120000, 100);
        try (var dedicated = SyncDedicatedDataSource.wrapExternal(ds);
             var orchestrator = new SyncGroupOrchestrator(
                     ds,
                     new DataSourceTransactionManager(ds),
                     dedicated,
                     props,
                     new SyncReconciler(),
                     inspector,
                     (src, res, gid, ctCb, uCb) -> {
                         if ("national-majors".equals(res)) {
                             jdbc.update(
                                     "INSERT dbo.dong_bo_luot(id, he_thong_nguon_id, tai_nguyen, the_he, chu_so_huu, export_id,"
                                             + " source_epoch, che_do, tu_version, den_version, as_of, trang_thai, so_ban_ghi, goi_id)"
                                             + " VALUES (?, ?, N'national-majors', 1, ?, ?, ?, 'full', NULL, 11, SYSUTCDATETIME(), 'RUNNING', 7, ?)",
                                     orphanRunId, src, UUID.randomUUID(), UUID.randomUUID(), epoch1, gid);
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

        // 3. Live running parent group ["units"] blocks concurrent CUSTOM ["staff"] with 409 SYNC_PARENT_NOT_READY!
        CountDownLatch unitsStarted = new CountDownLatch(1);
        CountDownLatch releaseUnits = new CountDownLatch(1);
        try (var dedicated = SyncDedicatedDataSource.wrapExternal(ds);
             var orchestrator = new SyncGroupOrchestrator(
                     ds,
                     new DataSourceTransactionManager(ds),
                     dedicated,
                     props,
                     new SyncReconciler(),
                     inspector,
                     (src, res, gid, ctCb, uCb) -> {
                         if ("units".equals(res)) {
                             unitsStarted.countDown();
                             try {
                                 releaseUnits.await(10, TimeUnit.SECONDS);
                             } catch (InterruptedException e) {
                                 Thread.currentThread().interrupt();
                             }
                         }
                         return new SyncGroupOrchestrator.ResourceExecutionResult(null, null, 1);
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
        DataSource ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        long sourceId = insertActiveSource(jdbc, "SYNC05-CLOSE-" + shortId());

        CountDownLatch inFlightStarted = new CountDownLatch(1);
        CountDownLatch holdInFlight = new CountDownLatch(1);
        var storedPayload = new AtomicReference<String>();
        var props = new SyncOrchestratorProperties(
                true, "SYNC05-CLOSE", URI.create("http://127.0.0.1:18081"), SERVICE_KEY,
                SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, null, 5000, 1, 120000, 100);
        try (var dedicated = SyncDedicatedDataSource.wrapExternal(ds)) {
            var orchestrator = new SyncGroupOrchestrator(
                    ds,
                    new DataSourceTransactionManager(ds),
                    dedicated,
                    props,
                    new SyncReconciler(),
                    new SyncReadinessInspector(),
                    (src, res, gid, ctCb, uCb) -> {
                        inFlightStarted.countDown();
                        try {
                            holdInFlight.await(15, TimeUnit.SECONDS);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException("Sync interrupted", e);
                        }
                        return new SyncGroupOrchestrator.ResourceExecutionResult(null, null, 1);
                    });

            var hook = new SyncGroupOrchestrator.DispatchReceiptHook<String>() {
                @Override
                public Optional<String> lookup(Connection txConn) {
                    return Optional.ofNullable(storedPayload.get());
                }

                @Override
                public String storeCompleted(Connection txConn, SyncGroupOrchestrator.GroupDetail detail) {
                    String token = "RECEIPT:" + detail.groupId();
                    storedPayload.set(token);
                    return token;
                }
            };

            // 1. Concurrent duplicate Idempotency-Key -> exactly 1 creates group, the other replays 202 (NEVER 409/503)!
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

            // 2. While maxConcurrentGroups=1 is saturated: non-overlapping dispatch fails 503 with 0 new rows,
            //    yet replaying cmd1's receipt STILL succeeds!
            assertThatThrownBy(() -> orchestrator.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    sourceId, SyncResourceRegistry.Scope.CUSTOM, List.of("localities"),
                    "Vượt trần maxConcurrentGroups phải bị chặn 503", null, null, null)))
                    .isInstanceOf(SyncErrors.SyncException.class)
                    .satisfies(ex -> assertThat(((SyncErrors.SyncException) ex).httpStatus()).isEqualTo(503));
            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM dbo.dong_bo_goi WHERE he_thong_nguon_id = ?", Integer.class, sourceId))
                    .isEqualTo(1);
            assertThat(orchestrator.dispatchWithReceipt(cmd1, hook).replayed()).isTrue();

            // 3. Graceful close() while worker is in-flight -> group finishes INTERRUPTED, 0 RUNNING/PENDING items,
            //    retryable=true, and subsequent dispatch() throws 503 immediately with 0 new rows!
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
        DataSource ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        long sourceId = insertActiveSource(jdbc, "SYNC05-HIKARI-" + shortId());
        String port = SyncTargetTestDatabase.resolvePort(System.getProperty("sync.sql.port"), System.getenv("P00_SQL_PORT"));
        String baseJdbcUrl = "jdbc:sqlserver://localhost:" + port
                + ";databaseName=" + SyncTargetTestDatabase.DATABASE_NAME
                + ";integratedSecurity=true;encrypt=true;trustServerCertificate=true;";

        try (var ownedPool = SyncDedicatedDataSource.createOwnedPool(baseJdbcUrl, null, null, 2, 120000)) {
            DataSource poolDs = ownedPool.dataSource();
            var store = new DurableSyncStore(poolDs, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 200);
            var unitGuard = new UnitSyncGuard(poolDs, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 200);

            for (int i = 0; i < 3; i++) {
                UUID gid = UUID.randomUUID();
                try (var gLease = SyncLockProtocol.acquireGroupLease(
                        poolDs, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, sourceId, gid, UUID.randomUUID());
                     var ctLease = store.acquireInGroup(sourceId, "ethnicities");
                     var uHandle = unitGuard.acquireInGroup(sourceId)) {
                    assertThat(ctLease.generation).isPositive();
                    assertThat(uHandle.connection().isClosed()).isFalse();
                }
                try (Connection probe = ds.getConnection()) {
                    assertThat(SyncLockProtocol.isSessionLockAlive(probe, SyncLockProtocol.groupLock(sourceId, gid))).isFalse();
                    assertThat(SyncLockProtocol.isSessionLockAlive(probe, SyncLockProtocol.ct26Lock(sourceId, "ethnicities"))).isFalse();
                    assertThat(SyncLockProtocol.isSessionLockAlive(probe, SyncLockProtocol.unitsLock(sourceId))).isFalse();
                }
            }

            try (Connection reader = ds.getConnection()) {
                reader.setAutoCommit(false);
                assertThat(SyncLockProtocol.tryAcquireReadGateShared(reader, sourceId)).isTrue();
                assertThatThrownBy(() -> store.acquire(sourceId, "ethnicities"))
                        .isInstanceOf(SyncErrors.SyncException.class)
                        .satisfies(ex -> assertThat(((SyncErrors.SyncException) ex).errorCode()).isEqualTo("SYNC_READER_BUSY"));
                assertThatThrownBy(() -> unitGuard.acquire(sourceId))
                        .isInstanceOf(SyncErrors.SyncException.class)
                        .satisfies(ex -> assertThat(((SyncErrors.SyncException) ex).errorCode()).isEqualTo("SYNC_READER_BUSY"));
                reader.commit();
            }
            try (Connection probe = ds.getConnection()) {
                assertThat(SyncLockProtocol.isSessionLockAlive(probe, SyncLockProtocol.ct26Lock(sourceId, "ethnicities"))).isFalse();
                assertThat(SyncLockProtocol.isSessionLockAlive(probe, SyncLockProtocol.unitsLock(sourceId))).isFalse();
            }
            try (var ctLease = store.acquire(sourceId, "ethnicities");
                 var uHandle = unitGuard.acquire(sourceId)) {
                assertThat(ctLease.generation).isPositive();
                assertThat(uHandle.connection().isClosed()).isFalse();
            }
        }
    }

    @Test
    void unitsPreRunFailureSurfacesInInspectorAndClearsAfterSuccess() throws Exception {
        DataSource ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        long sourceId = insertActiveSource(jdbc, "SYNC05-UPRERUN-" + shortId());
        var inspector = new SyncReadinessInspector();
        var props = new SyncOrchestratorProperties(
                true, "SYNC05-UPRERUN", URI.create("http://127.0.0.1:18081"), SERVICE_KEY,
                SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, null, 5000, 2, 120000, 100);

        // 1. Units fails BEFORE UnitSyncRepository.startRun() (dot_dong_bo_id IS NULL) -> MUST surface in inspectResources!
        try (var dedicated = SyncDedicatedDataSource.wrapExternal(ds);
             var orchestrator = new SyncGroupOrchestrator(
                     ds,
                     new DataSourceTransactionManager(ds),
                     dedicated,
                     props,
                     new SyncReconciler(),
                     inspector,
                     (src, res, gid, ctCb, uCb) -> {
                         throw SyncErrors.sourceNotOpen("Nguồn Đào tạo chưa mở.");
                     })) {
            var created = orchestrator.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    sourceId, SyncResourceRegistry.Scope.CUSTOM, List.of("units"),
                    "Kiểm tra lỗi trước lượt của units", null, null, null));
            var done = awaitTerminalGroup(orchestrator, created.groupId(), Duration.ofSeconds(10));
            assertThat(done.status()).isEqualTo("FAILED");
            assertThat(done.items().getFirst().unitRunId()).isNull();

            try (Connection c = ds.getConnection()) {
                var snap = inspector.inspectResources(c, sourceId, List.of("units"), true).get("units");
                assertThat(snap.status()).isNotEqualTo(SyncErrors.ResourceStatus.UNINITIALIZED);
                assertThat(snap.lastErrorCode()).isEqualTo("SYNC_SOURCE_NOT_OPEN");
                assertThat(snap.lastErrorGroupId()).isEqualTo(created.groupId());
            }

            // 2. Subsequent newer units success clears the older pre-run error -> status becomes READY!
            Thread.sleep(30);
            UUID epoch = UUID.randomUUID();
            jdbc.update(
                    "INSERT dbo.dot_dong_bo(he_thong_nguon_id, loai_doi_tuong, che_do_dong_bo, con_tro_sau, trang_thai, thoi_diem_ket_thuc)"
                            + " VALUES (?, N'units', N'full', ?, N'success', TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00'))",
                    sourceId, epoch + ":5");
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
        DataSource ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        long sourceId = insertActiveSource(jdbc, "SYNC05-QUEUE-" + shortId());

        CountDownLatch group1Running = new CountDownLatch(1);
        CountDownLatch holdGroup1 = new CountDownLatch(1);
        var props = new SyncOrchestratorProperties(
                true, "SYNC05-QUEUE", URI.create("http://127.0.0.1:18081"), SERVICE_KEY,
                SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, null, 5000, 2, 120000, 100);
        // Deterministic 1-thread executor with maxConcurrentGroups=2 forces Group 2 to sit in workQueue!
        ExecutorService singleWorker = Executors.newSingleThreadExecutor();
        try (var dedicated = SyncDedicatedDataSource.wrapExternal(ds)) {
            var orchestrator = new SyncGroupOrchestrator(
                    ds,
                    new DataSourceTransactionManager(ds),
                    dedicated,
                    props,
                    new SyncReconciler(),
                    new SyncReadinessInspector(),
                    (src, res, gid, ctCb, uCb) -> {
                        if ("ethnicities".equals(res)) {
                            group1Running.countDown();
                            try {
                                holdGroup1.await(15, TimeUnit.SECONDS);
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                                throw new IllegalStateException("Sync interrupted", e);
                            }
                        }
                        return new SyncGroupOrchestrator.ResourceExecutionResult(null, null, 1);
                    },
                    singleWorker);

            var g1 = orchestrator.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    sourceId, SyncResourceRegistry.Scope.CUSTOM, List.of("ethnicities"),
                    "Giữ worker duy nhất bận để nhóm 2 nằm trong queue", null, null, null));
            assertThat(group1Running.await(5, TimeUnit.SECONDS)).isTrue();

            var g2 = orchestrator.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    sourceId, SyncResourceRegistry.Scope.CUSTOM, List.of("nationalities"),
                    "Nhóm 2 nằm trong queue trước khi close()", null, null, null));

            // close() drains workQueue via shutdownNow() -> MUST finalize BOTH Group 1 and queued Group 2 as INTERRUPTED
            // AND release Group 2's Session applock!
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
        DataSource ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        long sourceId = insertActiveSource(jdbc, "SYNC05-RETRYEP-" + shortId());
        UUID epoch1 = UUID.randomUUID();
        UUID epoch2 = UUID.randomUUID();

        // Seed clean checkpoints for plans (E1), national-majors (E2 -> diverged!), internal-majors (E1)
        jdbc.update(
                "INSERT dbo.dong_bo_trang_thai(he_thong_nguon_id, tai_nguyen, source_epoch, ct_version, dang_ghi_do, thoi_diem_thanh_cong_cuoi)"
                        + " VALUES (?, N'plans', ?, 10, 0, SYSUTCDATETIME()),"
                        + " (?, N'national-majors', ?, 10, 0, SYSUTCDATETIME()),"
                        + " (?, N'internal-majors', ?, 10, 0, SYSUTCDATETIME())",
                sourceId, epoch1, sourceId, epoch2, sourceId, epoch1);

        // Create an original PARTIAL group containing plans (SUCCESS), national-majors (SUCCESS),
        // internal-majors (SUCCESS), programs (FAILED)
        UUID origGroupId = UUID.randomUUID();
        jdbc.update(
                """
                INSERT dbo.dong_bo_goi(
                    id, he_thong_nguon_id, pham_vi, tai_nguyen_yeu_cau_json, trang_thai, chu_so_huu,
                    tong_so_muc, so_muc_thanh_cong, so_muc_that_bai, thoi_diem_ket_thuc)
                VALUES (?, ?, N'CUSTOM', N'["plans","national-majors","internal-majors","programs"]', N'PARTIAL', ?, 4, 3, 1, SYSUTCDATETIME())
                """,
                origGroupId, sourceId, UUID.randomUUID());
        jdbc.update(
                """
                INSERT dbo.dong_bo_goi_muc(goi_id, tai_nguyen, thu_tu, trang_thai, thoi_diem_ket_thuc)
                VALUES (?, N'plans', 1, N'SUCCESS', SYSUTCDATETIME()),
                       (?, N'national-majors', 2, N'SUCCESS', SYSUTCDATETIME()),
                       (?, N'internal-majors', 3, N'SUCCESS', SYSUTCDATETIME()),
                       (?, N'programs', 4, N'FAILED', SYSUTCDATETIME())
                """,
                origGroupId, origGroupId, origGroupId, origGroupId);

        var props = new SyncOrchestratorProperties(
                true, "SYNC05-RETRYEP", URI.create("http://127.0.0.1:18081"), SERVICE_KEY,
                SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, null, 5000, 2, 120000, 100);
        try (var dedicated = SyncDedicatedDataSource.wrapExternal(ds);
             var orchestrator = new SyncGroupOrchestrator(
                     ds,
                     new DataSourceTransactionManager(ds),
                     dedicated,
                     props,
                     new SyncReconciler(),
                     new SyncReadinessInspector(),
                     (src, res, gid, ctCb, uCb) -> new SyncGroupOrchestrator.ResourceExecutionResult(null, null, 1))) {
            var retried = orchestrator.retryGroup(new SyncGroupOrchestrator.RetryCommand(
                    sourceId, origGroupId, "Kéo lại toàn bộ cha trong nhóm khi lệch source_epoch", null, null, null));
            assertThat(retried.items().stream().map(SyncGroupOrchestrator.GroupItemView::resource).toList())
                    .containsExactly("plans", "national-majors", "internal-majors", "programs");
            assertThat(awaitTerminalGroup(orchestrator, retried.groupId(), Duration.ofSeconds(10)).status())
                    .isEqualTo("SUCCESS");
        }
    }

    static SyncGroupOrchestrator.GroupDetail awaitTerminalGroup(
            SyncGroupOrchestrator orchestrator, UUID groupId, Duration timeout) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            var detail = orchestrator.getGroupDetail(groupId);
            if (!"RUNNING".equals(detail.status())) {
                return detail;
            }
            Thread.sleep(40);
        }
        throw new AssertionError("Timed out waiting for sync group " + groupId + " to reach terminal status");
    }

    static long insertActiveSource(JdbcTemplate jdbc, String code) {
        return jdbc.queryForObject(
                """
                SET NOCOUNT ON;
                INSERT dbo.he_thong_ngoai(ma, ten, loai_he_thong, che_do_ket_noi, dang_hoat_dong)
                VALUES (?, N'SYNC-05 Synthetic Source', N'SIS', N'API', 1);
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """,
                Long.class, code);
    }

    static long insertUser(JdbcTemplate jdbc, String email) {
        return jdbc.queryForObject(
                """
                SET NOCOUNT ON;
                INSERT dbo.nguoi_dung(ho_ten, dia_chi_email, dang_hoat_dong, authz_version)
                VALUES (N'SYNC-05 Operator', ?, 1, 1);
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """,
                Long.class, email);
    }

    static SyncOrchestratorProperties testProperties(HttpServer server, String sourceCode, int readGateTimeoutMs) {
        return new SyncOrchestratorProperties(
                true,
                sourceCode,
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                SERVICE_KEY,
                SyncTargetTestDatabase.DATABASE_NAME,
                INSTANCE,
                null,
                readGateTimeoutMs,
                2,
                120000,
                100);
    }

    static CtHttpClient fastCtClient(URI baseUrl, String resource, int limit) {
        return new CtHttpClient(baseUrl, resource, SERVICE_KEY, limit) {
            @Override
            protected void pause(int attempt) {
                // Fast deterministic retry in IT
            }

            @Override
            protected void pauseComplete(int attempt) {
                // Fast deterministic retry in IT
            }
        };
    }

    static SisUnitsClient fastUnitsClient(URI baseUrl, int limit) {
        return new SisUnitsClient(baseUrl, SERVICE_KEY, limit);
    }

    static String unitsPage(UUID epoch, long toVersion, String nextCursor, ObjectNode... items) {
        return unitsPage(epoch, UUID.randomUUID(), toVersion, nextCursor, items);
    }

    static String unitsPage(UUID epoch, UUID exportId, long toVersion, String nextCursor, ObjectNode... items) {
        ObjectNode root = JSON.createObjectNode()
                .put("mode", "full")
                .put("source_epoch", epoch.toString())
                .put("export_id", exportId.toString())
                .put("to_version", Long.toString(toVersion))
                .put("as_of", "2026-12-12T00:00:00Z");
        root.putNull("from_version");
        if (nextCursor == null) {
            root.putNull("next_cursor");
        } else {
            root.put("next_cursor", nextCursor);
        }
        ArrayNode arr = root.putArray("items");
        for (ObjectNode item : items) {
            arr.add(item);
        }
        return root.toString();
    }

    static ObjectNode unitItem(String sourceId, String code, String name) {
        ObjectNode row = JSON.createObjectNode()
                .put("source_id", sourceId)
                .put("operation", "upsert");
        row.putNull("change_version");
        ObjectNode data = JSON.createObjectNode()
                .put("unit_code", code)
                .put("unit_name", name)
                .put("is_active", true)
                .put("updated_at", "2026-12-12T00:00:00Z");
        data.putNull("department_code");
        data.putNull("archive_status");
        data.putNull("unit_classification");
        row.set("data", data);
        return row;
    }

    static String ctPage(UUID epoch, long toVersion, String nextCursor, ObjectNode... items) {
        return ctPage(epoch, UUID.randomUUID(), toVersion, nextCursor, items);
    }

    static String ctPage(UUID epoch, UUID exportId, long toVersion, String nextCursor, ObjectNode... items) {
        ObjectNode root = JSON.createObjectNode()
                .put("mode", "full")
                .put("source_epoch", epoch.toString())
                .put("export_id", exportId.toString())
                .put("to_version", Long.toString(toVersion))
                .put("as_of", "2026-12-12T00:00:00Z");
        root.putNull("from_version");
        if (nextCursor == null) {
            root.putNull("next_cursor");
        } else {
            root.put("next_cursor", nextCursor);
        }
        ArrayNode arr = root.putArray("items");
        for (ObjectNode item : items) {
            arr.add(item);
        }
        return root.toString();
    }

    static String ctIncrementalPage(UUID epoch, long fromVersion, long toVersion, String nextCursor, ObjectNode... items) {
        ObjectNode root = JSON.createObjectNode()
                .put("mode", "incremental")
                .put("source_epoch", epoch.toString())
                .put("export_id", UUID.randomUUID().toString())
                .put("from_version", Long.toString(fromVersion))
                .put("to_version", Long.toString(toVersion))
                .put("as_of", "2026-12-12T00:00:00Z");
        if (nextCursor == null) {
            root.putNull("next_cursor");
        } else {
            root.put("next_cursor", nextCursor);
        }
        ArrayNode arr = root.putArray("items");
        for (ObjectNode item : items) {
            arr.add(item);
        }
        return root.toString();
    }

    static ObjectNode ctItem(String sourceId, Map<String, String> fields) {
        ObjectNode row = JSON.createObjectNode()
                .put("source_id", sourceId)
                .put("operation", "upsert");
        row.putNull("change_version");
        ObjectNode data = JSON.createObjectNode();
        fields.forEach((k, v) -> {
            if (v == null) {
                data.putNull(k);
            } else {
                data.put(k, v);
            }
        });
        row.set("data", data);
        return row;
    }

    static Map<String, String> planData(String code, String name, String academicYear) {
        var m = new LinkedHashMap<String, String>();
        m.put("code", code);
        m.put("name", name);
        m.put("source_day", null);
        m.put("source_first_week", null);
        m.put("weeks", null);
        m.put("source_start_day", null);
        m.put("major_code_source", null);
        m.put("academic_year_source", academicYear);
        return m;
    }

    static Map<String, String> nationalMajorData(String code, String name) {
        var m = new LinkedHashMap<String, String>();
        m.put("code", code);
        m.put("name", name);
        m.put("education_level", null);
        return m;
    }

    static Map<String, String> internalMajorData(String code, String name, String nationalMajorSourceId) {
        var m = new LinkedHashMap<String, String>();
        m.put("code", code);
        m.put("name", name);
        m.put("national_major_source_id", nationalMajorSourceId);
        m.put("education_level", null);
        m.put("major_group", null);
        m.put("cancellation_status", null);
        m.put("classification_symbol", null);
        return m;
    }

    static Map<String, String> staffData(String code, String unitSourceId, String fullName) {
        var m = new LinkedHashMap<String, String>();
        m.put("staff_code", code);
        m.put("unit_source_id", unitSourceId);
        m.put("full_name", fullName);
        m.put("position_code", "CV1209");
        m.put("email", "staff." + code.toLowerCase() + "@dut.udn.vn");
        m.put("retirement_status", null);
        m.put("expiry_status", null);
        m.put("unit_affiliation_code", null);
        m.put("department_code", null);
        return m;
    }

    static Map<String, String> programData(String code, String planId, String natId, String intId) {
        var m = new LinkedHashMap<String, String>();
        m.put("code", code);
        m.put("name", "CTĐT " + code);
        m.put("internal_major_source_id", intId);
        m.put("national_major_source_id", natId);
        m.put("education_level", null);
        m.put("credits", null);
        m.put("semester_count", null);
        m.put("teaching_language", null);
        m.put("source_start", null);
        m.put("source_end", null);
        m.put("start_plan_source_id", planId);
        m.put("end_plan_source_id", null);
        m.put("classification_symbol", null);
        m.put("usage_flag_source", null);
        m.put("education_level_code", null);
        m.put("new_name", null);
        m.put("curriculum_type", null);
        return m;
    }

    static boolean handleCompleteIfPost(HttpExchange exchange) throws IOException {
        if ("POST".equals(exchange.getRequestMethod()) && exchange.getRequestURI().getPath().endsWith("/complete")) {
            sendJson(exchange, 200, "{\"export_id\":\"" + UUID.randomUUID() + "\",\"status\":\"completed\",\"released\":true}");
            return true;
        }
        return false;
    }

    static String problemJson(int status, String code, String instance) {
        return JSON.createObjectNode()
                .put("type", "urn:problem:sis:" + code.toLowerCase().replace('_', '-'))
                .put("title", code)
                .put("status", status)
                .put("detail", code)
                .put("instance", instance)
                .put("code", code)
                .put("traceId", UUID.randomUUID().toString())
                .toString();
    }

    static void sendProblem(HttpExchange exchange, int status, String code) throws IOException {
        byte[] bytes = problemJson(status, code, exchange.getRequestURI().getPath()).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/problem+json");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    static void sendJson(HttpExchange exchange, int status, String jsonBody) throws IOException {
        byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    static String shortId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }

    private static void assertHibernateValidate(DataSource ds) {
        var factoryBean = new LocalContainerEntityManagerFactoryBean();
        factoryBean.setDataSource(ds);
        factoryBean.setPackagesToScan("pbl6.ctsv");
        factoryBean.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factoryBean.setJpaPropertyMap(Map.of(
                "hibernate.hbm2ddl.auto", "validate",
                "hibernate.hbm2ddl.jdbc_metadata_extraction_strategy", "individually"));
        factoryBean.afterPropertiesSet();
        try {
            assertThat(factoryBean.getObject()).isNotNull();
        } finally {
            factoryBean.destroy();
        }
    }
}
