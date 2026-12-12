package pbl6.ctsv.foundation.sync;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.*;
import javax.sql.DataSource;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;
class FoundationConfigurationTest {
    @Configuration(proxyBeanMethods=false)
    @Import(FoundationSyncConfiguration.class)
    static class Config { @Bean DataSource source(){return mock(DataSource.class);} }
    @Test void explicitInternalConsumerWiresWithoutAnyPublicTriggerOrDatabaseCall(){
        new ApplicationContextRunner().withUserConfiguration(Config.class).withPropertyValues(
                "ctsv.sync.jdbc-url=jdbc:sqlserver://localhost:1;databaseName=ctsv_sync_test",
            "foundation.resources.enabled=true", "foundation.resources.source-system-id=1",
            "foundation.resources.base-url=http://localhost:18081", "foundation.resources.service-key=TEST-ONLY-KEY",
            "foundation.resources.expected-database=ctsv_sync_test", "foundation.resources.expected-instance=DEV2022",
            "foundation.resources.resource=ethnicities").run(context->{
                assertThat(context).hasNotFailed().hasSingleBean(CtSyncService.class)
                        .hasSingleBean(SyncDedicatedDataSource.class).hasSingleBean(DataSource.class);
                assertThat(context.getBean(SyncDedicatedDataSource.class).dataSource())
                        .isNotSameAs(context.getBean(DataSource.class));
                assertThat(context.getBeansOfType(org.springframework.boot.ApplicationRunner.class)).isEmpty();
            });
    }

    @Test void inactiveHistoricalMappingsDoNotCountAgainstTheSourceExportLimit(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)
            throws Exception {
        var mappings = new java.util.HashMap<String, Long>();
        for (long id = 1; id <= 10001; id++) mappings.put(Long.toString(id), id + 1000);
        var approval = new BaselineApproval(1, new DurableSyncStore.ResourceState(null, false, null),
                java.util.UUID.randomUUID(), java.util.Map.of("1", "A"), mappings,
                "operator", "reviewed", java.time.Instant.now());
        var file = dir.resolve("baseline.json");
        approval.write(file);
        assertThat(BaselineApproval.read(file).targetMappings()).isEqualTo(mappings);
    }

    @Test void baselineRequiresAnExplicitReviewFileAndResourceScope() {
        var runner = new ApplicationContextRunner().withUserConfiguration(Config.class).withPropertyValues(
                "ctsv.sync.jdbc-url=jdbc:sqlserver://localhost:1;databaseName=ctsv_sync_test",
                "foundation.resources.enabled=true", "foundation.resources.source-system-id=1",
                "foundation.resources.base-url=http://localhost:18081", "foundation.resources.service-key=TEST-ONLY-KEY",
                "foundation.resources.expected-database=ctsv_sync_test", "foundation.resources.expected-instance=DEV2022",
                "foundation.resources.run-on-startup=true", "foundation.resources.operation=PREVIEW");
        runner.withPropertyValues("foundation.resources.resource=units").run(context ->
                assertThat(context).hasFailed().getFailure().hasRootCauseInstanceOf(IllegalArgumentException.class));
        runner.withPropertyValues("foundation.resources.resource=students", "foundation.resources.review-file=private.json")
                .run(context -> assertThat(context).hasFailed().getFailure()
                        .hasRootCauseInstanceOf(IllegalArgumentException.class));
        runner.withPropertyValues("foundation.resources.resource=units", "foundation.resources.review-file=private.json")
                .run(context -> assertThat(context).hasNotFailed()
                        .hasSingleBean(org.springframework.boot.ApplicationRunner.class));
    }
}
