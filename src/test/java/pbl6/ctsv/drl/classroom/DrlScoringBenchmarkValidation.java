package pbl6.ctsv.drl.classroom;

import com.microsoft.sqlserver.jdbc.SQLServerDriver;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManagerFactory;
import java.sql.SQLException;
import java.util.Properties;
import java.util.TreeMap;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.hibernate.boot.model.naming.PhysicalNamingStrategy;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurationPackages;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import pbl6.ctsv.drl.config.DrlPhysicalNamingStrategy;
import pbl6.ctsv.drl.fixture.DrlJpaSqlConfiguration;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;

import static org.assertj.core.api.Assertions.assertThat;

/** Read-only benchmark preflight and post-restore validation. Never applies migrations or seeds rows. */
@Tag("drl-sql")
class DrlScoringBenchmarkValidation {
    static DataSource validatedSource() throws SQLException {
        if (!Boolean.getBoolean("drl.test.enabled")) {
            throw new IllegalStateException("Enable the guarded DRL SQL test database");
        }
        String port = System.getenv("P00_SQL_PORT");
        if (port == null || !port.matches("[1-9][0-9]{0,4}") || Integer.parseInt(port) > 65535) {
            throw new IllegalStateException("Set P00_SQL_PORT to the verified DEV2022 TCP port");
        }
        Properties options = new Properties();
        options.setProperty("integratedSecurity", "true");
        options.setProperty("encrypt", "true");
        options.setProperty("trustServerCertificate", "true");
        String url = "jdbc:sqlserver://localhost:" + port + ";databaseName=ctsv_drl_fresh_test"
                + ";connectRetryCount=0;loginTimeout=15;socketTimeout=30000";
        DataSource source = new SimpleDriverDataSource(new SQLServerDriver(), url, options);
        try (var connection = source.getConnection(); var statement = connection.createStatement();
             var rows = statement.executeQuery("""
                     SELECT DB_NAME(),CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')),
                            SUSER_SNAME(owner_sid),ORIGINAL_LOGIN(),IS_MEMBER('db_owner')
                     FROM sys.databases WHERE database_id=DB_ID()
                     """)) {
            if (!rows.next()) {
                throw new IllegalStateException("DRL benchmark database metadata unavailable");
            }
            DrlTestDatabase.requireTestDatabase(rows.getString(1), rows.getString(2), rows.getString(3), rows.getString(4));
            if (rows.getInt(5) != 1) {
                throw new IllegalStateException("DRL benchmark database owner membership required");
            }
        }
        var flyway = DrlTestDatabase.flyway(source);
        flyway.validate();
        if (flyway.info().pending().length != 0) {
            throw new IllegalStateException("Apply and validate pending migrations separately before the benchmark");
        }
        return source;
    }

    @Test
    void validatesCurrentDatabaseWithoutApplyingMigrations() throws SQLException {
        DataSource source = validatedSource();
        try (var application = new AnnotationConfigApplicationContext()) {
            TestPropertyValues.of("spring.jpa.hibernate.ddl-auto=validate", "spring.jpa.open-in-view=false",
                    "spring.flyway.enabled=false", "spring.sql.init.mode=never").applyTo(application);
            AutoConfigurationPackages.register(application, "pbl6.ctsv");
            application.registerBean(DataSource.class, () -> source);
            application.register(DrlJpaSqlConfiguration.class);
            application.refresh();
            var factory = application.getBean(EntityManagerFactory.class);
            var scanner = new ClassPathScanningCandidateComponentProvider(false);
            scanner.addIncludeFilter(new AnnotationTypeFilter(Entity.class));
            var expected = scanner.findCandidateComponents("pbl6.ctsv").stream()
                    .map(definition -> definition.getBeanClassName()).toList();
            var actual = factory.getMetamodel().getEntities().stream()
                    .map(entity -> entity.getJavaType().getName()).toList();
            assertThat(actual).as("All CTSV entity mappings are validated without migration")
                    .containsExactlyInAnyOrderElementsOf(expected);
            assertThat(factory.getProperties()).containsEntry("hibernate.hbm2ddl.auto", "validate")
                    .containsEntry("hibernate.hbm2ddl.jdbc_metadata_extraction_strategy", "individually");
            assertThat(application.getBean(PhysicalNamingStrategy.class)).isInstanceOf(DrlPhysicalNamingStrategy.class);
            var modules = actual.stream().collect(Collectors.groupingBy(
                    name -> name.split("\\.")[2], TreeMap::new, Collectors.counting()));
            assertThat(modules.keySet()).contains("drl", "foundation", "mghp", "hocbong", "shcn");
            System.out.printf("DRL109-BENCH validate-only: %d entities %s%n", actual.size(), modules);
        }
    }
}
