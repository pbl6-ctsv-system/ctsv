package pbl6.ctsv.drl.config;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository;
import pbl6.ctsv.drl.repository.review.DrlReviewRepository;
import pbl6.ctsv.drl.service.review.DrlRecordReviewService;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.shared.documents.ManagedDocuments;
import pbl6.ctsv.shared.files.ManagedFiles;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
public class DrlReviewConfiguration {
    @Bean
    DrlReviewRepository drlReviewRepository(JdbcTemplate jdbc) {
        return new DrlReviewRepository(jdbc);
    }

    @Bean
    DrlRecordReviewService drlRecordReviewService(DrlReviewRepository reviews, DrlClassRepository classes,
            DrlDossierRepository dossiers, FoundationAuthzPort authz, StudentReferenceSource students,
            ObjectProvider<ManagedDocuments> documents, ObjectProvider<ManagedFiles> files,
            PlatformTransactionManager manager) {
        return new DrlRecordReviewService(reviews, classes, dossiers, authz, students,
                documents.getIfAvailable(), files.getIfAvailable(), manager);
    }
}
