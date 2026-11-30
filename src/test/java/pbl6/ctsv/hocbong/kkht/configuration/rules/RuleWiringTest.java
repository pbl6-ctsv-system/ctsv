package pbl6.ctsv.hocbong.kkht.configuration.rules;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.api.RulePolicyAccess;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Bean-boundary check only, not a business or SQL test. */
class RuleWiringTest {
    @Test void productionRoundAndRuleConfigurationsExposeOneSharedPolicyBoundary() throws Exception {
        try(var context=new AnnotationConfigApplicationContext()){
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("fixture",Map.of("ctsv.foundation.enabled","true","ctsv.auth.origins[0]","https://ctsv.example.test")));
            context.registerBean(jakarta.persistence.EntityManager.class,()->mock(jakarta.persistence.EntityManager.class));context.registerBean(JdbcTemplate.class,()->mock(JdbcTemplate.class));
            context.registerBean(ObjectMapper.class,()->new ObjectMapper());context.registerBean(PlatformTransactionManager.class,()->mock(PlatformTransactionManager.class));
            context.registerBean(AcademicSemesterSource.class,()->mock(AcademicSemesterSource.class));context.registerBean(ScholarshipScopeSource.class,()->mock(ScholarshipScopeSource.class));
            context.registerBean(FoundationAccess.class,()->mock(FoundationAccess.class));context.registerBean(FoundationRoleAccess.class,()->mock(FoundationRoleAccess.class));
            context.register(RuleConfiguration.class,Class.forName("pbl6.ctsv.hocbong.kkht.round.ScholarshipConfiguration"));context.refresh();
            assertThat(context.getBeansOfType(RulePolicyAccess.class)).hasSize(1);assertThat(context.getBean("scholarshipScopeService")).isNotNull();
        }
    }
}
