package pbl6.ctsv.shcn.thongbaodot.config;

import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.shared.access.ShcnNoticeAccess;
import pbl6.ctsv.shared.ca.CaDutClient;
import pbl6.ctsv.shared.files.ManagedFiles;
import pbl6.ctsv.shcn.dotsinhhoat.repository.DotRepository;
import pbl6.ctsv.shcn.shared.signing.*;
import pbl6.ctsv.shcn.thongbaodot.signing.*;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "ctsv.shcn.persistence.enabled", havingValue = "true")
public class PhoPhongSigningConfiguration {
    @Bean
    PhoPhongSigningRepository shcnPhoPhongSigningRepository(JdbcTemplate jdbc) {
        return new PhoPhongSigningRepository(jdbc);
    }

    @Bean(name = "shcnPhoPhongSigningExecutor")
    ThreadPoolTaskExecutor shcnPhoPhongSigningExecutor() {
        var e = new ThreadPoolTaskExecutor();
        e.setCorePoolSize(2);
        e.setMaxPoolSize(2);
        e.setQueueCapacity(32);
        e.setThreadNamePrefix("shcn-pp-signing-");
        return e;
    }

    @Bean
    PhoPhongSigningWorker shcnPhoPhongSigningWorker(PlatformTransactionManager tx, AuthAccess auth,
            FoundationAccess identity, pbl6.ctsv.foundation.api.SigningIdentityPort signingIdentity, ShcnNoticeAccess access, DotRepository dots,
            PhoPhongSigningRepository repo, PhanCongSigningGateway ca, ObjectProvider<ManagedFiles> files) {
        return new PhoPhongSigningWorker(tx, auth, identity, signingIdentity, access, dots, repo, ca, files.getIfAvailable(),
                Clock.systemUTC());
    }

    @Bean
    PhoPhongSigningService shcnPhoPhongSigningService(PlatformTransactionManager tx, FoundationAccess identity,
            ShcnNoticeAccess access, DotRepository dots, PhoPhongSigningRepository repo,
            ObjectProvider<ManagedFiles> files, Environment env, ObjectProvider<CaDutClient> ca,
            PhoPhongSigningWorker worker,
            @Qualifier("shcnPhoPhongSigningExecutor") ThreadPoolTaskExecutor executor) {
        return new PhoPhongSigningService(tx, identity, access, dots, repo, files.getIfAvailable(),
                new PhanCongSigningOptions(env), request -> executor.execute(() -> worker.runRequest(request)),
                () -> ca.getIfAvailable() != null);
    }

    @Bean
    @ConditionalOnProperty(name = "ctsv.shcn.signing.enabled", havingValue = "true")
    PhoPhongSigningScheduler shcnPhoPhongSigningScheduler(PhoPhongSigningWorker worker,
            @Qualifier("shcnPhoPhongSigningExecutor") ThreadPoolTaskExecutor executor) {
        return new PhoPhongSigningScheduler(worker,
                request -> executor.execute(() -> worker.runRequest(request)));
    }
}
