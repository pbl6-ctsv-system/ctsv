package pbl6.ctsv.drl.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.mock.web.MockServletContext;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class DrlManagementRoutesTest {
    @TestConfiguration(proxyBeanMethods = false)
    @EnableWebMvc
    @ComponentScan(basePackages = {"pbl6.ctsv.drl.config", "pbl6.ctsv.drl.controller",
            "pbl6.ctsv.drl.exception", "pbl6.ctsv.drl.reference"},
            excludeFilters = @ComponentScan.Filter(TestComponent.class))
    static class WebConfig {
        @Bean
        DataSource dataSource() {
            return mock(DataSource.class);
        }

        @Bean
        JdbcTemplate jdbcTemplate(DataSource data) {
            return new JdbcTemplate(data);
        }

        @Bean
        JdbcTransactionManager transactionManager(DataSource data) {
            return new JdbcTransactionManager(data);
        }
    }

    @Test
    void allManagementRoutesAreAvailableTogetherWithFoundationAndAuthEnabled() {
        try (var context = new AnnotationConfigWebApplicationContext()) {
            context.setServletContext(new MockServletContext());
            TestPropertyValues.of("ctsv.foundation.enabled=true", "ctsv.auth.enabled=true").applyTo(context);
            context.addBeanFactoryPostProcessor(beans -> {
                beans.registerSingleton("objectMapper", new ObjectMapper());
                beans.registerSingleton("authz", mock(FoundationAuthzPort.class));
                beans.registerSingleton("sync", mock(FoundationSyncReadPort.class));
                beans.registerSingleton("students", mock(StudentReferenceSource.class));
                beans.registerSingleton("staff", mock(StaffReferenceSource.class));
                beans.registerSingleton("semesters", mock(AcademicSemesterSource.class));
            });
            context.register(WebConfig.class);
            context.refresh();

            var mappings = context.getBean(RequestMappingHandlerMapping.class).getHandlerMethods();
            var paths = mappings.keySet().stream().flatMap(mapping -> mapping.getPatternValues().stream());
            assertThat(paths).contains("/api/ctsv/drl/quan-ly/bieu-mau", "/api/ctsv/drl/quan-ly/dot",
                    "/api/ctsv/drl/quan-ly/dot/{roundId}/danh-sach-xet",
                    "/api/ctsv/drl/quan-ly/dot/{roundId}/phan-cong",
                    "/api/ctsv/drl/ca-nhan/phieu", "/api/ctsv/drl/ca-nhan/phieu/{ballotId}",
                    "/api/ctsv/drl/ca-nhan/phieu/{ballotId}/nhap",
                    "/api/ctsv/drl/ca-nhan/phieu/{ballotId}/xac-nhan",
                    "/api/ctsv/drl/lop/lop-dot", "/api/ctsv/drl/lop/lop-dot/{classRoundId}",
                    "/api/ctsv/drl/lop/lop-dot/{classRoundId}/phieu",
                    "/api/ctsv/drl/lop/lop-dot/{classRoundId}/phieu/{ballotId}",
                    "/api/ctsv/drl/lop/lop-dot/{classRoundId}/phieu/{ballotId}/diem",
                    "/api/ctsv/drl/lop/lop-dot/{classRoundId}/chot-diem");
        }
    }
}
