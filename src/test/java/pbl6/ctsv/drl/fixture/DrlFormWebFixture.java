package pbl6.ctsv.drl.fixture;

import javax.sql.DataSource;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.ComponentScan.Filter;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import pbl6.ctsv.drl.web.DrlFormController;
import pbl6.ctsv.drl.web.DrlPathErrorResolver;
import pbl6.ctsv.drl.web.DrlProblemAdvice;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;

public final class DrlFormWebFixture {
    public static final String PATH = "/api/ctsv/drl/quan-ly/bieu-mau";

    private DrlFormWebFixture() {}

    @TestConfiguration(proxyBeanMethods = false)
    @EnableWebMvc
    @ComponentScan(basePackages = "pbl6.ctsv.drl.form", excludeFilters = @Filter(TestComponent.class))
    @Import({DrlFormController.class, DrlProblemAdvice.class, DrlPathErrorResolver.class})
    public static class WebConfig {}

    public static AnnotationConfigWebApplicationContext webContext(DataSource data, FoundationAuthzPort port) {
        var app = new AnnotationConfigWebApplicationContext();
        app.setServletContext(new MockServletContext());
        TestPropertyValues.of("ctsv.foundation.enabled=true", "ctsv.auth.enabled=true").applyTo(app);
        app.addBeanFactoryPostProcessor(factory -> {
            factory.registerSingleton("jdbcTemplate", new JdbcTemplate(data));
            factory.registerSingleton("transactionManager", new JdbcTransactionManager(data));
            factory.registerSingleton("foundationAuthzPort", port);
        });
        app.register(WebConfig.class);
        app.refresh();
        return app;
    }

    public static MockHttpServletRequestBuilder as(long actor, MockHttpServletRequestBuilder request) {
        return request.requestAttr(FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE, new UserIdentity(actor, null, 42L));
    }
}
