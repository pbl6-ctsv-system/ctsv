package pbl6.ctsv.shcn.baocaokhoa.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import pbl6.ctsv.shcn.shared.access.ShcnRecommendationAccess;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shared.files.ManagedFiles;
import pbl6.ctsv.shcn.baocaokhoa.pdf.BaoCaoKhoaPdfGenerator;
import pbl6.ctsv.shcn.baocaokhoa.repository.BaoCaoKhoaRepository;
import pbl6.ctsv.shcn.baocaokhoa.signing.*;
import pbl6.ctsv.shcn.baocaokhoa.validation.BaoCaoKhoaSigningRequests;
import pbl6.ctsv.shcn.dotsinhhoat.validation.DotRequests;
import pbl6.ctsv.shcn.phathanh.repository.ShcnNotificationWriter;
import pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort;
import pbl6.ctsv.shcn.shared.signing.*;
import pbl6.ctsv.shcn.xemlich.repository.XemLichRepository;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "ctsv.shcn.persistence.enabled", havingValue = "true")
public class BaoCaoKhoaSigningConfiguration {
    @Bean
    BaoCaoKhoaSigningRepository shcnBaoCaoKhoaSigningRepository(JdbcTemplate jdbc,
            ShcnRecommendationAccess recommendations,
            pbl6.ctsv.shcn.shared.access.ShcnFacultyAccess facultyAccess) {
        return new BaoCaoKhoaSigningRepository(jdbc, recommendations, facultyAccess);
    }

    @Bean
    BaoCaoKhoaSigningAccess shcnBaoCaoKhoaSigningAccess(ShcnParticipantRolePort roles,
            XemLichRepository participants, BaoCaoKhoaRepository reports, BaoCaoKhoaSigningRepository repo) {
        return new BaoCaoKhoaSigningAccess(roles, participants, reports, repo);
    }

    @Bean
    BaoCaoKhoaSigningRequests shcnBaoCaoKhoaSigningRequests(DotRequests requests) {
        return new BaoCaoKhoaSigningRequests(requests);
    }

    @Bean
    BaoCaoKhoaPdfGenerator shcnBaoCaoKhoaPdfGenerator() {
        return new BaoCaoKhoaPdfGenerator();
    }

    @Bean
    ShcnBaoCaoKhoaFileReadPolicy shcnBaoCaoKhoaFileReadPolicy(BaoCaoKhoaSigningRepository repo,
            BaoCaoKhoaRepository reports, XemLichRepository participants) {
        return new ShcnBaoCaoKhoaFileReadPolicy(repo, reports, participants);
    }

    @Bean(name = "shcnBaoCaoKhoaSigningExecutor")
    ThreadPoolTaskExecutor shcnBaoCaoKhoaSigningExecutor() {
        var e = new ThreadPoolTaskExecutor();
        e.setCorePoolSize(2);
        e.setMaxPoolSize(2);
        e.setQueueCapacity(32);
        e.setThreadNamePrefix("shcn-bck-signing-");
        return e;
    }

    @Bean
    BaoCaoKhoaSigningWorker shcnBaoCaoKhoaSigningWorker(PlatformTransactionManager tx, AuthAccess auth,
            FoundationAccess identities, pbl6.ctsv.foundation.api.SigningIdentityPort signingIdentity, BaoCaoKhoaSigningAccess access, BaoCaoKhoaRepository reports,
            XemLichRepository participants, BaoCaoKhoaSigningRepository repo, PhanCongSigningGateway ca,
            ObjectProvider<ManagedFiles> files, ShcnNotificationWriter notifications) {
        return new BaoCaoKhoaSigningWorker(tx, auth, identities, signingIdentity, access, reports, participants, repo, ca,
                files.getIfAvailable(), notifications, Clock.systemUTC());
    }

    @Bean
    BaoCaoKhoaSigningService shcnBaoCaoKhoaSigningService(PlatformTransactionManager tx,
            FoundationAccess identities, BaoCaoKhoaSigningAccess access, BaoCaoKhoaRepository reports,
            XemLichRepository participants, BaoCaoKhoaSigningRepository repo, BaoCaoKhoaPdfGenerator pdf,
            ObjectProvider<ManagedFiles> files, Environment env, PhanCongSigningGateway ca,
            BaoCaoKhoaSigningWorker worker,
            @Qualifier("shcnBaoCaoKhoaSigningExecutor") ThreadPoolTaskExecutor executor, ObjectMapper json) {
        return new BaoCaoKhoaSigningService(tx, identities, access, reports, participants, repo, pdf,
                files.getIfAvailable(), ca, new PhanCongSigningOptions(env),
                r -> executor.execute(() -> worker.runRequest(r)), json, Clock.systemUTC());
    }

    @Bean
    @ConditionalOnProperty(name = "ctsv.shcn.signing.enabled", havingValue = "true")
    BaoCaoKhoaSigningScheduler shcnBaoCaoKhoaSigningScheduler(BaoCaoKhoaSigningWorker worker,
            @Qualifier("shcnBaoCaoKhoaSigningExecutor") ThreadPoolTaskExecutor executor) {
        return new BaoCaoKhoaSigningScheduler(worker, r -> executor.execute(() -> worker.runRequest(r)));
    }
}
