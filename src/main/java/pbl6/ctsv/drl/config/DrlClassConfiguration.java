package pbl6.ctsv.drl.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.form.DrlFormRepository;
import pbl6.ctsv.drl.service.classroom.DrlClassService;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
public class DrlClassConfiguration {
    @Bean
    DrlClassRepository drlClassRepository(JdbcTemplate jdbc) {
        return new DrlClassRepository(jdbc);
    }

    @Bean
    DrlClassService drlClassService(DrlClassRepository store, DrlFormRepository forms, PlatformTransactionManager tx,
                                  FoundationAuthzPort authz, StudentReferenceSource students, StaffReferenceSource staff) {
        return new DrlClassService(store, forms, tx, authz, students, staff);
    }
}
