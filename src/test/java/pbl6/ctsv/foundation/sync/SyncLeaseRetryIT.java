package pbl6.ctsv.foundation.sync;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.sql.SQLException;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static pbl6.ctsv.foundation.sync.SyncOrchestrationSchemaAndLifecycleIT.ctIncrementalPage;
import static pbl6.ctsv.foundation.sync.SyncOrchestrationSchemaAndLifecycleIT.handleCompleteIfPost;
import static pbl6.ctsv.foundation.sync.SyncOrchestrationSchemaAndLifecycleIT.sendJson;
import static pbl6.ctsv.foundation.sync.SyncTargetTestSupport.emptyData;
import static pbl6.ctsv.foundation.sync.SyncTargetTestSupport.upsertItem;

class SyncLeaseRetryIT {
    private static final String INSTANCE = "DEV2022";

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
            if (handleCompleteIfPost(exchange)) {
                return;
            }
            if (gets.incrementAndGet() == 1 && cursor) {
                sendJson(exchange, 200,
                        ctIncrementalPage(fixture.epoch(), 0L, 11L, "p2",
                                upsertItem(91011, 11L, emptyData("ethnicities")
                                        .put("code", "DT-" + sourceId).put("name", "Page 1"))));
            } else {
                sendJson(exchange, 502, "{}");
            }
        });
        server.start();
        URI url = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        try (var group = SyncLockProtocol.acquireGroupLease(
                ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, sourceId, groupId, owner);
             var client = disconnectDuringBackoff(url, group)) {
            var service = new CtSyncService(store, client, new JdbcFoundationTarget("ethnicities"), sourceId, 10, 1000);
            Throwable failure = catchThrowable(() -> service.syncInGroup(groupId, null));
            assertThat(gets.get()).as("GET count including the first 502").isEqualTo(cursor ? 2 : 1);
            assertThat(failure).isInstanceOf(IllegalStateException.class).hasStackTraceContaining("STALE_WORKER");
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

    private static CtHttpClient disconnectDuringBackoff(URI url, SyncLockProtocol.GroupLease group) {
        return new CtHttpClient(url, "ethnicities", "TEST-KEY", 10) {
            @Override
            protected void pause(int attempt) {
                try {
                    // Release synchronously so the next attempt cannot race a pending disconnect.
                    group.close();
                } catch (SQLException e) {
                    throw new AssertionError("Could not release the group lease", e);
                }
            }
        };
    }
}
