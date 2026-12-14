package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CtSyncCompletionTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final UUID EPOCH = UUID.fromString("55555555-aaaa-4444-bbbb-555555555555");
    private static final String SERVICE_KEY = "sync03-consumer-secret-key";

    @Test
    void multiPageSyncCallsCompleteOnlyAfterFinalPageCommits() throws Exception {
        UUID exportId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        var events = new CopyOnWriteArrayList<String>();
        var completeHeaders = new CopyOnWriteArrayList<String>();
        var completeBodyLengths = new CopyOnWriteArrayList<Integer>();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/dao-tao/dan-toc", exchange -> {
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath();
            String query = exchange.getRequestURI().getQuery();
            events.add(method + " " + path + (query == null ? "" : "?" + query));
            byte[] reqBody = exchange.getRequestBody().readAllBytes();

            byte[] body;
            if ("POST".equals(method) && path.endsWith("/complete")) {
                completeHeaders.add(exchange.getRequestHeaders().getFirst("X-Service-Key"));
                completeBodyLengths.add(reqBody.length);
                body = completeResponse(exportId, "completed", true);
            } else if (query != null && query.contains("cursor=c2")) {
                body = page(exportId, 5, null, item(2, "DT2")).toString().getBytes(StandardCharsets.UTF_8);
            } else {
                body = page(exportId, 5, "c2", item(1, "DT1")).toString().getBytes(StandardCharsets.UTF_8);
            }
            sendJson(exchange, 200, body);
        });
        server.start();

        try (var client = fastClient(server, "ethnicities", 1)) {
            DurableSyncStore store = mock(DurableSyncStore.class);
            DurableSyncStore.Lease lease = mock(DurableSyncStore.Lease.class);
            SyncTarget target = mockTarget("ethnicities", false);
            stubBasicStore(store, lease, target, runId, pageNo -> {
                events.add("COMMIT_PAGE_" + pageNo);
                return new DurableSyncStore.Outcome(runId, pageNo == 2, pageNo, EPOCH, 5L);
            });

            var outcome = new CtSyncService(store, client, target, 1L, 1, 1000).sync();
            assertThat(outcome.complete()).isTrue();
            assertThat(completeHeaders).containsExactly(SERVICE_KEY);
            assertThat(completeBodyLengths).containsExactly(0);
            assertThat(events).containsExactly(
                    "GET /api/dao-tao/dan-toc?limit=1",
                    "COMMIT_PAGE_1",
                    "GET /api/dao-tao/dan-toc?cursor=c2",
                    "COMMIT_PAGE_2",
                    "POST /api/dao-tao/dan-toc/exports/" + exportId + "/complete?source_epoch=" + EPOCH);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void lostFinalPageResponseRetriesLastCursorAndCompletesOnlyAfterCommit() throws Exception {
        UUID exportId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        var events = new CopyOnWriteArrayList<String>();
        var page2Attempts = new AtomicInteger();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/dao-tao/dan-toc", exchange -> {
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath();
            String query = exchange.getRequestURI().getQuery();
            events.add(method + " " + path + (query == null ? "" : "?" + query));
            if ("POST".equals(method) && path.endsWith("/complete")) {
                sendJson(exchange, 200, completeResponse(exportId, "completed", true));
            } else if (query != null && query.contains("cursor=c2")) {
                if (page2Attempts.incrementAndGet() == 1) {
                    byte[] err = "gateway drop".getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "text/plain");
                    exchange.sendResponseHeaders(502, err.length);
                    exchange.getResponseBody().write(err);
                    exchange.close();
                } else {
                    sendJson(exchange, 200, page(exportId, 5, null, item(2, "DT2")).toString().getBytes(StandardCharsets.UTF_8));
                }
            } else {
                sendJson(exchange, 200, page(exportId, 5, "c2", item(1, "DT1")).toString().getBytes(StandardCharsets.UTF_8));
            }
        });
        server.start();

        try (var client = fastClient(server, "ethnicities", 1)) {
            DurableSyncStore store = mock(DurableSyncStore.class);
            DurableSyncStore.Lease lease = mock(DurableSyncStore.Lease.class);
            SyncTarget target = mockTarget("ethnicities", false);
            stubBasicStore(store, lease, target, runId, pageNo -> {
                events.add("COMMIT_PAGE_" + pageNo);
                return new DurableSyncStore.Outcome(runId, pageNo == 2, pageNo, EPOCH, 5L);
            });

            var outcome = new CtSyncService(store, client, target, 1L, 1, 1000).sync();
            assertThat(outcome.complete()).isTrue();
            assertThat(events).containsExactly(
                    "GET /api/dao-tao/dan-toc?limit=1",
                    "COMMIT_PAGE_1",
                    "GET /api/dao-tao/dan-toc?cursor=c2",
                    "GET /api/dao-tao/dan-toc?cursor=c2",
                    "COMMIT_PAGE_2",
                    "POST /api/dao-tao/dan-toc/exports/" + exportId + "/complete?source_epoch=" + EPOCH);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void ambiguousFinalCommitRecoveryCompletesWithoutCallingLeaseBeforeHttpAgain() throws Exception {
        UUID exportId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        var completeCalls = new AtomicInteger();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/dao-tao/dan-toc", exchange -> {
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath();
            String query = exchange.getRequestURI().getQuery();
            if ("POST".equals(method) && path.endsWith("/complete")) {
                completeCalls.incrementAndGet();
                sendJson(exchange, 200, completeResponse(exportId, "completed", true));
            } else if (query != null && query.contains("cursor=c2")) {
                sendJson(exchange, 200, page(exportId, 5, null, item(2, "DT2")).toString().getBytes(StandardCharsets.UTF_8));
            } else {
                sendJson(exchange, 200, page(exportId, 5, "c2", item(1, "DT1")).toString().getBytes(StandardCharsets.UTF_8));
            }
        });
        server.start();

        try (var client = fastClient(server, "ethnicities", 1)) {
            DurableSyncStore store = mock(DurableSyncStore.class);
            DurableSyncStore.Lease lease = mock(DurableSyncStore.Lease.class);
            var beforeHttpCount = new AtomicInteger();
            doAnswer(inv -> {
                if (beforeHttpCount.incrementAndGet() > 2) {
                    throw new SQLException("Simulated lost SQL connection after commit");
                }
                return null;
            }).when(lease).beforeHttp();

            SyncTarget target = mockTarget("ethnicities", false);
            stubBasicStore(store, lease, target, runId, pageNo ->
                    new DurableSyncStore.Outcome(runId, pageNo == 2, pageNo, EPOCH, 5L));

            var outcome = new CtSyncService(store, client, target, 1L, 1, 1000).sync();
            assertThat(outcome.complete()).isTrue();
            assertThat(completeCalls.get()).isEqualTo(1);
            verify(lease, times(2)).beforeHttp();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void singlePageExportSkipsRedundantCompletionRequest() throws Exception {
        UUID exportId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        var completeCalls = new AtomicInteger();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/dao-tao/dan-toc", exchange -> {
            if ("POST".equals(exchange.getRequestMethod())) {
                completeCalls.incrementAndGet();
                sendJson(exchange, 200, completeResponse(exportId, "already_completed", false));
            } else {
                sendJson(exchange, 200, page(exportId, 5, null, item(1, "DT1")).toString().getBytes(StandardCharsets.UTF_8));
            }
        });
        server.start();

        try (var client = fastClient(server, "ethnicities", 10)) {
            DurableSyncStore store = mock(DurableSyncStore.class);
            DurableSyncStore.Lease lease = mock(DurableSyncStore.Lease.class);
            SyncTarget target = mockTarget("ethnicities", false);
            stubBasicStore(store, lease, target, runId, pageNo ->
                    new DurableSyncStore.Outcome(runId, true, 1, EPOCH, 5L));

            var outcome = new CtSyncService(store, client, target, 1L, 10, 1000).sync();
            assertThat(outcome.complete()).isTrue();
            assertThat(completeCalls.get()).isZero();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void preBeginRunFailureStillReleasesMultiPageSlotOnProvider() throws Exception {
        UUID exportId = UUID.randomUUID();
        var completeCalls = new AtomicInteger();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/dao-tao/dan-toc", exchange -> {
            if ("POST".equals(exchange.getRequestMethod()) && exchange.getRequestURI().getPath().endsWith("/complete")) {
                completeCalls.incrementAndGet();
                sendJson(exchange, 200, completeResponse(exportId, "completed", true));
            } else {
                sendJson(exchange, 200, page(exportId, 5, "c2", item(1, "DT1")).toString().getBytes(StandardCharsets.UTF_8));
            }
        });
        server.start();

        try (var client = fastClient(server, "ethnicities", 1)) {
            DurableSyncStore store = mock(DurableSyncStore.class);
            DurableSyncStore.Lease lease = mock(DurableSyncStore.Lease.class);
            SyncTarget target = mockTarget("ethnicities", true);
            when(store.acquire(1L, "ethnicities")).thenReturn(lease);
            when(store.state(lease)).thenReturn(new DurableSyncStore.ResourceState(null, false, null, null));

            assertThatThrownBy(() -> new CtSyncService(store, client, target, 1L, 1, 1000).sync())
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("BASELINE_CONFIRMATION_REQUIRED");
            assertThat(completeCalls.get()).isEqualTo(1);
            verify(store, never()).beginRun(any(), any());
            verify(store, never()).fail(any(), any(), any(), any(), any());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void midSyncFailureCallsStoreFailBeforeCompleteAndRethrowsOriginalError() throws Exception {
        UUID exportId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        var events = new CopyOnWriteArrayList<String>();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/dao-tao/dan-toc", exchange -> {
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath();
            String query = exchange.getRequestURI().getQuery();
            events.add(method + " " + path + (query == null ? "" : "?" + query));
            if ("POST".equals(method) && path.endsWith("/complete")) {
                sendJson(exchange, 200, completeResponse(exportId, "completed", true));
            } else if (query != null && query.contains("cursor=c2")) {
                sendJson(exchange, 200, page(exportId, 5, null, item(2, "DT2")).toString().getBytes(StandardCharsets.UTF_8));
            } else {
                sendJson(exchange, 200, page(exportId, 5, "c2", item(1, "DT1")).toString().getBytes(StandardCharsets.UTF_8));
            }
        });
        server.start();

        try (var client = fastClient(server, "ethnicities", 1)) {
            DurableSyncStore store = mock(DurableSyncStore.class);
            DurableSyncStore.Lease lease = mock(DurableSyncStore.Lease.class);
            SyncTarget target = mockTarget("ethnicities", false);
            when(store.acquire(1L, "ethnicities")).thenReturn(lease);
            when(store.state(lease)).thenReturn(new DurableSyncStore.ResourceState(null, false, null, null));
            when(store.beginRun(eq(lease), any(JsonNode.class))).thenReturn(runId);
            when(store.page(eq(lease), eq(runId), anyInt(), any(), any(JsonNode.class), eq(target)))
                    .thenAnswer(inv -> {
                        int pageNo = inv.getArgument(2);
                        if (pageNo == 2) {
                            throw new IllegalStateException("Simulated page 2 SQL write failure");
                        }
                        events.add("COMMIT_PAGE_" + pageNo);
                        return new DurableSyncStore.Outcome(runId, false, pageNo, EPOCH, 5L);
                    });
            doAnswer(inv -> {
                events.add("STORE_FAIL");
                return null;
            }).when(store).fail(eq(lease), eq(runId), isNull(), anyString(), anyString());

            assertThatThrownBy(() -> new CtSyncService(store, client, target, 1L, 1, 1000).sync())
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("Simulated page 2 SQL write failure");

            assertThat(events).containsExactly(
                    "GET /api/dao-tao/dan-toc?limit=1",
                    "COMMIT_PAGE_1",
                    "GET /api/dao-tao/dan-toc?cursor=c2",
                    "STORE_FAIL",
                    "POST /api/dao-tao/dan-toc/exports/" + exportId + "/complete?source_epoch=" + EPOCH);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void exportExpiredSkipsCompleteAndRetriesCleanly() throws Exception {
        UUID firstExportId = UUID.randomUUID();
        UUID secondExportId = UUID.randomUUID();
        UUID runId1 = UUID.randomUUID();
        UUID runId2 = UUID.randomUUID();
        var completedExportIds = new CopyOnWriteArrayList<String>();
        var fullCalls = new AtomicInteger();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/dao-tao/dan-toc", exchange -> {
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath();
            String query = exchange.getRequestURI().getQuery();
            if ("POST".equals(method) && path.endsWith("/complete")) {
                String[] parts = path.split("/");
                completedExportIds.add(parts[parts.length - 2]);
                sendJson(exchange, 200, completeResponse(secondExportId, "completed", true));
            } else if (query != null && query.contains("cursor=expired-c")) {
                byte[] problem = problemDetail(409, "EXPORT_EXPIRED", path);
                exchange.getResponseHeaders().set("Content-Type", "application/problem+json");
                exchange.getResponseHeaders().set("Cache-Control", "no-store");
                exchange.sendResponseHeaders(409, problem.length);
                exchange.getResponseBody().write(problem);
                exchange.close();
            } else if (query != null && query.contains("cursor=ok-c")) {
                sendJson(exchange, 200, page(secondExportId, 6, null, item(2, "DT2")).toString().getBytes(StandardCharsets.UTF_8));
            } else if (fullCalls.incrementAndGet() == 1) {
                sendJson(exchange, 200, page(firstExportId, 5, "expired-c", item(1, "DT1")).toString().getBytes(StandardCharsets.UTF_8));
            } else {
                sendJson(exchange, 200, page(secondExportId, 6, "ok-c", item(1, "DT1")).toString().getBytes(StandardCharsets.UTF_8));
            }
        });
        server.start();

        try (var client = fastClient(server, "ethnicities", 1)) {
            DurableSyncStore store = mock(DurableSyncStore.class);
            DurableSyncStore.Lease lease = mock(DurableSyncStore.Lease.class);
            SyncTarget target = mockTarget("ethnicities", false);
            when(store.acquire(1L, "ethnicities")).thenReturn(lease);
            when(store.state(lease)).thenReturn(new DurableSyncStore.ResourceState(null, false, null, null));
            when(store.beginRun(eq(lease), any(JsonNode.class))).thenReturn(runId1, runId2);
            when(store.page(eq(lease), any(UUID.class), anyInt(), any(), any(JsonNode.class), eq(target)))
                    .thenAnswer(inv -> {
                        UUID run = inv.getArgument(1);
                        int pageNo = inv.getArgument(2);
                        return new DurableSyncStore.Outcome(run, run.equals(runId2) && pageNo == 2, pageNo, EPOCH, 6L);
                    });

            var outcome = new CtSyncService(store, client, target, 1L, 1, 1000).sync();
            assertThat(outcome.complete()).isTrue();
            verify(store).fail(eq(lease), eq(runId1), isNull(), anyString(), anyString());
            assertThat(completedExportIds).containsExactly(secondExportId.toString());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void pageOneSchemaFailureReleasesMultiPageSlotBestEffort() throws Exception {
        UUID exportId = UUID.randomUUID();
        var completedExportIds = new CopyOnWriteArrayList<String>();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/dao-tao/dan-toc", exchange -> {
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath();
            if ("POST".equals(method) && path.endsWith("/complete")) {
                String[] parts = path.split("/");
                completedExportIds.add(parts[parts.length - 2]);
                sendJson(exchange, 200, completeResponse(exportId, "completed", true));
            } else {
                ObjectNode badPage = page(exportId, 5, "c2", item(1, "DT1"));
                // Violate schema (remove required "code" field on page 1)
                ((ObjectNode) badPage.path("items").get(0).path("data")).remove("code");
                sendJson(exchange, 200, badPage.toString().getBytes(StandardCharsets.UTF_8));
            }
        });
        server.start();

        try (var client = fastClient(server, "ethnicities", 1)) {
            assertThatThrownBy(client::full).isInstanceOf(IllegalArgumentException.class);
            assertThat(completedExportIds).containsExactly(exportId.toString());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void completion404TransientRetryAndTimeoutNeverFailCommittedSync() throws Exception {
        UUID exportId1 = UUID.randomUUID();
        UUID exportId2 = UUID.randomUUID();
        UUID exportId3 = UUID.randomUUID();
        var completeAttempts = new AtomicInteger();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var pool = Executors.newCachedThreadPool();
        server.setExecutor(pool);
        server.createContext("/api/dao-tao/dan-toc", exchange -> {
            String path = exchange.getRequestURI().getPath();
            if ("POST".equals(exchange.getRequestMethod()) && path.endsWith("/complete")) {
                if (path.contains(exportId1.toString())) {
                    completeAttempts.incrementAndGet();
                    byte[] body = problemDetail(404, "EXPORT_NOT_FOUND", path);
                    exchange.getResponseHeaders().set("Content-Type", "application/problem+json");
                    exchange.sendResponseHeaders(404, body.length);
                    exchange.getResponseBody().write(body);
                    exchange.close();
                } else if (path.contains(exportId2.toString())) {
                    int n = completeAttempts.incrementAndGet();
                    if (n == 2) {
                        byte[] body = problemDetail(503, "SOURCE_UNAVAILABLE", path);
                        exchange.getResponseHeaders().set("Content-Type", "application/problem+json");
                        exchange.sendResponseHeaders(503, body.length);
                        exchange.getResponseBody().write(body);
                        exchange.close();
                    } else {
                        sendJson(exchange, 200, completeResponse(exportId2, "completed", true));
                    }
                } else {
                    completeAttempts.incrementAndGet();
                    try {
                        Thread.sleep(400L);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                    }
                    exchange.close();
                }
            }
        });
        server.start();

        try (var client = new CtHttpClient(
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                "ethnicities",
                SERVICE_KEY,
                1) {
            @Override
            protected Duration completeTimeout() {
                return Duration.ofMillis(150);
            }

            @Override
            protected Duration completeTotalBudget() {
                return Duration.ofMillis(400);
            }

            @Override
            protected void pauseComplete(int attempt) {
                // Fast deterministic retry in unit tests
            }
        }) {
            client.completeBestEffort(exportId1, EPOCH);
            assertThat(completeAttempts.get()).isEqualTo(1);

            client.completeBestEffort(exportId2, EPOCH);
            assertThat(completeAttempts.get()).isEqualTo(3);

            client.completeBestEffort(exportId3, EPOCH);
            assertThat(completeAttempts.get()).isEqualTo(5);
        } finally {
            server.stop(0);
            pool.shutdownNow();
        }
    }

    @Test
    void jdbcFoundationTargetStillRejectsUnnormalizedCreditRatioScaleOver10AndAcceptsScale10() throws Exception {
        var target = new JdbcFoundationTarget("academic-results");

        Connection conn = mock(Connection.class);
        PreparedStatement findStmt = mock(PreparedStatement.class);
        ResultSet findRs = mock(ResultSet.class);
        when(findStmt.executeQuery()).thenReturn(findRs);
        when(findRs.next()).thenReturn(false);

        PreparedStatement insertStmt = mock(PreparedStatement.class);
        ResultSet insertRs = mock(ResultSet.class);
        when(insertStmt.executeQuery()).thenReturn(insertRs);
        when(insertRs.next()).thenReturn(true);
        when(insertRs.getLong(1)).thenReturn(99L);

        when(conn.prepareStatement(anyString())).thenAnswer(inv -> {
            String sql = inv.getArgument(0);
            return sql.startsWith("INSERT") ? insertStmt : findStmt;
        });

        // Unnormalized 16-decimal TCTyle from HocVu.csv MUST still be rejected strictly by CTSV
        ObjectNode badItem = academicResultsItem("627430", "0.9473684210526315");
        assertThatThrownBy(() -> target.apply(conn, 1L, badItem))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Decimal outside baseline");

        // Normalized HALF_UP scale-10 value from daotao passes cleanly
        ObjectNode goodItem = academicResultsItem("627430", "0.9473684211");
        assertThat(target.apply(conn, 1L, goodItem)).isEqualTo(99L);
    }

    private static CtHttpClient fastClient(HttpServer server, String resource, int limit) {
        return new CtHttpClient(
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                resource,
                SERVICE_KEY,
                limit) {
            @Override
            protected void pause(int attempt) {
                // Fast deterministic retry in unit tests
            }

            @Override
            protected void pauseComplete(int attempt) {
                // Fast deterministic retry in unit tests
            }
        };
    }

    private static SyncTarget mockTarget(String resource, boolean hasMappings) throws SQLException {
        SyncTarget target = mock(SyncTarget.class);
        when(target.resource()).thenReturn(resource);
        when(target.hasMappings(any(), anyLong())).thenReturn(hasMappings);
        return target;
    }

    @FunctionalInterface
    private interface PageCallback {
        DurableSyncStore.Outcome onPage(int pageNo);
    }

    private static void stubBasicStore(
            DurableSyncStore store,
            DurableSyncStore.Lease lease,
            SyncTarget target,
            UUID runId,
            PageCallback onPage) throws Exception {
        when(store.acquire(1L, target.resource())).thenReturn(lease);
        when(store.state(lease)).thenReturn(new DurableSyncStore.ResourceState(null, false, null, null));
        when(store.beginRun(eq(lease), any(JsonNode.class))).thenReturn(runId);
        when(store.page(eq(lease), eq(runId), anyInt(), any(), any(JsonNode.class), eq(target)))
                .thenAnswer(inv -> onPage.onPage(inv.getArgument(2)));
    }

    private static byte[] completeResponse(UUID exportId, String status, boolean released) {
        return JSON.createObjectNode()
                .put("export_id", exportId.toString())
                .put("status", status)
                .put("released", released)
                .toString()
                .getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] problemDetail(int status, String code, String path) {
        return JSON.createObjectNode()
                .put("type", "urn:problem:sis:" + code.toLowerCase().replace('_', '-'))
                .put("title", "Error")
                .put("status", status)
                .put("detail", "error")
                .put("instance", path)
                .put("code", code)
                .put("traceId", UUID.randomUUID().toString())
                .toString()
                .getBytes(StandardCharsets.UTF_8);
    }

    private static void sendJson(HttpExchange exchange, int status, byte[] body) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    private static ObjectNode page(UUID exportId, long version, String cursor, ObjectNode... items) {
        ObjectNode root = JSON.createObjectNode()
                .put("mode", "full")
                .put("source_epoch", EPOCH.toString())
                .put("export_id", exportId.toString())
                .put("to_version", Long.toString(version))
                .put("as_of", "2026-12-11T00:00:00Z");
        root.putNull("from_version");
        if (cursor == null) {
            root.putNull("next_cursor");
        } else {
            root.put("next_cursor", cursor);
        }
        var array = root.putArray("items");
        for (ObjectNode item : items) {
            array.add(item);
        }
        return root;
    }

    private static ObjectNode item(long id, String code) {
        ObjectNode row = JSON.createObjectNode()
                .put("source_id", Long.toString(id))
                .put("operation", "upsert");
        row.putNull("change_version");
        row.set("data", JSON.createObjectNode().put("code", code).put("name", "Tên " + code));
        return row;
    }

    private static ObjectNode academicResultsItem(String sourceId, String creditRatio) {
        ObjectNode data = JSON.createObjectNode();
        for (var f : FoundationResourceCatalog.resource("academic-results").fields()) {
            if ("source_id".equals(f.json())) {
                continue;
            }
            if ("credit_ratio".equals(f.json())) {
                data.put(f.json(), creditRatio);
            } else {
                data.putNull(f.json());
            }
        }
        ObjectNode row = JSON.createObjectNode()
                .put("source_id", sourceId)
                .put("operation", "upsert");
        row.putNull("change_version");
        row.set("data", data);
        return row;
    }
}
