package pbl6.ctsv.drl.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.drl.service.signing.DrlFacultyDossierService;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
public class DrlFacultyDossierConfiguration {
    @Bean
    DrlFacultyDossierService drlFacultyDossierService(JdbcTemplate jdbc, PlatformTransactionManager manager,
                                                     FoundationAuthzPort authz) {
        return new DrlFacultyDossierService(jdbc, manager, authz);
    }
}
