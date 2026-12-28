package pbl6.ctsv.shcn.xemlich.config;

import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import com.fasterxml.jackson.databind.ObjectMapper;
import pbl6.ctsv.shcn.shared.access.ShcnFacultyAccess;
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
import pbl6.ctsv.shcn.lichhop.repository.LichHopRepository;
import pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort;
import pbl6.ctsv.shcn.xemlich.repository.XemLichRepository;
import pbl6.ctsv.shcn.xemlich.service.XemLichService;
import pbl6.ctsv.shcn.xemlich.validation.XemLichRequests;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "ctsv.shcn.persistence.enabled", havingValue = "true")
public class XemLichConfiguration {
    @Bean
    XemLichRepository shcnXemLichRepository(JdbcTemplate jdbc, ObjectMapper json, Environment env,
            pbl6.ctsv.shcn.shared.access.ShcnParticipantAuthorization authority) {
        return new XemLichRepository(jdbc, json, env.getProperty("ctsv.shcn.phan-cong-khoa.source-code"),
                authority);
    }

    @Bean
    XemLichRequests shcnXemLichRequests() {
        return new XemLichRequests();
    }

    @Bean
    XemLichService shcnXemLichService(PlatformTransactionManager tx, FoundationAccess access,
            ShcnParticipantRolePort roles, XemLichRepository repo, LichHopRepository schedules,
            ShcnFacultyAccess faculty, FoundationAuthzPort authz) {
        return new XemLichService(tx, access, roles, repo, schedules, faculty, authz);
    }

    @Bean
    FilterRegistrationBean<CorsFilter> shcnXemLichCors(Environment env) {
        var p = new CorsConfiguration();
        p.setAllowedOrigins(
                Binder.get(env).bind("ctsv.auth.origins", Bindable.listOf(String.class)).orElse(List.of()));
        p.setAllowedMethods(List.of("GET", "OPTIONS"));
        p.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept", "X-CSRF-Protection"));
        p.setAllowCredentials(true);
        p.setMaxAge(600L);
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/shcn/lich-cua-toi", p);
        source.registerCorsConfiguration("/api/shcn/lich-cua-toi/**", p);
        var bean = new FilterRegistrationBean<>(new CorsFilter(source));
        bean.addUrlPatterns("/api/shcn/lich-cua-toi", "/api/shcn/lich-cua-toi/*");
        return bean;
    }
}
