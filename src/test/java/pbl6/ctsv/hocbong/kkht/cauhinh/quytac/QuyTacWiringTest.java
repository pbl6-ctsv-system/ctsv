package pbl6.ctsv.hocbong.kkht.cauhinh.quytac;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.config.QuyTacConfiguration;
import pbl6.ctsv.hocbong.kkht.dotxet.config.DotXetConfiguration;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.foundation.api.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Bean-boundary check only, not a business or SQL test. */
class QuyTacWiringTest {
    @Test void productionRoundAndRuleConfigurationsExposeOneSharedPolicyBoundary() throws Exception {
        try(var context=new AnnotationConfigApplicationContext()){
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("fixture",Map.of("ctsv.foundation.enabled","true","ctsv.auth.origins[0]","https://ctsv.example.test")));
            context.registerBean(jakarta.persistence.EntityManager.class,()->mock(jakarta.persistence.EntityManager.class));context.registerBean(JdbcTemplate.class,()->mock(JdbcTemplate.class));
            context.registerBean(ObjectMapper.class,()->new ObjectMapper());context.registerBean(PlatformTransactionManager.class,()->mock(PlatformTransactionManager.class));
            context.registerBean(AcademicSemesterSource.class,()->mock(AcademicSemesterSource.class));context.registerBean(ScholarshipScopeSource.class,()->mock(ScholarshipScopeSource.class));
            context.registerBean(FoundationAccess.class,()->mock(FoundationAccess.class));context.registerBean(FoundationRoleAccess.class,()->mock(FoundationRoleAccess.class));
            context.registerBean(FoundationAuthzPort.class,()->mock(FoundationAuthzPort.class));
            context.registerBean(pbl6.ctsv.auth.AuthAccess.class,()->mock(pbl6.ctsv.auth.AuthAccess.class));
            context.registerBean(pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.service.NhomCtdtService.class,()->mock(pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.service.NhomCtdtService.class));
            context.register(QuyTacConfiguration.class,DotXetConfiguration.class,pbl6.ctsv.hocbong.kkht.dotxet.config.DotXetNhomConfiguration.class);context.refresh();
            assertThat(context.getBeansOfType(QuyTacApDungAccess.class)).hasSize(1);
            var rounds=context.getBeansOfType(pbl6.ctsv.hocbong.kkht.dotxet.service.DotXetNhomService.class);
            assertThat(rounds).hasSize(1);
            assertThat(org.springframework.test.util.ReflectionTestUtils.getField(rounds.values().iterator().next(),"policy"))
                .isSameAs(context.getBean(QuyTacApDungAccess.class));
            assertThat(context.containsBean("dauVaoDotXetService")).isFalse();
            assertThat(context.containsBean("chuanBiDotXetService")).isFalse();
        }
    }
}
