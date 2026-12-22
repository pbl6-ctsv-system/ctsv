package pbl6.ctsv.mghp.configuration;
import pbl6.ctsv.mghp.authz.MghpActors;
import com.fasterxml.jackson.databind.ObjectMapper;import java.time.Clock;import java.util.*;import org.springframework.context.annotation.*;import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;import org.springframework.jdbc.core.JdbcTemplate;import org.springframework.transaction.PlatformTransactionManager;import pbl6.ctsv.foundation.api.FoundationAccess;
@Configuration(proxyBeanMethods=false) @ConditionalOnProperty(name="ctsv.mghp.configuration.enabled",havingValue="true")
class MghpConfiguration {
 @Bean ConfigurationRepository mghpConfigurationRepository(JdbcTemplate jdbc,ObjectMapper json,jakarta.persistence.EntityManager em){return new ConfigurationRepository(jdbc,json,em);}
 @Bean ConfigurationAccess mghpConfigurationAccess(PlatformTransactionManager tx,MghpActors access,ConfigurationRepository r){return new ConfigurationAccess(tx,access,r);}
 @Bean PolicyService mghpPolicyService(ConfigurationRepository r,ObjectMapper json,Clock clock){return new PolicyService(r,json,clock);}
 @Bean PolicyCatalogService mghpPolicyCatalog(ConfigurationRepository r,ObjectMapper json,Clock clock){return new PolicyCatalogService(r,json,clock);}
 @Bean RoundService mghpRoundService(ConfigurationRepository r,ObjectMapper json,Clock clock,org.springframework.beans.factory.ObjectProvider<pbl6.ctsv.shared.files.ManagedFiles> files){return new RoundService(r,json,clock,files.getIfAvailable());}
 @Bean RoundTimelineService mghpRoundTimelineService(ConfigurationRepository r,RoundService rounds,org.springframework.beans.factory.ObjectProvider<pbl6.ctsv.mghp.application.ReviewSourceAccess> sources,ObjectMapper json,Clock clock){return new RoundTimelineService(r,rounds,sources,json,clock);}

}
