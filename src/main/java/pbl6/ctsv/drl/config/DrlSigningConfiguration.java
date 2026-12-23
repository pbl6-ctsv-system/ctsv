package pbl6.ctsv.drl.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository;
import pbl6.ctsv.drl.repository.signing.DrlSigningLedger;
import pbl6.ctsv.drl.service.signing.DrlReconciliationService;
import pbl6.ctsv.drl.service.signing.DrlSigningPort;
import pbl6.ctsv.drl.service.signing.DrlSigningService;
import pbl6.ctsv.drl.service.signing.StubDrlSigningPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.SigningIdentityPort;
import pbl6.ctsv.shared.documents.ManagedDocuments;
import pbl6.ctsv.shared.files.ManagedFiles;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled", "ctsv.files.enabled", "ctsv.drl.signing.stub.enabled"}, havingValue = "true")
public class DrlSigningConfiguration {
    @Bean DrlSigningPort drlSigningPort() {
        return new StubDrlSigningPort(java.nio.file.Path.of(".local", "drl-stub-evidence"));
    }

    @Bean
    DrlReconciliationService drlReconciliationService(
            JdbcTemplate jdbc, PlatformTransactionManager manager, DrlClassRepository classes,
            DrlDossierRepository dossiers, FoundationAuthzPort authz, ManagedFiles files, DrlSigningPort provider,
            ObjectMapper mapper, org.springframework.core.env.Environment environment) {
        var service = new DrlReconciliationService(
                jdbc, manager, classes, dossiers, authz, files, provider, mapper, Clock.systemUTC());
        // Single-process DEV only. An operator must explicitly identify an interrupted attempt.
        Long stoppedAttempt = environment.getProperty("ctsv.drl.signing.stub.confirmed-stopped-attempt", Long.class);
        if (stoppedAttempt != null) service.resumeAfterConfirmedStop(stoppedAttempt);
        return service;
    }

    @Bean
    DrlSigningService drlSigningService(JdbcTemplate jdbc, PlatformTransactionManager manager, DrlClassRepository classes,
                                        DrlDossierRepository dossiers, DrlSigningLedger ledger, FoundationAuthzPort authz, SigningIdentityPort identities,
                                        ManagedDocuments documents, ManagedFiles files, DrlSigningPort provider,
                                        ObjectMapper mapper) {
        return new DrlSigningService(jdbc, manager, classes, dossiers, ledger, authz, identities, documents, files, provider,
                mapper, Clock.systemUTC());
    }

}
