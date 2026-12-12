package pbl6.ctsv.foundation.sync;

import java.sql.Connection;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Opt-in Spring wiring for the neutral 26-resource SYNC orchestrator ({@code ctsv.sync.enabled=true}).
 * Registers ZERO schedulers and NEVER exposes a second {@code @Bean DataSource}.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "ctsv.sync.enabled", havingValue = "true")
@EnableConfigurationProperties(SyncOrchestratorProperties.class)
public class SyncOrchestratorConfiguration {

    private static final Logger LOG = LoggerFactory.getLogger(SyncOrchestratorConfiguration.class);

    @Bean(destroyMethod = "close")
    SyncDedicatedDataSource syncDedicatedDataSource(SyncOrchestratorProperties props, Environment env) {
        String rawUrl = props.jdbcUrl() != null && !props.jdbcUrl().isBlank()
                ? props.jdbcUrl()
                : env.getProperty("spring.datasource.url");
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new IllegalStateException("ctsv.sync.jdbc-url or spring.datasource.url is required when ctsv.sync.enabled=true");
        }
        String username = env.getProperty("spring.datasource.username");
        String password = env.getProperty("spring.datasource.password");
        return SyncDedicatedDataSource.createOwnedPool(
                rawUrl, username, password, props.maxConcurrentGroups(), props.socketTimeoutMs());
    }

    @Bean
    SyncReconciler syncReconciler() {
        return new SyncReconciler();
    }

    @Bean
    SyncReadinessInspector syncReadinessInspector() {
        return new SyncReadinessInspector();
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
    ApplicationListener<ApplicationReadyEvent> syncStartupReconciler(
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
                    LOG.info("Startup sync reconciliation completed: groups={} ct26={} units={}",
                            summary.groupsInterrupted(), summary.ct26RunsInterrupted(), summary.unitRunsInterrupted());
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
