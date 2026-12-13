package pbl6.ctsv.foundation.sync;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.*;
import org.springframework.transaction.PlatformTransactionManager;
import javax.sql.DataSource;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;
class FoundationConfigurationTest {
    @Configuration(proxyBeanMethods=false)
    @Import(FoundationSyncConfiguration.class)
    static class Config { @Bean DataSource source(){return mock(DataSource.class);} }
    @Configuration(proxyBeanMethods=false)
    @Import({SyncOrchestratorConfiguration.class, FoundationSyncConfiguration.class})
    static class SharedPoolConfig {
        @Bean DataSource source(){return mock(DataSource.class);}
        @Bean PlatformTransactionManager transactionManager(){return mock(PlatformTransactionManager.class);}
    }
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Config.class).withPropertyValues(
                    "ctsv.sync.jdbc-url=jdbc:sqlserver://localhost:1;databaseName=ctsv_sync_test",
                    "foundation.resources.enabled=true", "foundation.resources.source-system-id=1",
                    "foundation.resources.base-url=http://localhost:18081",
                    "foundation.resources.service-key=TEST-ONLY-KEY",
                    "foundation.resources.expected-database=ctsv_sync_test",
                    "foundation.resources.expected-instance=DEV2022");

    @Test void explicitInternalConsumerWiresWithoutAnyPublicTriggerOrDatabaseCall(){
        runner.withPropertyValues("foundation.resources.resource=ethnicities").run(context -> {
            assertThat(context).hasNotFailed().hasSingleBean(CtSyncService.class)
                    .hasSingleBean(SyncDedicatedDataSource.class).hasSingleBean(DataSource.class);
            assertThat(context.getBean(SyncOrchestratorProperties.class).readGateLockTimeoutMs()).isEqualTo(30_000);
            assertThat(context.getBean(SyncDedicatedDataSource.class).dataSource())
                    .isNotSameAs(context.getBean(DataSource.class));
            assertThat(context.getBeansOfType(org.springframework.boot.ApplicationRunner.class)).isEmpty();
        });
    }

    @Test void standaloneRejectsInvalidReadGateTimeout() {
        runner.withPropertyValues("ctsv.sync.read-gate-lock-timeout-ms=99", "foundation.resources.resource=ethnicities")
                .run(context -> assertThat(context).hasFailed().getFailure()
                        .hasRootCauseMessage("ctsv.sync.read-gate-lock-timeout-ms must be between 100 and 300000"));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(ints = {120_000, 180_000})
    void standaloneReadGateMustExpireBeforeTheDedicatedSocket(int timeoutMs) {
        runner.withPropertyValues("foundation.resources.resource=ethnicities",
                        "ctsv.sync.read-gate-lock-timeout-ms=" + timeoutMs)
                .run(context -> assertThat(context).hasFailed().getFailure().hasRootCauseMessage(
                        "ctsv.sync.read-gate-lock-timeout-ms must be smaller than ctsv.sync.socket-timeout-ms"));
    }

    @Test void standaloneAllowsLongerWaitWithAnExplicitlyLargerSocketTimeout() {
        runner.withPropertyValues("foundation.resources.resource=ethnicities",
                        "ctsv.sync.read-gate-lock-timeout-ms=180000", "ctsv.sync.socket-timeout-ms=200000")
                .run(context -> assertThat(context).hasNotFailed().hasSingleBean(DurableSyncStore.class));
    }

    @Test void standaloneFallsBackToSpringDatasourceUrlWhenSyncJdbcUrlIsBlank() {
        runner.withPropertyValues("foundation.resources.resource=ethnicities",
                        "ctsv.sync.jdbc-url=   ",
                        "spring.datasource.url=jdbc:sqlserver://localhost:1;databaseName=ctsv_fallback_test")
                .run(context -> {
                    assertThat(context).hasNotFailed()
                            .hasSingleBean(SyncDedicatedDataSource.class)
                            .hasSingleBean(DurableSyncStore.class);
                    var pool = (com.zaxxer.hikari.HikariDataSource)
                            context.getBean(SyncDedicatedDataSource.class).dataSource();
                    assertThat(pool.getJdbcUrl()).contains("databaseName=ctsv_fallback_test");
                });
    }

    @Test void sharedSyncPoolWithOrchestratorStillEnforcesReadGateTimeoutGuard() {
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

    @Test void inactiveHistoricalMappingsDoNotCountAgainstTheSourceExportLimit(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)
            throws Exception {
        var mappings = new java.util.HashMap<String, Long>();
        for (long id = 1; id <= 10001; id++) mappings.put(Long.toString(id), id + 1000);
        var approval = new BaselineApproval(1, new DurableSyncStore.ResourceState(null, false, null, null),
                java.util.UUID.randomUUID(), java.util.Map.of("1", "A"), mappings,
                "operator", "reviewed", java.time.Instant.now());
        var file = dir.resolve("baseline.json");
        approval.write(file);
        assertThat(BaselineApproval.read(file).targetMappings()).isEqualTo(mappings);
    }

    @Test void baselineRequiresAnExplicitReviewFileAndResourceScope() {
        var preview = runner.withPropertyValues(
                "foundation.resources.run-on-startup=true", "foundation.resources.operation=PREVIEW");
        preview.withPropertyValues("foundation.resources.resource=units").run(context ->
                assertThat(context).hasFailed().getFailure().hasRootCauseInstanceOf(IllegalArgumentException.class));
        preview.withPropertyValues("foundation.resources.resource=students", "foundation.resources.review-file=private.json")
                .run(context -> assertThat(context).hasFailed().getFailure()
                        .hasRootCauseInstanceOf(IllegalArgumentException.class));
        preview.withPropertyValues("foundation.resources.resource=units", "foundation.resources.review-file=private.json")
                .run(context -> assertThat(context).hasNotFailed()
                        .hasSingleBean(org.springframework.boot.ApplicationRunner.class));
    }
}
