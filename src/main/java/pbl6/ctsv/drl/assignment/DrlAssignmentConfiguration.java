package pbl6.ctsv.drl.assignment;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.drl.authz.DrlContextualRoleContributor;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.roster.DrlAssignmentValidator;
import pbl6.ctsv.drl.roster.DrlPeopleOptions;
import pbl6.ctsv.drl.round.DrlRoundReader;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
public class DrlAssignmentConfiguration {
    @Bean
    DrlAssignmentStore drlAssignmentStore(JdbcTemplate jdbc) {
        return new DrlAssignmentStore(jdbc);
    }

    @Bean
    DrlAssignmentReader drlAssignmentReader(DrlAssignmentStore store, PlatformTransactionManager transactions,
                                            FoundationAuthzPort authz, DrlReferenceData references,
                                            StudentReferenceSource students, StaffReferenceSource staff,
                                            DrlPeopleOptions people, ObjectMapper mapper) {
        return new DrlAssignmentReader(store, transactions, authz, references,
                students, new DrlAssignmentSources(references, students, staff), people, mapper);
    }

    @Bean
    DrlAssignmentCommands drlAssignmentCommands(JdbcTemplate jdbc, PlatformTransactionManager transactions,
                                                 FoundationAuthzPort authz, DrlReferenceData references,
                                                 DrlAssignmentStore store, DrlAssignmentReader reader,
                                                 DrlAssignmentValidator validator, DrlRoundReader rounds,
                                                 DrlContextualRoleContributor roles) {
        return new DrlAssignmentCommands(transactions, authz, references, store, reader, validator,
                new DrlAssignmentWrites(jdbc), rounds, roles);
    }
}
