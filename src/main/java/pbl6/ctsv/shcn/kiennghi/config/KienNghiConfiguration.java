package pbl6.ctsv.shcn.kiennghi.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import pbl6.ctsv.shcn.shared.access.ShcnRecommendationAccess;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import java.time.Clock;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.bind.*;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.cors.*;
import org.springframework.web.filter.CorsFilter;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.dotsinhhoat.validation.DotRequests;
import pbl6.ctsv.shcn.kiennghi.excel.KienNghiExcelExporter;
import pbl6.ctsv.shcn.kiennghi.reference.*;
import pbl6.ctsv.shcn.kiennghi.repository.KienNghiRepository;
import pbl6.ctsv.shcn.kiennghi.service.KienNghiService;
import pbl6.ctsv.shcn.kiennghi.validation.KienNghiRequests;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "ctsv.shcn.persistence.enabled", havingValue = "true")
public class KienNghiConfiguration {
    @Bean
    KienNghiRepository shcnKienNghiRepository(EntityManager em, JdbcTemplate jdbc) {
        return new KienNghiRepository(em, jdbc);
    }

    @Bean
    KienNghiUnitReferencePort shcnKienNghiUnits(JdbcTemplate jdbc, Environment env) {
        return new JdbcKienNghiUnitReference(jdbc, env.getProperty("ctsv.shcn.phan-cong-khoa.source-code"));
    }

    @Bean
    KienNghiExcelExporter shcnKienNghiExcel() {
        return new KienNghiExcelExporter();
    }

    @Bean
    KienNghiRequests shcnKienNghiRequests(DotRequests requests) {
        return new KienNghiRequests(requests);
    }

    @Bean
    ShcnRecommendationAccess shcnRecommendationAccess(FoundationAuthzPort authz) {
        return new ShcnRecommendationAccess(authz);
    }

    @Bean
    KienNghiService shcnKienNghiService(PlatformTransactionManager tx, FoundationAccess identity,
            ShcnRecommendationAccess access, KienNghiRepository repo, KienNghiUnitReferencePort units,
            ObjectMapper json, KienNghiExcelExporter excel) {
        return new KienNghiService(tx, identity, access, repo, units, json, excel, Clock.systemUTC());
    }

    /** Round routes already use DotConfiguration's CORS policy. This filter covers both recommendation lookups. */
    @Bean
    FilterRegistrationBean<CorsFilter> shcnKienNghiUnitCors(Environment env) {
        var policy = new CorsConfiguration();
        policy.setAllowedOrigins(
                Binder.get(env).bind("ctsv.auth.origins", Bindable.listOf(String.class)).orElse(List.of()));
        policy.setAllowedMethods(List.of("GET", "OPTIONS"));
        policy.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept"));
        policy.setAllowCredentials(true);
        policy.setMaxAge(600L);
        var source = new UrlBasedCorsConfigurationSource();
        var paths = List.of("/api/shcn/tra-cuu/don-vi-xu-ly", "/api/shcn/tra-cuu/dot-da-phat-hanh");
        paths.forEach(path -> source.registerCorsConfiguration(path, policy));
        var filter = new FilterRegistrationBean<>(new CorsFilter(source));
        filter.addUrlPatterns(paths.toArray(String[]::new));
        return filter;
    }
}
