package pbl6.ctsv.drl.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.drl.authz.DrlContextualRoleContributor;
import pbl6.ctsv.drl.repository.publication.DrlPublicationRepository;
import pbl6.ctsv.drl.repository.review.DrlReviewRepository;
import pbl6.ctsv.drl.service.publication.DrlPublicationService;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
public class DrlPublicationConfiguration {
    @Bean
    DrlPublicationRepository drlPublicationRepository(JdbcTemplate jdbc) {
        return new DrlPublicationRepository(jdbc);
    }

    @Bean
    DrlPublicationService drlPublicationService(DrlPublicationRepository store, DrlReviewRepository reviews,
            FoundationAuthzPort authz, StudentReferenceSource students, PlatformTransactionManager manager,
            DrlContextualRoleContributor roles) {
        return new DrlPublicationService(store, reviews, authz, students, manager, roles);
    }
}
