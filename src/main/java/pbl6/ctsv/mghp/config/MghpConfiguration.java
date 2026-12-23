package pbl6.ctsv.mghp.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.mghp.repository.configuration.ConfigurationRepository;
import pbl6.ctsv.mghp.service.authz.MghpActors;
import pbl6.ctsv.mghp.service.evaluation.ReviewSourceAccess;
import pbl6.ctsv.mghp.service.policy.ConfigurationAccess;
import pbl6.ctsv.mghp.service.policy.PolicyCatalogService;
import pbl6.ctsv.mghp.service.policy.PolicyService;
import pbl6.ctsv.mghp.service.round.RoundService;
import pbl6.ctsv.mghp.service.round.RoundTimelineService;
import pbl6.ctsv.shared.files.ManagedFiles;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "ctsv.mghp.configuration.enabled", havingValue = "true")
public class MghpConfiguration {

    @Bean
    public ConfigurationRepository mghpConfigurationRepository(JdbcTemplate jdbc, ObjectMapper json, EntityManager em) {
        return new ConfigurationRepository(jdbc, json, em);
    }

    @Bean
    public ConfigurationAccess mghpConfigurationAccess(PlatformTransactionManager tx, MghpActors access,
            ConfigurationRepository r) {
        return new ConfigurationAccess(tx, access, r);
    }

    @Bean
    public PolicyService mghpPolicyService(ConfigurationRepository r, ObjectMapper json, Clock clock) {
        return new PolicyService(r, json, clock);
    }

    @Bean
    public PolicyCatalogService mghpPolicyCatalog(ConfigurationRepository r, ObjectMapper json, Clock clock) {
        return new PolicyCatalogService(r, json, clock);
    }

    @Bean
    public RoundService mghpRoundService(ConfigurationRepository r, ObjectMapper json, Clock clock,
            ObjectProvider<ManagedFiles> files) {
        return new RoundService(r, json, clock, files.getIfAvailable());
    }

    @Bean
    public RoundTimelineService mghpRoundTimelineService(ConfigurationRepository r, RoundService rounds,
            ObjectProvider<ReviewSourceAccess> sources, ObjectMapper json, Clock clock) {
        return new RoundTimelineService(r, rounds, sources, json, clock);
    }

}
