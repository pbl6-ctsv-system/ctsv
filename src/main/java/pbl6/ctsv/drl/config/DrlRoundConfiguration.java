package pbl6.ctsv.drl.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.drl.repository.round.DrlRoundRepository;
import pbl6.ctsv.drl.repository.round.DrlRoundWrites;
import pbl6.ctsv.drl.service.round.DrlRoundChanges;
import pbl6.ctsv.drl.service.round.DrlRoundCreate;
import pbl6.ctsv.drl.service.round.DrlRoundReader;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
public class DrlRoundConfiguration {
    @Bean
    DrlRoundRepository drlRoundRepository(JdbcTemplate jdbc) {
        return new DrlRoundRepository(jdbc);
    }

    @Bean
    DrlRoundWrites drlRoundWrites(JdbcTemplate jdbc) {
        return new DrlRoundWrites(jdbc);
    }

    @Bean
    DrlRoundCreate drlRoundCreate(DrlRoundWrites writes, DrlRoundRepository repository,
                                 PlatformTransactionManager transactions, FoundationAuthzPort authz,
                                 FoundationSyncReadPort sync, StudentReferenceSource students,
                                 AcademicSemesterSource semesters) {
        return new DrlRoundCreate(writes, repository, transactions, authz, sync, students, semesters);
    }

    @Bean
    DrlRoundReader drlRoundReader(DrlRoundRepository repository, PlatformTransactionManager transactions,
                                 FoundationAuthzPort authz, FoundationSyncReadPort sync,
                                 StudentReferenceSource students, ObjectMapper json) {
        return new DrlRoundReader(repository, transactions, authz, sync, students, json);
    }

    @Bean
    DrlRoundChanges drlRoundChanges(FoundationAuthzPort authz, DrlRoundWrites writes, DrlRoundRepository repository,
                                   PlatformTransactionManager transactions, DrlRoundReader reader) {
        return new DrlRoundChanges(authz, writes, transactions, reader, repository);
    }
}
