package pbl6.ctsv.shcn.bienbanlop.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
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
import pbl6.ctsv.shcn.bienbanlop.repository.BienBanLopRepository;
import pbl6.ctsv.shcn.bienbanlop.service.BienBanLopService;
import pbl6.ctsv.shcn.bienbanlop.validation.*;
import pbl6.ctsv.shcn.dotsinhhoat.repository.MauRepository;
import pbl6.ctsv.shcn.dotsinhhoat.validation.DotRequests;
import pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort;
import pbl6.ctsv.shcn.xemlich.repository.XemLichRepository;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "ctsv.shcn.persistence.enabled", havingValue = "true")
public class BienBanLopConfiguration {
    @Bean
    BienBanLopRepository shcnBienBanLopRepository(EntityManager em, JdbcTemplate jdbc, ObjectMapper json) {
        return new BienBanLopRepository(em, jdbc, json);
    }

    @Bean
    BienBanLopValidator shcnBienBanLopValidator() {
        return new BienBanLopValidator();
    }

    @Bean
    BienBanLopRequests shcnBienBanLopRequests(DotRequests requests, BienBanLopValidator validator) {
        return new BienBanLopRequests(requests, validator);
    }

    @Bean
    BienBanLopService shcnBienBanLopService(PlatformTransactionManager tx, FoundationAccess access,
            ShcnParticipantRolePort roles, XemLichRepository participants, BienBanLopRepository repo,
            MauRepository templates, BienBanLopValidator validator) {
        return new BienBanLopService(tx, access, roles, participants, repo, templates, validator,
                Clock.systemUTC());
    }

    @Bean
    FilterRegistrationBean<CorsFilter> shcnBienBanLopCors(Environment env) {
        var p = new CorsConfiguration();
        p.setAllowedOrigins(
                Binder.get(env).bind("ctsv.auth.origins", Bindable.listOf(String.class)).orElse(List.of()));
        p.setAllowedMethods(List.of("GET", "PUT", "POST", "OPTIONS"));
        p.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept", "X-CSRF-Protection"));
        p.setAllowCredentials(true);
        p.setMaxAge(600L);
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/shcn/bien-ban-lop", p);
        source.registerCorsConfiguration("/api/shcn/bien-ban-lop/**", p);
        var filter = new FilterRegistrationBean<>(new CorsFilter(source));
        filter.addUrlPatterns("/api/shcn/bien-ban-lop", "/api/shcn/bien-ban-lop/*");
        return filter;
    }
}
