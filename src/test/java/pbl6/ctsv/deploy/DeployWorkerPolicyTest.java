package pbl6.ctsv.deploy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.ConfigurationClassPostProcessor;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.io.support.ResourcePropertySource;
import pbl6.ctsv.hocbong.kkht.xet.config.LanXetConfiguration;
import pbl6.ctsv.hocbong.kkht.xet.service.LanXetWorker;

import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.shared.files.PrivateFileStorage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.contains;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DeployWorkerPolicyTest {
    private final ApplicationContextRunner modules = new ApplicationContextRunner()
            .withInitializer(context -> {
                try {
                    context.getEnvironment().getPropertySources().addLast(
                            new ResourcePropertySource("classpath:application-deploy.properties"));
                } catch (java.io.IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
                context.getEnvironment().setActiveProfiles("deploy");
                ((AnnotationConfigApplicationContext) context).scan("pbl6.ctsv.deploy.modules");
            });

    @Test
    void deploymentDefaultsDoNotRequireExternalServices() {
        modules.run(context -> assertThat(context).hasNotFailed());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "ctsv.hocbong.run.worker.enabled", "ctsv.hocbong.signing.worker.enabled",
            "ctsv.files.enabled", "ctsv.files.cloudinary.enabled", "ctsv.files.reconciliation.enabled",
            "ca-dut.enabled", "ctsv.shcn.persistence.enabled", "ctsv.shcn.signing.enabled",
            "ctsv.mghp.signing.enabled", "ctsv.mghp.signing.worker.enabled",
            "ctsv.mghp.publication.worker.enabled"
    })
    void deployRejectsInheritedWorkerAndExternalServiceFlags(String key) {
        modules.withPropertyValues(key + "=true").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasMessageContaining(key);
        });
    }

    @Test
    void disabledReviewWorkerCannotPollRestoredJobs() {
        assertThat(reviewWorkers(Map.of("ctsv.hocbong.run.worker.enabled", "false"))).isEmpty();
    }

    @Test
    void existingNonDeployRunsStillRegisterReviewWorkerByDefault() {
        assertThat(reviewWorkers(Map.of())).hasSize(1);
    }

    private ApplicationContextRunner demo(int marker) {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(contains("D2Synthetic"), eq(Integer.class))).thenReturn(marker);
        return modules.withBean(JdbcTemplate.class, () -> jdbc)
                .withPropertyValues("ctsv.deploy.project=ctsv-d2-integration", "ctsv.deploy.demofiles=true",
                        "ctsv.files.enabled=true", "spring.datasource.url=jdbc:sqlserver://sqlserver:1433;databaseName=ctsv_demo");
    }

    @Test
    void awsDemoRequiresSyntheticStandaloneAndVerifiedSqlTls() {
        var url = "spring.datasource.url=jdbc:sqlserver://sqlserver:1433;databaseName=ctsv_demo;"
                + "encrypt=true;trustServerCertificate=false;trustStore=/run/ctsv/sql-trust.p12;trustStoreType=PKCS12";
        String[] aws = {"ctsv.deploy.project=ctsv-aws-demo", "ctsv.sync.enabled=false",
                "ctsv.sync.authoritative-source-code=SIMULATED", "ctsv.auth.trusted-sources=SIMULATED", url,
                "spring.datasource.username=ctsv_runtime", "spring.datasource.password=fixture",
                "CTSV_SQL_TRUST_PASSWORD=fixture"};
        var candidate = demo(1).withUserConfiguration(DeployDatabase.class).withPropertyValues(aws);
        candidate.run(context -> assertThat(context).hasSingleBean(PrivateFileStorage.class));
        demo(0).withPropertyValues(aws).run(context -> assertThat(context).hasFailed());
        for (String override : java.util.List.of("ctsv.sync.enabled=true", "ctsv.sync.authoritative-source-code=OTHER",
                "ctsv.sync.base-url=https://example.invalid", "ctsv.deploy.project=ctsv-aws-demo-copy",
                "ctsv.auth.trusted-sources=OTHER", "ctsv.sync.service-key=fixture",
                url.replace("ctsv_demo", "other"), url.replace("encrypt=true", "encrypt=false"),
                url + ";trustServerCertificate=true", "ctsv.shcn.persistence.enabled=true")) {
            candidate.withPropertyValues(override).run(context -> assertThat(context).hasFailed());
        }
    }

    @Test
    void standaloneDemoRequiresIsolatedSyntheticSnapshot() {
        var solo = demo(1).withPropertyValues("ctsv.deploy.project=ctsv-d2-d7solo",
                "ctsv.shcn.persistence.enabled=true", "ctsv.shcn.phan-cong-khoa.source-code=SIMULATED",
                "ctsv.auth.issuer=https://issuer.ctsv.home.arpa", "ctsv.sync.enabled=false",
                "ctsv.sync.authoritative-source-code=SIMULATED", "ctsv.auth.trusted-sources=SIMULATED");
        solo.run(context -> assertThat(context).hasNotFailed());
        for (String override : java.util.List.of("ctsv.deploy.project=ctsv-d2-d7pair",
                "ctsv.deploy.project=ctsv-aws-demo", "ctsv.sync.enabled=true",
                "ctsv.sync.base-url=https://example.invalid", "ctsv.sync.service-key=fixture",
                "ctsv.sync.authoritative-source-code=OTHER", "ctsv.auth.trusted-sources=OTHER",
                "ctsv.shcn.signing.enabled=true", "ctsv.shcn.phan-cong-khoa.source-code=OTHER",
                "ctsv.auth.issuer=https://other.invalid")) {
            solo.withPropertyValues(override).run(context -> assertThat(context).hasFailed());
        }
    }

    @Test
    void onlyExplicitD6DemoCanRunShcnWithoutSigning() {
        var d6 = demo(1).withPropertyValues("ctsv.shcn.persistence.enabled=true",
                "ctsv.shcn.phan-cong-khoa.source-code=SIMULATED", "ctsv.auth.issuer=https://issuer.ctsv.home.arpa");
        d6.run(context -> assertThat(context).hasNotFailed());
        for (var unsafe : new String[]{"ctsv.shcn.persistence.enabled=unknown",
                "ctsv.deploy.project=ctsv-d2-d7solo", "ctsv.deploy.project=ctsv-d2-d7pair",
                "ctsv.shcn.signing.enabled=true",
                "ctsv.auth.issuer=https://other.invalid", "ctsv.shcn.phan-cong-khoa.source-code=OTHER"}) {
            d6.withPropertyValues(unsafe).run(context -> assertThat(context).hasFailed());
        }
    }

    @Test
    void localSnapshotRequiresMatchingSourcesWithoutSisConnection() {
        var snapshot = modules.withPropertyValues("ctsv.deploy.project=ctsv-standalone",
                "ctsv.shcn.persistence.enabled=true", "ctsv.shcn.phan-cong-khoa.source-code=SIS",
                "ctsv.auth.issuer=https://example.invalid", "ctsv.sync.authoritative-source-code=SIS",
                "ctsv.auth.trusted-sources=SIS");
        snapshot.run(context -> assertThat(context).hasNotFailed());
        for (String invalid : java.util.List.of("ctsv.sync.enabled=true", "ctsv.sync.service-key=fixture",
                "ctsv.sync.base-url=https://example.invalid", "ctsv.auth.trusted-sources=OTHER",
                "ctsv.sync.authoritative-source-code=OTHER", "ctsv.shcn.phan-cong-khoa.source-code=",
                "ctsv.auth.issuer=http://example.invalid", "ctsv.shcn.signing.enabled=true",
                "ctsv.deploy.demofiles=true", "ctsv.deploy.project=other")) {
            snapshot.withPropertyValues(invalid).run(context -> assertThat(context).hasFailed());
        }
    }

    @Test
    void standaloneIntegrationsRequireExplicitOptInAndConsistentSigningConfiguration() {
        String category = java.util.UUID.randomUUID().toString();
        var app = modules.withPropertyValues("ctsv.deploy.project=ctsv-standalone",
                "ctsv.deploy.integrations=true", "ctsv.files.enabled=true", "ctsv.files.cloudinary.enabled=true",
                "ctsv.shcn.persistence.enabled=true", "ctsv.shcn.phan-cong-khoa.source-code=SIS",
                "ctsv.auth.issuer=https://example.invalid", "ctsv.sync.authoritative-source-code=SIS",
                "ctsv.auth.trusted-sources=SIS", "ca-dut.enabled=true", "ctsv.shcn.signing.enabled=true",
                "ctsv.mghp.signing.enabled=true", "ctsv.mghp.signing.worker.enabled=true",
                "ctsv.hocbong.run.worker.enabled=true", "ctsv.hocbong.signing.worker.enabled=true",
                "ctsv.hocbong.signing.enabled=true", "ctsv.shcn.signing.category-id="+category,
                "ctsv.mghp.signing.category-id="+category, "ctsv.hocbong.signing.category-id="+category,
                "ctsv.mghp.signing.support.monitor.enabled=false");
        app.run(context -> assertThat(context).hasNotFailed());
        for (String invalid : java.util.List.of("ctsv.deploy.integrations=false","ctsv.deploy.demofiles=true",
                "ctsv.deploy.project=ctsv-aws-demo","ctsv.sync.enabled=true","ctsv.shcn.persistence.enabled=false",
                "ctsv.files.cloudinary.enabled=false","ctsv.shcn.signing.category-id=bad",
                "ctsv.hocbong.signing.category-id="+java.util.UUID.randomUUID(),
                "ctsv.mghp.signing.support.monitor.enabled=true", "ctsv.files.reconciliation.enabled=true",
                "ctsv.shcn.signing.test-signer-email=demo@example.invalid","CA_DUT_URL=https://other.invalid")) {
            app.withPropertyValues(invalid).run(context -> assertThat(context).hasFailed());
        }
    }

    @Test
    void demoRejectsUnmarkedDatabaseAndWrongTarget() {
        demo(0).run(context -> assertThat(context).hasFailed());
        demo(1).withPropertyValues("ctsv.deploy.project=standalone")
                .run(context -> assertThat(context).hasFailed());
        demo(1).withPropertyValues("spring.datasource.url=jdbc:sqlserver://other:1433;")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void demoAcceptsOnlyApprovedMarkedProjects() {
        demo(1).run(context -> assertThat(context).hasSingleBean(PrivateFileStorage.class));
        for (String project : java.util.List.of("ctsv-d2-d7solo", "ctsv-d2-d7pair")) {
            String property = "ctsv.deploy.project=" + project;
            demo(1).withPropertyValues(property)
                    .run(context -> assertThat(context).hasSingleBean(PrivateFileStorage.class));
            demo(0).withPropertyValues(property).run(context -> assertThat(context).hasFailed());
            demo(1).withPropertyValues(property + "-other").run(context -> assertThat(context).hasFailed());
        }
    }

    private static String[] reviewWorkers(Map<String, Object> overrides) {
        // Resolve conditions only. Refresh would start the very worker under test.
        try (var context = new AnnotationConfigApplicationContext()) {
            var env = context.getEnvironment();
            env.getPropertySources().addFirst(new MapPropertySource("fixture",
                    Map.of("ctsv.foundation.enabled", "true")));
            env.getPropertySources().addFirst(new MapPropertySource("overrides", overrides));
            context.register(LanXetConfiguration.class);
            var config = new ConfigurationClassPostProcessor();
            config.setEnvironment(env);
            config.postProcessBeanDefinitionRegistry(context);
            return context.getDefaultListableBeanFactory().getBeanNamesForType(LanXetWorker.class);
        }
    }
}
