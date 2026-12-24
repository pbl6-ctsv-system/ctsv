package pbl6.ctsv.drl.config;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository;
import pbl6.ctsv.drl.repository.form.DrlFormRepository;
import pbl6.ctsv.drl.repository.results.DrlResultRepository;
import pbl6.ctsv.drl.service.results.DrlProgressService;
import pbl6.ctsv.drl.service.results.DrlResultService;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.shared.documents.ManagedDocuments;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
public class DrlResultConfiguration {
    @Bean
    DrlResultRepository drlResultRepository(JdbcTemplate jdbc) {
        return new DrlResultRepository(jdbc);
    }

    @Bean
    DrlResultService drlResultService(DrlResultRepository store, DrlClassRepository classes,
            DrlDossierRepository dossiers, DrlFormRepository forms, FoundationAuthzPort authz,
            StudentReferenceSource students, PlatformTransactionManager manager) {
        return new DrlResultService(store, classes, dossiers, forms, authz, students, manager);
    }

    @Bean
    DrlProgressService drlProgressService(DrlResultRepository store, DrlResultService results,
            StudentReferenceSource students, ObjectProvider<ManagedDocuments> documents, PlatformTransactionManager manager) {
        return new DrlProgressService(store, results, students, documents.getIfAvailable(), manager);
    }
}
