package pbl6.ctsv.foundation.authz;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.auth.AuthIdentityReadPort;
import pbl6.ctsv.auth.AuthUserManagementPort;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;
import pbl6.ctsv.foundation.api.SigningIdentityMutationGuard;
import pbl6.ctsv.foundation.api.SigningIdentityPort;
import pbl6.ctsv.foundation.authz.admin.SigningIdentityReader;
import pbl6.ctsv.foundation.authz.admin.UserAdminService;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminHttp;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminSupport;
import pbl6.ctsv.foundation.authz.admin.AuthzCatalogAdminService;
import pbl6.ctsv.foundation.authz.admin.AuthzGrantAdminService;
import pbl6.ctsv.foundation.authz.admin.AuthzIdentityAdminService;

/** Spring wiring for Foundation AUTHZ core (lazy RAM catalog, resolver, guards, scoped Entry Filter, 4-area CORS). */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "ctsv.foundation.enabled", havingValue = "true")
public class AuthzConfiguration {

    public static final int CORS_FILTER_ORDER = Ordered.HIGHEST_PRECEDENCE + 10;
    public static final int ENTRY_FILTER_ORDER = Ordered.HIGHEST_PRECEDENCE + 20;

    @Bean
    PermissionResolver permissionResolver() {
        return new PermissionResolver();
    }

    @Bean
    PermissionCatalogCache permissionCatalogCache(JdbcTemplate jdbc) {
        return new PermissionCatalogCache(jdbc, Clock.systemUTC());
    }

    @Bean
    AuthzGrantReader authzGrantReader(JdbcTemplate jdbc) {
        return new AuthzGrantReader(jdbc);
    }

    @Bean
    FoundationAuthzService foundationAuthzService(
            PermissionCatalogCache catalogCache,
            AuthzGrantReader grantReader,
            PermissionResolver resolver) {
        return new FoundationAuthzService(catalogCache, grantReader, resolver);
    }

    @Bean
    @ConditionalOnProperty(name = "ctsv.auth.enabled", havingValue = "true")
    AdminProtectionGuard adminProtectionGuard(
            JdbcTemplate jdbc, AuthIdentityReadPort authReadPort, Environment env) {
        String issuer = env.getProperty("ctsv.auth.issuer", "");
        return new AdminProtectionGuard(jdbc, authReadPort, issuer);
    }

    @Bean
    @ConditionalOnProperty(name = "ctsv.auth.enabled", havingValue = "true")
    AuthzAdminHttp authzAdminHttp(ObjectMapper objectMapper) {
        return new AuthzAdminHttp(objectMapper);
    }

    @Bean
    @ConditionalOnProperty(name = "ctsv.auth.enabled", havingValue = "true")
    AuthzAdminSupport authzAdminSupport(
            JdbcTemplate jdbc,
            AuthIdentityReadPort authReadPort,
            FoundationAuthzService authzService,
            AuthzAdminHttp http,
            PlatformTransactionManager transactionManager,
            Environment env,
            ObjectProvider<FoundationSyncReadPort> gate) {
        String issuer = env.getProperty("ctsv.auth.issuer", "");
        return new AuthzAdminSupport(jdbc, authReadPort, authzService, http, transactionManager, issuer, gate.getIfAvailable());
    }

    @Bean
    @ConditionalOnProperty(name = "ctsv.auth.enabled", havingValue = "true")
    AuthzGrantAdminService authzGrantAdminService(
            JdbcTemplate jdbc,
            PermissionCatalogCache catalogCache,
            AuthzGrantReader grantReader,
            FoundationAuthzService authzService,
            AdminProtectionGuard adminGuard,
            AuthzAdminSupport support) {
        return new AuthzGrantAdminService(jdbc, catalogCache, grantReader, authzService, adminGuard, support);
    }

    @Bean
    @ConditionalOnProperty(name = "ctsv.auth.enabled", havingValue = "true")
    AuthzCatalogAdminService authzCatalogAdminService(
            JdbcTemplate jdbc,
            PermissionCatalogCache catalogCache,
            AuthzAdminSupport support) {
        return new AuthzCatalogAdminService(jdbc, catalogCache, support);
    }

    @Bean
    @ConditionalOnProperty(name = "ctsv.auth.enabled", havingValue = "true")
    SigningIdentityPort signingIdentityPort(JdbcTemplate jdbc, AuthzAdminSupport support,
            AdminProtectionGuard adminGuard, AuthzGrantReader grantReader) {
        return new SigningIdentityReader(jdbc, support, adminGuard, grantReader);
    }

    @Bean
    @ConditionalOnProperty(name = "ctsv.auth.enabled", havingValue = "true")
    AuthzIdentityAdminService authzIdentityAdminService(
            JdbcTemplate jdbc,
            AuthIdentityReadPort authReadPort,
            AdminProtectionGuard adminGuard,
            AuthzAdminSupport support,
            ObjectProvider<SigningIdentityMutationGuard> signingGuards) {
        return new AuthzIdentityAdminService(jdbc, authReadPort, adminGuard, support, signingGuards.stream().toList());
    }

    @Bean
    @ConditionalOnProperty(name = "ctsv.auth.enabled", havingValue = "true")
    UserAdminService userAdminService(JdbcTemplate db, AuthUserManagementPort auth, AuthzAdminSupport support,
            AdminProtectionGuard guard, AuthzIdentityAdminService identities) {
        return new UserAdminService(db, auth, support, guard, identities);
    }

    @Bean
    @ConditionalOnProperty(name = "ctsv.auth.enabled", havingValue = "true")
    FilterRegistrationBean<AuthzEntryFilter> authzEntryFilter(
            AuthAccess authAccess,
            AuthIdentityReadPort authReadPort,
            AuthzGrantReader grantReader,
            PermissionCatalogCache catalogCache,
            PlatformTransactionManager transactionManager,
            ObjectMapper objectMapper) {
        var filter = new AuthzEntryFilter(
                authAccess, authReadPort, grantReader, catalogCache, transactionManager, objectMapper);
        var registration = new FilterRegistrationBean<>(filter);
        registration.setOrder(ENTRY_FILTER_ORDER);
        registration.addUrlPatterns("/api/ctsv/*");
        return registration;
    }

    @Bean
    @ConditionalOnProperty(name = "ctsv.auth.enabled", havingValue = "true")
    FilterRegistrationBean<CorsFilter> authzAreaCors(Environment env) {
        var origins = Binder.get(env)
                .bind("ctsv.auth.origins", Bindable.listOf(String.class))
                .orElse(List.of());
        var policy = new CorsConfiguration();
        policy.setAllowedOrigins(origins);
        policy.setAllowCredentials(true);
        policy.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        policy.setAllowedHeaders(List.of("Authorization", "Content-Type", "If-Match", "Idempotency-Key"));
        policy.setExposedHeaders(List.of("ETag", "Location", "X-Authz-Revision", "Content-Disposition", "Idempotency-Replayed"));

        var source = new UrlBasedCorsConfigurationSource();
        var urlPatterns = new ArrayList<String>();
        for (var subsystem : SubsystemCode.values()) {
            for (String area : AuthzEntryFilter.AREA_SLUGS) {
                String prefix = "/api/ctsv/" + subsystem.urlSlug() + "/" + area;
                source.registerCorsConfiguration(prefix + "/**", policy);
                source.registerCorsConfiguration(prefix, policy);
                urlPatterns.add(prefix + "/*");
                urlPatterns.add(prefix);
            }
        }
        var signing = new CorsConfiguration(policy);
        signing.addAllowedHeader("X-CSRF-Protection");
        String documents = "/api/ctsv/drl/van-ban";
        source.registerCorsConfiguration(documents + "/**", signing);
        urlPatterns.add(documents + "/*");
        var registration = new FilterRegistrationBean<>(new CorsFilter(source));
        registration.setOrder(CORS_FILTER_ORDER);
        registration.setUrlPatterns(urlPatterns);
        return registration;
    }
}
