package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.lang.management.ManagementFactory;
import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import pbl6.ctsv.foundation.sync.SisProviderHarness.ProviderProcess;
import pbl6.ctsv.foundation.sync.SisProviderHarness.SyntheticFixture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.INSTANCE;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.JSON;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.assertTimestampsEqual;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.awaitTerminalGroup;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.backdateSyncTimestamps;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.insertActiveSource;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.localId;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.readSyncTimestamp;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.scalar;

/**
 * Consolidated two-backend real HTTP + SQL Server ITs (real Daotao child process on sis_sync_test
 * + CTSV sync orchestrator/store on ctsv_sync_test):
 * - HTTP security/query/body contract across all 27 endpoints
 * - Sequential ALL (27) + CUSTOM full/incremental runs without restarting Provider or waiting for TTL (SYNC-10.1 §7.4.1)
 * - End-to-end 25-direct-resource + full-pair tuition full/delta/delete/replay mapping & presence
 * - Bounded 1,000-row export measurement
 * - Real CT retention FULL_SYNC_REQUIRED recovery, final rollback safety, and unchanged-row thoi_diem_dong_bo
 *   preservation for MGHP STALE avoidance (SYNC-10.1 §7.4.3)
 * - Epoch reset, cursor expiry, 2-slot quota enforcement, and missing-CT fail-closed readiness
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class SyncTwoBackendHttpIT {

    private static final String ROOM_USAGE = "room-usage";
    private static final String ROOM_USAGE_PATH = "/api/dao-tao/lich-su-dung-phong";
    private static final String STUDENTS = "students";
    private static final String STUDENTS_PATH = SyncResourceRegistry.entry(STUDENTS).sourceUrl();

    private final List<Map<String, Object>> timeline = new ArrayList<>();
    private final List<Map<String, Object>> acceptanceEvidence = new ArrayList<>();
    private DataSource ds;
    private JdbcTemplate jdbc;
    private DurableSyncStore store;
    private ProviderProcess provider;
    private long source;
    private long roomUsageSource;
    private long roomUsageBaseline;

    static Stream<JsonNode> ct26ContractEntries() throws Exception {
        var rows = new ArrayList<JsonNode>();
        try (var in = SyncTwoBackendHttpIT.class.getResourceAsStream("/contracts/ct26-resources.json")) {
            for (var row : JSON.readTree(in)) {
                rows.add(row);
            }
        }
        return rows.stream();
    }

    static Stream<String> catalogResources() {
        return SyncResourceRegistry.all().stream().filter(e -> !e.spec().aggregationInput())
                .map(SyncResourceRegistry.Entry::resource);
    }

    @BeforeAll
    void startTwoBackends() throws Exception {
        SyncTargetTestDatabase.resetAndMigrate(null);
        ds = SyncTargetTestDatabase.dataSource();
        jdbc = new JdbcTemplate(ds);
        store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE);
        cleanupPerfRows();
        SyntheticFixture.seed();
        source = insertActiveSource(jdbc, "SYNTHETIC");
        roomUsageSource = insertActiveSource(jdbc, "SYNTHETIC-PERF");
        provider = new ProviderProcess(2);
        provider.start();
    }

    @AfterAll
    void stopProviderAndRestoreRetention() throws Exception {
        try {
            if (provider != null) {
                provider.close();
            }
        } finally {
            try {
                cleanupPerfRows();
            } finally {
                sourceSql("ALTER DATABASE [sis_sync_test] SET CHANGE_TRACKING(CHANGE_RETENTION=90 DAYS,AUTO_CLEANUP=ON)");
            }
        }
    }

    // ---- 1. HTTP security, query bounds, and body rejection across all 27 endpoints ----

    @Order(1)
    @ParameterizedTest(name = "{index}: HTTP security/query/body contract")
    @MethodSource("ct26ContractEntries")
    void eachResourceEnforcesSecurityBoundsAndRejectsInvalidQueryOrBody(JsonNode resource) throws Exception {
        String path = resource.path("url").asText();
        int max = resource.path("profile").path("maxLimit").asInt();
        try (var http = HttpClient.newHttpClient()) {
            callProblem(http, path, "", null, false, 401, "INVALID_SERVICE_KEY");
            callProblem(http, path, "", "wrong-test-only-key", false, 401, "INVALID_SERVICE_KEY");
            callProblem(http, path, "", provider.denied, false, 403, "SERVICE_FORBIDDEN");
            for (var query : List.of(
                    "?limit=0", "?limit=-1", "?limit=1.5", "?limit=" + (max + 1),
                    "?limit=abc", "?limit=", "?unknown=1", "?limit=1&limit=2",
                    "?cursor=x&limit=1", "?since_version=0", "?source_epoch=" + provider.epoch)) {
                callProblem(http, path, query, provider.key, false, 400, "INVALID_REQUEST");
            }
            callProblem(http, path, "", provider.key, true, 400, "INVALID_REQUEST");
        }
    }

    // ---- 2. SYNC-10.1 §7.4.1: Sequential ALL (27) + CUSTOM full/incremental without restart or TTL wait ----

    @Test
    @Order(2)
    void sequentialAllAndCustomFullAndIncrementalGroupsWithoutRestartOrTtlWait() throws Exception {
        long initialPid = provider.process.pid();

        // Group 1: ALL (27 resources, full bootstrap) under maxSlots=2; inactive unit 1100002 must link cleanly.
        UUID fullAllGroup = dispatchAndVerifyAll(SyncResourceRegistry.Scope.ALL, null, "ALL full bootstrap");
        assertThat(scalar(ds, "SELECT COUNT(DISTINCT tai_nguyen) FROM dbo.dong_bo_luot WHERE goi_id='"
                + fullAllGroup + "' AND che_do='full' AND so_ban_ghi>0 AND tai_nguyen NOT IN(N'tuition-paid-lines',N'tuition-due-lines')")).isEqualTo(25);
        assertThat(scalar(ds, "SELECT COUNT(*) FROM dbo.dong_bo_luot WHERE goi_id='" + fullAllGroup
                + "' AND trang_thai='SUCCESS'")).isEqualTo(27);
        for (String resource : List.of("units", "programs", "classes", "students")) {
            var row = SyntheticFixture.resource(resource).path("rows").get(1);
            if ("units".equals(resource)) {
                assertThat(row.path("ID").asLong()).isEqualTo(1100002L);
                assertThat(row.path("dang_hoat_dong").asInt(1)).isZero();
            } else {
                assertThat(row.path("KhoaQLID").asLong()).isEqualTo(1100002L);
            }
            assertMapped(SyncResourceRegistry.spec(resource), row);
        }

        // Group 2: CUSTOM full bootstrap with limit=1 (3 pages per resource across 3 resources) under maxSlots=2.
        // Without real POST /exports/{exportId}/complete slot release via CtSyncService -> CtHttpClient, resource #3
        // would hit HTTP 503 EXPORT_CAPACITY_EXCEEDED without restarting Provider or waiting for TTL.
        long customFullSource = insertActiveSource(jdbc, "SYNTHETIC-CUSTOM-FULL");
        var customFullProps = new SyncOrchestratorProperties(true, "SYNTHETIC-CUSTOM-FULL", provider.uri, provider.key,
                SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, null, 5000, 1, 120000);
        try (var customWorker = new SyncGroupOrchestrator(ds, new DataSourceTransactionManager(ds),
                SyncDedicatedDataSource.wrapExternal(ds), customFullProps, new SyncReconciler(),
                new SyncReadinessInspector(), (src, res, gid, onRunStarted) -> {
                    var entry = SyncResourceRegistry.entry(res);
                    try (var client = new CtHttpClient(provider.uri, res, provider.key, 1)) {
                        var out = new CtSyncService(store, client, new JdbcFoundationTarget(res), src, 1, entry.maxRows())
                                .syncInGroup(gid, onRunStarted);
                        return new SyncGroupOrchestrator.ResourceExecutionResult(out.run(), out.processed());
                    }
                })) {
            var customFullGroup = customWorker.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    customFullSource, SyncResourceRegistry.Scope.CUSTOM,
                    List.of("ethnicities", "nationalities", "localities"),
                    "CUSTOM multi-page full bootstrap under 2-slot quota", null, null, null));
            var customFullResult = awaitTerminalGroup(customWorker, customFullGroup.groupId(), Duration.ofSeconds(60));
            assertThat(customFullResult.status()).isEqualTo("SUCCESS");
            assertThat(customFullResult.items()).hasSize(3).allMatch(i -> i.runId() != null);
            assertThat(scalar(ds, "SELECT COUNT(*) FROM dbo.dong_bo_luot WHERE goi_id='"
                    + customFullGroup.groupId() + "' AND che_do='full' AND so_ban_ghi>=3 AND trang_thai='SUCCESS'"))
                    .isEqualTo(3);
            assertThat(countActiveSpoolFiles(provider.spool))
                    .as("All multi-page spool files must be released via POST /exports/{exportId}/complete")
                    .isZero();
        }

        // Backdate a synced student row, then run CUSTOM incremental with 0 source changes -> thoi_diem_dong_bo preserved.
        long studentLocal = localId(jdbc, "sinh_vien", source, "1101002");
        OffsetDateTime studentSentinel = backdateSyncTimestamps(jdbc, "sinh_vien", studentLocal);
        UUID noopCustomGroup = dispatchAndVerifyAll(
                SyncResourceRegistry.Scope.CUSTOM, List.of("units", "ethnicities", "students"), "CUSTOM no-op incremental");
        assertThat(scalar(ds, "SELECT COUNT(*) FROM dbo.dong_bo_luot WHERE goi_id='"
                + noopCustomGroup + "' AND che_do='incremental' AND trang_thai='SUCCESS'")).isEqualTo(3);
        assertTimestampsEqual(jdbc, "sinh_vien", studentLocal, studentSentinel);

        // Mutate one ethnicity row on sis_sync_test and immediately run CUSTOM incremental (same Provider PID, no TTL wait).
        sourceSql("UPDATE dbo.DanToc SET TenDanToc=N'SYNC10-CUSTOM-UPDATED' WHERE DanTocID=1100101");
        UUID deltaCustomGroup = dispatchAndVerifyAll(
                SyncResourceRegistry.Scope.CUSTOM, List.of("ethnicities"), "CUSTOM delta incremental");
        assertThat(scalar(ds, "SELECT COUNT(*) FROM dbo.dong_bo_luot WHERE goi_id='"
                + deltaCustomGroup + "' AND che_do='incremental' AND so_ban_ghi>=1")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT ten FROM dbo.dan_toc WHERE he_thong_nguon_id=? AND ma_dinh_danh_ben_ngoai='1100101'",
                String.class, source)).isEqualTo("SYNC10-CUSTOM-UPDATED");
        // Restore fixture row 0 name before @Order(3) per-resource verification.
        SyntheticFixture.write(SyntheticFixture.resource("ethnicities"),
                SyntheticFixture.resource("ethnicities").path("rows").get(0));

        // Immediately run a second ALL (27 resources, incremental) — still same Provider PID, maxSlots=2 never exhausted!
        UUID incrementalAllGroup = dispatchAndVerifyAll(SyncResourceRegistry.Scope.ALL, null, "ALL incremental follow-up");
        assertThat(scalar(ds, "SELECT COUNT(DISTINCT tai_nguyen) FROM dbo.dong_bo_luot WHERE goi_id='"
                + incrementalAllGroup + "' AND che_do='incremental' AND trang_thai='SUCCESS'")).isEqualTo(25);
        assertThat(provider.process.pid()).as("Provider must never restart across sequential ALL/CUSTOM runs")
                .isEqualTo(initialPid);
    }

    // ---- 3. Per-resource end-to-end full/delta/delete/replay mapping across all 25 direct resources ----

    @Order(3)
    @ParameterizedTest(name = "{0}: full/delta/delete/replay SQL mapping")
    @MethodSource("catalogResources")
    void productionSliceEndToEndForAll25DirectResources(String resource) throws Exception {
        long started = System.nanoTime();
        var spec = SyncResourceRegistry.spec(resource);
        var fixture = SyntheticFixture.resource(resource);
        String pk = fixture.path("key").asText();
        var target = new JdbcFoundationTarget(resource);
        var rows = fixture.path("rows");
        long first = rows.get(0).path(pk).asLong();
        long probe = rows.get(3).path(pk).asLong();

        long fullU;
        long fullRows = 0;
        int pages = 0;
        var changed = changedRow(spec, rows);
        try (var client = new CtHttpClient(provider.uri, resource, provider.key, 1);
             var lease = store.acquire(source, resource)) {
            lease.beforeHttp();
            var page = client.full();
            UUID exportId = UUID.fromString(page.path("export_id").asText());
            fullU = CtSchema.number(page.path("to_version"));
            UUID run = store.beginRun(lease, page);
            String used = null;
            // Write after snapshot starts: must stay outside this full export and arrive in the next CT delta.
            SyntheticFixture.write(fixture, changed);
            SyntheticFixture.write(fixture, rows.get(3));
            while (true) {
                pages++;
                fullRows += page.path("items").size();
                var result = store.page(lease, run, pages, used, page, target);
                if (result.complete()) {
                    break;
                }
                used = page.path("next_cursor").asText();
                lease.beforeHttp();
                page = client.next(used);
            }
            client.completeBestEffort(exportId, provider.epoch);
            assertThat(pages).isGreaterThanOrEqualTo(3);
            assertThat(store.checkpoint(lease).version()).isEqualTo(fullU);
        }
        for (int i = 0; i < 3; i++) {
            assertMapped(spec, rows.get(i));
        }
        long local = localId(jdbc, spec.target(), source, Long.toString(first));

        long deltaU;
        try (var client = new CtHttpClient(provider.uri, resource, provider.key, 2)) {
            var result = new CtSyncService(store, client, target, source, 2, 1_000_000).sync();
            deltaU = result.version();
            assertThat(deltaU).isGreaterThan(fullU);
        }
        assertThat(localId(jdbc, spec.target(), source, Long.toString(first))).isEqualTo(local).isNotEqualTo(first);
        assertMapped(spec, changed);
        long probeLocal = localId(jdbc, spec.target(), source, Long.toString(probe));
        assertThat(probeLocal).isNotEqualTo(probe);

        SyntheticFixture.deleteProbe(resource);
        long deleteU;
        try (var client = new CtHttpClient(provider.uri, resource, provider.key, 2)) {
            var result = new CtSyncService(store, client, target, source, 2, 1_000_000).sync();
            deleteU = result.version();
            assertThat(deleteU).isGreaterThan(deltaU);
            assertThat(scalar(ds, "SELECT COUNT(*) FROM dbo.[" + spec.target() + "] WHERE id=" + probeLocal
                    + " AND dang_hien_dien_nguon=0")).isEqualTo(1);
            var replay = new CtSyncService(store, client, target, source, 2, 1_000_000).sync();
            assertThat(replay.processed()).isZero();
        }
        if ("units".equals(resource)) {
            assertMapped(spec, changed);
            assertMapped(spec, rows.get(1));
        }
        timeline.add(new LinkedHashMap<>(Map.of(
                "resource", resource, "source", source, "fullRows", fullRows, "pages", pages,
                "fullU", fullU, "deltaU", deltaU, "deleteU", deleteU, "sourceId", first, "localId", local,
                "elapsedMs", Duration.ofNanos(System.nanoTime() - started).toMillis())));
        JSON.writerWithDefaultPrettyPrinter()
                .writeValue(ProviderProcess.OUT.resolve("resources-evidence.json").toFile(), timeline);
    }

    // ---- 4. Bounded 1,000-row export measurement ----

    @Test
    @Order(4)
    void measureActualThousandRowExportWithoutClaimingFullScaleCapacity() throws Exception {
        assertThat(timeline).hasSize(25);
        assertThat(SisProviderHarness.providerScalar("SELECT COUNT(*) FROM sys.change_tracking_tables")).isEqualTo(27);
        sourceSql("""
                SET IDENTITY_INSERT dbo.LichSuDungPhong ON;
                WITH n AS (
                    SELECT TOP(1000) ROW_NUMBER() OVER (ORDER BY a.object_id, b.object_id) AS n
                    FROM sys.all_objects a CROSS JOIN sys.all_objects b
                )
                INSERT dbo.LichSuDungPhong(ID, MalopHP, Phong, Ngay)
                SELECT 1800000 + n, CONCAT('P02-PERF-', n), 'P02-UNRESOLVED', '2026-11-12'
                FROM n
                WHERE NOT EXISTS (SELECT 1 FROM dbo.LichSuDungPhong t WHERE t.ID = 1800000 + n);
                SET IDENTITY_INSERT dbo.LichSuDungPhong OFF;
                """);

        long start = System.nanoTime();
        long heapBefore = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
        var result = syncResource(store, ROOM_USAGE, roomUsageSource, 500);
        roomUsageBaseline = result.version();
        assertThat(result.processed()).isGreaterThanOrEqualTo(1000);
        assertThat(result.complete()).isTrue();
        long disk = 0;
        try (var files = Files.walk(provider.spool)) {
            for (var p : files.filter(Files::isRegularFile).toList()) {
                disk += Files.size(p);
            }
        }
        var cmd = new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "jcmd.exe").toString(),
                Long.toString(provider.process.pid()), "GC.heap_info")
                .redirectErrorStream(true).start();
        assertThat(cmd.waitFor(10, TimeUnit.SECONDS)).isTrue();
        String sourceHeap = new String(cmd.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(cmd.exitValue()).isZero();
        recordAcceptance("Measured bounded 1000-row profile", Map.of(
                "rows", result.processed(),
                "elapsedMs", Duration.ofNanos(System.nanoTime() - start).toMillis(),
                "consumerHeapBefore", heapBefore,
                "consumerHeapAfter", ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed(),
                "sourceHeap", sourceHeap,
                "privateSpoolBytes", disk,
                "sourceVersionStoreKB", SisProviderHarness.providerScalar(
                        "SELECT COALESCE((SELECT reserved_page_count*8 FROM sys.dm_tran_version_store_space_usage WHERE database_id=DB_ID()),0)")));
    }

    // ---- 5. Real CT retention FULL_SYNC_REQUIRED + final rollback + SYNC-10.1 §7.4.3 MGHP STALE preservation ----

    @Test
    @Order(5)
    void realRetentionRecoveryRollsBackFinalFailureAndPreservesUnchangedStudentTimestampsForMghp() throws Exception {
        assertThat(roomUsageBaseline).isPositive();

        // Prepare students baseline (row 1 unchanged, row 2 modified, row 3 deleted) on real production tables.
        var studentsSpec = SyntheticFixture.resource(STUDENTS);
        var studentRows = studentsSpec.path("rows");
        long unchangedSourceId = studentRows.get(1).path("ID").asLong();
        long changedSourceId = studentRows.get(2).path("ID").asLong();
        long deletedSourceId = studentRows.get(3).path("ID").asLong();
        SyntheticFixture.write(studentsSpec, studentRows.get(3));
        long studentsBaseline = syncResource(store, STUDENTS, source, 500).version();
        long unchangedSvId = localId(jdbc, "sinh_vien", source, Long.toString(unchangedSourceId));
        long changedSvId = localId(jdbc, "sinh_vien", source, Long.toString(changedSourceId));
        long deletedSvId = localId(jdbc, "sinh_vien", source, Long.toString(deletedSourceId));
        jdbc.update("UPDATE dbo.sinh_vien SET ten_ngan_hang = N'MGHP-KEEP-LOCAL' WHERE id = ?", unchangedSvId);
        OffsetDateTime unchangedSentinel = backdateSyncTimestamps(jdbc, "sinh_vien", unchangedSvId);
        OffsetDateTime changedSentinel = backdateSyncTimestamps(jdbc, "sinh_vien", changedSvId);
        OffsetDateTime deletedSentinel = backdateSyncTimestamps(jdbc, "sinh_vien", deletedSvId);

        provider.close();
        try {
            sourceSql("""
                    ALTER DATABASE [sis_sync_test] SET CHANGE_TRACKING(CHANGE_RETENTION=1 MINUTES, AUTO_CLEANUP=ON);
                    UPDATE dbo.LichSuDungPhong SET MalopHP='P02-PERF-UPDATED' WHERE ID=1800001;
                    DELETE dbo.LichSuDungPhong WHERE ID=1801000 AND MalopHP='P02-PERF-1000';
                    UPDATE dbo.HoSoSV SET HoTen=N'SYNTHETIC-3-RETENTION-CHANGED' WHERE ID=""" + changedSourceId + ";\n"
                    + "DELETE dbo.HoSoSV WHERE ID=" + deletedSourceId + ";");
            Thread.sleep(70_000);
            long deadline = System.nanoTime() + Duration.ofMinutes(4).toNanos();
            long roomMin = 0;
            long studentMin = 0;
            while (System.nanoTime() < deadline) {
                sourceSql("CHECKPOINT; EXEC sys.sp_flush_CT_internal_table_on_demand;");
                roomMin = SisProviderHarness.providerScalar("SELECT CHANGE_TRACKING_MIN_VALID_VERSION(OBJECT_ID('dbo.LichSuDungPhong'))");
                studentMin = SisProviderHarness.providerScalar("SELECT CHANGE_TRACKING_MIN_VALID_VERSION(OBJECT_ID('dbo.HoSoSV'))");
                if (roomMin > roomUsageBaseline && studentMin > studentsBaseline) {
                    break;
                }
                Thread.sleep(5_000);
            }
            assertThat(roomMin).isGreaterThan(roomUsageBaseline);
            assertThat(studentMin).isGreaterThan(studentsBaseline);

            provider.start();
            // Both resources genuinely hit 409 FULL_SYNC_REQUIRED without deleting checkpoints or forcing baseline.
            callRaw(ROOM_USAGE_PATH, "?since_version=" + roomUsageBaseline + "&source_epoch=" + provider.epoch, 409, "FULL_SYNC_REQUIRED");
            callRaw(STUDENTS_PATH, "?since_version=" + studentsBaseline + "&source_epoch=" + provider.epoch, 409, "FULL_SYNC_REQUIRED");

            // A. room-usage: final.afterCheckpoint fault rolls back without advancing checkpoint or marking absent; next sync recovers.
            var broken = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE) {
                @Override
                protected void fault(String point, Connection c) throws Exception {
                    if ("final.afterCheckpoint".equals(point)) {
                        c.close();
                        throw new SQLException("Injected pre-commit lost connection");
                    }
                }
            };
            assertThatThrownBy(() -> syncResource(broken, ROOM_USAGE, roomUsageSource, 500))
                    .isInstanceOf(IllegalStateException.class);
            try (var lease = store.acquire(roomUsageSource, ROOM_USAGE)) {
                assertThat(store.checkpoint(lease).version()).isEqualTo(roomUsageBaseline);
            }
            assertThat(scalar(ds, "SELECT dang_hien_dien_nguon FROM dbo.lich_su_dung_phong WHERE he_thong_nguon_id="
                    + roomUsageSource + " AND ma_dinh_danh_ben_ngoai=N'1801000'")).isEqualTo(1);
            provider.start();
            var recoveredRoom = syncResource(store, ROOM_USAGE, roomUsageSource, 500);
            assertThat(recoveredRoom.complete()).isTrue();
            assertThat(scalar(ds, "SELECT dang_hien_dien_nguon FROM dbo.lich_su_dung_phong WHERE he_thong_nguon_id="
                    + roomUsageSource + " AND ma_dinh_danh_ben_ngoai=N'1801000'")).isZero();

            // B. SYNC-10.1 §7.4.3 on students: automatic FULL_SYNC_REQUIRED recovery preserves PK, local column, and
            //    thoi_diem_dong_bo on unchanged student (no false MGHP STALE), while real change & delete DO advance timestamp!
            var recoveredStudents = syncResource(store, STUDENTS, source, 500);
            assertThat(recoveredStudents.complete()).isTrue();
            assertThat(recoveredStudents.version()).isGreaterThan(studentsBaseline);
            assertThat(jdbc.queryForObject("SELECT che_do FROM dbo.dong_bo_luot WHERE id = ?",
                    String.class, recoveredStudents.run())).isEqualTo("full");
            assertThat(localId(jdbc, "sinh_vien", source, Long.toString(unchangedSourceId))).isEqualTo(unchangedSvId);
            assertThat(jdbc.queryForObject("SELECT ten_ngan_hang FROM dbo.sinh_vien WHERE id = ?", String.class, unchangedSvId))
                    .isEqualTo("MGHP-KEEP-LOCAL");
            assertTimestampsEqual(jdbc, "sinh_vien", unchangedSvId, unchangedSentinel);

            assertThat(localId(jdbc, "sinh_vien", source, Long.toString(changedSourceId))).isEqualTo(changedSvId);
            assertThat(jdbc.queryForObject("SELECT ho_ten FROM dbo.sinh_vien WHERE id = ?", String.class, changedSvId))
                    .isEqualTo("SYNTHETIC-3-RETENTION-CHANGED");
            assertThat(readSyncTimestamp(jdbc, "sinh_vien", changedSvId).isAfter(changedSentinel)).isTrue();

            assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.sinh_vien WHERE id = ?", Boolean.class, deletedSvId))
                    .isFalse();
            assertThat(readSyncTimestamp(jdbc, "sinh_vien", deletedSvId).isAfter(deletedSentinel)).isTrue();

            // Non-empty no-op incremental (same-value CT touch) + 0-row follow-up incremental both preserve thoi_diem_dong_bo.
            sourceSql("UPDATE dbo.HoSoSV SET HoTen = HoTen WHERE ID = " + unchangedSourceId);
            var sameValueIncremental = syncResource(store, STUDENTS, source, 500);
            assertThat(sameValueIncremental.complete()).isTrue();
            assertThat(sameValueIncremental.processed()).isGreaterThanOrEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT che_do FROM dbo.dong_bo_luot WHERE id = ?",
                    String.class, sameValueIncremental.run())).isEqualTo("incremental");
            assertTimestampsEqual(jdbc, "sinh_vien", unchangedSvId, unchangedSentinel);

            var noopIncremental = syncResource(store, STUDENTS, source, 500);
            assertThat(noopIncremental.processed()).isZero();
            assertTimestampsEqual(jdbc, "sinh_vien", unchangedSvId, unchangedSentinel);

            recordAcceptance("SYNC-10.1 §7.4.3 retention recovery + MGHP STALE preservation", Map.of(
                    "roomUsageL", roomUsageBaseline, "roomUsageMinValid", roomMin, "roomUsageRecoveredU", recoveredRoom.version(),
                    "studentsL", studentsBaseline, "studentsMinValid", studentMin, "studentsRecoveredU", recoveredStudents.version(),
                    "unchangedObservedAtPreserved", true, "changedObservedAtAdvanced", true));
        } finally {
            sourceSql("ALTER DATABASE [sis_sync_test] SET CHANGE_TRACKING(CHANGE_RETENTION=90 DAYS, AUTO_CLEANUP=ON)");
        }
    }

    // ---- 6. Epoch reset, cursor expiry, 2-slot quota, and missing-CT fail-closed ----

    @Test
    @Order(6)
    void sourceEpochCursorQuotaAndMissingTrackingFailClosed() throws Exception {
        provider.start();
        String cursor = callRaw(ROOM_USAGE_PATH, "?limit=1", 200, null).path("next_cursor").asText();
        callRaw(ROOM_USAGE_PATH, "?limit=1", 200, null);
        callRaw(ROOM_USAGE_PATH, "?limit=1", 503, "EXPORT_CAPACITY_EXCEEDED");

        provider.start();
        callRaw(ROOM_USAGE_PATH, "?cursor=" + cursor, 409, "EXPORT_EXPIRED");

        DurableSyncStore.Checkpoint oldCheckpoint;
        try (var lease = store.acquire(roomUsageSource, ROOM_USAGE)) {
            oldCheckpoint = store.checkpoint(lease);
        }
        provider.close();
        provider = new ProviderProcess(2);
        provider.start();
        callRaw(ROOM_USAGE_PATH, "?since_version=" + oldCheckpoint.version() + "&source_epoch=" + oldCheckpoint.epoch(),
                409, "SOURCE_EPOCH_CHANGED");
        assertThatThrownBy(() -> syncResource(store, ROOM_USAGE, roomUsageSource, 500))
                .isInstanceOfSatisfying(CtHttpClient.RemoteFailure.class, e -> assertThat(e.code).isEqualTo("SOURCE_EPOCH_CHANGED"));
        try (var lease = store.acquire(roomUsageSource, ROOM_USAGE)) {
            assertThat(store.checkpoint(lease)).isEqualTo(oldCheckpoint);
        }
        callRaw(ROOM_USAGE_PATH, "?since_version=9223372036854775807&source_epoch=" + provider.epoch,
                409, "SOURCE_LINEAGE_INVALID");

        sourceSql("ALTER TABLE dbo.LichSuDungPhong DISABLE CHANGE_TRACKING");
        try {
            callRaw(ROOM_USAGE_PATH, "", 503, "SYNC_NOT_READY");
        } finally {
            sourceSql("ALTER TABLE dbo.LichSuDungPhong ENABLE CHANGE_TRACKING WITH(TRACK_COLUMNS_UPDATED=OFF)");
        }
        recordAcceptance("Epoch, restart, quota, and missing-CT fail-closed", Map.of(
                "checkpointUnchanged", true, "quota", 2,
                "trackingRestored", SisProviderHarness.providerScalar(
                        "SELECT COUNT(*) FROM sys.change_tracking_tables WHERE object_id=OBJECT_ID('dbo.LichSuDungPhong')")));
    }

    // ---- Helpers ----

    private UUID dispatchAndVerifyAll(SyncResourceRegistry.Scope scope, List<String> resources, String reason) throws Exception {
        var props = new SyncOrchestratorProperties(true, "SYNTHETIC", provider.uri, provider.key,
                SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, null, 5000, 1, 120000);
        var inspector = new SyncReadinessInspector();
        int expectedItems = scope == SyncResourceRegistry.Scope.ALL ? SyncResourceRegistry.TOTAL_RESOURCES : resources.size();
        try (var worker = new SyncGroupOrchestrator(ds, new DataSourceTransactionManager(ds),
                SyncDedicatedDataSource.wrapExternal(ds), props, new SyncReconciler(), inspector)) {
            var group = worker.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    source, scope, resources, reason, null, null, null));
            var result = awaitTerminalGroup(worker, group.groupId(), Duration.ofSeconds(90));
            assertThat(result.status()).isEqualTo("SUCCESS");
            assertThat(result.items()).hasSize(expectedItems).allMatch(i -> i.runId() != null);
            try (var c = ds.getConnection()) {
                assertThat(scalar(c, "SELECT COUNT(*) FROM dbo.dong_bo_luot WHERE goi_id='"
                        + group.groupId() + "' AND trang_thai='SUCCESS'")).isEqualTo(expectedItems);
                assertThat(scalar(c, "SELECT COUNT(*) FROM dbo.dot_dong_bo WHERE he_thong_nguon_id=" + source)).isZero();
                if (scope == SyncResourceRegistry.Scope.ALL) {
                    c.setAutoCommit(false);
                    assertThat(SyncLockProtocol.tryAcquireReadGateShared(c, source)).isTrue();
                    var gate = inspector.evaluateSnapshotGate(c, source, Set.copyOf(catalogResources().toList()));
                    assertThat(gate.eligible()).isTrue();
                    assertThat(gate.sourceEpoch()).isEqualTo(provider.epoch);
                    c.rollback();
                }
            }
            if (scope == SyncResourceRegistry.Scope.ALL) {
                var required = SyncReadFixture.DRL_15_RESOURCES;
                assertThat(required).hasSize(15).doesNotContain("internal-majors");
                var context = SyncReadFixture.read(jdbc, source, required);
                assertThat(context.sourceEpoch()).isEqualTo(provider.epoch);
            }
            return group.groupId();
        }
    }

    /** End-to-end SQL + real HTTP full-pair tuition aggregation, replay, rollback, missing-row absence, and signed balance retention. */
    @Test @Order(4)
    void tuitionFullPairMergesOnlyAtConsumerReplaysRollsBackReconcilesMissingAndKeepsNegativeGroups() throws Exception {
        String cleanup="DELETE dbo.HocPhiNop WHERE KeHoachID IN(9900200,9900210); DELETE dbo.HocPhiCanNop WHERE KeHoachID IN(9900200,9900210); DELETE dbo.KeHoach WHERE ID IN(9900200,9900210);";
        sourceSql(cleanup);
        try {
        String student = jdbc.queryForObject("SELECT TOP(1) ma_dinh_danh_ben_ngoai FROM dbo.sinh_vien WHERE he_thong_nguon_id=? AND dang_hien_dien_nguon=1 ORDER BY id",String.class,source);
        String record = jdbc.queryForObject("SELECT ma_ho_so_nguon FROM dbo.sinh_vien WHERE he_thong_nguon_id=? AND ma_dinh_danh_ben_ngoai=?",String.class,source,student);
        String rawRecord=record.replace("'","''");
        sourceSql("SET IDENTITY_INSERT dbo.KeHoach ON; INSERT dbo.KeHoach(ID,MaKH,TenKH) VALUES(9900200,N'9920',N'SYN tuition'),(9900210,N'9921',N'SYN summer'); SET IDENTITY_INSERT dbo.KeHoach OFF;");
        syncResource(store,"plans",source,500);
        sourceSql("INSERT dbo.HocPhiNop(ID,HoSoSVID,KeHoachID,MaHS,IDCode,HocPhiNop) VALUES"
                +"(9900001,"+student+",9900200,N'"+rawRecord+"',N'9920',10),"
                +"(9900002,"+student+",9900210,N'"+rawRecord+"',N'9921',4);");
        sourceSql("INSERT dbo.HocPhiCanNop(IDGoc,HoSoSVID,KeHoachID,MaHS,IDCode,Dot,SoTien,TepNguon) VALUES"
                +"(1,"+student+",9900200,N'"+rawRecord+"',N'9920',1,20,N'SYN'),"
                +"(1,"+student+",9900210,N'"+rawRecord+"',N'9921',1,5,N'SYN');");
        var sync=new TuitionFullPairSync(store,provider.uri,provider.key,source);
        sync.sync(null,null);
        long id=localId(jdbc,"hoc_phi_sinh_vien_ky",source,"tuition:"+student+":9920");
        assertThat(jdbc.queryForObject("SELECT hoc_phi_da_nop FROM dbo.hoc_phi_sinh_vien_ky WHERE id=?",BigDecimal.class,id)).isEqualByComparingTo("14");
        assertThat(jdbc.queryForObject("SELECT hoc_phi FROM dbo.hoc_phi_sinh_vien_ky WHERE id=?",BigDecimal.class,id)).isEqualByComparingTo("25");
        String timestamp=jdbc.queryForObject("SELECT CONVERT(varchar(64),thoi_diem_dong_bo,127) FROM dbo.hoc_phi_sinh_vien_ky WHERE id=?",String.class,id);
        sync.sync(null,null);
        assertThat(jdbc.queryForObject("SELECT CONVERT(varchar(64),thoi_diem_dong_bo,127) FROM dbo.hoc_phi_sinh_vien_ky WHERE id=?",String.class,id)).isEqualTo(timestamp);
        long checkpoint=jdbc.queryForObject("SELECT ct_version FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id=? AND tai_nguyen=?",Long.class,source,SyncResourceRegistry.TUITION_PAID);
        sourceSql("UPDATE dbo.HocPhiNop SET HocPhiNop=7 WHERE ID=9900002");
        var broken=new DurableSyncStore(ds,SyncTargetTestDatabase.DATABASE_NAME,INSTANCE){
            @Override protected void fault(String point,Connection c)throws Exception{
                if(point.equals("tuition.afterApply"))throw new SQLException("Synthetic pair rollback");
            }
        };
        assertThatThrownBy(()->new TuitionFullPairSync(broken,provider.uri,provider.key,source).sync(null,null)).isInstanceOf(RuntimeException.class);
        assertThat(jdbc.queryForObject("SELECT hoc_phi_da_nop FROM dbo.hoc_phi_sinh_vien_ky WHERE id=?",BigDecimal.class,id)).isEqualByComparingTo("14");
        for(String resource:SyncResourceRegistry.TUITION_PAIR)
            assertThat(jdbc.queryForObject("SELECT ct_version FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id=? AND tai_nguyen=?",Long.class,source,resource)).isEqualTo(checkpoint);
        sync.sync(null,null);
        assertThat(jdbc.queryForObject("SELECT hoc_phi_da_nop FROM dbo.hoc_phi_sinh_vien_ky WHERE id=?",BigDecimal.class,id)).isEqualByComparingTo("17");
        sourceSql("DELETE dbo.HocPhiNop WHERE ID IN(9900001,9900002)");
        sync.sync(null,null);
        assertThat(jdbc.queryForObject("SELECT hoc_phi_da_nop FROM dbo.hoc_phi_sinh_vien_ky WHERE id=?",BigDecimal.class,id)).isZero();
        sourceSql("UPDATE dbo.HocPhiCanNop SET SoTien=-6 WHERE HoSoSVID="+student+" AND IDCode=N'9920'");
        sync.sync(null,null);
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.hoc_phi_sinh_vien_ky WHERE id=?",Boolean.class,id)).isTrue();
        assertThat(jdbc.queryForObject("SELECT hoc_phi FROM dbo.hoc_phi_sinh_vien_ky WHERE id=?",BigDecimal.class,id)).isEqualByComparingTo("-1");
        assertThat(jdbc.queryForObject("SELECT JSON_VALUE(l.doi_chieu_json,'$.negativeDueGroupCount') FROM dbo.dong_bo_trang_thai s JOIN dbo.dong_bo_luot l ON l.id=s.luot_thanh_cong WHERE s.he_thong_nguon_id=? AND s.tai_nguyen=?",String.class,source,SyncResourceRegistry.TUITION_PAID)).isEqualTo("1");
        assertThat(SisProviderHarness.providerScalar("SELECT COUNT(*) FROM dbo.HocPhiCanNop WHERE IDCode=N'9921'")).isEqualTo(1);
        sourceSql("DELETE dbo.HocPhiCanNop WHERE HoSoSVID="+student+" AND IDCode IN(N'9920',N'9921')");
        sync.sync(null,null);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hoc_phi_sinh_vien_ky WHERE id=?",Integer.class,id)).isOne();
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.hoc_phi_sinh_vien_ky WHERE id=?",Boolean.class,id)).isFalse();
        } finally {
            sourceSql(cleanup);
        }
    }

    private DurableSyncStore.Outcome syncResource(DurableSyncStore backend, String resource, long sourceId, int limit) {
        try (var client = new CtHttpClient(provider.uri, resource, provider.key, limit)) {
            return new CtSyncService(backend, client, new JdbcFoundationTarget(resource), sourceId, limit, 1_000_000).sync();
        }
    }

    private void callProblem(
            HttpClient http, String path, String query, String key, boolean body, int expected, String code) throws Exception {
        var builder = HttpRequest.newBuilder(provider.uri.resolve(path + query));
        if (key != null) {
            builder.header("X-Service-Key", key);
        }
        if (body) {
            builder.method("GET", HttpRequest.BodyPublishers.ofString("{}"));
        } else {
            builder.GET();
        }
        var response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(path + query + " => " + response.body()).isEqualTo(expected);
        assertThat(response.headers().firstValue("Content-Type").orElse("")).startsWith("application/problem+json");
        assertThat(response.headers().firstValue("Cache-Control").orElse("")).contains("no-store");
        assertThat(JSON.readTree(response.body()).path("code").asText()).isEqualTo(code);
        assertThat(response.body()).doesNotContain(provider.key, provider.denied, "SQLServerException", "jdbc:sqlserver");
    }

    private JsonNode callRaw(String path, String query, int status, String code) throws Exception {
        try (var http = HttpClient.newHttpClient()) {
            var request = HttpRequest.newBuilder(provider.uri.resolve(path + query))
                    .GET().header("X-Service-Key", provider.key).build();
            var response = http.send(request, HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
            assertThat(response.body()).doesNotContain(provider.key, provider.denied, "jdbc:sqlserver");
            var node = JSON.readTree(response.body());
            if (code != null) {
                assertThat(response.headers().firstValue("Content-Type").orElse("")).startsWith("application/problem+json");
                assertThat(response.headers().firstValue("Cache-Control").orElse("")).contains("no-store");
                assertThat(node.path("code").asText()).isEqualTo(code);
            } else {
                new CtSchema(ROOM_USAGE).validate(node);
            }
            return node;
        }
    }

    private static void sourceSql(String sql) throws Exception {
        try (var c = SisProviderHarness.openProvider(); var s = c.createStatement()) {
            SisProviderHarness.guardProvider(c);
            s.execute(sql);
        }
    }

    private static void cleanupPerfRows() throws Exception {
        sourceSql("DELETE FROM dbo.LichSuDungPhong WHERE ID BETWEEN 1800001 AND 1801000 AND MalopHP LIKE 'P02-PERF-%'");
    }

    private static long countActiveSpoolFiles(Path spool) throws Exception {
        try (var files = Files.list(spool)) {
            return files.filter(Files::isRegularFile)
                    .map(p -> p.getFileName().toString())
                    .filter(name -> name.startsWith("ct-") && (name.endsWith(".data") || name.endsWith(".index")))
                    .count();
        }
    }

    private JsonNode changedRow(SyncResourceRegistry.ResourceSpec spec, JsonNode rows) {
        var changed = (ObjectNode) rows.get(0).deepCopy();
        if ("units".equals(spec.resource())) {
            changed.put("dang_hoat_dong", 0);
            changed.put("TenDV", "Updated while exporting");
            return changed;
        }
        var fields = spec.fields().stream().filter(f -> !"source_id".equals(f.json())).toList();
        var selected = fields.stream()
                .filter(f -> f.parent() == null && !f.sqlType().startsWith("datetimeoffset"))
                .findFirst().orElse(fields.getLast());
        if (selected.parent() != null) {
            changed.set(selected.sql(), rows.get(1).path(selected.sql()));
        } else if (selected.sqlType().contains("varchar")) {
            changed.put(selected.sql(), rows.get(0).path(selected.sql()).asText() + "-UPDATED");
        } else if ("smallint".equals(selected.sqlType()) || "int".equals(selected.sqlType())) {
            changed.put(selected.sql(), 8);
        } else if (selected.sqlType().startsWith("decimal")) {
            changed.put(selected.sql(), "2.5000000000");
        } else {
            throw new IllegalStateException("Fixture needs an explicit update variant");
        }
        return changed;
    }

    private void assertMapped(SyncResourceRegistry.ResourceSpec spec, JsonNode row) throws Exception {
        String sourceKey = spec.fields().stream().filter(f -> "source_id".equals(f.json())).findFirst().orElseThrow().sql();
        long local = localId(jdbc, spec.target(), source, row.path(sourceKey).asText());
        try (var c = ds.getConnection();
             var s = c.createStatement();
             var q = s.executeQuery("SELECT * FROM dbo.[" + spec.target() + "] WHERE id=" + local)) {
            assertThat(q.next()).isTrue();
            for (var f : spec.fields()) {
                if ("source_id".equals(f.json())) {
                    continue;
                }
                var expected = row.path(f.sql());
                String actual = q.getString(f.target());
                if (expected.isNull()) {
                    assertThat(actual).as(spec.resource() + "." + f.json()).isNull();
                } else if (f.sqlType().startsWith("datetimeoffset")) {
                    assertThat(q.getObject(f.target(), OffsetDateTime.class).toInstant())
                            .isEqualTo(Instant.parse(expected.asText()));
                } else if (f.parent() != null) {
                    assertThat(actual)
                            .isEqualTo(Long.toString(localId(jdbc, f.parent(), source, expected.asText())))
                            .isNotEqualTo(expected.asText());
                } else if (f.localType().startsWith("decimal")) {
                    assertThat(new BigDecimal(actual)).isEqualByComparingTo(new BigDecimal(expected.asText()));
                } else {
                    assertThat(actual).as(spec.resource() + "." + f.json()).isEqualTo(expected.asText());
                }
            }
            if (!"units".equals(spec.resource())) {
                assertThat(q.getObject("thoi_diem_cap_nhat_nguon")).isNull();
            }
            int active = row.path("dang_hoat_dong").asInt(1);
            assertThat(q.getInt("dang_hien_dien_nguon")).isEqualTo(active);
            assertThat(scalar(ds, "SELECT CONVERT(int,dang_hien_dien) FROM dbo.dong_bo_hien_dien"
                    + " WHERE he_thong_nguon_id=" + source + " AND tai_nguyen='" + spec.resource()
                    + "' AND local_id=" + local)).isEqualTo(active);
        }
    }

    private void recordAcceptance(String test, Map<String, Object> details) throws Exception {
        var row = new LinkedHashMap<String, Object>();
        row.put("test", test);
        row.put("at", Instant.now().toString());
        row.put("sourceDB", SisProviderHarness.DATABASE_NAME);
        row.put("targetDB", SyncTargetTestDatabase.DATABASE_NAME);
        row.putAll(details);
        acceptanceEvidence.add(row);
        JSON.writerWithDefaultPrettyPrinter()
                .writeValue(ProviderProcess.OUT.resolve("acceptance-evidence.json").toFile(), acceptanceEvidence);
    }
}
