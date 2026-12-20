package pbl6.ctsv.drl.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.repository.roster.DrlRosterReadRepository;
import pbl6.ctsv.drl.repository.roster.DrlRosterWrites;
import pbl6.ctsv.drl.service.roster.DrlAssignmentValidator;
import pbl6.ctsv.drl.service.roster.DrlPeopleOptions;
import pbl6.ctsv.drl.service.roster.DrlRosterAccess;
import pbl6.ctsv.drl.service.roster.DrlRosterCommands;
import pbl6.ctsv.drl.service.roster.DrlRosterQueries;
import pbl6.ctsv.drl.service.roster.DrlRosterSelection;
import pbl6.ctsv.drl.service.roster.DrlSavedRosterReader;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
public class DrlRosterConfiguration {
    @Bean
    DrlRosterReadRepository drlRosterReadRepository(JdbcTemplate jdbc) {
        return new DrlRosterReadRepository(jdbc);
    }

    @Bean
    DrlRosterAccess drlRosterAccess(DrlRosterReadRepository reads, FoundationAuthzPort authz,
                                    DrlReferenceData references, StudentReferenceSource students) {
        return new DrlRosterAccess(reads, authz, references, students);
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
    DrlPeopleOptions drlPeopleOptions(DrlReferenceData references, StudentReferenceSource students,
                                      DrlRosterReadRepository reads) {
        return new DrlPeopleOptions(references, students, reads);
    }

    @Bean
    DrlSavedRosterReader drlSavedRosterReader(DrlRosterReadRepository reads, PlatformTransactionManager transactions,
                                              DrlRosterAccess access, StudentReferenceSource students) {
        return new DrlSavedRosterReader(reads, transactions, access, students);
    }

    @Bean
    DrlRosterSelection drlRosterSelection(DrlRosterReadRepository reads, StudentReferenceSource students) {
        return new DrlRosterSelection(reads, students);
    }

    @Bean
    DrlRosterQueries drlRosterQueries(DrlRosterSelection selectionPolicy, PlatformTransactionManager transactions,
                                      DrlRosterAccess access, StudentReferenceSource students,
                                      DrlPeopleOptions people, DrlRosterReadRepository reads,
                                      DrlReferenceData references) {
        return new DrlRosterQueries(selectionPolicy, transactions, access, students, people, reads, references);
    }

    @Bean
    DrlRosterCommands drlRosterCommands(DrlRosterReadRepository reads, PlatformTransactionManager transactions,
                                        DrlRosterAccess access, DrlRosterSelection selectionPolicy, DrlRosterWrites writes,
                                        DrlAssignmentValidator validator, DrlReferenceData references,
                                        ObjectMapper json) {
        return new DrlRosterCommands(reads, transactions, access, selectionPolicy, writes, validator,
                references, json);
    }
}
