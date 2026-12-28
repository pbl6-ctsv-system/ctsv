package pbl6.ctsv.deploy.modules;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

import java.util.List;

/** Refuse inherited launch flags before any scheduled job or lifecycle bean can start. */
@Configuration(proxyBeanMethods = false)
@Profile("deploy")
public class DeployWorkerPolicy {
    private static final List<String> FILE_DEMOS = List.of(
            "ctsv-d2-integration", "ctsv-d2-d7pair", "ctsv-d2-d7solo");
    private static final List<String> DISABLED = List.of(
            "ctsv.hocbong.run.worker.enabled", "ctsv.hocbong.signing.worker.enabled",
            "ctsv.files.cloudinary.enabled", "ctsv.files.reconciliation.enabled",
            "ca-dut.enabled", "ctsv.shcn.signing.enabled",
            "ctsv.mghp.signing.enabled", "ctsv.mghp.signing.worker.enabled",
            "ctsv.mghp.publication.worker.enabled"
    );

    @Bean
    static BeanFactoryPostProcessor deployWorkerGuard(Environment environment) {
        return factory -> {
            String demo = environment.getProperty("ctsv.deploy.demofiles", "false");
            String project = environment.getProperty("ctsv.deploy.project", "");
            boolean awsDemo = "ctsv-aws-demo".equals(project);
            String persistence = environment.getProperty("ctsv.shcn.persistence.enabled");
            boolean soloShcn = "ctsv-d2-d7solo".equals(project) && "true".equalsIgnoreCase(persistence);
            if ((awsDemo || soloShcn) && (!"true".equalsIgnoreCase(demo)
                    || !"false".equalsIgnoreCase(environment.getProperty("ctsv.sync.enabled"))
                    || !"SIMULATED".equals(environment.getProperty("ctsv.sync.authoritative-source-code"))
                    || !"SIMULATED".equals(environment.getProperty("ctsv.auth.trusted-sources"))
                    || environment.containsProperty("ctsv.sync.base-url")
                    || environment.containsProperty("ctsv.sync.service-key"))) {
                throw new IllegalStateException("Standalone requires the isolated synthetic CTSV snapshot");
            }
            boolean integrations = environment.getProperty("ctsv.deploy.integrations", Boolean.class, false);
            if (integrations) {
                requireStandaloneIntegrations(environment);
            } else if (!("false".equalsIgnoreCase(demo) || "true".equalsIgnoreCase(demo))
                    || !demo.equalsIgnoreCase(environment.getProperty("ctsv.files.enabled"))
                    || ("true".equalsIgnoreCase(demo)
                        && ((!awsDemo && !FILE_DEMOS.contains(project))
                        || !environment.getProperty("spring.datasource.url", "")
                                .startsWith("jdbc:sqlserver://sqlserver:1433;")))) {
                throw new IllegalStateException("ctsv.files.enabled requires an approved D2 demo project");
            }
            if (!"false".equalsIgnoreCase(persistence)) {
                String source = environment.getProperty("ctsv.shcn.phan-cong-khoa.source-code", "");
                String issuer = environment.getProperty("ctsv.auth.issuer", "");
                boolean snapshot = "ctsv-standalone".equals(project) && "false".equalsIgnoreCase(demo)
                        && "false".equalsIgnoreCase(environment.getProperty("ctsv.sync.enabled"))
                        && !environment.containsProperty("ctsv.sync.base-url")
                        && !environment.containsProperty("ctsv.sync.service-key")
                        && !source.isBlank() && source.equals(environment.getProperty("ctsv.sync.authoritative-source-code"))
                        && source.equals(environment.getProperty("ctsv.auth.trusted-sources"))
                        && issuer.startsWith("https://") && java.net.URI.create(issuer).getHost() != null;
                boolean synthetic = "true".equalsIgnoreCase(demo)
                        && (soloShcn || "ctsv-d2-integration".equals(project))
                        && "SIMULATED".equals(source) && "https://issuer.ctsv.home.arpa".equals(issuer);
                if (!"true".equalsIgnoreCase(persistence) || !(snapshot || synthetic)) {
                    throw new IllegalStateException("ctsv.shcn.persistence.enabled requires an approved snapshot");
                }
            }
            if (integrations) return;
            for (String key : DISABLED) {
                if (!"false".equalsIgnoreCase(environment.getProperty(key))) {
                    throw new IllegalStateException("Deploy requires " + key + "=false");
                }
            }
        };
    }

    // Explicit opt-in after checking the restored queues. The snapshot guard above still applies.
    private static void requireStandaloneIntegrations(Environment env) {
        if (!"ctsv-standalone".equals(env.getProperty("ctsv.deploy.project"))
                || !"false".equalsIgnoreCase(env.getProperty("ctsv.deploy.demofiles", "false"))
                || !"https://chukyso.dut.udn.vn".equals(env.getProperty("CA_DUT_URL", "https://chukyso.dut.udn.vn"))
                || env.containsProperty("ctsv.shcn.signing.test-signer-email")
                || env.containsProperty("ctsv.shcn.signing.test-first-signer-email")
                || env.containsProperty("ctsv.shcn.signing.test-second-signer-email")) {
            throw new IllegalStateException("Unexpected Standalone integration settings");
        }
        for (String key : List.of("ctsv.shcn.persistence.enabled", "ctsv.files.enabled",
                "ctsv.files.cloudinary.enabled", "ca-dut.enabled", "ctsv.shcn.signing.enabled",
                "ctsv.mghp.signing.enabled", "ctsv.hocbong.signing.enabled")) {
            if (!"true".equalsIgnoreCase(env.getProperty(key))) throw new IllegalStateException(key+" required");
        }
        for (String key : List.of("ctsv.files.reconciliation.enabled", "ctsv.mghp.signing.support.monitor.enabled")) {
            if (!"false".equalsIgnoreCase(env.getProperty(key))) throw new IllegalStateException(key+" must be off");
        }
        var category = java.util.UUID.fromString(env.getRequiredProperty("ctsv.shcn.signing.category-id"));
        for (String module : List.of("mghp", "hocbong")) {
            if (!category.toString().equalsIgnoreCase(env.getProperty("ctsv."+module+".signing.category-id")))
                throw new IllegalStateException("All modules must use the CTSV_NOI_BO category");
        }
    }
}
