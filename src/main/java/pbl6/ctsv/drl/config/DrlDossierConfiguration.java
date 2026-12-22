package pbl6.ctsv.drl.config;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository;
import pbl6.ctsv.drl.repository.form.DrlFormRepository;
import pbl6.ctsv.drl.service.dossier.DrlDossierFilePolicy;
import pbl6.ctsv.drl.service.dossier.DrlDossierService;
import pbl6.ctsv.drl.service.dossier.pdf.DrlDossierPdfRenderer;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.shared.documents.ManagedDocuments;
import pbl6.ctsv.shared.files.ManagedFiles;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
public class DrlDossierConfiguration {
    @Bean
    DrlDossierRepository drlDossierRepository(JdbcTemplate jdbc) {
        return new DrlDossierRepository(jdbc);
    }

    @Bean
    DrlDossierService drlDossierService(DrlClassRepository classes, DrlDossierRepository store, DrlFormRepository forms,
                                      PlatformTransactionManager manager, FoundationAuthzPort authz,
                                      StudentReferenceSource students, StaffReferenceSource staff, DrlReferenceData sources,
                                      ObjectProvider<ManagedFiles> files, ObjectProvider<ManagedDocuments> documents) {
        return new DrlDossierService(classes, store, forms, manager, authz, students, staff, sources, files, documents,
                new DrlDossierPdfRenderer());
    }

    @Bean
    @ConditionalOnProperty(name = "ctsv.files.enabled", havingValue = "true")
    DrlDossierFilePolicy drlDossierFilePolicy(DrlClassRepository classes, DrlDossierRepository store,
                                            ManagedDocuments documents, FoundationAuthzPort authz, StaffReferenceSource staff) {
        return new DrlDossierFilePolicy(classes, store, documents, authz, staff);
    }
}
