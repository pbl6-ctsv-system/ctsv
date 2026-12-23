package pbl6.ctsv.mghp.config;

import java.nio.file.Path;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import pbl6.ctsv.mghp.service.signing.SigningCertificateMonitor;
import pbl6.ctsv.mghp.service.signing.SigningCertificateService;
import pbl6.ctsv.mghp.service.signing.SigningResultSpool;
import pbl6.ctsv.mghp.service.signing.SigningSupportJournal;
import pbl6.ctsv.mghp.service.signing.SigningSupportMaintenance;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "ctsv.mghp.signing.enabled", havingValue = "true")
public class SigningSupportConfiguration {

    @Bean
    @ConditionalOnProperty(name = "ctsv.mghp.signing.support.monitor.enabled", havingValue = "true",
            matchIfMissing = true)
    public SigningSupportMaintenance signingSupportMaintenance(SigningSupportJournal journal) {
        return new SigningSupportMaintenance(journal);
    }

    @Bean
    @ConditionalOnProperty(name = "ctsv.mghp.signing.support.monitor.enabled", havingValue = "true",
            matchIfMissing = true)
    public SigningCertificateMonitor signingCertificateMonitor(SigningCertificateService certificates) {
        return new SigningCertificateMonitor(certificates);
    }

    @Bean
    public SigningResultSpool signingResultSpool(Environment env, Clock clock) {
        String root = env.getProperty("ctsv.mghp.signing.result-spool-dir",
                Path.of(System.getProperty("user.home"), ".ctsv", "signing-results").toString());
        return new SigningResultSpool(Path.of(root), clock);
    }

}
