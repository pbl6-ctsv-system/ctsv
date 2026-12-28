package pbl6.ctsv.hocbong.kkht.dotxet;
import pbl6.ctsv.hocbong.web.HocBongErrors;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HB04-064: scan actual HB configuration/controller beans; no SQL/Auth/service calls expected
 * for removed routes. Foundation's public provider is outside the HB retirement ownership. */
class ToHopDaNgungTest {
    AnnotationConfigApplicationContext context;
    @BeforeEach void setup(){
        context=new AnnotationConfigApplicationContext();context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("fixture",Map.of("ctsv.foundation.enabled","true","ctsv.auth.origins[0]","https://ctsv.example.test")));
        context.registerBean(jakarta.persistence.EntityManager.class,()->mock(jakarta.persistence.EntityManager.class));context.registerBean(JdbcTemplate.class,()->mock(JdbcTemplate.class));
        context.registerBean(ObjectMapper.class,()->new ObjectMapper());context.registerBean(PlatformTransactionManager.class,()->mock(PlatformTransactionManager.class));
        context.registerBean(pbl6.ctsv.foundation.api.SigningIdentityPort.class,()->mock(pbl6.ctsv.foundation.api.SigningIdentityPort.class));
        context.registerBean(AuthAccess.class,()->mock(AuthAccess.class));context.registerBean(FoundationAccess.class,()->mock(FoundationAccess.class));context.registerBean(FoundationRoleAccess.class,()->mock(FoundationRoleAccess.class));
        context.registerBean(AcademicSemesterSource.class,()->mock(AcademicSemesterSource.class));context.registerBean(ScholarshipScopeSource.class,()->mock(ScholarshipScopeSource.class));
        context.registerBean(NhomCtdtDanhMucSource.class,()->mock(NhomCtdtDanhMucSource.class));
        context.registerBean(StudentClassSource.class, () -> mock(StudentClassSource.class));
        context.registerBean(StudentAcademicSource.class, () -> mock(StudentAcademicSource.class));
        context.registerBean(FoundationAuthzPort.class,()->pbl6.ctsv.hocbong.access.HocBongAuthzFixture.port());
        context.registerBean(HocVuHocBongTheoKySource.class,()->mock(HocVuHocBongTheoKySource.class));
        var scanner=new org.springframework.context.annotation.ClassPathBeanDefinitionScanner(context);
        scanner.addExcludeFilter((metadata,factory)->metadata.getResource().getURL().toExternalForm().contains("/test-classes/"));
        scanner.scan("pbl6.ctsv.hocbong");context.refresh();
        // Lifecycle initialization is outside the request whose absence of I/O is asserted.
        clearInvocations(context.getBean(AuthAccess.class),context.getBean(JdbcTemplate.class));
    }
    @AfterEach void close(){if(context!=null)context.close();}
    @ParameterizedTest @CsvSource({"GET, ","GET, /nguon?kind=PROGRAM","GET, /7","POST, ","PUT, /7","DELETE, /7"})
    void HB04_064_retiredOperationsHaveNoHandler(String method,String suffix) throws Exception {
        var mvc=MockMvcBuilders.standaloneSetup(context.getBeansWithAnnotation(RestController.class).values().toArray()).setControllerAdvice(context.getBean(HocBongErrors.class)).build();
        mvc.perform(request(HttpMethod.valueOf(method),"/api/ctsv/hoc-bong/kkht/to-hop-dao-tao"+(suffix==null?"":suffix))).andExpect(status().isNotFound());
        verifyNoInteractions(context.getBean(AuthAccess.class),context.getBean(JdbcTemplate.class));
    }
    @Test void HB04_064_noCombinationBeansOrEntityRemainInScholarship(){
        assertThat(Arrays.stream(context.getBeanDefinitionNames()).filter(n->{var type=context.getType(n);return type!=null&&type.getPackageName().startsWith("pbl6.ctsv.hocbong.kkht.configuration.combination");}).toList()).isEmpty();
        assertThatThrownBy(()->Class.forName("pbl6.ctsv.hocbong.kkht.configuration.combination.entity.TrainingCombination")).isInstanceOf(ClassNotFoundException.class);
        assertThat(context.getBean("dotXetNhomService")).isNotNull();assertThat(context.getBean("quyTacService")).isNotNull();
    }
}
