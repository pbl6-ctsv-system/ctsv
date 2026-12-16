package pbl6.ctsv.drl.roster;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.drl.authz.DrlContextualRoleContributor;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
public class DrlRosterConfiguration {
    @Bean
    DrlRosterAccess drlRosterAccess(JdbcTemplate jdbc, FoundationAuthzPort authz,
                                    DrlReferenceData references, StudentReferenceSource students) {
        return new DrlRosterAccess(jdbc, authz, references, students);
    }

    @Bean
    DrlRosterWrites drlRosterWrites(JdbcTemplate jdbc, ObjectMapper json) {
        return new DrlRosterWrites(jdbc, json);
    }

    @Bean
    DrlAssignmentValidator drlAssignmentValidator(DrlReferenceData references, StaffReferenceSource staff) {
        return new DrlAssignmentValidator(references, staff);
    }

    @Bean
    DrlRosterQueries drlRosterQueries(JdbcTemplate jdbc, PlatformTransactionManager transactions,
                                      DrlRosterAccess access, StudentReferenceSource students,
                                      DrlReferenceData references, DrlRosterWrites writes) {
        return new DrlRosterQueries(jdbc, transactions, access, students, references, writes);
    }

    @Bean
    DrlRosterCommands drlRosterCommands(JdbcTemplate jdbc, PlatformTransactionManager transactions,
                                        DrlRosterAccess access, DrlRosterQueries queries, DrlRosterWrites writes,
                                        DrlAssignmentValidator validator, ObjectMapper json,
                                        ObjectProvider<DrlContextualRoleContributor> contextualRoles) {
        return new DrlRosterCommands(jdbc, transactions, access, queries, writes, validator, json, contextualRoles);
    }
}
