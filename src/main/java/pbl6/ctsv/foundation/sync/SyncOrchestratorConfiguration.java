package pbl6.ctsv.foundation.sync;

import java.net.URI;
import java.nio.file.Path;
import java.sql.Connection;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Unified opt-in Spring wiring for the 27-resource SYNC orchestrator ({@code ctsv.sync.enabled=true})
 * and break-glass single-resource baseline runner ({@code foundation.resources.enabled=true}).
 * Registers ZERO schedulers and NEVER exposes a second {@code @Bean DataSource}.
 */
@Configuration(proxyBeanMethods = false)
public class SyncOrchestratorConfiguration {

    private static final Logger LOG = LoggerFactory.getLogger(SyncOrchestratorConfiguration.class);

    @ConfigurationProperties("foundation.resources")
    public record StandaloneResourceProperties(
            long sourceSystemId,
            URI baseUrl,
            String serviceKey,
            String expectedDatabase,
            String expectedInstance,
            String resource,
            @DefaultValue("false") boolean runOnStartup,
            @DefaultValue("SYNC") Operation operation,
            Path reviewFile) {

        public enum Operation {
            SYNC,
            PREVIEW,
            CONFIRMED
        }

        public StandaloneResourceProperties {
            if (sourceSystemId < 1
                    || baseUrl == null
                    || serviceKey == null
                    || serviceKey.isBlank()
                    || expectedDatabase == null
                    || expectedDatabase.isBlank()
                    || expectedInstance == null
                    || expectedInstance.isBlank()) {
                throw new IllegalArgumentException("Explicit SIS source/credential/target required");
            }
            SyncResourceRegistry.spec(resource);
            if ((operation != Operation.SYNC && (!runOnStartup || !"units".equals(resource) || reviewFile == null))
                    || (operation == Operation.SYNC && reviewFile != null)) {
                throw new IllegalArgumentException("Review requires an explicit units operation and file");
            }
        }

        @Override
        public String toString() {
            return "StandaloneResourceProperties[resource=" + resource
                    + ",sourceSystemId=" + sourceSystemId
                    + ",serviceKey=REDACTED]";
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(name = "ctsv.sync.enabled", havingValue = "true")
    @EnableConfigurationProperties(SyncOrchestratorProperties.class)
    @Import(SyncReadinessInspector.class)
    static class OrchestratorWiring {

        @Bean(destroyMethod = "close")
        SyncDedicatedDataSource syncDedicatedDataSource(SyncOrchestratorProperties props, Environment env) {
            return createDedicatedPool(props, env, props.maxConcurrentGroups());
        }

        @Bean
        SyncReconciler syncReconciler() {
            return new SyncReconciler();
        }

        @Bean(destroyMethod = "close")
        SyncGroupOrchestrator syncGroupOrchestrator(
                DataSource primaryDataSource,
                PlatformTransactionManager transactionManager,
                SyncDedicatedDataSource dedicatedDataSource,
                SyncOrchestratorProperties props,
                SyncReconciler reconciler,
                SyncReadinessInspector inspector) {
            return new SyncGroupOrchestrator(
                    primaryDataSource, transactionManager, dedicatedDataSource, props, reconciler, inspector);
        }

        @Bean
        ApplicationListener<ApplicationReadyEvent> syncStartupReconcilerBean(
                DataSource primaryDataSource,
                SyncGroupOrchestrator orchestrator) {
            return startupReconciler(primaryDataSource, orchestrator);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(name = "foundation.resources.enabled", havingValue = "true")
    @EnableConfigurationProperties({StandaloneResourceProperties.class, SyncOrchestratorProperties.class})
    static class StandaloneWiring {

        @Bean(destroyMethod = "close")
        @ConditionalOnProperty(name = "ctsv.sync.enabled", havingValue = "false", matchIfMissing = true)
        SyncDedicatedDataSource standaloneSyncPool(Environment env, SyncOrchestratorProperties sync) {
            return createDedicatedPool(sync, env, 1);
        }

        @Bean
        DurableSyncStore foundationResourceStore(
                SyncDedicatedDataSource pool,
                StandaloneResourceProperties p,
                SyncOrchestratorProperties sync) {
            return new DurableSyncStore(
                    pool.dataSource(), p.expectedDatabase(), p.expectedInstance(), sync.readGateLockTimeoutMs());
        }

        @Bean(destroyMethod = "close")
        CtHttpClient foundationResourceClient(StandaloneResourceProperties p) {
            var entry = SyncResourceRegistry.entry(p.resource());
            return new CtHttpClient(p.baseUrl(), p.resource(), p.serviceKey(), entry.defaultLimit());
        }

        @Bean
        CtSyncService foundationResourceSyncService(
                DurableSyncStore store,
                CtHttpClient client,
                StandaloneResourceProperties p) {
            var entry = SyncResourceRegistry.entry(p.resource());
            if(SyncResourceRegistry.isTuition(p.resource()))
                return CtSyncService.tuition(store,p.baseUrl(),p.serviceKey(),p.sourceSystemId());
            return new CtSyncService(
                    store, client, new JdbcFoundationTarget(p.resource()),
                    p.sourceSystemId(), entry.defaultLimit(), entry.maxRows());
        }

        @Bean
        @ConditionalOnProperty(name = "foundation.resources.run-on-startup", havingValue = "true")
        ApplicationRunner foundationResourceRunner(CtSyncService service, StandaloneResourceProperties p) {
            return args -> {
                switch (p.operation()) {
                    case SYNC -> service.sync();
                    case PREVIEW -> service.preview().write(p.reviewFile());
                    case CONFIRMED -> service.sync(BaselineApproval.read(p.reviewFile()));
                }
            };
        }
    }

    private static SyncDedicatedDataSource createDedicatedPool(
            SyncOrchestratorProperties props,
            Environment env,
            int maxConcurrentGroups) {
        String rawUrl = props.jdbcUrl() != null && !props.jdbcUrl().isBlank()
                ? props.jdbcUrl()
                : env.getProperty("spring.datasource.url");
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new IllegalStateException(
                    "ctsv.sync.jdbc-url or spring.datasource.url is required when sync is enabled");
        }
        return SyncDedicatedDataSource.createOwnedPool(
                rawUrl,
                env.getProperty("spring.datasource.username"),
                env.getProperty("spring.datasource.password"),
                maxConcurrentGroups,
                props.socketTimeoutMs(),
                env.matchesProfiles("deploy") ? env.getRequiredProperty("CTSV_SQL_TRUST_PASSWORD") : null);
    }

    static ApplicationListener<ApplicationReadyEvent> startupReconciler(
            DataSource primaryDataSource,
            SyncGroupOrchestrator orchestrator) {
        return event -> {
            try {
                long sourceId;
                try (Connection conn = primaryDataSource.getConnection()) {
                    sourceId = orchestrator.resolveActiveAuthoritativeSourceId(conn);
                }
                var summary = orchestrator.reconcileStaleRuns(sourceId, "STARTUP");
                if (summary.anyChanged()) {
                    LOG.info("Startup sync reconciliation completed: groups={} runs={}",
                            summary.groupsInterrupted(), summary.runsInterrupted());
                }
            } catch (SyncErrors.SyncException ex) {
                if ("SYNC_SOURCE_NOT_OPEN".equals(ex.errorCode())) {
                    LOG.info("Startup sync reconciliation skipped: authoritative source is not active yet.");
                } else {
                    LOG.warn("Startup sync reconciliation failed with code={}", ex.errorCode());
                }
            } catch (Exception ex) {
                LOG.warn("Startup sync reconciliation failed ({})", ex.getClass().getSimpleName());
            }
        };
    }
}
