package pbl6.ctsv.drl.config;

import java.time.Clock;
import javax.sql.DataSource;
import org.hibernate.boot.model.naming.PhysicalNamingStrategy;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernatePropertiesCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.authz.DrlContextualRoleContributor;
import pbl6.ctsv.drl.repository.signing.DrlSigningLedger;
import pbl6.ctsv.drl.service.review.DrlRecordReviewService;

@Configuration(proxyBeanMethods = false)
@ImportAutoConfiguration(DrlAuthzBeans.class)
public class DrlConfiguration {
    @Bean
    @ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
    DrlSigningLedger drlSigningLedger(JdbcTemplate jdbc) {
        return new DrlSigningLedger(jdbc);
    }

    @Bean
    @ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
    DrlRecordReviewService drlRecordReviewService(JdbcTemplate jdbc, org.springframework.transaction.PlatformTransactionManager manager,
                                                  org.springframework.beans.factory.ObjectProvider<pbl6.ctsv.shared.files.ManagedFiles> files) {
        return new DrlRecordReviewService(jdbc, manager, files);
    }

    @Bean
    PhysicalNamingStrategy drlNamingStrategy() {
        return new DrlPhysicalNamingStrategy();
    }

    @Bean
    HibernatePropertiesCustomizer drlHibernateDefaults() {
        return properties -> properties.putIfAbsent(
                "hibernate.hbm2ddl.jdbc_metadata_extraction_strategy", "individually");
    }
}

// Registered whenever a DataSource is active; uses its own internal timed JdbcTemplate (no 2nd @Bean JdbcTemplate).
@AutoConfigureAfter(DataSourceAutoConfiguration.class)
@ConditionalOnBean(DataSource.class)
class DrlAuthzBeans {
    @Bean
    DrlContextualRoleContributor drlContextualRoleContributor(DataSource dataSource) {
        return new DrlContextualRoleContributor(dataSource, Clock.systemUTC());
    }
}
