package pbl6.ctsv.deploy;

import java.util.regex.Pattern;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;

@Configuration(proxyBeanMethods = false)
@Profile("deploy")
class DeployDatabase {
    private static final Pattern SQL_URL = Pattern.compile("jdbc:sqlserver://[a-zA-Z0-9.-]+:1433"
            + Pattern.quote(";databaseName=ctsv_demo;encrypt=true;trustServerCertificate=false;"
                    + "trustStore=/run/ctsv/sql-trust.p12;trustStoreType=PKCS12"));

    @Bean
    static BeanFactoryPostProcessor verifyDeploymentTarget(Environment env) {
        return factory -> {
            if (env.getActiveProfiles().length != 1) {
                throw new IllegalStateException("Deploy requires an exclusive profile");
            }
            if (!SQL_URL.matcher(env.getRequiredProperty("spring.datasource.url")).matches()
                    || !"ctsv_runtime".equals(env.getRequiredProperty("spring.datasource.username"))
                    || !StringUtils.hasText(env.getRequiredProperty("spring.datasource.password"))
                    || !StringUtils.hasText(env.getRequiredProperty("CTSV_SQL_TRUST_PASSWORD"))
                    || env.containsProperty("spring.datasource.hikari.jdbc-url")
                    || env.containsProperty("ctsv.sync.jdbc-url")) {
                throw new IllegalStateException("Invalid CTSV deploy SQL target or credentials");
            }
            if (env.getProperty("ctsv.sync.enabled", Boolean.class, false)
                    && (!env.getRequiredProperty("spring.datasource.url").startsWith("jdbc:sqlserver://sqlserver:1433;")
                    || !"default@sqlserver".equals(env.getProperty("ctsv.sync.expected-instance"))
                    || !"ctsv_demo".equals(env.getProperty("ctsv.sync.expected-database"))
                    || !"https://daotao-api:9443".equals(env.getProperty("ctsv.sync.base-url"))
                    || !"SIMULATED".equals(env.getProperty("ctsv.sync.authoritative-source-code"))
                    || !"SIMULATED".equals(env.getProperty("ctsv.auth.trusted-sources"))
                    || !StringUtils.hasText(env.getProperty("CTSV_SYNC_TRUSTPASSWORD")))) {
                throw new IllegalStateException("Invalid Integration sync settings");
            }
            if (!"validate".equals(env.getRequiredProperty("spring.jpa.hibernate.ddl-auto"))
                    || env.getRequiredProperty("spring.flyway.enabled", Boolean.class)
                    || env.getRequiredProperty("foundation.resources.enabled", Boolean.class)) {
                throw new IllegalStateException("Deploy forbids schema writes and automatic baseline");
            }
        };
    }
}
