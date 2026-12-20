package pbl6.ctsv.drl.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.drl.repository.form.DrlFormRepository;
import pbl6.ctsv.drl.service.form.DrlFormService;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
public class DrlFormConfiguration {
    @Bean
    DrlFormRepository drlFormRepository(JdbcTemplate jdbc) {
        return new DrlFormRepository(jdbc);
    }

    @Bean
    DrlFormService drlFormService(FoundationAuthzPort access, DrlFormRepository forms,
                                  PlatformTransactionManager transactions) {
        return new DrlFormService(access, forms, transactions);
    }
}
