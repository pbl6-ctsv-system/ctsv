package pbl6.ctsv.drl.round;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
class DrlRoundConfiguration {
    @Bean
    DrlRoundCreate drlRoundCreate(JdbcTemplate jdbc, PlatformTransactionManager transactions,
                                 FoundationAuthzPort authz, FoundationSyncReadPort sync,
                                 StudentReferenceSource students, AcademicSemesterSource semesters) {
        return new DrlRoundCreate(jdbc, transactions, authz, sync, students, semesters);
    }

    @Bean
    DrlRoundReader drlRoundReader(JdbcTemplate jdbc, PlatformTransactionManager transactions,
                                 FoundationAuthzPort authz, FoundationSyncReadPort sync,
                                 StudentReferenceSource students, ObjectMapper json) {
        return new DrlRoundReader(jdbc, transactions, authz, sync, students, json);
    }

    @Bean
    DrlRoundChanges drlRoundChanges(FoundationAuthzPort authz, JdbcTemplate jdbc,
                                   PlatformTransactionManager transactions, DrlRoundReader reader) {
        return new DrlRoundChanges(authz, jdbc, transactions, reader);
    }
}
