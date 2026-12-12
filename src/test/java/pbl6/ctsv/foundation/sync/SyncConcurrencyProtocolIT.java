package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.ReadUnavailable;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.units.mapper.UnitSourceMapper;
import pbl6.ctsv.foundation.units.repository.UnitSyncRepository;
import pbl6.ctsv.foundation.units.service.UnitSyncGuard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Real 2-connection SQL Server 2022 concurrency proof matrix ({@code ctsv_sync_test}, {@code RCSI=0})
 * covering T1–T5 of {@code docs/sync/contract.md §2.6}.
 */
class SyncConcurrencyProtocolIT {

    private static final String INSTANCE = "DEV2022";
    private static final Set<String> DRL_16_RESOURCES = Set.of(
            "units", "ethnicities", "nationalities", "localities", "plans", "cohorts",
            "national-majors", "internal-majors", "staff", "programs", "classes",
            "students", "class-advisors", "class-officers", "academic-results", "conduct-class-assignments");

    @Test
    void t1_readPath1BlocksGroupDispatchAndStandaloneWritersUntilCommitOrReaderBusyTimeout() throws Exception {
        DataSource ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        var fixture = SyncReadFixture.create(jdbc, Set.of("ethnicities"));
        long sourceId = fixture.sourceId();

        var props = new SyncOrchestratorProperties(
                true, "SYNC05-T1", URI.create("http://127.0.0.1:18081"), "TEST-KEY",
                SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, null, 5000, 2, 120000, 100);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try (var dedicated = SyncDedicatedDataSource.wrapExternal(ds);
             var orchestrator = new SyncGroupOrchestrator(
                     ds,
                     new DataSourceTransactionManager(ds),
                     dedicated,
                     props,
                     new SyncReconciler(),
                     new SyncReadinessInspector(),
                     (src, res, gid, ctCb, uCb) -> new SyncGroupOrchestrator.ResourceExecutionResult(null, null, 1))) {

            // Part A: Conn 1 holds read-gate Shared -> Conn 2 Group Dispatch waits until Conn 1 commits!
            CountDownLatch readerLocked = new CountDownLatch(1);
            CountDownLatch allowCommit = new CountDownLatch(1);
            var tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
            Future<Boolean> readerFuture = pool.submit(() -> tx.execute(status -> {
                var snapshot = fixture.port(jdbc).acquireVerifiedSnapshotGate(Set.of("ethnicities"));
                assertThat(snapshot.sourceEpoch()).isEqualTo(fixture.epoch());
                // A transaction-local consumer write, kept independent of any business module.
                jdbc.execute("CREATE TABLE #consumer_copy (id bigint NOT NULL)");
                assertThat(jdbc.update("INSERT #consumer_copy SELECT id FROM dbo.he_thong_ngoai WHERE id = ?",
                        snapshot.sourceId())).isOne();
                readerLocked.countDown();
                try {
                    return allowCommit.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(interrupted);
                }
            }));
            assertThat(readerLocked.await(5, TimeUnit.SECONDS)).isTrue();

            Future<SyncGroupOrchestrator.GroupDetail> dispatchFuture = pool.submit(() -> orchestrator.dispatch(
                    new SyncGroupOrchestrator.DispatchCommand(
                            sourceId, SyncResourceRegistry.Scope.CUSTOM, List.of("ethnicities"),
                            "T1 kiểm tra Dispatch phải chờ Read Path 1", null, null, null)));

            Thread.sleep(300);
            assertThat(dispatchFuture.isDone()).isFalse();
            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM dbo.dong_bo_goi WHERE he_thong_nguon_id = ?", Integer.class, sourceId)).isZero();

            allowCommit.countDown();
            assertThat(readerFuture.get(10, TimeUnit.SECONDS)).isTrue();
            var created = dispatchFuture.get(10, TimeUnit.SECONDS);
            var done = SyncOrchestrationSchemaAndLifecycleIT.awaitTerminalGroup(
                    orchestrator, created.groupId(), Duration.ofSeconds(10));
            assertThat(done.status()).isEqualTo("SUCCESS");

            // Part B: Timeout -> 409 SYNC_READER_BUSY for Group Dispatch, Standalone CT-26, AND Standalone Units!
            var fastTimeoutProps = new SyncOrchestratorProperties(
                    true, "SYNC05-T1", URI.create("http://127.0.0.1:18081"), "TEST-KEY",
                    SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, null, 300, 2, 120000, 100);
            try (var fastOrch = new SyncGroupOrchestrator(
                    ds, new DataSourceTransactionManager(ds), dedicated, fastTimeoutProps,
                    new SyncReconciler(), new SyncReadinessInspector(),
                    (src, res, gid, ctCb, uCb) -> new SyncGroupOrchestrator.ResourceExecutionResult(null, null, 1))) {
                var acquired = new CountDownLatch(1);
                var rollback = new CountDownLatch(1);
                // A separate thread is essential. Dispatch would otherwise join the reader's Spring transaction.
                var holdingReader = pool.submit(() -> tx.executeWithoutResult(status -> {
                    status.setRollbackOnly();
                    fixture.port(jdbc).acquireVerifiedSnapshotGate(Set.of("ethnicities"));
                    acquired.countDown();
                    try {
                        assertThat(rollback.await(10, TimeUnit.SECONDS)).isTrue();
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(interrupted);
                    }
                }));
                try {
                    assertThat(acquired.await(5, TimeUnit.SECONDS)).isTrue();
                    assertThatThrownBy(() -> fastOrch.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                            sourceId, SyncResourceRegistry.Scope.CUSTOM, List.of("ethnicities"),
                            "T1 timeout SYNC_READER_BUSY cho group", null, null, null)))
                            .isInstanceOf(SyncErrors.SyncException.class)
                            .satisfies(ex -> {
                                var se = (SyncErrors.SyncException) ex;
                                assertThat(se.httpStatus()).isEqualTo(409);
                                assertThat(se.errorCode()).isEqualTo("SYNC_READER_BUSY");
                            });

                    var fastStore = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 300);
                    assertThatThrownBy(() -> fastStore.acquire(sourceId, "ethnicities"))
                            .isInstanceOf(SyncErrors.SyncException.class)
                            .satisfies(ex -> assertThat(((SyncErrors.SyncException) ex).errorCode()).isEqualTo("SYNC_READER_BUSY"));

                    var fastUnitGuard = new UnitSyncGuard(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 300);
                    assertThatThrownBy(() -> fastUnitGuard.acquire(sourceId))
                            .isInstanceOf(SyncErrors.SyncException.class)
                            .satisfies(ex -> assertThat(((SyncErrors.SyncException) ex).errorCode()).isEqualTo("SYNC_READER_BUSY"));

                } finally {
                    rollback.countDown();
                    holdingReader.get(12, TimeUnit.SECONDS);
                }

                // After Conn 1 rolls back, verify Tier 0 locks were cleanly released on rollback -> standalone acquire succeeds!
                var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 5000);
                try (var lease = store.acquire(sourceId, "ethnicities")) {
                    assertThat(lease.generation).isPositive();
                }
                var unitGuard = new UnitSyncGuard(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 5000);
                try (var handle = unitGuard.acquire(sourceId)) {
                    assertThat(handle.connection().isClosed()).isFalse();
                }
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void t2_activeGroupBeforeFirstHttpBetweenResourcesAndStandaloneLockBlockReadPath1WithSyncInProgress()
            throws Exception {
        DataSource ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        long sourceId = SyncOrchestrationSchemaAndLifecycleIT.insertActiveSource(
                jdbc, "SYNC05-T2-" + SyncOrchestrationSchemaAndLifecycleIT.shortId());

        CountDownLatch enteredUnits = new CountDownLatch(1);
        CountDownLatch releaseUnits = new CountDownLatch(1);
        CountDownLatch enteredStaff = new CountDownLatch(1);
        CountDownLatch releaseStaff = new CountDownLatch(1);

        var props = new SyncOrchestratorProperties(
                true, "SYNC05-T2", URI.create("http://127.0.0.1:18081"), "TEST-KEY",
                SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, null, 5000, 2, 120000, 100);
        var inspector = new SyncReadinessInspector();
        try (var dedicated = SyncDedicatedDataSource.wrapExternal(ds);
             var orchestrator = new SyncGroupOrchestrator(
                     ds,
                     new DataSourceTransactionManager(ds),
                     dedicated,
                     props,
                     new SyncReconciler(),
                     inspector,
                     (src, res, gid, ctCb, uCb) -> {
                         try {
                             if ("units".equals(res)) {
                                 enteredUnits.countDown();
                                 releaseUnits.await(15, TimeUnit.SECONDS);
                             } else if ("staff".equals(res)) {
                                 enteredStaff.countDown();
                                 releaseStaff.await(15, TimeUnit.SECONDS);
                             }
                         } catch (InterruptedException e) {
                             Thread.currentThread().interrupt();
                         }
                         return new SyncGroupOrchestrator.ResourceExecutionResult(null, null, 1);
                     })) {
            // Group scope = ["units", "staff"]: even while worker is still paused inside "units" (BEFORE "staff" starts!),
            // Read Path 1 requesting "staff" MUST immediately receive SYNC_IN_PROGRESS!
            var created = orchestrator.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    sourceId, SyncResourceRegistry.Scope.CUSTOM, List.of("units", "staff"),
                    "T2 giữ phạm vi trước khi chạy tài nguyên thứ 2", null, null, null));
            assertThat(enteredUnits.await(5, TimeUnit.SECONDS)).isTrue();

            try (Connection c2 = ds.getConnection()) {
                c2.setAutoCommit(false);
                assertThat(SyncLockProtocol.tryAcquireReadGateShared(c2, sourceId)).isTrue();
                var gate = inspector.evaluateSnapshotGate(c2, sourceId, Set.of("staff"));
                assertThat(gate.eligible()).isFalse();
                assertThat(gate.errorCode()).isEqualTo("SYNC_IN_PROGRESS");
                c2.rollback();
            }

            assertRejected(jdbc, sourceId, "staff", "SYNC_IN_PROGRESS");

            // Concurrent overlapping dispatch AND standalone acquire on "staff" MUST receive 409 SYNC_SCOPE_OVERLAP!
            assertThatThrownBy(() -> orchestrator.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    sourceId, SyncResourceRegistry.Scope.CUSTOM, List.of("staff"),
                    "T2 chồng phạm vi nhóm đang chạy", null, null, null)))
                    .isInstanceOf(SyncErrors.SyncException.class)
                    .satisfies(ex -> assertThat(((SyncErrors.SyncException) ex).errorCode()).isEqualTo("SYNC_SCOPE_OVERLAP"));

            var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 5000);
            assertThatThrownBy(() -> store.acquire(sourceId, "staff"))
                    .isInstanceOf(SyncErrors.SyncException.class)
                    .satisfies(ex -> assertThat(((SyncErrors.SyncException) ex).errorCode()).isEqualTo("SYNC_SCOPE_OVERLAP"));

            releaseUnits.countDown();
            assertThat(enteredStaff.await(5, TimeUnit.SECONDS)).isTrue();
            assertRejected(jdbc, sourceId, "units", "SYNC_IN_PROGRESS");
            releaseStaff.countDown();
            var done = SyncOrchestrationSchemaAndLifecycleIT.awaitTerminalGroup(
                    orchestrator, created.groupId(), Duration.ofSeconds(10));
            assertThat(done.status()).isEqualTo("SUCCESS");

            // Standalone CT-26 lock also immediately triggers SYNC_IN_PROGRESS on Read Path 1!
            try (var lease = store.acquire(sourceId, "ethnicities");
                 Connection c2 = ds.getConnection()) {
                assertRejected(jdbc, sourceId, "ethnicities", "SYNC_IN_PROGRESS");
                c2.setAutoCommit(false);
                assertThat(SyncLockProtocol.tryAcquireReadGateShared(c2, sourceId)).isTrue();
                var gate = inspector.evaluateSnapshotGate(c2, sourceId, Set.of("ethnicities"));
                assertThat(gate.eligible()).isFalse();
                assertThat(gate.errorCode()).isEqualTo("SYNC_IN_PROGRESS");
                c2.rollback();
            }
        }
    }

    @Test
    void t3_multiPageDirtyFailureBlocksReadPath1AndChildFkUntilSameEpochRecoveryCompletes() throws Exception {
        DataSource ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        long sourceId = SyncOrchestrationSchemaAndLifecycleIT.insertActiveSource(
                jdbc, "SYNC05-T3-" + SyncOrchestrationSchemaAndLifecycleIT.shortId());
        String tag = SyncOrchestrationSchemaAndLifecycleIT.shortId();
        UUID epoch = UUID.randomUUID();
        var failPage2 = new AtomicBoolean(true);

        var exportIdRef = new AtomicReference<>(UUID.randomUUID());
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/dao-tao/nganh-quoc-gia", ex -> {
            if (SyncOrchestrationSchemaAndLifecycleIT.handleCompleteIfPost(ex)) {
                return;
            }
            String q = ex.getRequestURI().getQuery();
            if (q != null && q.contains("cursor=p2")) {
                if (failPage2.get()) {
                    SyncOrchestrationSchemaAndLifecycleIT.sendProblem(ex, 503, "EXPORT_CAPACITY_EXCEEDED");
                } else {
                    SyncOrchestrationSchemaAndLifecycleIT.sendJson(ex, 200, SyncOrchestrationSchemaAndLifecycleIT.ctPage(
                            epoch, exportIdRef.get(), 15, null,
                            SyncOrchestrationSchemaAndLifecycleIT.ctItem("8002",
                                    SyncOrchestrationSchemaAndLifecycleIT.nationalMajorData("NQG2-" + tag, "Điện"))));
                }
            } else {
                UUID exportId = UUID.randomUUID();
                exportIdRef.set(exportId);
                SyncOrchestrationSchemaAndLifecycleIT.sendJson(ex, 200, SyncOrchestrationSchemaAndLifecycleIT.ctPage(
                        epoch, exportId, 15, "p2",
                        SyncOrchestrationSchemaAndLifecycleIT.ctItem("8001",
                                SyncOrchestrationSchemaAndLifecycleIT.nationalMajorData("NQG1-" + tag, "CNTT"))));
            }
        });
        server.start();

        var props = SyncOrchestrationSchemaAndLifecycleIT.testProperties(server, "SYNC05-T3", 5000);
        var inspector = new SyncReadinessInspector();
        try (var dedicated = SyncDedicatedDataSource.wrapExternal(ds);
             var orchestrator = new SyncGroupOrchestrator(
                     ds,
                     new DataSourceTransactionManager(ds),
                     dedicated,
                     props,
                     new SyncReconciler(),
                     inspector,
                     (src, res, gid, ctCb, uCb) -> {
                         var store = new DurableSyncStore(dedicated.dataSource(), SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 5000);
                         try (var client = SyncOrchestrationSchemaAndLifecycleIT.fastCtClient(props.baseUrl(), res, 1)) {
                             var out = new CtSyncService(store, client, new JdbcFoundationTarget(res), src, 1, 1000)
                                     .syncInGroup(gid, ctCb);
                             return new SyncGroupOrchestrator.ResourceExecutionResult(out.run(), null, out.processed());
                         }
                     })) {
            // 1. Page 1 commits, Page 2 fails -> dirty=1 -> Read Path 1 gets SYNC_DATA_INCONSISTENT!
            var g1 = orchestrator.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    sourceId, SyncResourceRegistry.Scope.CUSTOM, List.of("national-majors"),
                    "T3 lỗi trang 2 khi bootstrap lần đầu", null, null, null));
            var g1Done = SyncOrchestrationSchemaAndLifecycleIT.awaitTerminalGroup(orchestrator, g1.groupId(), Duration.ofSeconds(15));
            assertThat(g1Done.status()).isEqualTo("FAILED");
            assertThat(g1Done.items().getFirst().processedRows()).isEqualTo(1L);

            try (Connection c2 = ds.getConnection()) {
                c2.setAutoCommit(false);
                assertThat(SyncLockProtocol.tryAcquireReadGateShared(c2, sourceId)).isTrue();
                var gate = inspector.evaluateSnapshotGate(c2, sourceId, Set.of("national-majors"));
                assertThat(gate.eligible()).isFalse();
                assertThat(gate.errorCode()).isEqualTo("SYNC_DATA_INCONSISTENT");
                c2.rollback();
            }
            assertRejected(jdbc, sourceId, "national-majors", "SYNC_DATA_INCONSISTENT");
            // Real child FK check on SQL Server must also reject dirty parent!
            var storeForFk = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 5000);
            try (var childLease = storeForFk.acquire(sourceId, "internal-majors")) {
                UUID childRun = UUID.randomUUID();
                jdbc.update(
                        "INSERT dbo.dong_bo_luot(id, he_thong_nguon_id, tai_nguyen, the_he, chu_so_huu, export_id,"
                                + " source_epoch, che_do, tu_version, den_version, as_of, trang_thai)"
                                + " VALUES (?, ?, N'internal-majors', ?, ?, ?, ?, 'full', NULL, 15, SYSUTCDATETIME(), 'RUNNING')",
                        childRun, sourceId, childLease.generation, childLease.owner, UUID.randomUUID(), epoch);
                var childItem = SyncOrchestrationSchemaAndLifecycleIT.ctItem(
                        "8101", SyncOrchestrationSchemaAndLifecycleIT.internalMajorData("NNB-" + tag, "CNTT NB", "8001"));
                assertThatThrownBy(() -> new JdbcFoundationTarget("internal-majors")
                        .apply(childLease.connection, sourceId, childItem))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("FK_MAPPING_REQUIRED");
                jdbc.update("DELETE FROM dbo.dong_bo_luot WHERE id = ?", childRun);
            }

            // 2. Retry same epoch recovers cleanly without hitting BASELINE_CONFIRMATION_REQUIRED -> READY!
            failPage2.set(false);
            var g2 = orchestrator.retryGroup(new SyncGroupOrchestrator.RetryCommand(
                    sourceId, g1Done.groupId(), "T3 phục hồi sạch cùng source_epoch", null, null, null));
            var g2Done = SyncOrchestrationSchemaAndLifecycleIT.awaitTerminalGroup(orchestrator, g2.groupId(), Duration.ofSeconds(15));
            assertThat(g2Done.status()).isEqualTo("SUCCESS");

            try (Connection c2 = ds.getConnection()) {
                c2.setAutoCommit(false);
                assertThat(SyncLockProtocol.tryAcquireReadGateShared(c2, sourceId)).isTrue();
                var gate = inspector.evaluateSnapshotGate(c2, sourceId, Set.of("national-majors"));
                assertThat(gate.eligible()).isTrue();
                assertThat(gate.sourceEpoch()).isEqualTo(epoch);
                c2.rollback();
            }
            assertThat(read(jdbc, sourceId, Set.of("national-majors")).sourceEpoch()).isEqualTo(epoch);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void t4_nonOverlappingCustomGroupHoldingWriteLocksNeverBlocksReadPath1UnderRcsiZero() throws Exception {
        DataSource ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        long sourceId = SyncOrchestrationSchemaAndLifecycleIT.insertActiveSource(
                jdbc, "SYNC05-T4-" + SyncOrchestrationSchemaAndLifecycleIT.shortId());
        UUID epoch = UUID.randomUUID();

        // Seed clean completed baseline for ALL 15 DRL input resources on the exact same source_epoch!
        jdbc.update(
                "INSERT dbo.dot_dong_bo(he_thong_nguon_id, loai_doi_tuong, che_do_dong_bo, con_tro_sau, trang_thai, thoi_diem_ket_thuc)"
                        + " VALUES (?, N'units', N'full', ?, N'success', SYSUTCDATETIME())",
                sourceId, epoch + ":50");
        for (String res : DRL_16_RESOURCES) {
            if ("units".equals(res)) {
                continue;
            }
            jdbc.update(
                    "INSERT dbo.dong_bo_trang_thai(he_thong_nguon_id, tai_nguyen, source_epoch, ct_version, dang_ghi_do, thoi_diem_thanh_cong_cuoi)"
                            + " VALUES (?, ?, ?, 50, 0, SYSUTCDATETIME())",
                    sourceId, res, epoch);
        }

        // Seed courses & course-results rows so worker can hold active uncommitted X-locks on dong_bo_goi_muc,
        // dong_bo_luot, and dong_bo_trang_thai('course-results') under RCSI=0!
        jdbc.update(
                "INSERT dbo.dong_bo_trang_thai(he_thong_nguon_id, tai_nguyen, the_he, chu_so_huu) VALUES (?, N'course-results', 1, ?)",
                sourceId, UUID.randomUUID());

        CountDownLatch xLocksHeld = new CountDownLatch(1);
        CountDownLatch releaseXLocks = new CountDownLatch(1);
        var props = new SyncOrchestratorProperties(
                true, "SYNC05-T4", URI.create("http://127.0.0.1:18081"), "TEST-KEY",
                SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, null, 5000, 2, 120000, 100);
        var inspector = new SyncReadinessInspector();

        try (var dedicated = SyncDedicatedDataSource.wrapExternal(ds);
             var orchestrator = new SyncGroupOrchestrator(
                     ds,
                     new DataSourceTransactionManager(ds),
                     dedicated,
                     props,
                     new SyncReconciler(),
                     inspector,
                     (src, res, gid, ctCb, uCb) -> {
                         if ("course-results".equals(res)) {
                             // Hold real uncommitted X-locks on dong_bo_goi_muc, dong_bo_luot, dong_bo_trang_thai('course-results')
                             try (Connection lockConn = ds.getConnection()) {
                                 lockConn.setAutoCommit(false);
                                 UUID fakeRun = UUID.randomUUID();
                                 try (PreparedStatement s = lockConn.prepareStatement(
                                         "UPDATE dbo.dong_bo_goi_muc SET so_ban_ghi = 1 WHERE goi_id = ? AND tai_nguyen = N'course-results'")) {
                                     s.setObject(1, gid);
                                     s.executeUpdate();
                                 }
                                 try (PreparedStatement s = lockConn.prepareStatement(
                                         "UPDATE dbo.dong_bo_trang_thai SET dang_ghi_do = 1 WHERE he_thong_nguon_id = ? AND tai_nguyen = N'course-results'")) {
                                     s.setLong(1, src);
                                     s.executeUpdate();
                                 }
                                 try (PreparedStatement s = lockConn.prepareStatement(
                                         "INSERT dbo.dong_bo_luot(id, he_thong_nguon_id, tai_nguyen, the_he, chu_so_huu, export_id,"
                                                 + " source_epoch, che_do, tu_version, den_version, as_of, trang_thai, goi_id)"
                                                 + " VALUES (?, ?, N'course-results', 1, ?, ?, ?, 'full', NULL, 51, SYSUTCDATETIME(), 'RUNNING', ?)")) {
                                     s.setObject(1, fakeRun);
                                     s.setLong(2, src);
                                     s.setObject(3, UUID.randomUUID());
                                     s.setObject(4, UUID.randomUUID());
                                     s.setObject(5, epoch);
                                     s.setObject(6, gid);
                                     s.executeUpdate();
                                 }
                                 xLocksHeld.countDown();
                                 releaseXLocks.await(15, TimeUnit.SECONDS);
                                 lockConn.rollback();
                             } catch (Exception e) {
                                 throw new IllegalStateException(e);
                             }
                         }
                         return new SyncGroupOrchestrator.ResourceExecutionResult(null, null, 0);
                     })) {
            var created = orchestrator.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    sourceId, SyncResourceRegistry.Scope.CUSTOM, List.of("courses", "course-results"),
                    "T4 kiểm chứng cô lập RCSI=0 với nhóm không giao nhau", null, null, null));
            assertThat(xLocksHeld.await(10, TimeUnit.SECONDS)).isTrue();

            // Under RCSI=0, while worker holds live X-locks on dong_bo_goi_muc, dong_bo_luot, dong_bo_trang_thai('course-results'),
            // Conn 2 MUST pass read-gate Shared + evaluateSnapshotGate(DRL_16_RESOURCES) instantaneously!
            long startMs = System.currentTimeMillis();
            try (Connection c2 = ds.getConnection()) {
                c2.setAutoCommit(false);
                assertThat(SyncLockProtocol.tryAcquireReadGateShared(c2, sourceId)).isTrue();
                var gate = inspector.evaluateSnapshotGate(c2, sourceId, DRL_16_RESOURCES);
                long elapsedMs = System.currentTimeMillis() - startMs;
                assertThat(gate.eligible()).isTrue();
                assertThat(gate.sourceEpoch()).isEqualTo(epoch);
                assertThat(elapsedMs).isLessThan(3000L);
                c2.commit();
            }

            assertThat(read(jdbc, sourceId, DRL_16_RESOURCES).sourceEpoch()).isEqualTo(epoch);
            assertThat(System.currentTimeMillis() - startMs).isLessThan(3000L);
            releaseXLocks.countDown();
            var done = SyncOrchestrationSchemaAndLifecycleIT.awaitTerminalGroup(
                    orchestrator, created.groupId(), Duration.ofSeconds(10));
            assertThat(done.status()).isEqualTo("SUCCESS");
        }
    }

    @Test
    void t5_abruptConnectionAbortReconcilesAllFourTablesAndFencesZombieWorker() throws Exception {
        DataSource ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        long sourceId = SyncOrchestrationSchemaAndLifecycleIT.insertActiveSource(
                jdbc, "SYNC05-T5-" + SyncOrchestrationSchemaAndLifecycleIT.shortId());

        UUID groupId = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID ctRunId = UUID.randomUUID();
        UUID epoch = UUID.randomUUID();

        // 1. Open real Session locks on 3 dedicated connections and insert RUNNING rows in all 4 tables.
        SyncLockProtocol.GroupLease groupLease = SyncLockProtocol.acquireGroupLease(
                ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, sourceId, groupId, owner);
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 5000);
        var unitGuard = new UnitSyncGuard(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 5000);
        DurableSyncStore.Lease ctLease = store.acquireInGroup(sourceId, "ethnicities");
        UnitSyncGuard.Handle unitHandle = unitGuard.acquireInGroup(sourceId);

        jdbc.update(
                """
                INSERT dbo.dong_bo_goi(id, he_thong_nguon_id, pham_vi, tai_nguyen_yeu_cau_json, trang_thai, chu_so_huu, tong_so_muc)
                VALUES (?, ?, N'CUSTOM', N'["units","ethnicities","plans","cohorts","staff"]', N'RUNNING', ?, 5)
                """,
                groupId, sourceId, owner);
        jdbc.update(
                "INSERT dbo.dong_bo_luot(id, he_thong_nguon_id, tai_nguyen, the_he, chu_so_huu, export_id, source_epoch, che_do, tu_version, den_version, as_of, trang_thai, so_ban_ghi, goi_id)"
                        + " VALUES (?, ?, N'ethnicities', ?, ?, ?, ?, 'full', NULL, 1, SYSUTCDATETIME(), 'RUNNING', 42, ?)",
                ctRunId, sourceId, ctLease.generation, ctLease.owner, UUID.randomUUID(), epoch, groupId);
        // Seed a newer clean standalone SUCCESS on cohorts (T2 > T1) AND an older-generation stale RUNNING run on localities
        // (the_he=1 < state.the_he=2) to verify SyncReconciler NEVER overwrites newer clean READY states!
        OffsetDateTime staleStartedAt = OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(5);
        OffsetDateTime newerSuccessAt = OffsetDateTime.now(ZoneOffset.UTC);
        jdbc.update(
                "INSERT dbo.dong_bo_trang_thai(he_thong_nguon_id, tai_nguyen, the_he, source_epoch, ct_version, dang_ghi_do, thoi_diem_thanh_cong_cuoi)"
                        + " VALUES (?, N'cohorts', 1, ?, 10, 0, ?),"
                        + " (?, N'localities', 2, ?, 10, 0, ?)",
                sourceId, epoch, newerSuccessAt, sourceId, epoch, newerSuccessAt);
        UUID staleGenRunId = UUID.randomUUID();
        jdbc.update(
                "INSERT dbo.dong_bo_luot(id, he_thong_nguon_id, tai_nguyen, the_he, chu_so_huu, export_id, source_epoch, che_do, tu_version, den_version, as_of, trang_thai, so_ban_ghi)"
                        + " VALUES (?, ?, N'localities', 1, ?, ?, ?, 'full', NULL, 1, SYSUTCDATETIME(), 'RUNNING', 3)",
                staleGenRunId, sourceId, UUID.randomUUID(), UUID.randomUUID(), epoch);
        Long unitRunId = jdbc.queryForObject(
                "SET NOCOUNT ON; INSERT dbo.dot_dong_bo(he_thong_nguon_id, loai_doi_tuong, che_do_dong_bo, trang_thai, so_ban_ghi_thanh_cong, thoi_diem_bat_dau)"
                        + " VALUES (?, N'units', N'full', N'running', 12, SYSUTCDATETIME()); SELECT CAST(SCOPE_IDENTITY() AS bigint);",
                Long.class, sourceId);
        jdbc.update(
                "INSERT dbo.dong_bo_goi_muc(goi_id, tai_nguyen, thu_tu, trang_thai, dong_bo_luot_id, dot_dong_bo_id, thoi_diem_bat_dau)"
                        + " VALUES (?, N'units', 1, N'RUNNING', NULL, ?, ?), (?, N'ethnicities', 2, N'RUNNING', ?, NULL, ?),"
                        + " (?, N'plans', 3, N'RUNNING', NULL, NULL, ?), (?, N'cohorts', 4, N'RUNNING', NULL, NULL, ?),"
                        + " (?, N'staff', 5, N'PENDING', NULL, NULL, NULL)",
                groupId, unitRunId, staleStartedAt, groupId, ctRunId, staleStartedAt,
                groupId, staleStartedAt, groupId, staleStartedAt, groupId);

        // 2. While all 3 connections are LIVE, reconcileStaleRuns MUST touch 0 live rows (only the dead staleGenRunId)!
        var reconciler = new SyncReconciler();
        var inspector = new SyncReadinessInspector();
        var liveSummary = reconciler.reconcileStandalone(ds, sourceId, "STARTUP");
        assertThat(liveSummary.groupsInterrupted()).isZero();
        assertThat(liveSummary.unitRunsInterrupted()).isZero();
        assertThat(liveSummary.ct26RunsInterrupted()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT trang_thai FROM dbo.dong_bo_luot WHERE id = ?", String.class, staleGenRunId))
                .isEqualTo("INTERRUPTED");
        // Older-generation crashed run (the_he=1 < 2) MUST NOT overwrite newer generation's clean READY state!
        assertThat(jdbc.queryForObject(
                "SELECT ma_loi_cuoi FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ? AND tai_nguyen = N'localities'",
                String.class, sourceId)).isNull();
        try (Connection probe = ds.getConnection()) {
            assertThat(inspector.hasDeadRunningRecords(probe, sourceId)).isFalse();
        }

        // 3. Simulate abrupt process crash by aborting all 3 SQL connections!
        groupLease.connection().abort(Runnable::run);
        ctLease.connection.abort(Runnable::run);
        unitHandle.connection().abort(Runnable::run);

        try (Connection probe = ds.getConnection()) {
            assertThat(inspector.hasDeadRunningRecords(probe, sourceId)).isTrue();
        }
        var crashSummary = reconciler.reconcileStandalone(ds, sourceId, "STARTUP");
        assertThat(crashSummary.groupsInterrupted()).isEqualTo(1);
        assertThat(crashSummary.ct26RunsInterrupted()).isEqualTo(1);
        assertThat(crashSummary.unitRunsInterrupted()).isEqualTo(1);

        // Verify ALL 4 tables transitioned cleanly + committed rows synced + goi_loi_cuoi_id + pre-run crash recorded + audit!
        assertThat(jdbc.queryForObject("SELECT trang_thai FROM dbo.dong_bo_goi WHERE id = ?", String.class, groupId))
                .isEqualTo("INTERRUPTED");
        assertThat(jdbc.queryForObject("SELECT trang_thai FROM dbo.dong_bo_goi_muc WHERE goi_id = ? AND tai_nguyen = N'units'", String.class, groupId))
                .isEqualTo("INTERRUPTED");
        assertThat(jdbc.queryForObject("SELECT so_ban_ghi FROM dbo.dong_bo_goi_muc WHERE goi_id = ? AND tai_nguyen = N'units'", Long.class, groupId))
                .isEqualTo(12L);
        assertThat(jdbc.queryForObject("SELECT so_ban_ghi FROM dbo.dong_bo_goi_muc WHERE goi_id = ? AND tai_nguyen = N'ethnicities'", Long.class, groupId))
                .isEqualTo(42L);
        assertThat(jdbc.queryForObject("SELECT trang_thai FROM dbo.dong_bo_goi_muc WHERE goi_id = ? AND tai_nguyen = N'staff'", String.class, groupId))
                .isEqualTo("SKIPPED");
        assertThat(jdbc.queryForObject("SELECT trang_thai FROM dbo.dong_bo_luot WHERE id = ?", String.class, ctRunId))
                .isEqualTo("INTERRUPTED");
        assertThat(jdbc.queryForObject("SELECT trang_thai FROM dbo.dot_dong_bo WHERE id = ?", String.class, unitRunId))
                .isEqualTo("interrupted");
        assertThat(jdbc.queryForObject(
                "SELECT goi_loi_cuoi_id FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ? AND tai_nguyen = N'ethnicities'",
                String.class, sourceId)).isEqualToIgnoringCase(groupId.toString());
        assertThat(jdbc.queryForObject(
                "SELECT ma_loi_cuoi FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ? AND tai_nguyen = N'plans'",
                String.class, sourceId)).isEqualTo("INTERRUPTED");
        assertThat(jdbc.queryForObject(
                "SELECT goi_loi_cuoi_id FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ? AND tai_nguyen = N'plans'",
                String.class, sourceId)).isEqualToIgnoringCase(groupId.toString());
        // Pre-run crash at T1 MUST NOT overwrite cohorts's newer standalone SUCCESS at T2 > T1!
        assertThat(jdbc.queryForObject(
                "SELECT ma_loi_cuoi FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ? AND tai_nguyen = N'cohorts'",
                String.class, sourceId)).isNull();
        assertThat(jdbc.queryForObject(
                "SELECT goi_loi_cuoi_id FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ? AND tai_nguyen = N'cohorts'",
                String.class, sourceId)).isNull();
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE hanh_dong = N'SYNC_GROUP_RECONCILED' AND doi_tuong_id = ?",
                Integer.class, groupId.toString())).isEqualTo(1);

        // 4. Subsequent dispatch for same resources succeeds without 409 SYNC_SCOPE_OVERLAP!
        var props = new SyncOrchestratorProperties(
                true, "SYNC05-T5", URI.create("http://127.0.0.1:18081"), "TEST-KEY",
                SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, null, 5000, 2, 120000, 100);
        try (var dedicated = SyncDedicatedDataSource.wrapExternal(ds);
             var orchestrator = new SyncGroupOrchestrator(
                     ds, new DataSourceTransactionManager(ds), dedicated, props, reconciler, inspector,
                     (src, res, gid, ctCb, uCb) -> new SyncGroupOrchestrator.ResourceExecutionResult(null, null, 0))) {
            var next = orchestrator.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    sourceId, SyncResourceRegistry.Scope.CUSTOM, List.of("units", "ethnicities"),
                    "T5 chạy lại sau khi reconcile crash", null, null, null));
            var nextDone = SyncOrchestrationSchemaAndLifecycleIT.awaitTerminalGroup(
                    orchestrator, next.groupId(), Duration.ofSeconds(10));
            assertThat(nextDone.status()).isEqualTo("SUCCESS");
        }

        // 5. Zombie worker fence check: losing Session applock MUST throw STALE_WORKER inside fenceInTransaction!
        UUID zombieGroupId = UUID.randomUUID();
        UUID zombieOwner = UUID.randomUUID();
        try (var zombieLease = SyncLockProtocol.acquireGroupLease(
                ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, sourceId, zombieGroupId, zombieOwner)) {
            try (PreparedStatement rel = zombieLease.connection().prepareStatement(
                    "EXEC sys.sp_releaseapplock @Resource = ?, @LockOwner = 'Session'")) {
                rel.setNString(1, zombieLease.lockName());
                rel.execute();
            }
            zombieLease.connection().setAutoCommit(false);
            assertThatThrownBy(zombieLease::fenceInTransaction)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("STALE_WORKER");
            zombieLease.connection().rollback();
            zombieLease.connection().setAutoCommit(true);
        }
    }

    @Test
    void t6_crashedUnitsMidMultiPageBlocksReadPath1AndChildFkBeforeReconcile() throws Exception {
        DataSource ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        long sourceId = SyncOrchestrationSchemaAndLifecycleIT.insertActiveSource(
                jdbc, "SYNC05-T6-" + SyncOrchestrationSchemaAndLifecycleIT.shortId());
        String tag = SyncOrchestrationSchemaAndLifecycleIT.shortId();
        UUID epoch = UUID.randomUUID();

        // 1. Seed a prior clean units success checkpoint (id = S1) + unit row + crashed N'running' run (id = S2 > S1)
        //    that already committed page 1 (so_ban_ghi_thanh_cong = 1) and lost its Session lock WITHOUT reconcile!
        jdbc.update(
                "INSERT dbo.dot_dong_bo(he_thong_nguon_id, loai_doi_tuong, che_do_dong_bo, con_tro_sau, trang_thai, thoi_diem_ket_thuc)"
                        + " VALUES (?, N'units', N'full', ?, N'success', SYSUTCDATETIME())",
                sourceId, epoch + ":10");
        jdbc.update(
                "INSERT dbo.don_vi(ma, ten, he_thong_nguon_id, ma_dinh_danh_ben_ngoai) VALUES (?, N'Khoa CNTT', ?, N'7001')",
                "DV-T6-" + tag, sourceId);
        var unitGuard = new UnitSyncGuard(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 5000);
        var unitRepo = new UnitSyncRepository(new UnitSourceMapper());
        UnitSyncGuard.Handle crashedHandle = unitGuard.acquire(sourceId);
        crashedHandle.begin();
        long crashedRunId = unitRepo.startRun(crashedHandle.connection(), sourceId, "full", null);
        unitRepo.progress(crashedHandle.connection(), crashedRunId, 1, epoch);
        crashedHandle.connection().commit();
        crashedHandle.connection().setAutoCommit(true);
        // Simulate abrupt crash before reconcile!
        crashedHandle.connection().abort(Runnable::run);

        // 2. BEFORE reconcileStaleRuns: Read Path 1 MUST reject with SYNC_DATA_INCONSISTENT (never eligible=true!)
        var inspector = new SyncReadinessInspector();
        try (Connection c = ds.getConnection()) {
            c.setAutoCommit(false);
            assertThat(SyncLockProtocol.tryAcquireReadGateShared(c, sourceId)).isTrue();
            var gate = inspector.evaluateSnapshotGate(c, sourceId, Set.of("units"));
            assertThat(gate.eligible()).isFalse();
            assertThat(gate.errorCode()).isEqualTo("SYNC_DATA_INCONSISTENT");
            var snap = inspector.inspectResources(c, sourceId, Set.of("units"), true).get("units");
            assertThat(snap.dirty()).isTrue();
            assertThat(snap.lastErrorCode()).isEqualTo("INTERRUPTED");
            c.rollback();
        }

        assertRejected(jdbc, sourceId, "units", "SYNC_DATA_INCONSISTENT");

        // 3. BEFORE reconcileStaleRuns: Child FK (staff -> units) MUST reject with FK_MAPPING_REQUIRED!
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 5000);
        try (var staffLease = store.acquire(sourceId, "staff")) {
            UUID staffRun = UUID.randomUUID();
            jdbc.update(
                    "INSERT dbo.dong_bo_luot(id, he_thong_nguon_id, tai_nguyen, the_he, chu_so_huu, export_id,"
                            + " source_epoch, che_do, tu_version, den_version, as_of, trang_thai)"
                            + " VALUES (?, ?, N'staff', ?, ?, ?, ?, 'full', NULL, 10, SYSUTCDATETIME(), 'RUNNING')",
                    staffRun, sourceId, staffLease.generation, staffLease.owner, UUID.randomUUID(), epoch);
            var staffItem = SyncOrchestrationSchemaAndLifecycleIT.ctItem(
                    "7101", SyncOrchestrationSchemaAndLifecycleIT.staffData("CB-T6-" + tag, "7001", "GV Test"));
            assertThatThrownBy(() -> new JdbcFoundationTarget("staff").apply(staffLease.connection, sourceId, staffItem))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("FK_MAPPING_REQUIRED");
            jdbc.update("DELETE FROM dbo.dong_bo_luot WHERE id = ?", staffRun);
        }
    }

    @Test
    void t7_abBaStressDispatchReconcileVsReadPath1HasZeroDeadlock() throws Exception {
        DataSource ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        long sourceId = SyncOrchestrationSchemaAndLifecycleIT.insertActiveSource(
                jdbc, "SYNC05-T7-" + SyncOrchestrationSchemaAndLifecycleIT.shortId());
        UUID epoch = UUID.randomUUID();

        // Seed clean baseline for ethnicities AND a dead RUNNING group + dead RUNNING ct26 run so Dispatch TX
        // MUST execute reconcileInTransaction()!
        jdbc.update(
                "INSERT dbo.dong_bo_trang_thai(he_thong_nguon_id, tai_nguyen, source_epoch, ct_version, dang_ghi_do, thoi_diem_thanh_cong_cuoi)"
                        + " VALUES (?, N'ethnicities', ?, 10, 0, SYSUTCDATETIME())",
                sourceId, epoch);
        UUID deadGroupId = UUID.randomUUID();
        jdbc.update(
                "INSERT dbo.dong_bo_goi(id, he_thong_nguon_id, pham_vi, tai_nguyen_yeu_cau_json, trang_thai, chu_so_huu, tong_so_muc)"
                        + " VALUES (?, ?, N'CUSTOM', N'[\"nationalities\"]', N'RUNNING', ?, 1)",
                deadGroupId, sourceId, UUID.randomUUID());
        jdbc.update(
                "INSERT dbo.dong_bo_goi_muc(goi_id, tai_nguyen, thu_tu, trang_thai) VALUES (?, N'nationalities', 1, N'RUNNING')",
                deadGroupId);

        var props = new SyncOrchestratorProperties(
                true, "SYNC05-T7", URI.create("http://127.0.0.1:18081"), "TEST-KEY",
                SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, null, 5000, 2, 120000, 100);
        var inspector = new SyncReadinessInspector();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try (var dedicated = SyncDedicatedDataSource.wrapExternal(ds);
             var orchestrator = new SyncGroupOrchestrator(
                     ds, new DataSourceTransactionManager(ds), dedicated, props, new SyncReconciler(), inspector,
                     (src, res, gid, ctCb, uCb) -> new SyncGroupOrchestrator.ResourceExecutionResult(null, null, 1))) {
            // Conn 1 holds Tier 2 read-gate Shared -> Conn 2 calls dispatch() (must wait on Tier 2 BEFORE Tier 3 reconcile!)
            // -> While Conn 2 is waiting, Conn 1 reads dong_bo_goi & dong_bo_trang_thai via evaluateSnapshotGate -> 0 SQL 1205 deadlock!
            CountDownLatch readerLocked = new CountDownLatch(1);
            CountDownLatch readerCanScan = new CountDownLatch(1);
            Future<SyncReadinessInspector.GateEvaluation> readerFuture = pool.submit(() -> {
                try (Connection c1 = ds.getConnection()) {
                    c1.setAutoCommit(false);
                    assertThat(SyncLockProtocol.tryAcquireReadGateShared(c1, sourceId)).isTrue();
                    readerLocked.countDown();
                    assertThat(readerCanScan.await(10, TimeUnit.SECONDS)).isTrue();
                    var gate = inspector.evaluateSnapshotGate(c1, sourceId, Set.of("ethnicities"));
                    c1.commit();
                    return gate;
                }
            });
            assertThat(readerLocked.await(5, TimeUnit.SECONDS)).isTrue();

            Future<SyncGroupOrchestrator.GroupDetail> dispatchFuture = pool.submit(() -> orchestrator.dispatch(
                    new SyncGroupOrchestrator.DispatchCommand(
                            sourceId, SyncResourceRegistry.Scope.CUSTOM, List.of("nationalities"),
                            "T7 chứng minh không AB-BA deadlock giữa reconcile và Read Path 1", null, null, null)));

            // Give Conn 2 time to reach Tier 2 wait; if Tier 3 reconcile ran first, Conn 1's scan below would deadlock 1205!
            Thread.sleep(350);
            assertThat(dispatchFuture.isDone()).isFalse();
            readerCanScan.countDown();

            var gate = readerFuture.get(10, TimeUnit.SECONDS);
            assertThat(gate.eligible()).isTrue();
            var dispatched = dispatchFuture.get(10, TimeUnit.SECONDS);
            var done = SyncOrchestrationSchemaAndLifecycleIT.awaitTerminalGroup(
                    orchestrator, dispatched.groupId(), Duration.ofSeconds(10));
            assertThat(done.status()).isEqualTo("SUCCESS");
            assertThat(jdbc.queryForObject("SELECT trang_thai FROM dbo.dong_bo_goi WHERE id = ?", String.class, deadGroupId))
                    .isEqualTo("INTERRUPTED");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void t8_liveCt26PageWriteNeverDeadlocksWithParallelNonOverlappingDispatchReconcile() throws Exception {
        DataSource ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        long sourceId = SyncOrchestrationSchemaAndLifecycleIT.insertActiveSource(
                jdbc, "SYNC05-T8-" + SyncOrchestrationSchemaAndLifecycleIT.shortId());
        String tag = SyncOrchestrationSchemaAndLifecycleIT.shortId();
        UUID epoch = UUID.randomUUID();
        JsonNode pageJson = new ObjectMapper().readTree(SyncOrchestrationSchemaAndLifecycleIT.ctPage(
                epoch, 10, null,
                SyncOrchestrationSchemaAndLifecycleIT.ctItem("9001", Map.of("code", "DT-T8-" + tag, "name", "Kinh"))));

        CountDownLatch holdingPkLock = new CountDownLatch(1);
        CountDownLatch releasePage = new CountDownLatch(1);
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 5000);
        var delegateTarget = new JdbcFoundationTarget("ethnicities");
        SyncTarget pausingTarget = new SyncTarget() {
            @Override
            public String resource() {
                return delegateTarget.resource();
            }

            @Override
            public boolean hasMappings(Connection c, long src) throws SQLException {
                return delegateTarget.hasMappings(c, src);
            }

            @Override
            public Long apply(Connection c, long src, JsonNode item) throws SQLException {
                Long id = delegateTarget.apply(c, src, item);
                // At this exact point, DurableSyncStore.page() holds U lock on PK(runA) in dong_bo_luot,
                // BEFORE UPDATE dong_bo_luot SET trang_thai='SUCCESS' touches ix_dong_bo_luot_running!
                holdingPkLock.countDown();
                try {
                    assertThat(releasePage.await(15, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return id;
            }

            @Override
            public void markAbsent(Connection c, long src, long srcId) throws SQLException {
                delegateTarget.markAbsent(c, src, srcId);
            }
        };

        var props = new SyncOrchestratorProperties(
                true, "SYNC05-T8", URI.create("http://127.0.0.1:18081"), "TEST-KEY",
                SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, null, 5000, 2, 120000, 100);
        var reconciler = new SyncReconciler();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try (var dedicated = SyncDedicatedDataSource.wrapExternal(ds);
             var orchestrator = new SyncGroupOrchestrator(
                     ds, new DataSourceTransactionManager(ds), dedicated, props, reconciler, new SyncReadinessInspector(),
                     (src, res, gid, ctCb, uCb) -> new SyncGroupOrchestrator.ResourceExecutionResult(null, null, 1))) {
            Future<DurableSyncStore.Outcome> pageFuture = pool.submit(() -> {
                try (var lease = store.acquireInGroup(sourceId, "ethnicities")) {
                    UUID runId = store.beginRun(lease, pageJson);
                    return store.page(lease, runId, 1, null, pageJson, pausingTarget);
                }
            });
            assertThat(holdingPkLock.await(10, TimeUnit.SECONDS)).isTrue();

            // While Conn 1 holds U lock on PK(runA), Conn 2 runs reconcileStandalone + non-overlapping dispatch()
            // -> MUST complete immediately (< 3s) with 0 SQL Server Error 1205 deadlock and 0 blocking!
            long startMs = System.currentTimeMillis();
            assertThat(reconciler.reconcileStandalone(ds, sourceId, "DISPATCH").anyChanged()).isFalse();
            var otherGroup = orchestrator.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    sourceId, SyncResourceRegistry.Scope.CUSTOM, List.of("nationalities"),
                    "T8 chạy nhóm không giao nhau song song với page() đang giữ PK dong_bo_luot", null, null, null));
            long elapsedMs = System.currentTimeMillis() - startMs;
            assertThat(elapsedMs).isLessThan(3000L);

            releasePage.countDown();
            var pageOutcome = pageFuture.get(10, TimeUnit.SECONDS);
            assertThat(pageOutcome.complete()).isTrue();
            assertThat(SyncOrchestrationSchemaAndLifecycleIT.awaitTerminalGroup(
                    orchestrator, otherGroup.groupId(), Duration.ofSeconds(10)).status()).isEqualTo("SUCCESS");
        } finally {
            pool.shutdownNow();
        }
    }
    private static VerifiedSourceContext read(JdbcTemplate jdbc, long source, Set<String> resources) {
        String code = jdbc.queryForObject("SELECT ma FROM dbo.he_thong_ngoai WHERE id = ?", String.class, source);
        var port = new JdbcFoundationSyncReadPort(jdbc, code, new SyncReadinessInspector());
        var tx = new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource()));
        return tx.execute(status -> port.acquireVerifiedSnapshotGate(resources));
    }

    private static void assertRejected(JdbcTemplate jdbc, long source, String resource, String error) {
        assertThatThrownBy(() -> read(jdbc, source, Set.of(resource)))
                .isInstanceOfSatisfying(ReadUnavailable.class, failure -> {
                    assertThat(failure.httpStatus()).isEqualTo(503);
                    assertThat(failure.errorCode()).isEqualTo(error);
                });
    }
}
