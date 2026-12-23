package pbl6.ctsv.drl.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.drl.authz.DrlContextualRoleContributor;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.repository.assignment.DrlAssignmentRepository;
import pbl6.ctsv.drl.repository.signing.DrlSigningLedger;
import pbl6.ctsv.drl.service.assignment.DrlAssignmentCommands;
import pbl6.ctsv.drl.service.assignment.DrlAssignmentDocuments;
import pbl6.ctsv.drl.service.assignment.DrlAssignmentReader;
import pbl6.ctsv.drl.service.roster.DrlAssignmentValidator;
import pbl6.ctsv.drl.service.roster.DrlPeopleOptions;
import pbl6.ctsv.drl.service.round.DrlRoundReader;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.shared.documents.ManagedDocuments;

@Configuration(proxyBeanMethods = false)
@Import(DrlConfiguration.class)
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
public class DrlAssignmentConfiguration {
    @Bean
    DrlAssignmentRepository drlAssignmentRepository(JdbcTemplate jdbc) {
        return new DrlAssignmentRepository(jdbc);
    }

    @Bean
    DrlAssignmentDocuments drlAssignmentDocuments(DrlAssignmentRepository store, DrlSigningLedger ledger,
                                                  ObjectProvider<ManagedDocuments> documents,
                                                  DrlReferenceData references, StaffReferenceSource staff) {
        return new DrlAssignmentDocuments(store, ledger, documents, references, staff);
    }

    @Bean
    DrlAssignmentReader drlAssignmentReader(DrlAssignmentRepository store, PlatformTransactionManager transactions,
                                            FoundationAuthzPort authz, DrlReferenceData references,
                                            StudentReferenceSource students, StaffReferenceSource staff,
                                            DrlPeopleOptions people, ObjectMapper mapper,
                                            DrlAssignmentDocuments documents) {
        return new DrlAssignmentReader(store, transactions, authz, references, students, staff, people, mapper, documents);
    }

    @Bean
    DrlAssignmentCommands drlAssignmentCommands(PlatformTransactionManager transactions,
                                                 FoundationAuthzPort authz, DrlReferenceData references,
                                                 DrlAssignmentRepository store, DrlAssignmentReader reader,
                                                 DrlAssignmentValidator validator, DrlRoundReader rounds,
                                                 DrlContextualRoleContributor roles, DrlAssignmentDocuments documents) {
        return new DrlAssignmentCommands(transactions, authz, references, store, reader, validator,
                rounds, roles, documents);
    }
}
