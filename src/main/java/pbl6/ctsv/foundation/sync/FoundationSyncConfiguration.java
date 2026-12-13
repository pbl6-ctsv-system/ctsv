package pbl6.ctsv.foundation.sync;
import org.springframework.core.env.Environment;
import org.springframework.context.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.ApplicationRunner;

/** One explicit internal resource operation. Scheduling/capacity orchestration does not create a public API. */
@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="foundation.resources.enabled",havingValue="true")
@EnableConfigurationProperties({FoundationSyncProperties.class, SyncOrchestratorProperties.class})
public class FoundationSyncConfiguration {
    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(name = "ctsv.sync.enabled", havingValue = "false", matchIfMissing = true)
    SyncDedicatedDataSource standaloneSyncPool(Environment env, SyncOrchestratorProperties sync) {
        String rawUrl = sync.jdbcUrl() != null && !sync.jdbcUrl().isBlank()
                ? sync.jdbcUrl()
                : env.getProperty("spring.datasource.url");
        return SyncDedicatedDataSource.createOwnedPool(
                rawUrl,
                env.getProperty("spring.datasource.username"), env.getProperty("spring.datasource.password"),
                1, sync.socketTimeoutMs());
    }

    @Bean
    DurableSyncStore foundationResourceStore(
            SyncDedicatedDataSource pool, FoundationSyncProperties p, SyncOrchestratorProperties sync) {
        if (sync.readGateLockTimeoutMs() >= sync.socketTimeoutMs()) {
            throw new IllegalArgumentException(
                    "ctsv.sync.read-gate-lock-timeout-ms must be smaller than ctsv.sync.socket-timeout-ms");
        }
        return new DurableSyncStore(pool.dataSource(), p.expectedDatabase(), p.expectedInstance(),
                sync.readGateLockTimeoutMs());
    }

    @Bean(destroyMethod="close")
    CtHttpClient foundationResourceClient(FoundationSyncProperties p) {
        var entry = SyncResourceRegistry.entry(p.resource());
        return new CtHttpClient(p.baseUrl(), p.resource(), p.serviceKey(), entry.defaultLimit());
    }

    @Bean
    CtSyncService foundationResourceSyncService(DurableSyncStore store, CtHttpClient client, FoundationSyncProperties p) {
        var entry = SyncResourceRegistry.entry(p.resource());
        return new CtSyncService(store, client, new JdbcFoundationTarget(p.resource()),
                p.sourceSystemId(), entry.defaultLimit(), entry.maxRows());
    }

    @Bean @ConditionalOnProperty(name="foundation.resources.run-on-startup",havingValue="true")
    ApplicationRunner foundationResourceRunner(CtSyncService service, FoundationSyncProperties p) {
        return args -> {
            switch (p.operation()) {
                case SYNC -> service.sync();
                case PREVIEW -> service.preview().write(p.reviewFile());
                case CONFIRMED -> service.sync(BaselineApproval.read(p.reviewFile()));
            }
        };
    }
}
