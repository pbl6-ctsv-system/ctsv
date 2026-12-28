package pbl6.ctsv.foundation.sync;

import com.zaxxer.hikari.HikariDataSource;
import java.net.URI;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.transaction.PlatformTransactionManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Unit tests for Spring SYNC configuration wiring, baseline approval file, and test-database safety guards. */
class SyncConfigurationAndDatabaseTest {

    @Configuration(proxyBeanMethods = false)
    @Import(SyncOrchestratorConfiguration.class)
    static class StandaloneConfig {
        @Bean
        DataSource source() {
            return mock(DataSource.class);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @Import(SyncOrchestratorConfiguration.class)
    static class OrchestratorOnlyConfig {
        @Bean
        DataSource primaryDataSource() {
            return mock(DataSource.class);
        }

        @Bean
        PlatformTransactionManager transactionManager() {
            return mock(PlatformTransactionManager.class);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @Import(SyncOrchestratorConfiguration.class)
    static class SharedPoolConfig {
        @Bean
        DataSource source() {
            return mock(DataSource.class);
        }

        @Bean
        PlatformTransactionManager transactionManager() {
            return mock(PlatformTransactionManager.class);
        }
    }

    private final ApplicationContextRunner standaloneRunner = new ApplicationContextRunner()
            .withUserConfiguration(StandaloneConfig.class)
            .withPropertyValues(
                    "ctsv.sync.jdbc-url=jdbc:sqlserver://localhost:1;databaseName=ctsv_sync_test",
                    "foundation.resources.enabled=true",
                    "foundation.resources.source-system-id=1",
                    "foundation.resources.base-url=http://localhost:18081",
                    "foundation.resources.service-key=TEST-ONLY-KEY",
                    "foundation.resources.expected-database=ctsv_sync_test",
                    "foundation.resources.expected-instance=DEV2022");

    // ---- FoundationSyncConfiguration & BaselineApproval ----

    @Test
    void explicitInternalConsumerWiresWithoutAnyPublicTriggerOrDatabaseCall() {
        standaloneRunner.withPropertyValues("foundation.resources.resource=ethnicities").run(context -> {
            assertThat(context).hasNotFailed().hasSingleBean(CtSyncService.class)
                    .hasSingleBean(SyncDedicatedDataSource.class).hasSingleBean(DataSource.class);
            assertThat(context.getBean(SyncOrchestratorProperties.class).readGateLockTimeoutMs()).isEqualTo(30_000);
            assertThat(context.getBean(SyncDedicatedDataSource.class).dataSource())
                    .isNotSameAs(context.getBean(DataSource.class));
            assertThat(context.getBeansOfType(ApplicationRunner.class)).isEmpty();
        });
    }

    @Test
    void standaloneRejectsInvalidReadGateTimeout() {
        standaloneRunner.withPropertyValues("ctsv.sync.read-gate-lock-timeout-ms=99", "foundation.resources.resource=ethnicities")
                .run(context -> assertThat(context).hasFailed().getFailure()
                        .hasRootCauseMessage("ctsv.sync.read-gate-lock-timeout-ms must be between 100 and 300000"));
    }

    @ParameterizedTest
    @ValueSource(ints = {120_000, 180_000})
    void standaloneReadGateMustExpireBeforeTheDedicatedSocket(int timeoutMs) {
        standaloneRunner.withPropertyValues("foundation.resources.resource=ethnicities",
                        "ctsv.sync.read-gate-lock-timeout-ms=" + timeoutMs)
                .run(context -> assertThat(context).hasFailed().getFailure().hasRootCauseMessage(
                        "ctsv.sync.read-gate-lock-timeout-ms must be smaller than ctsv.sync.socket-timeout-ms"));
    }

    @Test
    void standaloneAllowsLongerWaitWithAnExplicitlyLargerSocketTimeout() {
        standaloneRunner.withPropertyValues("foundation.resources.resource=ethnicities",
                        "ctsv.sync.read-gate-lock-timeout-ms=180000", "ctsv.sync.socket-timeout-ms=200000")
                .run(context -> assertThat(context).hasNotFailed().hasSingleBean(DurableSyncStore.class));
    }

    @Test
    void dedicatedPoolReceivesDeployTlsSecretOutsideJdbcUrl() {
        standaloneRunner.withPropertyValues("foundation.resources.resource=ethnicities",
                        "spring.profiles.active=deploy", "CTSV_SQL_TRUST_PASSWORD=fixture-p12")
                .run(context -> {
                    var pool = (HikariDataSource) context.getBean(SyncDedicatedDataSource.class).dataSource();
                    assertThat(pool.getJdbcUrl()).doesNotContain("fixture-p12")
                            .contains("connectRetryCount=0", "socketTimeout=120000");
                    assertThat(pool.getDataSourceProperties().getProperty("trustStorePassword"))
                            .isEqualTo("fixture-p12");
                });
    }

    @Test
    void standaloneFallsBackToSpringDatasourceUrlWhenSyncJdbcUrlIsBlank() {
        standaloneRunner.withPropertyValues("foundation.resources.resource=ethnicities",
                        "ctsv.sync.jdbc-url=   ",
                        "spring.datasource.url=jdbc:sqlserver://localhost:1;databaseName=ctsv_fallback_test")
                .run(context -> {
                    assertThat(context).hasNotFailed()
                            .hasSingleBean(SyncDedicatedDataSource.class)
                            .hasSingleBean(DurableSyncStore.class);
                    var pool = (HikariDataSource) context.getBean(SyncDedicatedDataSource.class).dataSource();
                    assertThat(pool.getJdbcUrl()).contains("databaseName=ctsv_fallback_test");
                });
    }

    @Test
    void sharedSyncPoolWithOrchestratorStillEnforcesReadGateTimeoutGuard() {
        var shared = new ApplicationContextRunner()
                .withUserConfiguration(SharedPoolConfig.class)
                .withPropertyValues(
                        "ctsv.sync.enabled=true",
                        "ctsv.sync.jdbc-url=jdbc:sqlserver://localhost:1;databaseName=ctsv_sync_test",
                        "ctsv.sync.base-url=http://127.0.0.1:18081",
                        "ctsv.sync.service-key=TEST-ONLY-KEY",
                        "ctsv.sync.expected-database=ctsv_sync_test",
                        "ctsv.sync.expected-instance=DEV2022",
                        "foundation.resources.enabled=true",
                        "foundation.resources.source-system-id=1",
                        "foundation.resources.resource=ethnicities",
                        "foundation.resources.base-url=http://127.0.0.1:18081",
                        "foundation.resources.service-key=TEST-ONLY-KEY",
                        "foundation.resources.expected-database=ctsv_sync_test",
                        "foundation.resources.expected-instance=DEV2022");
        shared.withPropertyValues("ctsv.sync.read-gate-lock-timeout-ms=120000")
                .run(context -> assertThat(context).hasFailed().getFailure().hasRootCauseMessage(
                        "ctsv.sync.read-gate-lock-timeout-ms must be smaller than ctsv.sync.socket-timeout-ms"));
        shared.withPropertyValues("ctsv.sync.read-gate-lock-timeout-ms=30000")
                .run(context -> assertThat(context).hasNotFailed()
                        .hasSingleBean(SyncDedicatedDataSource.class)
                        .hasSingleBean(DurableSyncStore.class)
                        .hasSingleBean(SyncGroupOrchestrator.class));
    }

    @Test
    void inactiveHistoricalMappingsDoNotCountAgainstTheSourceExportLimit(@TempDir Path dir) throws Exception {
        var mappings = new HashMap<String, Long>();
        for (long id = 1; id <= 10001; id++) {
            mappings.put(Long.toString(id), id + 1000);
        }
        var approval = new BaselineApproval(1, new DurableSyncStore.ResourceState(null, false, null, null),
                UUID.randomUUID(), Map.of("1", "A"), mappings, "operator", "reviewed", Instant.now());
        var file = dir.resolve("baseline.json");
        approval.write(file);
        assertThat(BaselineApproval.read(file).targetMappings()).isEqualTo(mappings);
    }

    @Test
    void baselineRequiresAnExplicitReviewFileAndResourceScope() {
        var preview = standaloneRunner.withPropertyValues(
                "foundation.resources.run-on-startup=true", "foundation.resources.operation=PREVIEW");
        preview.withPropertyValues("foundation.resources.resource=units").run(context ->
                assertThat(context).hasFailed().getFailure().hasRootCauseInstanceOf(IllegalArgumentException.class));
        preview.withPropertyValues("foundation.resources.resource=students", "foundation.resources.review-file=private.json")
                .run(context -> assertThat(context).hasFailed().getFailure()
                        .hasRootCauseInstanceOf(IllegalArgumentException.class));
        preview.withPropertyValues("foundation.resources.resource=units", "foundation.resources.review-file=private.json")
                .run(context -> assertThat(context).hasNotFailed()
                        .hasSingleBean(ApplicationRunner.class));
    }

    // ---- SyncOrchestratorConfiguration ----

    @Test
    void disabledByDefaultRegistersZeroOrchestratorBeans() {
        new ApplicationContextRunner()
                .withUserConfiguration(OrchestratorOnlyConfig.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(SyncGroupOrchestrator.class);
                    assertThat(context).doesNotHaveBean(SyncDedicatedDataSource.class);
                    assertThat(context.getBeansOfType(DataSource.class)).hasSize(1);
                });
    }

    @Test
    void enabledWiresOrchestratorAndDedicatedHolderWithoutSecondRawDataSourceOrScheduler() {
        new ApplicationContextRunner()
                .withUserConfiguration(OrchestratorOnlyConfig.class)
                .withPropertyValues(
                        "ctsv.sync.enabled=true",
                        "ctsv.sync.authoritative-source-code=DEV-SIS-SYNC",
                        "ctsv.sync.base-url=http://127.0.0.1:18081",
                        "ctsv.sync.service-key=TEST-ONLY-KEY",
                        "ctsv.sync.expected-database=ctsv_sync_test",
                        "ctsv.sync.expected-instance=DEV2022",
                        "ctsv.sync.jdbc-url=jdbc:sqlserver://localhost:61300;databaseName=ctsv_sync_test;integratedSecurity=true;encrypt=true;trustServerCertificate=true")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(SyncGroupOrchestrator.class);
                    assertThat(context).hasSingleBean(SyncDedicatedDataSource.class);
                    assertThat(context).hasSingleBean(SyncReconciler.class);
                    assertThat(context).hasSingleBean(SyncReadinessInspector.class);
                    assertThat(context.getBeansOfType(DataSource.class)).hasSize(1);
                    assertThat(context.getBeansOfType(TaskScheduler.class)).isEmpty();
                });

        // Orchestrator-only mode must also enforce read-gate-lock-timeout-ms < socket-timeout-ms.
        new ApplicationContextRunner()
                .withUserConfiguration(OrchestratorOnlyConfig.class)
                .withPropertyValues(
                        "ctsv.sync.enabled=true",
                        "ctsv.sync.base-url=http://127.0.0.1:18081",
                        "ctsv.sync.service-key=TEST-ONLY-KEY",
                        "ctsv.sync.expected-database=ctsv_sync_test",
                        "ctsv.sync.expected-instance=DEV2022",
                        "ctsv.sync.jdbc-url=jdbc:sqlserver://localhost:61300;databaseName=ctsv_sync_test",
                        "ctsv.sync.read-gate-lock-timeout-ms=120000",
                        "ctsv.sync.socket-timeout-ms=120000")
                .run(context -> assertThat(context).hasFailed().getFailure().hasRootCauseMessage(
                        "ctsv.sync.read-gate-lock-timeout-ms must be smaller than ctsv.sync.socket-timeout-ms"));
    }

    @Test
    void startupReconcilerHandlesSourceNotOpenAndProviderUnavailableWhileClosingFirstConnectionFirst() throws Exception {
        var props = new SyncOrchestratorProperties(
                false, "DEV-SIS-SYNC", URI.create("http://127.0.0.1:18081"), "KEY",
                "ctsv_sync_test", "DEV2022", null, 30000, 2, 120000);

        DataSource dsNotOpen = mock(DataSource.class);
        Connection connNotOpen = mock(Connection.class);
        PreparedStatement stmtNotOpen = mock(PreparedStatement.class);
        ResultSet rsNotOpen = mock(ResultSet.class);
        when(dsNotOpen.getConnection()).thenReturn(connNotOpen);
        when(connNotOpen.prepareStatement(anyString())).thenReturn(stmtNotOpen);
        when(stmtNotOpen.executeQuery()).thenReturn(rsNotOpen);
        when(rsNotOpen.next()).thenReturn(false);

        try (var dedicated = SyncDedicatedDataSource.wrapExternal(dsNotOpen);
             var orchestrator = new SyncGroupOrchestrator(
                     dsNotOpen, mock(PlatformTransactionManager.class), dedicated,
                     props, new SyncReconciler(), new SyncReadinessInspector())) {
            var listener = SyncOrchestratorConfiguration.startupReconciler(dsNotOpen, orchestrator);
            assertThatCode(() -> listener.onApplicationEvent(mock(ApplicationReadyEvent.class)))
                    .doesNotThrowAnyException();
            verify(connNotOpen).close();
        }

        DataSource dsFail = mock(DataSource.class);
        Connection connLookup = mock(Connection.class);
        PreparedStatement stmtLookup = mock(PreparedStatement.class);
        ResultSet rsLookup = mock(ResultSet.class);
        when(dsFail.getConnection())
                .thenReturn(connLookup)
                .thenThrow(new SQLException("simulated DB timeout during reconcile"));
        when(connLookup.prepareStatement(anyString())).thenReturn(stmtLookup);
        when(stmtLookup.executeQuery()).thenReturn(rsLookup);
        when(rsLookup.next()).thenReturn(true);
        when(rsLookup.getObject(2)).thenReturn(Boolean.TRUE);
        when(rsLookup.getLong(1)).thenReturn(99L);

        try (var dedicated = SyncDedicatedDataSource.wrapExternal(dsFail);
             var orchestrator = new SyncGroupOrchestrator(
                     dsFail, mock(PlatformTransactionManager.class), dedicated,
                     props, new SyncReconciler(), new SyncReadinessInspector())) {
            var listener = SyncOrchestratorConfiguration.startupReconciler(dsFail, orchestrator);
            assertThatCode(() -> listener.onApplicationEvent(mock(ApplicationReadyEvent.class)))
                    .doesNotThrowAnyException();
            InOrder order = inOrder(dsFail, connLookup);
            order.verify(dsFail).getConnection();
            order.verify(connLookup).close();
            order.verify(dsFail).getConnection();
        }
    }

    // ---- SyncTargetTestDatabase safety guards ----

    @Test
    void refusesToOpenWithoutExplicitSyncOptIn() {
        String previous = System.getProperty("sync.test.enabled");
        try {
            System.clearProperty("sync.test.enabled");
            assertThatThrownBy(SyncTargetTestDatabase::dataSource)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("-Dsync.test.enabled=true");
        } finally {
            if (previous != null) {
                System.setProperty("sync.test.enabled", previous);
            }
        }
    }

    @Test
    void resolvesVerifiedTcpPortAndRejectsInvalidValues() {
        assertThat(SyncTargetTestDatabase.resolvePort("61300", null)).isEqualTo("61300");
        assertThat(SyncTargetTestDatabase.resolvePort(null, "1433")).isEqualTo("1433");
        assertThat(SyncTargetTestDatabase.resolvePort(" ", "61300")).isEqualTo("61300");

        for (String bad : new String[]{null, "", "0", "70000", "abc", "1433;databaseName=ctsv_dev"}) {
            assertThatThrownBy(() -> SyncTargetTestDatabase.resolvePort(bad, null))
                    .isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void targetsDedicatedCtsvSyncTestDatabaseNeverDev() {
        assertThat(SyncTargetTestDatabase.DATABASE_NAME).isEqualTo("ctsv_sync_test");
        assertThat(SyncTargetTestDatabase.DATABASE_NAME).isNotEqualTo("ctsv_dev");
        assertThat(SyncTargetTestDatabase.DATABASE_NAME).isNotEqualTo("sis_dev");
    }
}
