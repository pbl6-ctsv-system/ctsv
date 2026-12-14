package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.node.ObjectNode;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.ReadUnavailable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.INSTANCE;

/**
 * Real SQL Server 2022 ({@code ctsv_sync_test}, {@code RCSI=0}) ITs for {@code GroupLease} disconnect fencing,
 * batched session-applock checks, Spring read-gate timeout wiring, and lease-loss abort during HTTP backoff.
 */
class SyncGroupLeaseFencingIT {

    @Test
    void disconnectingGroupLeaseBeforeAcquireBlocksWriterWhileReaderHoldsSnapshotGate() throws Exception {
        DataSource ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        var fixture = SyncReadFixture.create(jdbc, Set.of("ethnicities"));
        long sourceId = fixture.sourceId();
        UUID epoch = fixture.epoch();
        String tag = SyncTestSupport.shortId();

        AtomicInteger httpCalls = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/dao-tao/dan-toc", exchange -> {
            httpCalls.incrementAndGet();
            SyncTestSupport.sendJson(exchange, 200, SyncTestSupport.ctIncrementalPage(
                    UUID.randomUUID(), epoch, 0L, 11L, null,
                    incrementalItem("91001", "11", Map.of("code", "DT-08B1A-" + tag, "name", "Leak Row"))));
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
                     ds, new DataSourceTransactionManager(ds), dedicated, props,
                     new SyncReconciler(), new SyncReadinessInspector(),
                     (src, res, gid, onRunStarted) -> {
                         workerEnteredRunner.countDown();
                         awaitLatch(allowWorkerContinue);
                         try (var client = SyncTestSupport.fastCtClient(baseUrl, res, 10)) {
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

            assertThat(trackingDs.connections()).isNotEmpty();
            abortConnection(trackingDs.connections().getFirst());
            awaitLockReleased(ds, SyncLockProtocol.groupLock(sourceId, created.groupId()));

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

            allowWorkerContinue.countDown();
            assertThat(workerFinishedRunner.await(10, TimeUnit.SECONDS)).isTrue();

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

            releaseReader.countDown();
            assertThat(readerFuture.get(10, TimeUnit.SECONDS)).isEqualTo(epoch);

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
        String tag = SyncTestSupport.shortId();

        var trackingA = new ConnectionTrackingDataSource(ds);
        AtomicBoolean killedA = new AtomicBoolean(false);
        HttpServer serverA = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        serverA.createContext("/api/dao-tao/dan-toc", exchange -> {
            if (killedA.compareAndSet(false, true)) {
                abortConnection(trackingA.connections().getFirst());
                awaitLockReleasedUnchecked(ds, SyncLockProtocol.groupLock(sourceId, trackingA.activeGroupId()));
            }
            SyncTestSupport.sendJson(exchange, 200, SyncTestSupport.ctIncrementalPage(
                    UUID.randomUUID(), epoch, 0L, 11L, null,
                    incrementalItem("91011", "11", Map.of("code", "DT-08B1B1-" + tag, "name", "MidHttp Row"))));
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
                         try (var client = SyncTestSupport.fastCtClient(urlA, res, 10)) {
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

        var trackingB = new ConnectionTrackingDataSource(ds);
        AtomicBoolean failByKillingLease = new AtomicBoolean(true);
        HttpServer serverB = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        UUID exportIdB = UUID.randomUUID();
        serverB.createContext("/api/dao-tao/dan-toc", exchange -> {
            String query = exchange.getRequestURI().getQuery();
            boolean isPage2 = query != null && query.contains("cursor=p2");
            if (!isPage2) {
                SyncTestSupport.sendJson(exchange, 200, SyncTestSupport.ctIncrementalPage(
                        exportIdB, epoch, 0L, 12L, "p2",
                        incrementalItem("91021", "11", Map.of("code", "DT-08B1B2-P1-" + tag, "name", "Page1"))));
            } else {
                if (failByKillingLease.compareAndSet(true, false)) {
                    abortConnection(trackingB.connections().getFirst());
                    awaitLockReleasedUnchecked(ds, SyncLockProtocol.groupLock(sourceId, trackingB.activeGroupId()));
                }
                SyncTestSupport.sendJson(exchange, 200, SyncTestSupport.ctIncrementalPage(
                        exportIdB, epoch, 0L, 12L, null,
                        incrementalItem("91022", "12", Map.of("code", "DT-08B1B2-P2-" + tag, "name", "Page2"))));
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
                         try (var client = SyncTestSupport.fastCtClient(urlB, res, 1)) {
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

            orchB.reconcileStaleRuns(sourceId, "TEST");
            assertRejected(jdbc, sourceId, "ethnicities", "SYNC_DATA_INCONSISTENT");

            var retry = orchB.retryGroup(new SyncGroupOrchestrator.RetryCommand(
                    sourceId, gB.groupId(), "08B.1 phục hồi sau khi rớt GroupLease trang 2", null, null, null));
            var retryDone = SyncTestSupport.awaitTerminalGroup(orchB, retry.groupId(), Duration.ofSeconds(15));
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
        String tag = SyncTestSupport.shortId();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/dao-tao/dan-toc", exchange -> SyncTestSupport.sendJson(
                exchange, 200, SyncTestSupport.ctIncrementalPage(
                        UUID.randomUUID(), epoch, 0L, 11L, null,
                        incrementalItem("91031", "11", Map.of("code", "DT-08B1C-" + tag, "name", "LinkRunFail")))));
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
                         try (var client = SyncTestSupport.fastCtClient(baseUrl, res, 10)) {
                             var out = new CtSyncService(store, client, new JdbcFoundationTarget(res), src, 10, 1000)
                                     .syncInGroup(gid, runId -> {
                                         if (killOnLinkRun.compareAndSet(true, false)) {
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

            var retry = orchestrator.retryGroup(new SyncGroupOrchestrator.RetryCommand(
                    sourceId, created.groupId(), "08B.1 phục hồi sau khi rớt GroupLease lúc liên kết lượt",
                    null, null, null));
            var retryDone = SyncTestSupport.awaitTerminalGroup(orchestrator, retry.groupId(), Duration.ofSeconds(15));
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
        String tag = SyncTestSupport.shortId();
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 5000);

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
            var pageNode = SyncTestSupport.JSON.readTree(SyncTestSupport.ctIncrementalPage(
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
            assertThat(SyncConcurrencyProtocolIT.read(jdbc, sourceId, Set.of("nationalities")).sourceEpoch())
                    .isEqualTo(fixture.epoch());
            assertRejected(jdbc, sourceId, "ethnicities", "SYNC_IN_PROGRESS");
        }
    }

    @Test
    void standaloneSpringStoreHonorsConfiguredReadGateTimeout() throws Exception {
        var ds = SyncTargetTestDatabase.ensureLatestSchema();
        var fixture = SyncReadFixture.create(new JdbcTemplate(ds), Set.of("ethnicities"));
        long source = fixture.sourceId();
        String url = ((SimpleDriverDataSource) ds).getUrl()
                + "integratedSecurity=true;encrypt=true;trustServerCertificate=true";
        new ApplicationContextRunner().withUserConfiguration(FoundationSyncConfiguration.class)
                .withPropertyValues("ctsv.sync.enabled=false", "ctsv.sync.jdbc-url=" + url,
                        "ctsv.sync.read-gate-lock-timeout-ms=300", "foundation.resources.enabled=true",
                        "foundation.resources.source-system-id=" + source,
                        "foundation.resources.base-url=http://127.0.0.1:18081",
                        "foundation.resources.service-key=TEST-ONLY-KEY", "foundation.resources.resource=ethnicities",
                        "foundation.resources.expected-database=" + SyncTargetTestDatabase.DATABASE_NAME,
                        "foundation.resources.expected-instance=" + INSTANCE)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    var store = context.getBean(DurableSyncStore.class);
                    try (var writer = context.getBean(SyncDedicatedDataSource.class).dataSource().getConnection()) {
                        SyncTargetTestDatabase.guard(writer);
                    }
                    try (var reader = ds.getConnection()) {
                        reader.setAutoCommit(false);
                        try {
                            assertThat(SyncLockProtocol.tryAcquireReadGateShared(reader, source)).isTrue();
                            long start = System.nanoTime();
                            var failure = catchThrowable(() -> {
                                try (var lease = store.acquire(source, "ethnicities")) {
                                    throw new AssertionError("Writer bypassed the active reader");
                                }
                            });
                            var elapsed = Duration.ofNanos(System.nanoTime() - start);
                            assertThat(failure).isInstanceOfSatisfying(SyncErrors.SyncException.class, error -> {
                                assertThat(error.httpStatus()).isEqualTo(409);
                                assertThat(error.errorCode()).isEqualTo("SYNC_READER_BUSY");
                            });
                            assertThat(elapsed).isBetween(Duration.ofMillis(200), Duration.ofSeconds(5));
                        } finally {
                            reader.rollback();
                        }
                    }
                    try (var lease = store.acquire(source, "ethnicities")) {
                        lease.beforeHttp();
                    }
                });
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void losingGroupLeaseDuringBackoffPreventsAnotherGet(boolean cursor) throws Exception {
        var ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        var fixture = SyncReadFixture.create(jdbc, Set.of("ethnicities"));
        long sourceId = fixture.sourceId();
        UUID groupId = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        jdbc.update("""
                INSERT dbo.dong_bo_goi(id, he_thong_nguon_id, pham_vi, tai_nguyen_yeu_cau_json,
                    trang_thai, chu_so_huu, tong_so_muc)
                VALUES (?, ?, N'CUSTOM', N'["ethnicities"]', N'RUNNING', ?, 1)
                """, groupId, sourceId, owner);
        jdbc.update("""
                INSERT dbo.dong_bo_goi_muc(goi_id, tai_nguyen, thu_tu, trang_thai)
                VALUES (?, N'ethnicities', 1, N'RUNNING')
                """, groupId);
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 5000);
        var gets = new AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/dao-tao/dan-toc", exchange -> {
            if (SyncTestSupport.handleCompleteIfPost(exchange)) {
                return;
            }
            if (gets.incrementAndGet() == 1 && cursor) {
                SyncTestSupport.sendJson(exchange, 200,
                        SyncTestSupport.ctIncrementalPage(fixture.epoch(), 0L, 11L, "p2",
                                SyncTestSupport.upsertItem(91011, 11L, SyncTestSupport.emptyData("ethnicities")
                                        .put("code", "DT-" + sourceId).put("name", "Page 1"))));
            } else {
                SyncTestSupport.sendJson(exchange, 502, "{}");
            }
        });
        server.start();
        URI url = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        try (var group = SyncLockProtocol.acquireGroupLease(
                ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, sourceId, groupId, owner);
             var client = disconnectDuringBackoff(url, group)) {
            var service = new CtSyncService(store, client, new JdbcFoundationTarget("ethnicities"), sourceId, 10, 1000);
            Throwable failure = catchThrowable(() -> service.syncInGroup(groupId, null));
            assertThat(failure).isInstanceOf(IllegalStateException.class).hasStackTraceContaining("STALE_WORKER");
            assertThat(gets.get()).as("GET count including the first 502").isEqualTo(cursor ? 2 : 1);
            assertThat(jdbc.queryForObject("""
                    SELECT COUNT(*) FROM dbo.dong_bo_trang_thai
                    WHERE he_thong_nguon_id = ? AND tai_nguyen = N'ethnicities'
                      AND ct_version = 0 AND dang_ghi_do = ?
                    """, Integer.class, sourceId, cursor)).isOne();
        } finally {
            server.stop(0);
            new SyncReconciler().reconcileStandalone(ds, sourceId, "TEST");
        }
    }

    // ---- Helpers ----

    private static void assertRejected(JdbcTemplate jdbc, long source, String resource, String error) {
        assertThatThrownBy(() -> SyncConcurrencyProtocolIT.read(jdbc, source, Set.of(resource)))
                .isInstanceOfSatisfying(ReadUnavailable.class, failure -> {
                    assertThat(failure.httpStatus()).isEqualTo(503);
                    assertThat(failure.errorCode()).isEqualTo(error);
                });
    }

    private static CtHttpClient disconnectDuringBackoff(URI url, SyncLockProtocol.GroupLease group) {
        return new CtHttpClient(url, "ethnicities", "TEST-KEY", 10) {
            @Override
            protected void pause(int attempt) {
                try {
                    group.close();
                } catch (SQLException e) {
                    throw new AssertionError("Could not release the group lease", e);
                }
            }
        };
    }

    private static ObjectNode incrementalItem(String sourceId, String changeVersion, Map<String, String> data) {
        var item = SyncTestSupport.ctItem(sourceId, data);
        item.put("change_version", changeVersion);
        return item;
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
