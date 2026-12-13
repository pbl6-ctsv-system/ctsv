package pbl6.ctsv.foundation.sync;

import com.sun.net.httpserver.HttpServer;
import java.io.PrintWriter;
import java.net.InetSocketAddress;
import java.net.URI;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.ReadUnavailable;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminHttp;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Real SQL Server 2022 ({@code ctsv_sync_test}, {@code RCSI=0}) regression and concurrency proofs for {@code SYNC-08B}.
 */
class SyncHardening08bIT {

    private static final String INSTANCE = "DEV2022";

    @Test
    void disconnectingGroupLeaseBeforeAcquireBlocksWriterWhileReaderHoldsSnapshotGate() throws Exception {
        DataSource ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        var fixture = SyncReadFixture.create(jdbc, Set.of("ethnicities"));
        long sourceId = fixture.sourceId();
        UUID epoch = fixture.epoch();
        String tag = SyncOrchestrationSchemaAndLifecycleIT.shortId();

        AtomicInteger httpCalls = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/dao-tao/dan-toc", exchange -> {
            httpCalls.incrementAndGet();
            SyncOrchestrationSchemaAndLifecycleIT.sendJson(
                    exchange,
                    200,
                    incrementalPage(
                            UUID.randomUUID(),
                            epoch,
                            0L,
                            11L,
                            null,
                            incrementalItem(
                                    "91001", "11", Map.of("code", "DT-08B1A-" + tag, "name", "Leak Row"))));
        });
        server.start();
        URI baseUrl = URI.create("http://127.0.0.1:" + server.getAddress().getPort());

        var trackingDs = new ConnectionTrackingDataSource(ds);
        var props = new SyncOrchestratorProperties(
                true, fixture.code(), baseUrl, "TEST-KEY",
                SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, null, 5000, 2, 120000);
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 5000);
        CountDownLatch workerEnteredRunner = new CountDownLatch(1);
        CountDownLatch allowWorkerContinue = new CountDownLatch(1);
        CountDownLatch workerFinishedRunner = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);

        try (var dedicated = SyncDedicatedDataSource.wrapExternal(trackingDs);
             var orchestrator = new SyncGroupOrchestrator(
                     ds,
                     new DataSourceTransactionManager(ds),
                     dedicated,
                     props,
                     new SyncReconciler(),
                     new SyncReadinessInspector(),
                     (src, res, gid, onRunStarted) -> {
                         workerEnteredRunner.countDown();
                         awaitLatch(allowWorkerContinue);
                         try (var client = SyncOrchestrationSchemaAndLifecycleIT.fastCtClient(baseUrl, res, 10)) {
                             var out = new CtSyncService(store, client, new JdbcFoundationTarget(res), src, 10, 1000)
                                     .syncInGroup(gid, onRunStarted);
                             return new SyncGroupOrchestrator.ResourceExecutionResult(out.run(), out.processed());
                         } finally {
                             workerFinishedRunner.countDown();
                         }
                     })) {
            var created = orchestrator.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    sourceId, SyncResourceRegistry.Scope.CUSTOM, List.of("ethnicities"),
                    "08B.1 test mất GroupLease trước khi lấy khóa tài nguyên", null, null, null));
            assertThat(workerEnteredRunner.await(10, TimeUnit.SECONDS)).isTrue();

            // 1. Kill Connection A (GroupLease) right after updateItemRunning committed and wait until SQL releases it.
            assertThat(trackingDs.connections()).isNotEmpty();
            abortConnection(trackingDs.connections().getFirst());
            awaitLockReleased(ds, SyncLockProtocol.groupLock(sourceId, created.groupId()));

            // 2. Reader Path 1 acquires & holds Shared read-gate while Connection B tries to run syncInGroup.
            CountDownLatch readerEntered = new CountDownLatch(1);
            CountDownLatch releaseReader = new CountDownLatch(1);
            var tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
            Future<UUID> readerFuture = pool.submit(() -> tx.execute(status -> {
                var verified = fixture.port(jdbc).acquireVerifiedSnapshotGate(Set.of("ethnicities"));
                readerEntered.countDown();
                awaitLatch(releaseReader);
                return verified.sourceEpoch();
            }));
            assertThat(readerEntered.await(10, TimeUnit.SECONDS)).isTrue();

            // 3. Let Connection B attempt acquireInGroup while Reader holds read-gate!
            allowWorkerContinue.countDown();
            assertThat(workerFinishedRunner.await(10, TimeUnit.SECONDS)).isTrue();

            // Connection B MUST have failed closed: 0 HTTP calls, 0 rows written, checkpoint untouched, 0 runs created!
            assertThat(httpCalls.get()).isZero();
            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM dbo.dan_toc WHERE he_thong_nguon_id = ? AND ma = ?",
                    Integer.class, sourceId, "DT-08B1A-" + tag)).isZero();
            assertThat(jdbc.queryForObject(
                    "SELECT ct_version FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ? AND tai_nguyen = N'ethnicities'",
                    Long.class, sourceId)).isEqualTo(0L);
            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM dbo.dong_bo_luot WHERE goi_id = ?",
                    Integer.class, created.groupId())).isZero();

            // Reader completes cleanly without observing uncommitted/interleaved mutations.
            releaseReader.countDown();
            assertThat(readerFuture.get(10, TimeUnit.SECONDS)).isEqualTo(epoch);

            // Reconciler cleanly interrupts the dead group and Read Path 1 stays readable.
            var reconciled = orchestrator.reconcileStaleRuns(sourceId, "TEST");
            assertThat(reconciled.groupsInterrupted()).isEqualTo(1);
            assertThat(jdbc.queryForObject(
                    "SELECT trang_thai FROM dbo.dong_bo_goi WHERE id = ?", String.class, created.groupId()))
                    .isEqualTo("INTERRUPTED");
            assertThat(SyncConcurrencyProtocolIT.read(jdbc, sourceId, Set.of("ethnicities")).sourceEpoch())
                    .isEqualTo(epoch);
        } finally {
            pool.shutdownNow();
            server.stop(0);
        }
    }

    @Test
    void disconnectingGroupLeaseMidHttpAndMidPaginationPreventsRunAndCheckpointCommit() throws Exception {
        DataSource ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        var fixture = SyncReadFixture.create(jdbc, Set.of("ethnicities"));
        long sourceId = fixture.sourceId();
        UUID epoch = fixture.epoch();
        String tag = SyncOrchestrationSchemaAndLifecycleIT.shortId();

        // Part A: GroupLease dies during page-1 HTTP -> beginRun() must abort with STALE_WORKER (0 runs, 0 rows).
        var trackingA = new ConnectionTrackingDataSource(ds);
        AtomicBoolean killedA = new AtomicBoolean(false);
        HttpServer serverA = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        serverA.createContext("/api/dao-tao/dan-toc", exchange -> {
            if (killedA.compareAndSet(false, true)) {
                abortConnection(trackingA.connections().getFirst());
                awaitLockReleasedUnchecked(ds, SyncLockProtocol.groupLock(sourceId, trackingA.activeGroupId()));
            }
            SyncOrchestrationSchemaAndLifecycleIT.sendJson(
                    exchange,
                    200,
                    incrementalPage(
                            UUID.randomUUID(),
                            epoch,
                            0L,
                            11L,
                            null,
                            incrementalItem(
                                    "91011", "11", Map.of("code", "DT-08B1B1-" + tag, "name", "MidHttp Row"))));
        });
        serverA.start();
        URI urlA = URI.create("http://127.0.0.1:" + serverA.getAddress().getPort());
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 5000);
        CountDownLatch finishedA = new CountDownLatch(1);
        var propsA = new SyncOrchestratorProperties(
                true, fixture.code(), urlA, "TEST-KEY",
                SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, null, 5000, 2, 120000);

        try (var dedicatedA = SyncDedicatedDataSource.wrapExternal(trackingA);
             var orchA = new SyncGroupOrchestrator(
                     ds, new DataSourceTransactionManager(ds), dedicatedA, propsA,
                     new SyncReconciler(), new SyncReadinessInspector(),
                     (src, res, gid, onRunStarted) -> {
                         trackingA.setActiveGroupId(gid);
                         try (var client = SyncOrchestrationSchemaAndLifecycleIT.fastCtClient(urlA, res, 10)) {
                             var out = new CtSyncService(store, client, new JdbcFoundationTarget(res), src, 10, 1000)
                                     .syncInGroup(gid, onRunStarted);
                             return new SyncGroupOrchestrator.ResourceExecutionResult(out.run(), out.processed());
                         } finally {
                             finishedA.countDown();
                         }
                     })) {
            var gA = orchA.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    sourceId, SyncResourceRegistry.Scope.CUSTOM, List.of("ethnicities"),
                    "08B.1 test mất GroupLease giữa HTTP trang đầu", null, null, null));
            assertThat(finishedA.await(15, TimeUnit.SECONDS)).isTrue();
            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM dbo.dan_toc WHERE he_thong_nguon_id = ? AND ma = ?",
                    Integer.class, sourceId, "DT-08B1B1-" + tag)).isZero();
            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM dbo.dong_bo_luot WHERE goi_id = ?", Integer.class, gA.groupId())).isZero();
            assertThat(jdbc.queryForObject(
                    "SELECT ct_version FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ? AND tai_nguyen = N'ethnicities'",
                    Long.class, sourceId)).isEqualTo(0L);
            orchA.reconcileStaleRuns(sourceId, "TEST");
        } finally {
            serverA.stop(0);
        }

        // Part B: 2-page export; page 1 commits (dirty=1), then GroupLease dies during page-2 HTTP -> page 2 MUST NOT commit!
        var trackingB = new ConnectionTrackingDataSource(ds);
        AtomicBoolean failByKillingLease = new AtomicBoolean(true);
        HttpServer serverB = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        UUID exportIdB = UUID.randomUUID();
        serverB.createContext("/api/dao-tao/dan-toc", exchange -> {
            String query = exchange.getRequestURI().getQuery();
            boolean isPage2 = query != null && query.contains("cursor=p2");
            if (!isPage2) {
                SyncOrchestrationSchemaAndLifecycleIT.sendJson(
                        exchange,
                        200,
                        incrementalPage(
                                exportIdB, epoch, 0L, 12L, "p2",
                                incrementalItem(
                                        "91021", "11", Map.of("code", "DT-08B1B2-P1-" + tag, "name", "Page1"))));
            } else {
                if (failByKillingLease.compareAndSet(true, false)) {
                    abortConnection(trackingB.connections().getFirst());
                    awaitLockReleasedUnchecked(ds, SyncLockProtocol.groupLock(sourceId, trackingB.activeGroupId()));
                }
                SyncOrchestrationSchemaAndLifecycleIT.sendJson(
                        exchange,
                        200,
                        incrementalPage(
                                exportIdB, epoch, 0L, 12L, null,
                                incrementalItem(
                                        "91022", "12", Map.of("code", "DT-08B1B2-P2-" + tag, "name", "Page2"))));
            }
        });
        serverB.start();
        URI urlB = URI.create("http://127.0.0.1:" + serverB.getAddress().getPort());
        CountDownLatch finishedB = new CountDownLatch(1);
        var propsB = new SyncOrchestratorProperties(
                true, fixture.code(), urlB, "TEST-KEY",
                SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, null, 5000, 2, 120000);

        try (var dedicatedB = SyncDedicatedDataSource.wrapExternal(trackingB);
             var orchB = new SyncGroupOrchestrator(
                     ds, new DataSourceTransactionManager(ds), dedicatedB, propsB,
                     new SyncReconciler(), new SyncReadinessInspector(),
                     (src, res, gid, onRunStarted) -> {
                         trackingB.setActiveGroupId(gid);
                         try (var client = SyncOrchestrationSchemaAndLifecycleIT.fastCtClient(urlB, res, 1)) {
                             var out = new CtSyncService(store, client, new JdbcFoundationTarget(res), src, 1, 1000)
                                     .syncInGroup(gid, onRunStarted);
                             return new SyncGroupOrchestrator.ResourceExecutionResult(out.run(), out.processed());
                         } finally {
                             finishedB.countDown();
                         }
                     })) {
            var gB = orchB.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    sourceId, SyncResourceRegistry.Scope.CUSTOM, List.of("ethnicities"),
                    "08B.1 test mất GroupLease giữa trang 1 và trang 2", null, null, null));
            assertThat(finishedB.await(15, TimeUnit.SECONDS)).isTrue();

            // Page 1 was committed (dirty=1), page 2 MUST NOT have committed and checkpoint MUST remain at 0!
            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM dbo.dan_toc WHERE he_thong_nguon_id = ? AND ma = ?",
                    Integer.class, sourceId, "DT-08B1B2-P1-" + tag)).isEqualTo(1);
            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM dbo.dan_toc WHERE he_thong_nguon_id = ? AND ma = ?",
                    Integer.class, sourceId, "DT-08B1B2-P2-" + tag)).isZero();
            assertThat(jdbc.queryForObject(
                    "SELECT ct_version FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ? AND tai_nguyen = N'ethnicities'",
                    Long.class, sourceId)).isEqualTo(0L);
            assertThat(jdbc.queryForObject(
                    "SELECT dang_ghi_do FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ? AND tai_nguyen = N'ethnicities'",
                    Boolean.class, sourceId)).isTrue();

            // Reconcile marks dead group & run INTERRUPTED while keeping dirty=1 -> Read Path 1 blocked!
            orchB.reconcileStaleRuns(sourceId, "TEST");
            assertThatThrownBy(() -> SyncConcurrencyProtocolIT.read(jdbc, sourceId, Set.of("ethnicities")))
                    .isInstanceOfSatisfying(ReadUnavailable.class, failure -> {
                        assertThat(failure.httpStatus()).isEqualTo(503);
                        assertThat(failure.errorCode()).isEqualTo("SYNC_DATA_INCONSISTENT");
                    });

            // Recovery retry completes both pages cleanly -> dirty=0, checkpoint=12, Read Path 1 opens!
            var retry = orchB.retryGroup(new SyncGroupOrchestrator.RetryCommand(
                    sourceId, gB.groupId(), "08B.1 phục hồi sau khi rớt GroupLease trang 2", null, null, null));
            var retryDone = SyncOrchestrationSchemaAndLifecycleIT.awaitTerminalGroup(
                    orchB, retry.groupId(), Duration.ofSeconds(15));
            assertThat(retryDone.status()).isEqualTo("SUCCESS");
            assertThat(jdbc.queryForObject(
                    "SELECT ct_version FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ? AND tai_nguyen = N'ethnicities'",
                    Long.class, sourceId)).isEqualTo(12L);
            assertThat(SyncConcurrencyProtocolIT.read(jdbc, sourceId, Set.of("ethnicities")).sourceEpoch())
                    .isEqualTo(epoch);
        } finally {
            serverB.stop(0);
        }
    }

    @Test
    void disconnectingGroupLeaseOnLinkRunAbortsBeforeApplyingPage1() throws Exception {
        DataSource ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        var fixture = SyncReadFixture.create(jdbc, Set.of("ethnicities"));
        long sourceId = fixture.sourceId();
        UUID epoch = fixture.epoch();
        String tag = SyncOrchestrationSchemaAndLifecycleIT.shortId();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/dao-tao/dan-toc", exchange -> SyncOrchestrationSchemaAndLifecycleIT.sendJson(
                exchange,
                200,
                incrementalPage(
                        UUID.randomUUID(),
                        epoch,
                        0L,
                        11L,
                        null,
                        incrementalItem(
                                "91031", "11", Map.of("code", "DT-08B1C-" + tag, "name", "LinkRunFail")))));
        server.start();
        URI baseUrl = URI.create("http://127.0.0.1:" + server.getAddress().getPort());

        var trackingDs = new ConnectionTrackingDataSource(ds);
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 5000);
        AtomicBoolean killOnLinkRun = new AtomicBoolean(true);
        CountDownLatch finished = new CountDownLatch(1);
        var props = new SyncOrchestratorProperties(
                true, fixture.code(), baseUrl, "TEST-KEY",
                SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, null, 5000, 2, 120000);

        try (var dedicated = SyncDedicatedDataSource.wrapExternal(trackingDs);
             var orchestrator = new SyncGroupOrchestrator(
                     ds, new DataSourceTransactionManager(ds), dedicated, props,
                     new SyncReconciler(), new SyncReadinessInspector(),
                     (src, res, gid, onRunStarted) -> {
                         try (var client = SyncOrchestrationSchemaAndLifecycleIT.fastCtClient(baseUrl, res, 10)) {
                             var out = new CtSyncService(store, client, new JdbcFoundationTarget(res), src, 10, 1000)
                                     .syncInGroup(gid, runId -> {
                                         if (killOnLinkRun.compareAndSet(true, false)) {
                                             // Kill Connection A right before orchestrator links runId -> linkRunOrAbort must abort!
                                             abortConnection(trackingDs.connections().getFirst());
                                             awaitLockReleasedUnchecked(ds, SyncLockProtocol.groupLock(sourceId, gid));
                                         }
                                         onRunStarted.accept(runId);
                                     });
                             return new SyncGroupOrchestrator.ResourceExecutionResult(out.run(), out.processed());
                         } finally {
                             finished.countDown();
                         }
                     })) {
            var created = orchestrator.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    sourceId, SyncResourceRegistry.Scope.CUSTOM, List.of("ethnicities"),
                    "08B.1 test mất GroupLease ngay lúc liên kết lượt", null, null, null));
            assertThat(finished.await(15, TimeUnit.SECONDS)).isTrue();

            // Page 1 MUST NOT be applied and checkpoint MUST stay at 0!
            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM dbo.dan_toc WHERE he_thong_nguon_id = ? AND ma = ?",
                    Integer.class, sourceId, "DT-08B1C-" + tag)).isZero();
            assertThat(jdbc.queryForObject(
                    "SELECT ct_version FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ? AND tai_nguyen = N'ethnicities'",
                    Long.class, sourceId)).isEqualTo(0L);

            var reconciled = orchestrator.reconcileStaleRuns(sourceId, "TEST");
            assertThat(reconciled.groupsInterrupted()).isEqualTo(1);
            assertThat(reconciled.runsInterrupted()).isEqualTo(1);
            assertThat(jdbc.queryForObject(
                    "SELECT trang_thai FROM dbo.dong_bo_goi WHERE id = ?", String.class, created.groupId()))
                    .isEqualTo("INTERRUPTED");
            assertThat(jdbc.queryForObject(
                    "SELECT trang_thai FROM dbo.dong_bo_luot WHERE goi_id = ?", String.class, created.groupId()))
                    .isEqualTo("INTERRUPTED");
            assertThat(SyncConcurrencyProtocolIT.read(jdbc, sourceId, Set.of("ethnicities")).sourceEpoch())
                    .isEqualTo(epoch);

            // Recovery retry completes cleanly -> SUCCESS, row committed, checkpoint=11.
            var retry = orchestrator.retryGroup(new SyncGroupOrchestrator.RetryCommand(
                    sourceId, created.groupId(), "08B.1 phục hồi sau khi rớt GroupLease lúc liên kết lượt",
                    null, null, null));
            var retryDone = SyncOrchestrationSchemaAndLifecycleIT.awaitTerminalGroup(
                    orchestrator, retry.groupId(), Duration.ofSeconds(15));
            assertThat(retryDone.status()).isEqualTo("SUCCESS");
            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM dbo.dan_toc WHERE he_thong_nguon_id = ? AND ma = ?",
                    Integer.class, sourceId, "DT-08B1C-" + tag)).isEqualTo(1);
            assertThat(jdbc.queryForObject(
                    "SELECT ct_version FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ? AND tai_nguyen = N'ethnicities'",
                    Long.class, sourceId)).isEqualTo(11L);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void disconnectingGroupLeaseBeforeHttpAndRightBeforePageCommitPreventsWriteAndRollsBack() throws Exception {
        DataSource ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        var fixture = SyncReadFixture.create(jdbc, Set.of("ethnicities"));
        long sourceId = fixture.sourceId();
        UUID epoch = fixture.epoch();
        String tag = SyncOrchestrationSchemaAndLifecycleIT.shortId();
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 5000);

        // Part A: Out-of-scope acquireInGroup fails closed, AND disconnecting GroupLease right after acquireInGroup
        // makes beforeHttp() throw STALE_WORKER before any HTTP call can start.
        UUID gidA = UUID.randomUUID();
        UUID ownerA = UUID.randomUUID();
        jdbc.update("""
                INSERT dbo.dong_bo_goi(id, he_thong_nguon_id, pham_vi, tai_nguyen_yeu_cau_json,
                    trang_thai, chu_so_huu, tong_so_muc)
                VALUES (?, ?, N'CUSTOM', N'["ethnicities"]', N'RUNNING', ?, 1)
                """, gidA, sourceId, ownerA);
        var gLeaseA = SyncLockProtocol.acquireGroupLease(
                ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, sourceId, gidA, ownerA);
        try {
            assertThatThrownBy(() -> store.acquireInGroup(sourceId, "plans", gidA, ownerA))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("STALE_WORKER");
            try (var rLeaseA = store.acquireInGroup(sourceId, "ethnicities", gidA, ownerA)) {
                rLeaseA.beforeHttp();
                abortConnection(gLeaseA.connection());
                awaitLockReleased(ds, SyncLockProtocol.groupLock(sourceId, gidA));
                assertThatThrownBy(rLeaseA::beforeHttp)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("STALE_WORKER");
            }
        } finally {
            abortConnection(gLeaseA.connection());
            jdbc.update("UPDATE dbo.dong_bo_goi SET trang_thai = N'INTERRUPTED', so_muc_gian_doan = 1, thoi_diem_ket_thuc = SYSUTCDATETIME() WHERE id = ?", gidA);
        }

        // Part B: GroupLease disconnects inside page() AFTER fence(l) + checkpoint UPDATE and right BEFORE c.commit()
        // -> pre-commit requireSession(l) MUST throw STALE_WORKER and roll back BOTH data row AND checkpoint!
        UUID gidB = UUID.randomUUID();
        UUID ownerB = UUID.randomUUID();
        jdbc.update("""
                INSERT dbo.dong_bo_goi(id, he_thong_nguon_id, pham_vi, tai_nguyen_yeu_cau_json,
                    trang_thai, chu_so_huu, tong_so_muc)
                VALUES (?, ?, N'CUSTOM', N'["ethnicities"]', N'RUNNING', ?, 1)
                """, gidB, sourceId, ownerB);
        var gLeaseB = SyncLockProtocol.acquireGroupLease(
                ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, sourceId, gidB, ownerB);
        var preCommitFaultStore = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 5000) {
            @Override
            protected void fault(String point, Connection c) throws Exception {
                if ("final.afterCheckpoint".equals(point)) {
                    abortConnection(gLeaseB.connection());
                    awaitLockReleased(ds, SyncLockProtocol.groupLock(sourceId, gidB));
                }
            }
        };
        try (var rLeaseB = preCommitFaultStore.acquireInGroup(sourceId, "ethnicities", gidB, ownerB)) {
            var pageNode = json.readTree(incrementalPage(
                    UUID.randomUUID(), epoch, 0L, 15L, null,
                    incrementalItem("91041", "15", Map.of("code", "DT-08B1-PRECOMMIT-" + tag, "name", "Must Rollback"))));
            UUID runId = preCommitFaultStore.beginRun(rLeaseB, pageNode, gidB);
            assertThatThrownBy(() -> preCommitFaultStore.page(
                    rLeaseB, runId, 1, null, pageNode, new JdbcFoundationTarget("ethnicities")))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("STALE_WORKER");
            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM dbo.dan_toc WHERE he_thong_nguon_id = ? AND ma = ?",
                    Integer.class, sourceId, "DT-08B1-PRECOMMIT-" + tag)).isZero();
            assertThat(jdbc.queryForObject(
                    "SELECT ct_version FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ? AND tai_nguyen = N'ethnicities'",
                    Long.class, sourceId)).isEqualTo(0L);
            assertThat(jdbc.queryForObject(
                    "SELECT trang_thai FROM dbo.dong_bo_luot WHERE id = ?", String.class, runId))
                    .isEqualTo("RUNNING");
        } finally {
            abortConnection(gLeaseB.connection());
            jdbc.update("UPDATE dbo.dong_bo_goi SET trang_thai = N'INTERRUPTED', so_muc_gian_doan = 1, thoi_diem_ket_thuc = SYSUTCDATETIME() WHERE id = ?", gidB);
        }
    }

    @Test
    void batchedAppLockCheckMatchesLiveLocksAndNonOverlappingReaderPassesUnderRcsi0() throws Exception {
        DataSource ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        var fixture = SyncReadFixture.create(jdbc, Set.of("ethnicities", "nationalities"));
        long sourceId = fixture.sourceId();
        UUID groupId = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        jdbc.update("""
                INSERT dbo.dong_bo_goi(id, he_thong_nguon_id, pham_vi, tai_nguyen_yeu_cau_json,
                    trang_thai, chu_so_huu, tong_so_muc)
                VALUES (?, ?, N'CUSTOM', N'["ethnicities"]', N'RUNNING', ?, 1)
                """, groupId, sourceId, owner);
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 5000);
        try (var gLease = SyncLockProtocol.acquireGroupLease(
                ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, sourceId, groupId, owner);
             var rLease = store.acquireInGroup(sourceId, "ethnicities", groupId, owner)) {
            try (Connection probe = ds.getConnection()) {
                Set<String> live = SyncLockProtocol.livePerResourceLocks(
                        probe, sourceId, SyncResourceRegistry.allResourceNames());
                assertThat(live).containsExactly("ethnicities");
                assertThat(SyncLockProtocol.hasLiveOverlappingPerResourceLock(probe, sourceId, Set.of("nationalities")))
                        .isFalse();
                assertThat(SyncLockProtocol.hasLiveOverlappingPerResourceLock(
                        probe, sourceId, Set.of("nationalities", "ethnicities"))).isTrue();
            }
            // Non-overlapping Read Path 1 on nationalities MUST still succeed while ethnicities group+resource hold locks!
            assertThat(SyncConcurrencyProtocolIT.read(jdbc, sourceId, Set.of("nationalities")).sourceEpoch())
                    .isEqualTo(fixture.epoch());
            // Overlapping Read Path 1 on ethnicities MUST fail immediately with 503 SYNC_IN_PROGRESS.
            assertThatThrownBy(() -> SyncConcurrencyProtocolIT.read(jdbc, sourceId, Set.of("ethnicities")))
                    .isInstanceOfSatisfying(ReadUnavailable.class, failure -> {
                        assertThat(failure.httpStatus()).isEqualTo(503);
                        assertThat(failure.errorCode()).isEqualTo("SYNC_IN_PROGRESS");
                    });
        }
    }

    @Test
    void emptyAndAllNullFkChildExportsCannotCommitWhenDagParentMissingDirtyOrMismatchedEpoch() throws Exception {
        DataSource ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 5000);
        long sourceId = SyncOrchestrationSchemaAndLifecycleIT.insertActiveSource(
                jdbc, "SYNC08B2-" + SyncOrchestrationSchemaAndLifecycleIT.shortId());
        String tag = SyncOrchestrationSchemaAndLifecycleIT.shortId();
        UUID epoch1 = UUID.randomUUID();
        UUID epoch2 = UUID.randomUUID();
        var json = new com.fasterxml.jackson.databind.ObjectMapper();

        // 1. Seed ONLY plans at epoch1 (national-majors missing checkpoint).
        // Empty full export on programs MUST fail with FK_MAPPING_REQUIRED before opening a run!
        SyncTargetTestSupport.applyFull(store, sourceId, "plans", epoch1, 10L,
                SyncTargetTestSupport.upsertItem(61001L, null,
                        SyncTargetTestSupport.emptyData("plans").put("code", "HK-08B2-" + tag)));
        var emptyProgramsE1 = json.readTree(SyncOrchestrationSchemaAndLifecycleIT.ctPage(epoch1, 10L, null));
        try (var lease = store.acquire(sourceId, "programs")) {
            assertThatThrownBy(() -> store.beginRun(lease, emptyProgramsE1))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("FK_MAPPING_REQUIRED");
            assertThat(store.checkpoint(lease)).isNull();
        }
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.dong_bo_luot WHERE he_thong_nguon_id = ? AND tai_nguyen = N'programs'",
                Integer.class, sourceId)).isZero();

        // 2. Seed national-majors at epoch1 too -> now try empty export on programs with DIFFERENT epoch2!
        SyncTargetTestSupport.applyFull(store, sourceId, "national-majors", epoch1, 10L,
                SyncTargetTestSupport.upsertItem(62001L, null,
                        SyncTargetTestSupport.emptyData("national-majors").put("code", "QG-08B2-" + tag)));
        var emptyProgramsE2 = json.readTree(SyncOrchestrationSchemaAndLifecycleIT.ctPage(epoch2, 10L, null));
        try (var lease = store.acquire(sourceId, "programs")) {
            assertThatThrownBy(() -> store.beginRun(lease, emptyProgramsE2))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("FK_MAPPING_REQUIRED");
            assertThat(store.checkpoint(lease)).isNull();
        }

        // 3. Mark national-majors dirty -> all-NULL-FK programs row MUST also be rejected before writing!
        jdbc.update(
                "UPDATE dbo.dong_bo_trang_thai SET dang_ghi_do = 1 WHERE he_thong_nguon_id = ? AND tai_nguyen = N'national-majors'",
                sourceId);
        var nullFkProgram = SyncTargetTestSupport.emptyData("programs")
                .put("code", "CT-NULLFK-" + tag)
                .put("name", "All Null FKs");
        var nullFkPageE1 = json.readTree(SyncOrchestrationSchemaAndLifecycleIT.ctPage(
                epoch1, 10L, null, SyncTargetTestSupport.upsertItem(63001L, null, nullFkProgram)));
        try (var lease = store.acquire(sourceId, "programs")) {
            assertThatThrownBy(() -> store.beginRun(lease, nullFkPageE1))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("FK_MAPPING_REQUIRED");
            assertThat(store.checkpoint(lease)).isNull();
        }
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.chuong_trinh_dao_tao WHERE he_thong_nguon_id = ? AND ma = ?",
                Integer.class, sourceId, "CT-NULLFK-" + tag)).isZero();

        // 4. Clean parent -> 2-page export on programs: page 1 succeeds, then parent becomes dirty BEFORE page 2!
        // Page 2 (empty/all-NULL FK) MUST fail in store.page() and MUST NOT commit checkpoint!
        jdbc.update(
                "UPDATE dbo.dong_bo_trang_thai SET dang_ghi_do = 0 WHERE he_thong_nguon_id = ? AND tai_nguyen = N'national-majors'",
                sourceId);
        UUID multiExportId = UUID.randomUUID();
        var page1 = json.readTree(SyncOrchestrationSchemaAndLifecycleIT.ctPage(
                epoch1, multiExportId, 11L, "p2",
                SyncTargetTestSupport.upsertItem(63001L, null, nullFkProgram)));
        var page2 = json.readTree(SyncOrchestrationSchemaAndLifecycleIT.ctPage(
                epoch1, multiExportId, 11L, null,
                SyncTargetTestSupport.upsertItem(63002L, null,
                        SyncTargetTestSupport.emptyData("programs").put("code", "CT-NULLFK-P2-" + tag))));
        var target = new JdbcFoundationTarget("programs");
        try (var lease = store.acquire(sourceId, "programs")) {
            UUID runId = store.beginRun(lease, page1);
            assertThat(store.page(lease, runId, 1, null, page1, target).complete()).isFalse();
            // Simulate concurrent standalone parent sync dirtying national-majors between page 1 and page 2.
            jdbc.update(
                    "UPDATE dbo.dong_bo_trang_thai SET dang_ghi_do = 1 WHERE he_thong_nguon_id = ? AND tai_nguyen = N'national-majors'",
                    sourceId);
            assertThatThrownBy(() -> store.page(lease, runId, 2, "p2", page2, target))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("FK_MAPPING_REQUIRED");
            assertThat(store.checkpoint(lease)).isNull();
            assertThat(store.state(lease).dirty()).isTrue();
        }
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.chuong_trinh_dao_tao WHERE he_thong_nguon_id = ? AND ma = ?",
                Integer.class, sourceId, "CT-NULLFK-P2-" + tag)).isZero();

        // 5. Once national-majors is clean at epoch1 again, recovery full export with empty/all-NULL FK succeeds cleanly!
        jdbc.update(
                "UPDATE dbo.dong_bo_trang_thai SET dang_ghi_do = 0 WHERE he_thong_nguon_id = ? AND tai_nguyen = N'national-majors'",
                sourceId);
        SyncTargetTestSupport.applyFull(store, sourceId, "programs", epoch1, 12L,
                SyncTargetTestSupport.upsertItem(63001L, null, nullFkProgram));
        try (var lease = store.acquire(sourceId, "programs")) {
            assertThat(store.checkpoint(lease)).isEqualTo(new DurableSyncStore.Checkpoint(epoch1, 12L));
            assertThat(store.state(lease).dirty()).isFalse();
        }
    }

    @Test
    void emptyChildExportThroughServiceAndOrchestratorWritesParentMissingAuditAndBlocksRetryUntilParentClean()
            throws Exception {
        DataSource ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        var fixture = SyncReadFixture.create(jdbc, Set.of("plans", "national-majors"));
        long sourceId = fixture.sourceId();
        UUID epoch = fixture.epoch();

        AtomicBoolean dirtyParentBeforeBeginRun = new AtomicBoolean(true);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/dao-tao/chuong-trinh-dao-tao", exchange -> {
            if (dirtyParentBeforeBeginRun.compareAndSet(true, false)) {
                // Simulate concurrent parent dirtying after Dispatch TX validated parents and before child beginRun().
                jdbc.update(
                        "UPDATE dbo.dong_bo_trang_thai SET dang_ghi_do = 1 WHERE he_thong_nguon_id = ? AND tai_nguyen = N'national-majors'",
                        sourceId);
            }
            SyncOrchestrationSchemaAndLifecycleIT.sendJson(
                    exchange, 200, SyncOrchestrationSchemaAndLifecycleIT.ctPage(epoch, 10L, null));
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
                         try (var client = SyncOrchestrationSchemaAndLifecycleIT.fastCtClient(baseUrl, res, 10)) {
                             var out = new CtSyncService(store, client, new JdbcFoundationTarget(res), src, 10, 1000)
                                     .syncInGroup(gid, cb);
                             return new SyncGroupOrchestrator.ResourceExecutionResult(out.run(), out.processed());
                         }
                     })) {
            var created = orchestrator.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    sourceId, SyncResourceRegistry.Scope.CUSTOM, List.of("programs"),
                    "08B.2 kiểm chứng end-to-end export rỗng khi cha bẩn", null, null, null));
            var failed = SyncOrchestrationSchemaAndLifecycleIT.awaitTerminalGroup(
                    orchestrator, created.groupId(), Duration.ofSeconds(15));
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

            // While parent remains dirty, retryGroup MUST fail closed with 409 SYNC_PARENT_NOT_READY.
            assertThatThrownBy(() -> orchestrator.retryGroup(new SyncGroupOrchestrator.RetryCommand(
                    sourceId, created.groupId(), "08B.2 retry khi cha còn bẩn", null, null, null)))
                    .isInstanceOfSatisfying(SyncErrors.SyncException.class, ex -> {
                        assertThat(ex.httpStatus()).isEqualTo(409);
                        assertThat(ex.errorCode()).isEqualTo("SYNC_PARENT_NOT_READY");
                    });

            // Once parent is clean again, retryGroup succeeds and clears ma_loi_cuoi.
            jdbc.update(
                    "UPDATE dbo.dong_bo_trang_thai SET dang_ghi_do = 0 WHERE he_thong_nguon_id = ? AND tai_nguyen = N'national-majors'",
                    sourceId);
            var retried = orchestrator.retryGroup(new SyncGroupOrchestrator.RetryCommand(
                    sourceId, created.groupId(), "08B.2 retry sau khi cha sạch", null, null, null));
            var done = SyncOrchestrationSchemaAndLifecycleIT.awaitTerminalGroup(
                    orchestrator, retried.groupId(), Duration.ofSeconds(15));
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
    void historicalGroupsPreserveDagOrderAndImmutableReceiptsWithAndWithoutRetiredInternalMajors() throws Exception {
        DataSource ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        var fixture = SyncReadFixture.create(jdbc, Set.of("units", "plans", "national-majors"));
        long sourceId = fixture.sourceId();

        // Group A: pre-08A group containing retired internal-majors (rank 8) + later items -> strictly increasing 25-era ranks.
        UUID groupWithRetired = UUID.randomUUID();
        jdbc.update("""
                INSERT dbo.dong_bo_goi(id, he_thong_nguon_id, pham_vi, tai_nguyen_yeu_cau_json,
                    trang_thai, chu_so_huu, tong_so_muc, so_muc_thanh_cong, so_muc_that_bai, so_muc_bo_qua, thoi_diem_ket_thuc)
                VALUES (?, ?, N'CUSTOM', N'["units","internal-majors","reference-values","programs"]',
                    N'PARTIAL', NEWID(), 4, 1, 1, 2, SYSUTCDATETIME())
                """, groupWithRetired, sourceId);
        jdbc.update("""
                INSERT dbo.dong_bo_goi_muc(goi_id, tai_nguyen, thu_tu, trang_thai, thoi_diem_ket_thuc, ma_loi)
                VALUES (?, N'units', 1, N'SUCCESS', SYSUTCDATETIME(), NULL),
                       (?, N'internal-majors', 2, N'FAILED', SYSUTCDATETIME(), N'SOURCE_UNAVAILABLE'),
                       (?, N'reference-values', 3, N'SKIPPED', SYSUTCDATETIME(), N'INTERRUPTED'),
                       (?, N'programs', 4, N'SKIPPED', SYSUTCDATETIME(), N'PARENT_FAILED')
                """, groupWithRetired, groupWithRetired, groupWithRetired, groupWithRetired);

        // Group B: pre-08A CUSTOM group WITHOUT internal-majors (only programs) -> GET uses current 24-catalog dagOrder=10.
        UUID groupWithoutRetired = UUID.randomUUID();
        jdbc.update("""
                INSERT dbo.dong_bo_goi(id, he_thong_nguon_id, pham_vi, tai_nguyen_yeu_cau_json,
                    trang_thai, chu_so_huu, tong_so_muc, so_muc_that_bai, thoi_diem_ket_thuc)
                VALUES (?, ?, N'CUSTOM', N'["programs"]', N'FAILED', NEWID(), 1, 1, SYSUTCDATETIME())
                """, groupWithoutRetired, sourceId);
        jdbc.update("""
                INSERT dbo.dong_bo_goi_muc(goi_id, tai_nguyen, thu_tu, trang_thai, thoi_diem_ket_thuc, ma_loi)
                VALUES (?, N'programs', 1, N'FAILED', SYSUTCDATETIME(), N'SOURCE_UNAVAILABLE')
                """, groupWithoutRetired);

        var groupStore = new SyncGroupStore();
        try (Connection c = ds.getConnection()) {
            var detailWith = groupStore.readGroupDetail(c, groupWithRetired);
            assertThat(detailWith.items()).extracting(SyncGroupOrchestrator.GroupItemView::resource)
                    .containsExactly("units", "internal-majors", "reference-values", "programs");
            assertThat(detailWith.items()).extracting(SyncGroupOrchestrator.GroupItemView::order)
                    .containsExactly(1, 8, 9, 11);
            assertThat(detailWith.retryable()).isTrue();

            var detailWithout = groupStore.readGroupDetail(c, groupWithoutRetired);
            assertThat(detailWithout.items()).singleElement().satisfies(item -> {
                assertThat(item.resource()).isEqualTo("programs");
                assertThat(item.order()).isEqualTo(10);
            });
            assertThat(detailWithout.retryable()).isTrue();
        }

        // Retrying Group A creates a new 24-catalog group excluding internal-majors with current ranks [8, 10].
        // Also verify real HTTP/MockMvc replay of pre-08A immutable receipts in dbo.authz_idempotency_receipt!
        try (var admin = new SyncAdminFixture()) {
            var adminSource = admin.source("units", "plans", "national-majors", "internal-majors");
            long adminSourceId = adminSource.sourceId();
            UUID pre08aGroup = UUID.randomUUID();
            admin.jdbc.update("""
                    INSERT dbo.dong_bo_goi(id, he_thong_nguon_id, pham_vi, tai_nguyen_yeu_cau_json,
                        trang_thai, chu_so_huu, tong_so_muc, so_muc_that_bai, thoi_diem_ket_thuc)
                    VALUES (?, ?, N'CUSTOM', N'["programs"]', N'FAILED', NEWID(), 1, 1, SYSUTCDATETIME())
                    """, pre08aGroup, adminSourceId);
            admin.jdbc.update("""
                    INSERT dbo.dong_bo_goi_muc(goi_id, tai_nguyen, thu_tu, trang_thai, thoi_diem_ket_thuc, ma_loi)
                    VALUES (?, N'programs', 1, N'FAILED', SYSUTCDATETIME(), N'SOURCE_UNAVAILABLE')
                    """, pre08aGroup);

            var http = new AuthzAdminHttp(admin.mapper);
            var receiptSupport = new AuthzAdminSupport(
                    admin.jdbc, admin.auth.readPort(), null, http, admin.tx, admin.auth.issuer());

            // Pre-08A receipt #1: CUSTOM ["programs"] stored with 25-era dagOrder = 11.
            UUID replayKey1 = UUID.randomUUID();
            String body1 = """
                    {"scope":"CUSTOM","resources":["programs"],"reason":"Pre-08A replay programs"}
                    """;
            var parsed1 = SyncAdminHttp.dispatch(http, body1);
            String hash1 = http.computeRequestFingerprint("POST", SyncAdminHttp.DISPATCH, Map.of(), Map.of(), parsed1);
            var pre08aAccepted = new SyncAdminDtos.Accepted(
                    pre08aGroup,
                    SyncResourceRegistry.Scope.CUSTOM,
                    "RUNNING",
                    List.of(new SyncAdminDtos.Item(
                            11, "programs", SyncResourceRegistry.Domain.PROFILES_CLASSES,
                            "PENDING", null, 0L, null, null, null, null)));
            receiptSupport.storeCompletedReceipt(
                    admin.user, "POST", SyncAdminHttp.DISPATCH, replayKey1, hash1,
                    202, null, SyncAdminHttp.DISPATCH + "/" + pre08aGroup, pre08aAccepted);

            // Pre-08A receipt #2: CUSTOM ["internal-majors","programs"] stored before retirement.
            UUID replayKey2 = UUID.randomUUID();
            String body2 = """
                    {"scope":"CUSTOM","resources":["internal-majors","programs"],"reason":"Pre-08A retired replay"}
                    """;
            String hash2 = http.computeRequestFingerprint(
                    "POST", SyncAdminHttp.DISPATCH, Map.of(), Map.of(),
                    new SyncAdminHttp.DispatchInput(
                            SyncResourceRegistry.Scope.CUSTOM,
                            List.of("internal-majors", "programs"),
                            "Pre-08A retired replay"));
            receiptSupport.storeCompletedReceipt(
                    admin.user, "POST", SyncAdminHttp.DISPATCH, replayKey2, hash2,
                    202, null, SyncAdminHttp.DISPATCH + "/" + groupWithRetired, pre08aAccepted);

            String savedReceipt2Body = admin.jdbc.queryForObject("""
                    SELECT response_body FROM dbo.authz_idempotency_receipt
                    WHERE actor_user_id = ? AND idempotency_key = ?
                    """, String.class, admin.user, replayKey2.toString());
            int auditBefore = admin.jdbc.queryForObject(
                    "SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE he_thong_ngoai_id = ?",
                    Integer.class, adminSourceId);
            Long retiredCpBefore = admin.jdbc.queryForObject(
                    "SELECT ct_version FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ? AND tai_nguyen = N'internal-majors'",
                    Long.class, adminSourceId);

            try (var worker = admin.worker(adminSource.code(), (src, res, gid, cb) ->
                    new SyncGroupOrchestrator.ResourceExecutionResult(null, 0))) {
                var mvc = admin.mvc(adminSource.code(), worker);

                // 1) Replaying CUSTOM ["programs"] returns immutable saved 202 receipt verbatim (dagOrder = 11),
                //    while GET /goi/{id} computes current 24-catalog dagOrder = 10!
                mvc.perform(post(SyncAdminFixture.PATH + "/goi")
                                .header("Authorization", SyncAdminFixture.AUTH)
                                .header("Idempotency-Key", replayKey1.toString())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body1))
                        .andExpect(status().isAccepted())
                        .andExpect(header().string("Idempotency-Replayed", "true"))
                        .andExpect(jsonPath("$.groupId").value(pre08aGroup.toString()))
                        .andExpect(jsonPath("$.items[0].resource").value("programs"))
                        .andExpect(jsonPath("$.items[0].dagOrder").value(11));

                mvc.perform(get(SyncAdminFixture.PATH + "/goi/" + pre08aGroup)
                                .header("Authorization", SyncAdminFixture.AUTH))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.items[0].resource").value("programs"))
                        .andExpect(jsonPath("$.items[0].dagOrder").value(10));

                // 2) Replaying retired CUSTOM ["internal-majors","programs"] fails with 400 VALIDATION_ERROR
                //    at input validation BEFORE receipt lookup, preserving receipt, audit, and retired checkpoint!
                mvc.perform(post(SyncAdminFixture.PATH + "/goi")
                                .header("Authorization", SyncAdminFixture.AUTH)
                                .header("Idempotency-Key", replayKey2.toString())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body2))
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

                assertThat(admin.jdbc.queryForObject("""
                        SELECT response_body FROM dbo.authz_idempotency_receipt
                        WHERE actor_user_id = ? AND idempotency_key = ?
                        """, String.class, admin.user, replayKey2.toString())).isEqualTo(savedReceipt2Body);
                assertThat(admin.jdbc.queryForObject(
                        "SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE he_thong_ngoai_id = ?",
                        Integer.class, adminSourceId)).isEqualTo(auditBefore);
                assertThat(admin.jdbc.queryForObject(
                        "SELECT ct_version FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ? AND tai_nguyen = N'internal-majors'",
                        Long.class, adminSourceId)).isEqualTo(retiredCpBefore);

                // 3) Retrying Group A creates a new 24-catalog group excluding internal-majors with current ranks [8, 10].
                var retried = worker.retryGroup(new SyncGroupOrchestrator.RetryCommand(
                        sourceId, groupWithRetired, "08B.2 chạy lại nhóm lịch sử bỏ internal-majors", null, null, null));
                assertThat(retried.items()).extracting(SyncGroupOrchestrator.GroupItemView::resource)
                        .containsExactly("reference-values", "programs");
                assertThat(retried.items()).extracting(SyncGroupOrchestrator.GroupItemView::order)
                        .containsExactly(8, 10);
                var done = SyncOrchestrationSchemaAndLifecycleIT.awaitTerminalGroup(
                        worker, retried.groupId(), Duration.ofSeconds(15));
                assertThat(done.status()).isEqualTo("SUCCESS");
            }
        }
    }

    @Test
    void foundationScholarshipPortsPreserveNullVsZeroAbsentFilteringAndDirectNationalMajor() throws Exception {
        DataSource ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 5000);
        String tag = SyncOrchestrationSchemaAndLifecycleIT.shortId();
        long sourceId = SyncOrchestrationSchemaAndLifecycleIT.insertActiveSource(jdbc, "SYNC08B3-" + tag);
        UUID epoch = UUID.randomUUID();

        // Sync real CT-26 chain for Scholarship read boundary (no tuition feed, no graduation bit, no major->faculty FK).
        SyncTargetTestSupport.applyFull(store, sourceId, "units", epoch, 10L);
        SyncTargetTestSupport.applyFull(store, sourceId, "ethnicities", epoch, 10L);
        SyncTargetTestSupport.applyFull(store, sourceId, "nationalities", epoch, 10L);
        SyncTargetTestSupport.applyFull(store, sourceId, "localities", epoch, 10L);
        SyncTargetTestSupport.applyFull(store, sourceId, "plans", epoch, 10L,
                SyncTargetTestSupport.upsertItem(71001L, null,
                        SyncTargetTestSupport.emptyData("plans").put("code", "HK08B3-" + tag).put("name", "HK1 25-26")));
        SyncTargetTestSupport.applyFull(store, sourceId, "cohorts", epoch, 10L,
                SyncTargetTestSupport.upsertItem(72001L, null,
                        SyncTargetTestSupport.emptyData("cohorts").put("code", "K22-" + tag)));
        SyncTargetTestSupport.applyFull(store, sourceId, "national-majors", epoch, 10L,
                SyncTargetTestSupport.upsertItem(73001L, null,
                        SyncTargetTestSupport.emptyData("national-majors").put("code", "7480201-" + tag).put("name", "CNTT")));
        SyncTargetTestSupport.applyFull(store, sourceId, "programs", epoch, 10L,
                SyncTargetTestSupport.upsertItem(74001L, null, SyncTargetTestSupport.emptyData("programs")
                        .put("code", "CT-DIRECT-" + tag).put("name", "CT Direct")
                        .put("national_major_source_id", "73001").put("curriculum_type", "CN").put("start_plan_source_id", "71001")),
                SyncTargetTestSupport.upsertItem(74002L, null, SyncTargetTestSupport.emptyData("programs")
                        .put("code", "CT-NULLQG-" + tag).put("name", "CT Null Major")
                        .put("curriculum_type", "KS").put("start_plan_source_id", "71001")));
        SyncTargetTestSupport.applyFull(store, sourceId, "classes", epoch, 10L);
        SyncTargetTestSupport.applyFull(store, sourceId, "students", epoch, 10L,
                SyncTargetTestSupport.upsertItem(75001L, null, SyncTargetTestSupport.emptyData("students")
                        .put("student_code", "SV08B3-1-" + tag).put("full_name", "SV Null Avg")),
                SyncTargetTestSupport.upsertItem(75002L, null, SyncTargetTestSupport.emptyData("students")
                        .put("student_code", "SV08B3-2-" + tag).put("full_name", "SV Zero Avg + Dup")),
                SyncTargetTestSupport.upsertItem(75003L, null, SyncTargetTestSupport.emptyData("students")
                        .put("student_code", "SV08B3-3-" + tag).put("full_name", "SV Absent Academic")),
                SyncTargetTestSupport.upsertItem(75004L, null, SyncTargetTestSupport.emptyData("students")
                        .put("student_code", "SV08B3-4-" + tag).put("full_name", "SV Current Program Only")
                        .put("program_source_id", "74001")),
                SyncTargetTestSupport.upsertItem(75005L, null, SyncTargetTestSupport.emptyData("students")
                        .put("student_code", "SV08B3-5-" + tag).put("full_name", "SV Null Academic Program")
                        .put("program_source_id", "74001")));
        SyncTargetTestSupport.applyFull(store, sourceId, "academic-results", epoch, 10L,
                SyncTargetTestSupport.upsertItem(76001L, null, SyncTargetTestSupport.emptyData("academic-results")
                        .put("plan_source_id", "71001").put("program_source_id", "74001").put("student_source_id", "75001")),
                SyncTargetTestSupport.upsertItem(76002L, null, SyncTargetTestSupport.emptyData("academic-results")
                        .put("plan_source_id", "71001").put("program_source_id", "74001").put("student_source_id", "75002")
                        .put("scholarship_average", "0.00").put("conduct_score_source", "85")),
                SyncTargetTestSupport.upsertItem(76003L, null, SyncTargetTestSupport.emptyData("academic-results")
                        .put("plan_source_id", "71001").put("program_source_id", "74001").put("student_source_id", "75002")
                        .put("scholarship_average", "8.50").put("conduct_score_source", "90")),
                SyncTargetTestSupport.upsertItem(76004L, null, SyncTargetTestSupport.emptyData("academic-results")
                        .put("plan_source_id", "71001").put("program_source_id", "74001").put("student_source_id", "75003")
                        .put("scholarship_average", "9.00")),
                SyncTargetTestSupport.upsertItem(76005L, null, SyncTargetTestSupport.emptyData("academic-results")
                        .put("plan_source_id", "71001").put("student_source_id", "75005")
                        .put("scholarship_average", "8.75")));
        // Delete SV 75003's academic row via real incremental delete -> dang_hien_dien_nguon = 0.
        SyncTargetTestSupport.applyIncremental(store, sourceId, "academic-results", epoch, 10L, 11L,
                SyncTargetTestSupport.deleteItem(76004L, 11L));

        long termId = SyncTargetTestSupport.localId(jdbc, "hoc_ky", sourceId, "71001");
        long majorId = SyncTargetTestSupport.localId(jdbc, "nganh_quoc_gia", sourceId, "73001");
        long progDirectId = SyncTargetTestSupport.localId(jdbc, "chuong_trinh_dao_tao", sourceId, "74001");
        long progNullMajorId = SyncTargetTestSupport.localId(jdbc, "chuong_trinh_dao_tao", sourceId, "74002");
        long sv1Id = SyncTargetTestSupport.localId(jdbc, "sinh_vien", sourceId, "75001");
        long sv2Id = SyncTargetTestSupport.localId(jdbc, "sinh_vien", sourceId, "75002");
        long sv3Id = SyncTargetTestSupport.localId(jdbc, "sinh_vien", sourceId, "75003");
        long sv4Id = SyncTargetTestSupport.localId(jdbc, "sinh_vien", sourceId, "75004");
        long sv5Id = SyncTargetTestSupport.localId(jdbc, "sinh_vien", sourceId, "75005");
        assertThat(jdbc.queryForObject(
                "SELECT chuong_trinh_hien_tai_id FROM dbo.sinh_vien WHERE id = ?", Long.class, sv4Id))
                .isEqualTo(progDirectId);
        assertThat(jdbc.queryForObject(
                "SELECT chuong_trinh_hien_tai_id FROM dbo.sinh_vien WHERE id = ?", Long.class, sv5Id))
                .isEqualTo(progDirectId);

        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        var groupCatalog = new pbl6.ctsv.foundation.repository.NhomCtdtDanhMucRepository(jdbc, mapper);
        var periodSource = new pbl6.ctsv.foundation.repository.HocVuHocBongTheoKyRepository(jdbc, mapper);

        tx.executeWithoutResult(status -> {
            var catalog = groupCatalog.doc();
            // Direct national major has NULL facultyId after pure CT-26 sync; NULL national_major_id on program is preserved.
            assertThat(catalog.majors()).filteredOn(m -> m.id() == majorId).singleElement()
                    .satisfies(m -> assertThat(m.facultyId()).isNull());
            assertThat(catalog.programmes()).filteredOn(p -> p.id() == progDirectId).singleElement()
                    .satisfies(p -> assertThat(p.nationalMajorId()).isEqualTo(majorId));
            assertThat(catalog.programmes()).filteredOn(p -> p.id() == progNullMajorId).singleElement()
                    .satisfies(p -> assertThat(p.nationalMajorId()).isNull());

            // Period source: excludes absent row (sv3) and NEVER infers membership from sinh_vien.chuong_trinh_hien_tai_id
            // (sv4 has no academic row; sv5 has academic row with NULL chuong_trinh_dao_tao_id).
            var data = periodSource.doc(termId, List.of(progDirectId));
            assertThat(data.sinhVien()).extracting(pbl6.ctsv.foundation.api.HocVuHocBongTheoKySource.SinhVien::id)
                    .containsExactly(sv1Id, sv2Id)
                    .doesNotContain(sv3Id, sv4Id, sv5Id);
            assertThat(data.hocVu()).hasSize(3);
            assertThat(data.thanhVien()).hasSize(3);
            assertThat(data.thanhVien()).extracting(pbl6.ctsv.foundation.api.HocVuHocBongTheoKySource.ThanhVien::sinhVienId)
                    .containsExactly(sv1Id, sv2Id, sv2Id);
            assertThat(data.thanhVien()).allSatisfy(tv -> assertThat(tv.chuongTrinhId()).isEqualTo(progDirectId));
            assertThat(data.hocVu()).filteredOn(h -> h.hocVu().sinhVienId() == sv1Id).singleElement()
                    .satisfies(h -> {
                        assertThat(h.hocVu().diemTrungBinhHocBong()).isNull();
                        assertThat(h.duDieuKienTotNghiep()).isNull();
                    });
            assertThat(data.hocVu()).filteredOn(h -> h.hocVu().sinhVienId() == sv2Id)
                    .hasSize(2)
                    .anySatisfy(h -> assertThat(h.hocVu().diemTrungBinhHocBong()).isEqualByComparingTo("0"));
            // Pure CT-26 sync produces 0 tuition rows (no finance feed) and NULL graduation bit.
            assertThat(data.hocPhi()).isEmpty();
            // Paged read and split-tuition read agree on membership order, cursor boundary, and distinct fingerprint.
            var page1 = periodSource.docTrang(termId, List.of(progDirectId), 0, 1);
            assertThat(page1.sinhVienIds()).containsExactly(sv1Id);
            assertThat(page1.nextAfterStudentId()).isEqualTo(sv1Id);
            var page2 = periodSource.docTrang(termId, List.of(progDirectId), sv1Id, 1);
            assertThat(page2.sinhVienIds()).containsExactly(sv2Id);
            var splitPage = periodSource.docTrangHocPhiTach(termId, List.of(progDirectId), 0, 2);
            assertThat(splitPage.sinhVienIds()).containsExactly(sv1Id, sv2Id);
            assertThat(splitPage.duLieu().hocPhi()).isEmpty();
            assertThat(splitPage.duLieu().phienDuLieu()).isNotBlank().isNotEqualTo(data.phienDuLieu());
        });
    }

    private static com.fasterxml.jackson.databind.node.ObjectNode incrementalItem(
            String sourceId, String changeVersion, Map<String, String> data) {
        var item = SyncOrchestrationSchemaAndLifecycleIT.ctItem(sourceId, data);
        item.put("change_version", changeVersion);
        return item;
    }

    private static String incrementalPage(
            UUID exportId,
            UUID epoch,
            long fromVersion,
            long toVersion,
            String nextCursor,
            com.fasterxml.jackson.databind.node.ObjectNode... items) {
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        var root = json.createObjectNode()
                .put("mode", "incremental")
                .put("source_epoch", epoch.toString())
                .put("export_id", exportId.toString())
                .put("from_version", Long.toString(fromVersion))
                .put("to_version", Long.toString(toVersion))
                .put("as_of", "2026-12-12T00:00:00Z");
        if (nextCursor == null) {
            root.putNull("next_cursor");
        } else {
            root.put("next_cursor", nextCursor);
        }
        var arr = root.putArray("items");
        for (var item : items) {
            arr.add(item);
        }
        return root.toString();
    }

    private static void awaitLatch(CountDownLatch latch) {
        try {
            if (!latch.await(15, TimeUnit.SECONDS)) {
                throw new AssertionError("Timed out waiting for synchronization latch");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static void abortConnection(Connection conn) {
        try {
            conn.abort(Runnable::run);
        } catch (SQLException ignored) {
            // Connection already aborted
        }
        try {
            conn.close();
        } catch (SQLException ignored) {
            // Connection already closed
        }
    }

    private static void awaitLockReleased(DataSource ds, String lockName) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        try (Connection probe = ds.getConnection()) {
            while (System.nanoTime() < deadline) {
                if (!SyncLockProtocol.isSessionLockAlive(probe, lockName)) {
                    return;
                }
                Thread.sleep(25);
            }
        }
        throw new AssertionError("Session applock did not release in time: " + lockName);
    }

    private static void awaitLockReleasedUnchecked(DataSource ds, String lockName) {
        try {
            awaitLockReleased(ds, lockName);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static final class ConnectionTrackingDataSource implements DataSource {
        private final DataSource delegate;
        private final List<Connection> opened = new CopyOnWriteArrayList<>();
        private volatile UUID activeGroupId;

        ConnectionTrackingDataSource(DataSource delegate) {
            this.delegate = delegate;
        }

        List<Connection> connections() {
            return opened;
        }

        void setActiveGroupId(UUID groupId) {
            this.activeGroupId = groupId;
        }

        UUID activeGroupId() {
            return activeGroupId;
        }

        @Override
        public Connection getConnection() throws SQLException {
            Connection c = delegate.getConnection();
            opened.add(c);
            return c;
        }

        @Override
        public Connection getConnection(String username, String password) throws SQLException {
            Connection c = delegate.getConnection(username, password);
            opened.add(c);
            return c;
        }

        @Override public PrintWriter getLogWriter() throws SQLException { return delegate.getLogWriter(); }
        @Override public void setLogWriter(PrintWriter out) throws SQLException { delegate.setLogWriter(out); }
        @Override public void setLoginTimeout(int seconds) throws SQLException { delegate.setLoginTimeout(seconds); }
        @Override public int getLoginTimeout() throws SQLException { return delegate.getLoginTimeout(); }
        @Override public Logger getParentLogger() throws SQLFeatureNotSupportedException { return delegate.getParentLogger(); }
        @Override public <T> T unwrap(Class<T> iface) throws SQLException { return delegate.unwrap(iface); }
        @Override public boolean isWrapperFor(Class<?> iface) throws SQLException { return delegate.isWrapperFor(iface); }
    }
}
