package pbl6.ctsv.shcn.baocaokhoa.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import pbl6.ctsv.shcn.shared.access.ShcnRecommendationAccess;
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
import pbl6.ctsv.shcn.baocaokhoa.repository.BaoCaoKhoaRepository;
import pbl6.ctsv.shcn.baocaokhoa.service.*;
import pbl6.ctsv.shcn.baocaokhoa.validation.BaoCaoKhoaRequests;
import pbl6.ctsv.shcn.bienbanlop.repository.BienBanLopRepository;
import pbl6.ctsv.shcn.dotsinhhoat.repository.MauRepository;
import pbl6.ctsv.shcn.dotsinhhoat.validation.DotRequests;
import pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort;
import pbl6.ctsv.shcn.xemlich.repository.XemLichRepository;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "ctsv.shcn.persistence.enabled", havingValue = "true")
public class BaoCaoKhoaConfiguration {
    @Bean
    BaoCaoKhoaRepository shcnBaoCaoKhoaRepository(EntityManager em, JdbcTemplate jdbc, ObjectMapper json,
            BienBanLopRepository minutes, ShcnRecommendationAccess recommendations,
            pbl6.ctsv.shcn.shared.access.ShcnFacultyAccess facultyAccess) {
        return new BaoCaoKhoaRepository(em, jdbc, json, minutes, recommendations, facultyAccess);
    }

    @Bean
    BaoCaoKhoaSnapshot shcnBaoCaoKhoaSnapshot(ObjectMapper json) {
        return new BaoCaoKhoaSnapshot(json);
    }

    @Bean
    BaoCaoKhoaRequests shcnBaoCaoKhoaRequests(DotRequests requests) {
        return new BaoCaoKhoaRequests(requests);
    }

    @Bean
    BaoCaoKhoaService shcnBaoCaoKhoaService(PlatformTransactionManager tx, FoundationAccess identity,
            ShcnParticipantRolePort roles, XemLichRepository participants, BaoCaoKhoaRepository repo,
            MauRepository templates, BaoCaoKhoaSnapshot snapshot) {
        return new BaoCaoKhoaService(tx, identity, roles, participants, repo, templates, snapshot,
                Clock.systemUTC());
    }

    @Bean
    FilterRegistrationBean<CorsFilter> shcnBaoCaoKhoaCors(Environment env) {
        var policy = new CorsConfiguration();
        policy.setAllowedOrigins(
                Binder.get(env).bind("ctsv.auth.origins", Bindable.listOf(String.class)).orElse(List.of()));
        policy.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "OPTIONS"));
        policy.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept", "X-CSRF-Protection"));
        policy.setAllowCredentials(true);
        policy.setMaxAge(600L);
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/shcn/bao-cao-khoa/**", policy);
        var filter = new FilterRegistrationBean<>(new CorsFilter(source));
        filter.addUrlPatterns("/api/shcn/bao-cao-khoa/*");
        return filter;
    }
}
