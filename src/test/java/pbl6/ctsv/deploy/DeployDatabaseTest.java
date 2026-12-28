package pbl6.ctsv.deploy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import java.sql.SQLException;
import javax.sql.DataSource;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.mock.web.MockHttpServletRequest;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class DeployDatabaseTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withPropertyValues("spring.profiles.active=deploy");

    @Test
    void deployRejectsMissingCredentialsBeforeCreatingDatasource() {
        runner.withUserConfiguration(DeployDatabase.class).run(context ->
                assertThat(context).hasFailed().getFailure().hasMessageContaining("spring.datasource.url"));
    }

    @Test
    void guardAcceptsRuntimeCredentialsAndRejectsWrongTargetOrSchemaWriter() {
        String url = "jdbc:sqlserver://sqlserver:1433;databaseName=ctsv_demo;encrypt=true;"
                + "trustServerCertificate=false;trustStore=/run/ctsv/sql-trust.p12;trustStoreType=PKCS12";
        var demo = runner.withUserConfiguration(DeployDatabase.class).withPropertyValues(
                "spring.datasource.url=" + url, "spring.datasource.username=ctsv_runtime",
                "spring.datasource.password=fixture", "CTSV_SQL_TRUST_PASSWORD=fixture");
        demo.run(context -> assertThat(context).hasNotFailed());
        for (String override : new String[]{"spring.datasource.url=" + url.replace("ctsv_demo", "sis_demo"),
                "spring.datasource.url=" + url.replace("Certificate=false", "Certificate=true"),
                "spring.datasource.username=ctsv_migrate", "CTSV_SQL_TRUST_PASSWORD=",
                "spring.flyway.enabled=true", "spring.jpa.hibernate.ddl-auto=update",
                "foundation.resources.enabled=true", "ctsv.sync.jdbc-url=" + url}) {
            demo.withPropertyValues(override).run(context -> assertThat(context).hasFailed());
        }
    }

    @Test
    void readinessIsLocalOnlyAndRequiresReadyApplicationAndCurrentSchema() throws Exception {
        var db = mock(DataSource.class);
        var availability = mock(ApplicationAvailability.class);
        var probe = new DeployReadiness(db, availability);
        var request = new MockHttpServletRequest();
        request.setRemoteAddr("192.0.2.1");
        request.addHeader("X-Forwarded-For", "127.0.0.1");
        assertThat(probe.ready(request).getStatusCode().value()).isEqualTo(404);
        request.setRemoteAddr("127.0.0.1");
        assertThat(probe.ready(request).getStatusCode().value()).isEqualTo(503);
        verifyNoInteractions(db);
        when(availability.getReadinessState()).thenReturn(ReadinessState.ACCEPTING_TRAFFIC);
        var connection = mock(java.sql.Connection.class);
        var statement = mock(java.sql.Statement.class);
        var result = mock(java.sql.ResultSet.class);
        when(db.getConnection()).thenThrow(new SQLException("sensitive")).thenReturn(connection);
        when(connection.createStatement()).thenReturn(statement);
        when(statement.executeQuery(anyString())).thenReturn(result);
        when(result.next()).thenReturn(false, true);
        var unavailable = probe.ready(request);
        assertThat(unavailable.getStatusCode().value()).isEqualTo(503);
        assertThat(unavailable.getBody()).isNull();
        assertThat(probe.ready(request).getStatusCode().value()).isEqualTo(503);
        assertThat(probe.ready(request).getStatusCode().value()).isEqualTo(204);
        verify(statement, times(2)).setQueryTimeout(2);
    }

    @Test
    void profileEnablesHibernateValidationWithoutMigrationOrSis() {
        runner.run(context -> {
            var env = context.getEnvironment();
            assertThat(env.getProperty("spring.autoconfigure.exclude"))
                    .isEqualTo("org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration");
            assertThat(env.getProperty("spring.flyway.enabled")).isEqualTo("false");
            assertThat(env.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
            assertThat(env.getProperty("spring.datasource.hikari.data-source-properties.connectRetryCount")).isEqualTo("0");
            assertThat(env.getProperty("ctsv.sync.enabled")).isEqualTo("false");
            assertThat(env.getProperty("foundation.resources.enabled")).isEqualTo("false");
        });
    }
}
