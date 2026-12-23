package pbl6.ctsv.mghp.architecture;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.nio.file.Path;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.mghp.controller.intake.ApplicationController;
import pbl6.ctsv.mghp.controller.round.RoundFilterController;
import pbl6.ctsv.mghp.entity.policy.MghpChinhSach;
import pbl6.ctsv.mghp.repository.configuration.ConfigurationRepository;
import pbl6.ctsv.mghp.repository.intake.IntakeRepository;
import pbl6.ctsv.mghp.repository.round.RoundFilterRepository;
import pbl6.ctsv.mghp.service.intake.ApplicationUseCases;
import pbl6.ctsv.mghp.service.intake.InboxService;
import pbl6.ctsv.mghp.service.signing.SigningService;
import pbl6.ctsv.shared.files.ManagedFiles;

/**
 * Explicit-run IT: fixed owner-approved DB, no migration/reset, all mutations rolled
 * back. SQL/JPA and MGHP beans are real; external Auth/Foundation/file ports are mocks.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MghpRefactorPersistenceIT {

    private static final String DATABASE = "ctsv_v118_v119_test_20261222";

    private AnnotationConfigApplicationContext context;

    private JdbcTemplate jdbc;

    private List<Map<String, Object>> originalHistory;

    @Configuration(proxyBeanMethods = false)
    @ComponentScan(basePackages = "pbl6.ctsv.mghp",
            excludeFilters = @ComponentScan.Filter(type = FilterType.REGEX, pattern = ".*(?:Test|IT)(?:\\$.*)?"))
    static class Wiring {

        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper().findAndRegisterModules();
        }

        @Bean
        Clock clock() {
            return Clock.systemUTC();
        }

        @Bean
        JdbcTemplate jdbcTemplate(DataSource source) {
            return new JdbcTemplate(source);
        }

        @Bean
        AuthAccess auth() {
            return mock(AuthAccess.class);
        }

        @Bean
        FoundationAccess foundation() {
            return mock(FoundationAccess.class);
        }

        @Bean
        FoundationAuthzPort authorization() {
            return mock(FoundationAuthzPort.class);
        }

        @Bean
        PaidTuitionSource tuition() {
            return mock(PaidTuitionSource.class);
        }

        @Bean
        ManagedFiles files() {
            return mock(ManagedFiles.class);
        }

        @Bean
        LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource source) {
            var factory = new LocalContainerEntityManagerFactoryBean();
            factory.setDataSource(source);
            factory.setPackagesToScan("pbl6.ctsv");
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "validate", "hibernate.physical_naming_strategy",
                    "pbl6.ctsv.drl.config.DrlPhysicalNamingStrategy", "hibernate.implicit_naming_strategy",
                    "org.springframework.boot.orm.jpa.hibernate.SpringImplicitNamingStrategy"));
            return factory;
        }

        @Bean
        EntityManager entityManager(EntityManagerFactory factory) {
            return SharedEntityManagerCreator.createSharedEntityManager(factory);
        }

        @Bean
        PlatformTransactionManager transactionManager(EntityManagerFactory factory) {
            return new JpaTransactionManager(factory);
        }

    }

    @BeforeAll
    void openOnlyTheApprovedDatabase() {
        String port = System.getenv("CTSV_MGHP_REFACTOR_SQL_PORT");
        if (port == null || !port.matches("[1-9][0-9]{0,4}") || Integer.parseInt(port) > 65535) {
            throw new IllegalStateException("Verified local SQL port required; never falls back to DEV");
        }
        var source = new DriverManagerDataSource("jdbc:sqlserver://localhost:" + port + ";databaseName=" + DATABASE
                + ";integratedSecurity=true;encrypt=true;trustServerCertificate=true;loginTimeout=5;socketTimeout=30000;connectRetryCount=0");
        jdbc = new JdbcTemplate(source);
        var target = jdbc.queryForMap("""
                SELECT DB_NAME() db,CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) instance,
                IIF(owner_sid=SUSER_SID(),1,0) owned,
                (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties
                 WHERE class=0 AND name='upgrade_v119_fresh_owner') marker
                FROM sys.databases WHERE database_id=DB_ID()
                """);
        assertThat(target.get("db")).isEqualTo(DATABASE);
        assertThat(target.get("instance")).isEqualTo("DEV2022");
        assertThat(((Number) target.get("owned")).intValue()).isEqualTo(1);
        assertThat(target.get("marker")).isEqualTo("ctsv-fresh-v118-v119-owner-20261222");
        originalHistory = history();
        context = new AnnotationConfigApplicationContext();
        context.getEnvironment()
            .getPropertySources()
            .addFirst(new MapPropertySource("refactor",
                    Map.of("ctsv.foundation.enabled", "true", "ctsv.files.enabled", "true",
                            "ctsv.mghp.configuration.enabled", "true", "ctsv.mghp.applications.enabled", "true",
                            "ctsv.mghp.signing.enabled", "true", "ctsv.mghp.signing.worker.enabled", "false",
                            "ctsv.mghp.signing.support.monitor.enabled", "false",
                            "ctsv.mghp.publication.worker.enabled", "false", "ctsv.mghp.signing.result-spool-dir",
                            Path.of("target/mghp-refactor/sql-spool").toAbsolutePath().toString())));
        context.registerBean(DataSource.class, () -> source);
        context.register(Wiring.class);
        context.refresh();
    }

    private List<Map<String, Object>> history() {
        return jdbc.queryForList(
                "SELECT installed_rank,version,checksum,success,installed_on FROM dbo.flyway_schema_history ORDER BY installed_rank");
    }

    private TransactionTemplate transaction() {
        return new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
    }

    @Test
    void allLayersWireWithTheirOriginalConditionalFlagsAndEntityNames() {
        assertThat(context.getBean(ApplicationController.class)).isNotNull();
        assertThat(context.getBean(RoundFilterController.class)).isNotNull();
        assertThat(context.getBean(ApplicationUseCases.class)).isNotNull();
        assertThat(context.getBean(SigningService.class)).isNotNull();
        var entities = context.getBean(EntityManagerFactory.class).getMetamodel().getEntities();
        assertThat(entities).hasSize(149);
        assertThat(entities).extracting(jakarta.persistence.metamodel.EntityType::getName)
            .contains("P06Application", "P06Submission", "P08Evaluation", "DRContinuation", "MghpDotXet");
    }

    @Test
    void namedRepositoriesReadThroughJpaAndJdbcInTheSameTransaction() {
        transaction().executeWithoutResult(status -> {
            var intake = context.getBean(IntakeRepository.class);
            assertThat(intake.findPublishedInbox(-1L, false, OffsetDateTime.now(), 0L, 20)).isEmpty();
            assertThat(intake.countPublishedInbox(-1L, false, OffsetDateTime.now())).isZero();
            assertThat(context.getBean(InboxService.class).list(-1L, false, 0, 20)).isNotNull();
            assertThat(context.getBean(RoundFilterRepository.class)
                .findVisibleRounds(-1L, true, "rounds", false, false, 0, 20)).isNotNull();
            status.setRollbackOnly();
        });
    }

    @Test
    void jpaFlushIsVisibleToJdbcAndRollsBackWithoutChangingPolicyData() {
        long id = jdbc.queryForObject("SELECT MIN(id) FROM dbo.mghp_chinh_sach", Long.class);
        var before = jdbc.queryForMap("SELECT * FROM dbo.mghp_chinh_sach WHERE id=?", id);
        transaction().executeWithoutResult(status -> {
            var repository = context.getBean(ConfigurationRepository.class);
            var policy = repository.find(MghpChinhSach.class, id);
            policy.setTen("Kiểm transaction refactor MGHP");
            repository.flush();
            assertThat(jdbc.queryForObject("SELECT ten FROM dbo.mghp_chinh_sach WHERE id=?", String.class, id))
                .isEqualTo("Kiểm transaction refactor MGHP");
            status.setRollbackOnly();
        });
        assertThat(jdbc.queryForMap("SELECT * FROM dbo.mghp_chinh_sach WHERE id=?", id)).isEqualTo(before);
    }

    @Test
    void serializationLockIsHeldUntilItsOwningTransactionEnds() throws Exception {
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var secondStarted = new CountDownLatch(1);
        var secondAcquired = new CountDownLatch(1);
        var repository = context.getBean(ConfigurationRepository.class);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> transaction().executeWithoutResult(status -> {
                repository.serializeWrites();
                locked.countDown();
                try {
                    assertThat(release.await(5, TimeUnit.SECONDS)).isTrue();
                }
                catch (InterruptedException failure) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(failure);
                }
                status.setRollbackOnly();
            }));
            assertThat(locked.await(5, TimeUnit.SECONDS)).isTrue();
            var second = executor.submit(() -> transaction().executeWithoutResult(status -> {
                secondStarted.countDown();
                repository.serializeWrites();
                secondAcquired.countDown();
                status.setRollbackOnly();
            }));
            try {
                assertThat(secondStarted.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(secondAcquired.await(250, TimeUnit.MILLISECONDS)).isFalse();
            }
            finally {
                release.countDown();
            }
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
            assertThat(secondAcquired.getCount()).isZero();
        }
        finally {
            release.countDown();
        }
    }

    @AfterAll
    void closeWithoutChangingMigrationHistory() {
        if (context != null)
            context.close();
        if (originalHistory != null)
            assertThat(history()).isEqualTo(originalHistory);
    }

}
