package pbl6.ctsv.foundation.sync;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.ReadUnavailable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static pbl6.ctsv.foundation.sync.SyncOrchestrationSchemaAndLifecycleIT.awaitTerminalGroup;
import static pbl6.ctsv.foundation.sync.SyncOrchestrationSchemaAndLifecycleIT.ctIncrementalPage;
import static pbl6.ctsv.foundation.sync.SyncOrchestrationSchemaAndLifecycleIT.ctItem;
import static pbl6.ctsv.foundation.sync.SyncOrchestrationSchemaAndLifecycleIT.ctPage;
import static pbl6.ctsv.foundation.sync.SyncOrchestrationSchemaAndLifecycleIT.handleCompleteIfPost;
import static pbl6.ctsv.foundation.sync.SyncOrchestrationSchemaAndLifecycleIT.insertActiveSource;
import static pbl6.ctsv.foundation.sync.SyncOrchestrationSchemaAndLifecycleIT.sendJson;
import static pbl6.ctsv.foundation.sync.SyncOrchestrationSchemaAndLifecycleIT.shortId;
import static pbl6.ctsv.foundation.sync.SyncOrchestrationSchemaAndLifecycleIT.staffData;
import static pbl6.ctsv.foundation.sync.SyncOrchestrationSchemaAndLifecycleIT.testProperties;
import static pbl6.ctsv.foundation.sync.SyncOrchestrationSchemaAndLifecycleIT.unitItem;

class SyncParentRecoveryIT {
    private static final String INSTANCE = "DEV2022";

    @Test
    void cleanButOlderUnitSnapshotNeedsCustomRefreshBeforeStaffRetry() throws Exception {
        var ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        String tag = shortId();
        String code = "LAG-" + tag;
        long source = insertActiveSource(jdbc, code);
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE);
        UUID epoch = UUID.randomUUID();
        SyncTargetTestSupport.applyFull(store, source, "units", epoch, 9, unitItem("1001", "A-" + tag, "Unit A"));
        for (String resource : List.of("plans", "national-majors", "cohorts", "programs", "classes")) {
            SyncTargetTestSupport.applyFull(store, source, resource, epoch, 9);
        }

        // Stub independent SIS snapshots. Unit 1002 is created between the units and staff exports.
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
            assertThatThrownBy(() -> SyncConcurrencyProtocolIT.read(jdbc, source, Set.copyOf(scope)))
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
            assertThat(SyncConcurrencyProtocolIT.read(jdbc, source, Set.copyOf(scope)).sourceEpoch()).isEqualTo(epoch);
            assertThat(jdbc.queryForObject("""
                    SELECT don_vi_nguon_id FROM dbo.can_bo
                    WHERE he_thong_nguon_id=? AND ma_dinh_danh_ben_ngoai=N'4002'
                    """, Long.class, source)).isEqualTo(SyncTargetTestSupport.localId(jdbc, "don_vi", source, "1002"));
        } finally {
            server.stop(0);
        }
    }
}
