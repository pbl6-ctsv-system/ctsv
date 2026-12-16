package pbl6.ctsv.drl.form;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
class DrlFormConfiguration {
    @Bean
    DrlFormReader drlFormReader(JdbcTemplate jdbc) {
        return new DrlFormReader(jdbc);
    }

    @Bean
    DrlFormService drlFormService(FoundationAuthzPort access, JdbcTemplate jdbc,
                                  PlatformTransactionManager transactions, DrlFormReader reader) {
        return new DrlFormService(access, jdbc, transactions, reader);
    }
}
