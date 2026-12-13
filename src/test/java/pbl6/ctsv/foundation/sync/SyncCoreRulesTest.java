package pbl6.ctsv.foundation.sync;

import java.net.URI;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Unit tests for SYNC-05 neutral 24-resource DAG registry, error sanitization/classification, and sync config. */
class SyncCoreRulesTest {

    @Test
    void registryCoversAll24ResourcesAcross4DomainsInExactDagOrderAndMatchesFoundationCatalog() {
        List<SyncResourceRegistry.Entry> all = SyncResourceRegistry.all();
        assertThat(all).hasSize(24);
        assertThat(all.stream().map(SyncResourceRegistry.Entry::dagOrder).toList())
                .containsExactly(
                        1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13,
                        14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24);

        assertThat(all.stream().filter(e -> e.domain() == SyncResourceRegistry.Domain.CATALOG_ORG).count())
                .isEqualTo(8);
        assertThat(all.stream().filter(e -> e.domain() == SyncResourceRegistry.Domain.PROFILES_CLASSES).count())
                .isEqualTo(7);
        assertThat(all.stream().filter(e -> e.domain() == SyncResourceRegistry.Domain.ACADEMIC_RESULTS).count())
                .isEqualTo(5);
        assertThat(all.stream().filter(e -> e.domain() == SyncResourceRegistry.Domain.FACILITIES).count())
                .isEqualTo(4);

        // Verify every CT-26 resource and every parent edge in FoundationResourceCatalog matches the DAG registry.
        var catalogByName = FoundationResourceCatalog.all().stream()
                .collect(Collectors.toMap(FoundationResourceCatalog.Resource::resource, r -> r));
        var tableToResource = new HashMap<String, String>();
        FoundationResourceCatalog.all().forEach(r -> tableToResource.put(r.target(), r.resource()));

        for (SyncResourceRegistry.Entry entry : all) {
            assertThat(entry.defaultLimit()).isPositive();
            assertThat(entry.maxRows()).isPositive();
            for (String parent : entry.parents()) {
                assertThat(SyncResourceRegistry.entry(parent).dagOrder())
                        .as("Parent %s must precede child %s in DAG", parent, entry.resource())
                        .isLessThan(entry.dagOrder());
            }
            var cat = catalogByName.get(entry.resource());
            assertThat(cat).as("Missing CT-26 catalog resource %s", entry.resource()).isNotNull();
            Set<String> expectedParents = cat.fields().stream()
                    .map(FoundationResourceCatalog.Field::parent)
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
        assertThat(SyncResourceRegistry.parseCanonicalJson("[\"internal-majors\",\"programs\"]"))
                .containsExactly("internal-majors", "programs");
        assertThatThrownBy(() -> SyncResourceRegistry.parseCanonicalJson("[\"not-a-resource\"]"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void scopeResolutionTransitiveAncestorsAndTransitiveDescendantsFollowDagRules() {
        List<String> allResolved = SyncResourceRegistry.resolveScope(SyncResourceRegistry.Scope.ALL, List.of());
        assertThat(allResolved).hasSize(24).doesNotContain("internal-majors");
        assertThat(SyncResourceRegistry.entry("programs").parents()).containsExactly("plans", "national-majors");
        assertThatThrownBy(() -> SyncResourceRegistry.resolveScope(
                SyncResourceRegistry.Scope.CUSTOM, List.of("internal-majors")))
                .isInstanceOf(SyncErrors.SyncException.class).hasMessageContaining("24");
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

        // Unordered CUSTOM list must be sorted canonically by DAG order.
        List<String> ordered = SyncResourceRegistry.resolveScope(
                SyncResourceRegistry.Scope.CUSTOM,
                List.of("class-advisors", "staff", "courses"));
        assertThat(ordered).containsExactly("staff", "class-advisors", "courses");

        // Transitive external ancestors of ["class-advisors"] must include units, cohorts, national-majors,
        // plans, programs, classes, staff (not only direct parents!).
        Set<String> externalAncestors = SyncResourceRegistry.transitiveExternalAncestors(List.of("class-advisors"));
        assertThat(externalAncestors).containsExactlyInAnyOrder(
                "units", "plans", "cohorts", "national-majors", "staff", "programs", "classes");

        // If national-majors fails in ALL, programs -> classes -> students -> class-advisors
        // & academic-results & course-results must be transitively marked for SKIPPED, while independent rooms stays out.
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
        assertThat(SyncErrors.classify(new IllegalStateException("SIS request interrupted")).code())
                .isEqualTo("INTERRUPTED");
    }

    @Test
    void orchestratorPropertiesAndDedicatedJdbcUrlEnforceSecurityBoundsAndPoolSize() {
        var props = new SyncOrchestratorProperties(
                true,
                "DEV-SIS-SYNC",
                URI.create("https://sis.dut.udn.vn"),
                "SECRET-SERVICE-KEY-123",
                "ctsv_sync_test",
                "DEV2022",
                null,
                30000,
                2,
                120000);
        assertThat(props.toString()).doesNotContain("SECRET-SERVICE-KEY-123").contains("REDACTED");
        assertThat(SyncDedicatedDataSource.recommendedPoolSize(props.maxConcurrentGroups())).isGreaterThanOrEqualTo(8);

        // Plain HTTP rejected outside loopback; userInfo/query/fragment rejected.
        assertThatThrownBy(() -> new SyncOrchestratorProperties(
                true, "DEV-SIS-SYNC", URI.create("http://sis.example.com"), "KEY",
                "ctsv_sync_test", "DEV2022", null, 30000, 2, 120000))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SyncOrchestratorProperties(
                true, "DEV-SIS-SYNC", URI.create("https://user:pass@sis.dut.udn.vn"), "KEY",
                "ctsv_sync_test", "DEV2022", null, 30000, 2, 120000))
                .isInstanceOf(IllegalArgumentException.class);

        // Loopback HTTP allowed for local DEV/IT (case-insensitive hostname).
        var localProps = new SyncOrchestratorProperties(
                true, "DEV-SIS-SYNC", URI.create("http://LOCALHOST:18081"), "KEY",
                "ctsv_sync_test", "DEV2022", null, 30000, 2, 120000);
        assertThat(localProps.baseUrl().getHost()).isEqualTo("LOCALHOST");

        // Normalized JDBC URL always embeds connectRetryCount=0 and socketTimeout>=120000 directly in the URL.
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
        // Case 1: sp_releaseapplock returns negative (-999) while thread is interrupted -> MUST abort() before close()
        //         and preserve the interrupted status on return!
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

        // Case 2: executeQuery throws SQLException -> MUST abort() before close() and propagate SQLException!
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
}
