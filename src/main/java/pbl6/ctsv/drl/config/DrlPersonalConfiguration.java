package pbl6.ctsv.drl.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.drl.repository.form.DrlFormRepository;
import pbl6.ctsv.drl.repository.personal.DrlPersonalRepository;
import pbl6.ctsv.drl.service.personal.DrlPersonalService;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
public class DrlPersonalConfiguration {
    @Bean
    DrlPersonalRepository drlPersonalRepository(JdbcTemplate jdbc) { return new DrlPersonalRepository(jdbc); }

    @Bean
    DrlPersonalService drlPersonalService(DrlPersonalRepository repository, DrlFormRepository forms,
                                         PlatformTransactionManager transactions, FoundationAuthzPort authz,
                                         StudentReferenceSource students) {
        return new DrlPersonalService(repository, forms, transactions, authz, students);
    }
}
