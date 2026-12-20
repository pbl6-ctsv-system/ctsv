package pbl6.ctsv.drl.roster;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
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
    DrlAssignmentValidator drlAssignmentValidator(DrlReferenceData references) {
        return new DrlAssignmentValidator(references);
    }

    @Bean
    DrlPeopleOptions drlPeopleOptions(DrlReferenceData references, StudentReferenceSource students, JdbcTemplate jdbc) {
        return new DrlPeopleOptions(references, students, jdbc);
    }

    @Bean
    DrlSavedRosterReader drlSavedRosterReader(JdbcTemplate jdbc, PlatformTransactionManager transactions,
                                              DrlRosterAccess access, StudentReferenceSource students, ObjectMapper json) {
        return new DrlSavedRosterReader(jdbc, transactions, access, students, json);
    }

    @Bean
    DrlRosterSelection drlRosterSelection(JdbcTemplate jdbc, StudentReferenceSource students) {
        return new DrlRosterSelection(jdbc, students);
    }

    @Bean
    DrlRosterQueries drlRosterQueries(DrlRosterSelection selectionPolicy, PlatformTransactionManager transactions,
                                      DrlRosterAccess access, StudentReferenceSource students,
                                      DrlPeopleOptions people, DrlRosterWrites writes, DrlReferenceData references) {
        return new DrlRosterQueries(selectionPolicy, transactions, access, students, people, writes, references);
    }

    @Bean
    DrlRosterCommands drlRosterCommands(JdbcTemplate jdbc, PlatformTransactionManager transactions,
                                        DrlRosterAccess access, DrlRosterSelection selectionPolicy, DrlRosterWrites writes,
                                        DrlAssignmentValidator validator, DrlReferenceData references,
                                        ObjectMapper json, DrlSavedRosterReader savedRoster) {
        return new DrlRosterCommands(jdbc, transactions, access, selectionPolicy, writes, validator,
                references, json, savedRoster);
    }
}
