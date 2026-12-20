package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource.CandidateFilter;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminHttp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Unit tests for 27-resource DAG registry, error classification, lock abort, HTTP client, admin validation, and read guards. */
class SyncRulesAndHttpTest {

    private final AuthzAdminHttp adminHttp = new AuthzAdminHttp(new ObjectMapper());

    // ---- Neutral 27-resource DAG registry, error classification, and lock safety ----

    @Test
    void registryCoversAll27ResourcesAcross4DomainsInExactDagOrderAndMatchesFoundationCatalog() {
        List<SyncResourceRegistry.Entry> all = SyncResourceRegistry.all();
        assertThat(all).hasSize(27);
        assertThat(all.stream().map(SyncResourceRegistry.Entry::dagOrder).toList())
                .containsExactly(
                        1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13,
                        14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27);

        assertThat(all.stream().filter(e -> e.domain() == SyncResourceRegistry.Domain.CATALOG_ORG).count())
                .isEqualTo(8);
        assertThat(all.stream().filter(e -> e.domain() == SyncResourceRegistry.Domain.PROFILES_CLASSES).count())
                .isEqualTo(7);
        assertThat(all.stream().filter(e -> e.domain() == SyncResourceRegistry.Domain.ACADEMIC_RESULTS).count())
                .isEqualTo(8);
        assertThat(all.stream().filter(e -> e.domain() == SyncResourceRegistry.Domain.FACILITIES).count())
                .isEqualTo(4);

        var tableToResource = new HashMap<String, String>();
        all.forEach(entry -> tableToResource.put(entry.targetTable(), entry.resource()));

        for (SyncResourceRegistry.Entry entry : all) {
            assertThat(entry.defaultLimit()).isPositive();
            assertThat(entry.maxRows()).isPositive();
            for (String parent : entry.parents()) {
                assertThat(SyncResourceRegistry.entry(parent).dagOrder())
                        .as("Parent %s must precede child %s in DAG", parent, entry.resource())
                        .isLessThan(entry.dagOrder());
            }
            Set<String> expectedParents = entry.fields().stream()
                    .map(SyncResourceRegistry.Field::parent)
                    .filter(Objects::nonNull)
                    .map(tableToResource::get)
                    .collect(Collectors.toSet());
            assertThat(entry.parents())
                    .as("Parents of %s must match foundation-resources.json", entry.resource())
                    .containsExactlyInAnyOrderElementsOf(expectedParents);
        }
    }

    @Test
    void storedGroupCanStillProtectItsActiveResourcesAfterCatalogRetirement() {
        var historical = SyncResourceRegistry.historicalResource("internal-majors");
        assertThat(historical.dagOrder()).isEqualTo(8);
        assertThat(historical.domain()).isEqualTo(SyncResourceRegistry.Domain.CATALOG_ORG);
        assertThatThrownBy(() -> SyncResourceRegistry.entry("internal-majors"))
                .isInstanceOf(SyncErrors.SyncException.class);

        assertThat(SyncResourceRegistry.parseCanonicalJson("[\"internal-majors\",\"programs\"]"))
                .containsExactly("internal-majors", "programs");
        assertThatThrownBy(() -> SyncResourceRegistry.parseCanonicalJson("[\"not-a-resource\"]"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void scopeResolutionTransitiveAncestorsAndTransitiveDescendantsFollowDagRules() {
        List<String> allResolved = SyncResourceRegistry.resolveScope(SyncResourceRegistry.Scope.ALL, List.of());
        assertThat(allResolved).hasSize(27).doesNotContain("internal-majors");
        assertThat(SyncResourceRegistry.entry("programs").parents()).containsExactly("units", "plans", "national-majors");
        assertThat(SyncResourceRegistry.entry("course-sections").parents()).containsExactly("plans", "staff", "courses");
        assertThatThrownBy(() -> SyncResourceRegistry.resolveScope(
                SyncResourceRegistry.Scope.CUSTOM, List.of("internal-majors")))
                .isInstanceOf(SyncErrors.SyncException.class).hasMessageContaining("27");
        assertThat(allResolved.getFirst()).isEqualTo("units");
        assertThat(allResolved.getLast()).isEqualTo("room-lock-details");

        assertThatThrownBy(() -> SyncResourceRegistry.resolveScope(SyncResourceRegistry.Scope.ALL, List.of("units")))
                .isInstanceOf(SyncErrors.SyncException.class)
                .satisfies(ex -> assertThat(((SyncErrors.SyncException) ex).errorCode()).isEqualTo("VALIDATION_ERROR"));

        assertThatThrownBy(() -> SyncResourceRegistry.resolveScope(SyncResourceRegistry.Scope.CUSTOM, List.of()))
                .isInstanceOf(SyncErrors.SyncException.class);
        assertThatThrownBy(() -> SyncResourceRegistry.resolveScope(
                SyncResourceRegistry.Scope.CUSTOM, List.of("units", "units")))
                .isInstanceOf(SyncErrors.SyncException.class);
        assertThatThrownBy(() -> SyncResourceRegistry.resolveScope(
                SyncResourceRegistry.Scope.CUSTOM, List.of("unknown-resource")))
                .isInstanceOf(SyncErrors.SyncException.class);

        List<String> ordered = SyncResourceRegistry.resolveScope(
                SyncResourceRegistry.Scope.CUSTOM,
                List.of("class-advisors", "staff", "courses"));
        assertThat(ordered).containsExactly("staff", "class-advisors", "courses");

        Set<String> externalAncestors = SyncResourceRegistry.transitiveExternalAncestors(List.of("class-advisors"));
        assertThat(externalAncestors).containsExactlyInAnyOrder(
                "units", "plans", "cohorts", "national-majors", "staff", "programs", "classes");

        Set<String> descendants = SyncResourceRegistry.transitiveDescendantsInGroup("national-majors", allResolved);
        assertThat(descendants)
                .contains("programs", "classes", "students", "class-advisors",
                        "academic-results", "conduct-class-assignments", "class-officers",
                        "course-results", "class-merges")
                .doesNotContain("units", "courses", "rooms", "staff", "plans");

        String json = SyncResourceRegistry.toCanonicalJson(ordered);
        assertThat(json).isEqualTo("[\"staff\",\"class-advisors\",\"courses\"]");
        assertThat(SyncResourceRegistry.parseCanonicalJson(json)).containsExactly("staff", "class-advisors", "courses");
    }

    @Test
    void errorClassifierSanitizesSecretsAndDistinguishesActionRequiredFromTransient() {
        var sqlLeak = new SQLException("SELECT * FROM dbo.can_bo failed with X-Service-Key=SUPER-SECRET-KEY");
        SyncErrors.Classified classifiedSql = SyncErrors.classify(sqlLeak);
        assertThat(classifiedSql.code()).isEqualTo("SYNC_PROVIDER_UNAVAILABLE");
        assertThat(classifiedSql.status()).isEqualTo(SyncErrors.ResourceStatus.TRANSIENT_ERROR);
        assertThat(classifiedSql.detail())
                .doesNotContain("SUPER-SECRET-KEY")
                .doesNotContain("SELECT")
                .doesNotContain("dbo.can_bo");

        var epochFail = new IllegalStateException("SOURCE_EPOCH_CHANGED");
        SyncErrors.Classified classifiedEpoch = SyncErrors.classify(epochFail);
        assertThat(classifiedEpoch.code()).isEqualTo("SOURCE_EPOCH_CHANGED");
        assertThat(classifiedEpoch.status()).isEqualTo(SyncErrors.ResourceStatus.ACTION_REQUIRED);

        assertThat(SyncErrors.sanitizeCode("a".repeat(64))).isEqualTo("A".repeat(64));
        assertThat(SyncErrors.sanitizeCode("a".repeat(65))).isEqualTo("SYNC_PROVIDER_UNAVAILABLE");

        var parentFail = new IllegalStateException("FK_MAPPING_REQUIRED: parent checkpoint/epoch");
        SyncErrors.Classified classifiedParent = SyncErrors.classify(parentFail);
        assertThat(classifiedParent.code()).isEqualTo("PARENT_MISSING");
        assertThat(classifiedParent.status()).isEqualTo(SyncErrors.ResourceStatus.ACTION_REQUIRED);

        var unitsRemote = new CtHttpClient.RemoteFailure(503, "EXPORT_CAPACITY_EXCEEDED");
        SyncErrors.Classified classifiedCapacity = SyncErrors.classify(unitsRemote);
        assertThat(classifiedCapacity.code()).isEqualTo("EXPORT_CAPACITY_EXCEEDED");
        assertThat(classifiedCapacity.status()).isEqualTo(SyncErrors.ResourceStatus.TRANSIENT_ERROR);

        var busy = new IllegalStateException("SYNC_BUSY");
        assertThat(SyncErrors.classify(busy).code()).isEqualTo("SYNC_BUSY");

        assertThat(SyncErrors.classify(new InterruptedException("worker stop")).code()).isEqualTo("INTERRUPTED");
        assertThat(SyncErrors.classify(new IllegalStateException("Sync interrupted")).code()).isEqualTo("INTERRUPTED");
    }

    @Test
    void orchestratorPropertiesAndDedicatedJdbcUrlEnforceSecurityBoundsAndPoolSize() {
        var props = new SyncOrchestratorProperties(
                true, "DEV-SIS-SYNC", URI.create("https://sis.dut.udn.vn"), "SECRET-SERVICE-KEY-123",
                "ctsv_sync_test", "DEV2022", null, 30000, 2, 120000);
        assertThat(props.toString()).doesNotContain("SECRET-SERVICE-KEY-123").contains("REDACTED");
        assertThat(SyncDedicatedDataSource.recommendedPoolSize(props.maxConcurrentGroups())).isGreaterThanOrEqualTo(8);

        assertThatThrownBy(() -> new SyncOrchestratorProperties(
                true, "DEV-SIS-SYNC", URI.create("http://sis.example.com"), "KEY",
                "ctsv_sync_test", "DEV2022", null, 30000, 2, 120000))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SyncOrchestratorProperties(
                true, "DEV-SIS-SYNC", URI.create("https://user:pass@sis.dut.udn.vn"), "KEY",
                "ctsv_sync_test", "DEV2022", null, 30000, 2, 120000))
                .isInstanceOf(IllegalArgumentException.class);

        var localProps = new SyncOrchestratorProperties(
                true, "DEV-SIS-SYNC", URI.create("http://LOCALHOST:18081"), "KEY",
                "ctsv_sync_test", "DEV2022", null, 30000, 2, 120000);
        assertThat(localProps.baseUrl().getHost()).isEqualTo("LOCALHOST");

        String normalized = SyncDedicatedDataSource.normalizeJdbcUrl(
                "jdbc:sqlserver://localhost:61300;databaseName=ctsv_sync_test;connectRetryCount=3;socketTimeout=30000",
                120000);
        assertThat(normalized).contains("connectRetryCount=0;").contains("socketTimeout=120000;");
        assertThat(SyncLockProtocol.hasConnectRetryDisabled(
                "jdbc:sqlserver://localhost:61300;databaseName=ctsv_dev;connectRetryCount=0")).isTrue();
        assertThat(SyncLockProtocol.hasConnectRetryDisabled(
                "jdbc:sqlserver://localhost:61300;databaseName=ctsv_dev;connectRetryCount=0;encrypt=true")).isTrue();
        assertThat(SyncLockProtocol.hasConnectRetryDisabled(
                "jdbc:sqlserver://localhost:61300;databaseName=ctsv_dev;connectRetryCount=10;")).isFalse();
    }

    @Test
    void releaseSessionLockAndCloseAbortsPhysicalConnectionWhenReleaseFailsOrReturnsNegative() throws Exception {
        Connection negConn = mock(Connection.class);
        PreparedStatement negStmt = mock(PreparedStatement.class);
        ResultSet negRs = mock(ResultSet.class);
        when(negConn.isClosed()).thenReturn(false);
        when(negConn.getAutoCommit()).thenReturn(true);
        when(negConn.prepareStatement(anyString())).thenReturn(negStmt);
        when(negStmt.executeQuery()).thenReturn(negRs);
        when(negRs.next()).thenReturn(true);
        when(negRs.getInt(1)).thenReturn(-999);

        Thread.currentThread().interrupt();
        try {
            SyncLockProtocol.releaseSessionLockAndClose(negConn, "ctsv:sync:group:1:test");
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
        InOrder negOrder = inOrder(negConn);
        negOrder.verify(negConn).abort(any());
        negOrder.verify(negConn).close();

        Connection errConn = mock(Connection.class);
        PreparedStatement errStmt = mock(PreparedStatement.class);
        when(errConn.isClosed()).thenReturn(false);
        when(errConn.getAutoCommit()).thenReturn(true);
        when(errConn.prepareStatement(anyString())).thenReturn(errStmt);
        when(errStmt.executeQuery()).thenThrow(new SQLException("simulated release failure"));

        assertThatThrownBy(() -> SyncLockProtocol.releaseSessionLockAndClose(errConn, "ctsv:sync:group:1:err"))
                .isInstanceOf(SQLException.class);
        InOrder errOrder = inOrder(errConn);
        errOrder.verify(errConn).abort(any());
        errOrder.verify(errConn).close();
    }

    // ---- CtHttpClient transport, security, and retry guards ----

    @Test
    void unsafeServiceOriginsAreRejectedBeforeAnyRequest() {
        for (String origin : List.of(
                "http://outside.example",
                "https://user@example.invalid",
                "http://127.0.0.1/?q=1",
                "https://example.invalid/#fragment")) {
            assertThatThrownBy(() -> new CtHttpClient(URI.create(origin), "units", "synthetic", 1))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"is_active", "source_id", "trailing-document"})
    void rejectsDuplicateOrTrailingJsonBeforeSchemaValidation(String field) throws Exception {
        String page = SyncTestSupport.wirePage(SyncTestSupport.wireFixture("units")).toString();
        String key = "\"" + field + "\":";
        String body = field.equals("trailing-document") ? page + " {}" : page.replace(key, key + "null," + key);
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/dao-tao/don-vi", ex -> SyncTestSupport.sendJson(ex, 200, body));
        server.start();
        try (var client = new CtHttpClient(URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                "units", "synthetic", 1)) {
            assertThatThrownBy(client::full).isInstanceOf(IllegalArgumentException.class);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void clientRejectsRetiredResourcesAndInvalidPageLimitsAndAcceptsValidUnitMaxLimit() {
        URI uri = URI.create("http://127.0.0.1:18081");
        assertThatThrownBy(() -> new CtHttpClient(uri, "internal-majors", "synthetic", 1))
                .isInstanceOf(IllegalArgumentException.class);
        for (int invalidLimit : List.of(0, -1)) {
            assertThatThrownBy(() -> new CtHttpClient(uri, "units", "synthetic", invalidLimit))
                    .as("limit=%d", invalidLimit).isInstanceOf(IllegalArgumentException.class);
        }
        for (var entry : SyncResourceRegistry.all()) {
            assertThatThrownBy(() -> new CtHttpClient(uri, entry.resource(), "synthetic", entry.maxLimit() + 1))
                    .as(entry.resource()).isInstanceOf(IllegalArgumentException.class);
        }
        try (var client = new CtHttpClient(uri, "units", "synthetic", 500)) {
            assertThat(client).isNotNull();
        }
    }

    @Test
    void temporaryGatewayRetryIsBoundedAndUsesDefaultBackoff() throws Exception {
        var calls = new AtomicInteger();
        var times = new ArrayList<Long>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/dao-tao/dan-toc", exchange -> {
            times.add(System.nanoTime());
            int n = calls.incrementAndGet();
            int status = n < 3 ? 502 : 200;
            byte[] body = (status == 200
                    ? SyncTestSupport.fullPage(UUID.randomUUID(), 5, null, SyncTestSupport.ethnicityChange(2, "DT")).toString()
                    : "gateway unavailable").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", status == 200 ? "application/json" : "text/plain");
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try (var client = new CtHttpClient(URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                "ethnicities", "synthetic-key", 500)) {
            assertThat(client.full().path("items").size()).isEqualTo(1);
            assertThat(calls.get()).isEqualTo(3);
            assertThat(Duration.ofNanos(times.get(1) - times.get(0)).toMillis()).isGreaterThanOrEqualTo(950);
            assertThat(Duration.ofNanos(times.get(2) - times.get(1)).toMillis()).isGreaterThanOrEqualTo(1950);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void malformedProblemDetailMustNotBeInterpretedAsFullRecovery() throws Exception {
        var calls = new AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/dao-tao/dan-toc", exchange -> {
            calls.incrementAndGet();
            byte[] body = "{\"code\":\"FULL_SYNC_REQUIRED\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/problem+json");
            exchange.sendResponseHeaders(409, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try (var client = new CtHttpClient(URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                "ethnicities", "synthetic-key", 500)) {
            assertThatThrownBy(client::full).isInstanceOf(IllegalArgumentException.class);
            assertThat(calls.get()).isEqualTo(1);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void oversizedBodyIsRejectedOnceBeforeJsonParsing() throws Exception {
        var calls = new AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        byte[] body = new byte[8_388_609];
        Arrays.fill(body, (byte) 'x');
        server.createContext("/api/dao-tao/dan-toc", exchange -> {
            calls.incrementAndGet();
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            try {
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            } catch (IOException ignored) {
                // Client disconnects immediately once the cap is exceeded.
            } finally {
                exchange.close();
            }
        });
        server.start();
        try (var client = new CtHttpClient(URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                "ethnicities", "synthetic-key", 500)) {
            assertThatThrownBy(client::full).isInstanceOf(IllegalArgumentException.class);
            assertThat(calls.get()).isEqualTo(1);
        } finally {
            server.stop(0);
        }
    }

    // ---- SyncAdminController validation ----

    @Test
    void rejectsNulEvenBeforeOrAfterTheTrimmedReason() {
        invalidAdmin(() -> SyncAdminController.parseRetryReason(adminHttp, "{\"reason\":\"\\u0000reason\"}"));
        invalidAdmin(() -> SyncAdminController.parseDispatch(adminHttp, "{\"scope\":\"ALL\",\"reason\":\"reason\\u0000\"}"));
    }

    @Test
    void canonicalizesSelectionsAndReasonsBeforeComputingReceipt() {
        var input = SyncAdminController.parseDispatch(adminHttp, """
                {"scope":"CUSTOM","resources":["students","classes","units"],"reason":"  Lấy dữ liệu  "}
                """);
        assertThat(input.resources()).containsExactly("units", "classes", "students");
        assertThat(input.reason()).isEqualTo("Lấy dữ liệu");
        assertThat(SyncAdminController.parseDispatch(adminHttp, """
                {"scope":"ALL","resources":null,"reason":"12345"}
                """)).isEqualTo(SyncAdminController.parseDispatch(adminHttp, """
                {"reason":"12345","resources":[],"scope":"ALL"}
                """));
        assertThat(SyncAdminController.parseRetryReason(adminHttp, "{\"reason\":\"" + "g".repeat(500) + "\"}")).hasSize(500);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}", "[]", "null", "{\"scope\":\"ALL\",\"reason\":12345}",
            "{\"scope\":\"ALL\",\"reason\":\"12345\",\"actor\":1}",
            "{\"scope\":\"ALL\",\"reason\":\"12345\",\"scope\":\"ALL\"}",
            "{\"scope\":\"ALL\",\"reason\":\"12345\"} {}",
            "{\"scope\":\"all\",\"reason\":\"12345\"}",
            "{\"scope\":\"ALL\",\"reason\":\"12345\",\"resources\":[\"units\"]}",
            "{\"scope\":\"CUSTOM\",\"reason\":\"12345\",\"resources\":[]}",
            "{\"scope\":\"CUSTOM\",\"reason\":\"12345\",\"resources\":[\"units\",\"units\"]}",
            "{\"scope\":\"CUSTOM\",\"reason\":\"12345\",\"resources\":[\" units \"]}",
            "{\"scope\":\"CUSTOM\",\"reason\":\"12345\",\"resources\":[\"student-progress\"]}",
            "{\"scope\":\"CUSTOM\",\"reason\":\"12345\",\"resources\":[\"internal-majors\"]}",
            "{\"scope\":\"CUSTOM\",\"reason\":\"12345\",\"resources\":[null]}",
            "{\"scope\":\"CUSTOM\",\"reason\":\"12345\",\"resources\":\"units\"}",
            "{\"scope\":\"CUSTOM\",\"reason\":\"12345\",\"resources\":[7]}",
            "{\"scope\":\"ALL\",\"reason\":\" 1234 \"}", "{\"scope\":\"ALL\",\"reason\":\"abc\\u0000de\"}"})
    void rejectsMalformedOrAmbiguousDispatch(String body) {
        invalidAdmin(() -> SyncAdminController.parseDispatch(adminHttp, body));
    }

    @Test
    void retryAcceptsOnlyAReasonAndCanonicalGroupIds() {
        invalidAdmin(() -> SyncAdminController.parseRetryReason(adminHttp, "{\"reason\":\"12345\",\"scope\":\"ALL\"}"));
        invalidAdmin(() -> SyncAdminController.parseRetryReason(adminHttp, "{\"reason\":\"" + "a".repeat(501) + "\"}"));
        invalidAdmin(() -> SyncAdminController.parseGroupId("1-1-1-1-1"));
        UUID id = UUID.randomUUID();
        assertThat(SyncAdminController.parseGroupId(id.toString())).isEqualTo(id);
    }

    @Test
    void historyRejectsAmbiguousFiltersAndUsesBoundedPaging() {
        var defaults = SyncAdminController.parseRunsFilter(Map.of());
        assertThat(defaults.page()).isZero();
        assertThat(defaults.size()).isEqualTo(20);
        assertThat(SyncAdminController.parseRunsFilter(Map.of("size", values("100"))).size()).isEqualTo(100);
        for (String value : new String[]{"-1", "0", "101", "2147483648", "1.0", "", "+2"}) {
            invalidAdmin(() -> SyncAdminController.parseRunsFilter(Map.of("size", values(value))));
        }
        invalidAdmin(() -> SyncAdminController.parseRunsFilter(Map.of("page", values("-1"))));
        invalidAdmin(() -> SyncAdminController.parseRunsFilter(Map.of("page", values("0", "1"))));
        invalidAdmin(() -> SyncAdminController.parseRunsFilter(Map.of("status", values("PARTIAL"))));
        invalidAdmin(() -> SyncAdminController.parseRunsFilter(Map.of("groupId", values("not-an-id"))));
        invalidAdmin(() -> SyncAdminController.parseRunsFilter(Map.of("sourceId", values("12"))));
        invalidAdmin(() -> SyncAdminController.parseRunsFilter(Map.of("resource", values("recognized-course-results"))));
    }

    // ---- FoundationSyncReadPort & CandidateFilter validation ----

    @Test
    void readPortRejectsInvalidAndEmptySetsBeforeOpeningAnyConnection() {
        var port = new JdbcFoundationSyncReadPort(new JdbcTemplate(), "test", new SyncReadinessInspector());
        assertThatIllegalArgumentException().isThrownBy(() -> port.acquireVerifiedSnapshotGate(null));
        assertThatIllegalArgumentException().isThrownBy(() -> port.acquireVerifiedSnapshotGate(Set.of()));
        assertThatIllegalArgumentException().isThrownBy(() -> port.acquireVerifiedSnapshotGate(Set.of("Students")));
        assertThatIllegalArgumentException().isThrownBy(() -> port.acquireVerifiedSnapshotGate(Collections.singleton(null)));
        assertThatIllegalStateException().isThrownBy(() -> port.acquireVerifiedSnapshotGate(Set.of("units")));
    }

    @Test
    void candidateFilterRejectsUnsupportedTypesAndNonPositiveIds() {
        for (String valid : List.of("CN", "KS", "UNSPECIFIED")) {
            assertThatCode(() -> new CandidateFilter(1, null, valid, null, null, null, Set.of(), Set.of()))
                    .doesNotThrowAnyException();
        }
        for (String invalid : List.of("HEDT", "cn", "CN ", " KS", "")) {
            assertThatIllegalArgumentException().isThrownBy(() ->
                    new CandidateFilter(1, null, invalid, null, null, null, Set.of(), Set.of()));
        }
        assertThatIllegalArgumentException().isThrownBy(() ->
                new CandidateFilter(0, null, null, null, null, null, Set.of(), Set.of()));
    }

    @Test
    void candidateFilterValidatesEveryIdSetBeforeCopying() {
        for (var bad : List.of(Set.of(-1L), Set.of(0L), Collections.<Long>singleton(null))) {
            assertThatIllegalArgumentException().isThrownBy(() ->
                    new CandidateFilter(1, null, null, null, bad, null, Set.of(), Set.of()));
            assertThatIllegalArgumentException().isThrownBy(() ->
                    new CandidateFilter(1, null, null, null, null, bad, Set.of(), Set.of()));
            assertThatIllegalArgumentException().isThrownBy(() ->
                    new CandidateFilter(1, null, null, null, null, null, bad, Set.of()));
            assertThatIllegalArgumentException().isThrownBy(() ->
                    new CandidateFilter(1, null, null, null, null, null, Set.of(), bad));
        }
        assertThatIllegalArgumentException().isThrownBy(() ->
                new CandidateFilter(1, null, null, null, null, null, null, Set.of()));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new CandidateFilter(1, null, null, null, null, null, Set.of(), null));
    }

    @Test
    void largeStudentIdSelectionsAreNotBoundBySqlParameterLimit() {
        var ids = LongStream.rangeClosed(1, 5000).boxed().toList();
        assertThatCode(() -> StudentReferenceSource.validateStudentIds(ids)).doesNotThrowAnyException();
        assertThatIllegalArgumentException().isThrownBy(() -> StudentReferenceSource.validateStudentIds(List.of(0L)));
    }

    private static String[] values(String... values) {
        return values;
    }

    private static void invalidAdmin(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(AuthzException.class, ex -> {
            assertThat(ex.status()).isEqualTo(400);
            assertThat(ex.errorCode()).isEqualTo("VALIDATION_ERROR");
            assertThat(ex.errors()).isNotEmpty();
        });
    }
}
