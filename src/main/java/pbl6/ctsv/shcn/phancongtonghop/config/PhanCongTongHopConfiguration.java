package pbl6.ctsv.shcn.phancongtonghop.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.bind.*;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.beans.factory.annotation.Qualifier;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shared.ca.CaDutClient;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningGateway;
import org.springframework.web.cors.*;
import org.springframework.web.filter.CorsFilter;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shared.files.*;
import pbl6.ctsv.shcn.phancongkhoa.config.PhanCongKhoaSettings;
import pbl6.ctsv.shcn.phancongtonghop.pdf.PhanCongTongHopPdfGenerator;
import pbl6.ctsv.shcn.phancongtonghop.reference.*;
import pbl6.ctsv.shcn.phancongtonghop.repository.PhanCongTongHopRepository;
import pbl6.ctsv.shcn.phancongtonghop.service.*;
import pbl6.ctsv.shcn.phancongtonghop.signing.*;
import pbl6.ctsv.shcn.phancongtonghop.validation.PhanCongTongHopRequests;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningOptions;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "ctsv.shcn.persistence.enabled", havingValue = "true")
public class PhanCongTongHopConfiguration {
    @Bean
    PhanCongTongHopRequests shcnTongHopRequests(ObjectMapper json) {
        return new PhanCongTongHopRequests(json);
    }

    @Bean
    PhanCongTongHopReferencePort shcnTongHopReference(JdbcTemplate jdbc, PhanCongKhoaSettings settings,
            pbl6.ctsv.foundation.api.FoundationAuthzPort authz) {
        return new JdbcPhanCongTongHopReference(jdbc, settings, authz);
    }

    @Bean
    PhanCongTongHopPdfGenerator shcnTongHopPdf() {
        return new PhanCongTongHopPdfGenerator();
    }

    @Bean
    PhanCongTongHopService shcnTongHopService(PlatformTransactionManager manager, FoundationAccess identity,
            PhanCongTongHopReferencePort ref, PhanCongTongHopRepository repo,
            ObjectProvider<ManagedFiles> files, PhanCongTongHopPdfGenerator pdf, ObjectMapper json) {
        return new PhanCongTongHopService(manager, identity, ref, repo, files.getIfAvailable(), pdf,
                Clock.systemUTC(), json);
    }

    @Bean
    TongHopSigningInitRepository shcnTongHopSigningInit(JdbcTemplate jdbc) {
        return new TongHopSigningInitRepository(jdbc);
    }

    @Bean
    PhanCongTongHopApprovalService shcnTongHopApproval(PhanCongTongHopService service,
            PhanCongTongHopRepository repo, TongHopSigningInitRepository signing, Environment env,
            ObjectProvider<ManagedFiles> files) {
        return new PhanCongTongHopApprovalService(service, repo, signing, new PhanCongSigningOptions(env),
                files.getIfAvailable(), Clock.systemUTC());
    }

    @Bean
    FileReadPolicy shcnTongHopFiles(PhanCongTongHopReferencePort ref, PhanCongTongHopRepository repo) {
        return new ShcnTongHopFileReadPolicy(ref, repo);
    }

    @Bean
    BghSigningRepository shcnBghSigningRepository(JdbcTemplate jdbc) {
        return new BghSigningRepository(jdbc);
    }

    @Bean
    PhanCongSigningGateway shcnBghSigningGateway(ObjectProvider<CaDutClient> clients) {
        return PhanCongSigningGateway.fromProvider(clients);
    }

    @Bean(name = "shcnBghSigningExecutor")
    ThreadPoolTaskExecutor shcnBghSigningExecutor() {
        var executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(32);
        executor.setThreadNamePrefix("shcn-bgh-signing-");
        return executor;
    }

    @Bean
    BghSigningWorker shcnBghSigningWorker(PlatformTransactionManager manager, AuthAccess auth,
            FoundationAccess identity, pbl6.ctsv.foundation.api.SigningIdentityPort signingIdentity, PhanCongTongHopReferencePort ref, PhanCongTongHopRepository roots,
            BghSigningRepository signing, PhanCongSigningGateway gateway, ObjectProvider<ManagedFiles> files) {
        return new BghSigningWorker(manager, auth, identity, signingIdentity, ref, roots, signing, gateway,
                files.getIfAvailable(), Clock.systemUTC());
    }

    @Bean
    BghSigningService shcnBghSigningService(PhanCongTongHopService service, PhanCongTongHopRepository roots,
            BghSigningRepository signing, PhanCongTongHopReferencePort ref, Environment env,
            ObjectProvider<ManagedFiles> files, ObjectProvider<CaDutClient> clients, BghSigningWorker worker,
            @Qualifier("shcnBghSigningExecutor") ThreadPoolTaskExecutor executor) {
        return new BghSigningService(service, roots, signing, ref, new PhanCongSigningOptions(env),
                files.getIfAvailable(), request -> executor.execute(() -> worker.runRequest(request)),
                () -> clients.getIfAvailable() != null);
    }

    @Bean
    @ConditionalOnProperty(name = "ctsv.shcn.signing.enabled", havingValue = "true")
    BghSigningScheduler shcnBghSigningScheduler(BghSigningWorker worker,
            @Qualifier("shcnBghSigningExecutor") ThreadPoolTaskExecutor executor) {
        return new BghSigningScheduler(worker, request -> executor.execute(() -> worker.runRequest(request)));
    }

    @Bean
    FilterRegistrationBean<CorsFilter> shcnTongHopCors(Environment env) {
        var policy = new CorsConfiguration();
        policy.setAllowedOrigins(
                Binder.get(env).bind("ctsv.auth.origins", Bindable.listOf(String.class)).orElse(List.of()));
        policy.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        policy.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        policy.setExposedHeaders(List.of("Location", "ETag"));
        policy.setAllowCredentials(true);
        policy.setMaxAge(600L);
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/shcn/phan-cong-tong-hop/**", policy);
        var bean = new FilterRegistrationBean<>(new CorsFilter(source));
        bean.addUrlPatterns("/api/shcn/phan-cong-tong-hop/*");
        return bean;
    }
}
