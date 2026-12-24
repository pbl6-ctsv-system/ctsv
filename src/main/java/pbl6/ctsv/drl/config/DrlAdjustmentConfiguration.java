package pbl6.ctsv.drl.config;

import jakarta.servlet.MultipartConfigElement;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.drl.repository.adjustment.DrlAdjustmentRepository;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.form.DrlFormRepository;
import pbl6.ctsv.drl.repository.review.DrlReviewRepository;
import pbl6.ctsv.drl.service.adjustment.DrlAdjustmentService;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.shared.files.ManagedFiles;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
public class DrlAdjustmentConfiguration {
    @Bean
    // The servlet has one multipart limit. SHCN supplies the same limits when enabled.
    @ConditionalOnProperty(name = "ctsv.shcn.persistence.enabled", havingValue = "false", matchIfMissing = true)
    @ConditionalOnMissingBean(MultipartConfigElement.class)
    MultipartConfigElement drlAdjustmentMultipartLimits() {
        return new MultipartConfigElement("", 10_000_000, 11_048_576, 0);
    }

    @Bean
    DrlAdjustmentRepository drlAdjustmentRepository(JdbcTemplate jdbc) {
        return new DrlAdjustmentRepository(jdbc);
    }

    @Bean
    DrlAdjustmentService drlAdjustmentService(DrlAdjustmentRepository store, DrlReviewRepository reviews,
            DrlClassRepository classes, DrlFormRepository forms, FoundationAuthzPort authz,
            StudentReferenceSource students, ObjectProvider<ManagedFiles> files, PlatformTransactionManager manager) {
        return new DrlAdjustmentService(store, reviews, classes, forms, authz, students, files.getIfAvailable(), manager);
    }
}
