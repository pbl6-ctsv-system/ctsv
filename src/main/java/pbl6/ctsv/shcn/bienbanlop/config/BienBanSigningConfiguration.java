package pbl6.ctsv.shcn.bienbanlop.config;

import com.fasterxml.jackson.databind.ObjectMapper;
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
import pbl6.ctsv.shared.files.ManagedFiles;
import pbl6.ctsv.shcn.bienbanlop.pdf.BienBanLopPdfGenerator;
import pbl6.ctsv.shcn.bienbanlop.repository.BienBanLopRepository;
import pbl6.ctsv.shcn.bienbanlop.signing.*;
import pbl6.ctsv.shcn.bienbanlop.validation.*;
import pbl6.ctsv.shcn.dotsinhhoat.repository.MauRepository;
import pbl6.ctsv.shcn.phathanh.repository.ShcnNotificationWriter;
import pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort;
import pbl6.ctsv.shcn.shared.signing.*;
import pbl6.ctsv.shcn.xemlich.repository.XemLichRepository;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "ctsv.shcn.persistence.enabled", havingValue = "true")
public class BienBanSigningConfiguration {
    @Bean
    BienBanSigningRepository shcnBienBanSigningRepository(JdbcTemplate jdbc) {
        return new BienBanSigningRepository(jdbc);
    }

    @Bean
    BienBanSigningAccess shcnBienBanSigningAccess(ShcnParticipantRolePort roles,
            XemLichRepository participants) {
        return new BienBanSigningAccess(roles, participants);
    }

    @Bean
    BienBanSigningRequests shcnBienBanSigningRequests(
            pbl6.ctsv.shcn.dotsinhhoat.validation.DotRequests requests) {
        return new BienBanSigningRequests(requests);
    }

    @Bean
    BienBanLopPdfGenerator shcnBienBanLopPdfGenerator() {
        return new BienBanLopPdfGenerator();
    }

    @Bean
    ShcnBienBanFileReadPolicy shcnBienBanFileReadPolicy(BienBanSigningRepository repo,
            BienBanLopRepository minutes, XemLichRepository participants, BienBanSigningAccess access) {
        return new ShcnBienBanFileReadPolicy(repo, minutes, participants, access);
    }

    @Bean(name = "shcnBienBanSigningExecutor")
    ThreadPoolTaskExecutor shcnBienBanSigningExecutor() {
        var e = new ThreadPoolTaskExecutor();
        e.setCorePoolSize(2);
        e.setMaxPoolSize(2);
        e.setQueueCapacity(32);
        e.setThreadNamePrefix("shcn-bb-signing-");
        return e;
    }

    @Bean
    BienBanSigningWorker shcnBienBanSigningWorker(PlatformTransactionManager tx, AuthAccess auth,
            FoundationAccess identities, pbl6.ctsv.foundation.api.SigningIdentityPort signingIdentity, BienBanSigningAccess access, BienBanLopRepository minutes,
            XemLichRepository participants, BienBanSigningRepository repo, PhanCongSigningGateway ca,
            ObjectProvider<ManagedFiles> files, ShcnNotificationWriter notifications) {
        return new BienBanSigningWorker(tx, auth, identities, signingIdentity, access, minutes, participants, repo, ca,
                files.getIfAvailable(), notifications, Clock.systemUTC());
    }

    @Bean
    BienBanSigningService shcnBienBanSigningService(PlatformTransactionManager tx, FoundationAccess identities,
            BienBanSigningAccess access, BienBanLopRepository minutes, XemLichRepository participants,
            MauRepository templates, BienBanSigningRepository repo, BienBanLopValidator validator,
            BienBanLopPdfGenerator pdf, ObjectProvider<ManagedFiles> files, Environment env,
            BienBanSigningWorker worker,
            @Qualifier("shcnBienBanSigningExecutor") ThreadPoolTaskExecutor executor, ObjectMapper json) {
        return new BienBanSigningService(tx, identities, access, minutes, participants, templates, repo,
                validator, pdf, files.getIfAvailable(), new PhanCongSigningOptions(env),
                r -> executor.execute(() -> worker.runRequest(r)), json, Clock.systemUTC());
    }

    @Bean
    @ConditionalOnProperty(name = "ctsv.shcn.signing.enabled", havingValue = "true")
    BienBanSigningScheduler shcnBienBanSigningScheduler(BienBanSigningWorker worker,
            @Qualifier("shcnBienBanSigningExecutor") ThreadPoolTaskExecutor executor) {
        return new BienBanSigningScheduler(worker, r -> executor.execute(() -> worker.runRequest(r)));
    }
}
