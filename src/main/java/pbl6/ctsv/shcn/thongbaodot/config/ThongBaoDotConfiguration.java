package pbl6.ctsv.shcn.thongbaodot.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.shcn.shared.access.ShcnNoticeAccess;
import pbl6.ctsv.shared.files.*;
import pbl6.ctsv.shcn.dotsinhhoat.repository.*;
import pbl6.ctsv.shcn.dotsinhhoat.validation.MauRequests;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningOptions;
import pbl6.ctsv.shcn.thongbaodot.reference.*;
import pbl6.ctsv.shcn.thongbaodot.repository.ThongBaoDotRepository;
import pbl6.ctsv.shcn.thongbaodot.service.ThongBaoDotService;
import pbl6.ctsv.shcn.thongbaodot.pdf.*;
import pbl6.ctsv.shcn.thongbaodot.signing.ShcnThongBaoFileReadPolicy;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "ctsv.shcn.persistence.enabled", havingValue = "true")
public class ThongBaoDotConfiguration {
    // This module is the only multipart consumer. Business preflight still enforces the merged decimal limit.
    @Bean
    jakarta.servlet.MultipartConfigElement shcnThongBaoMultipartLimits() {
        return new jakarta.servlet.MultipartConfigElement("", 10_000_000, 11_048_576, 0);
    }

    @Bean
    ThongBaoDotReferencePort shcnThongBaoReference(JdbcTemplate jdbc,
            @Value("${ctsv.shcn.dot.source-code:${ctsv.shcn.phan-cong-khoa.source-code:}}") String source) {
        return new JdbcThongBaoDotReference(jdbc, source);
    }

    @Bean
    ThongBaoDotRepository shcnThongBaoRepository(EntityManager em, JdbcTemplate jdbc) {
        return new ThongBaoDotRepository(em, jdbc);
    }

    @Bean
    ShcnNoticeAccess shcnNoticeAccess(FoundationAuthzPort authz) {
        return new ShcnNoticeAccess(authz);
    }

    @Bean
    ShcnThongBaoFileReadPolicy shcnThongBaoFileReadPolicy(ShcnNoticeAccess access, ThongBaoDotRepository repo) {
        return new ShcnThongBaoFileReadPolicy(access, repo);
    }

    @Bean
    ThongBaoDotService shcnThongBaoService(PlatformTransactionManager tx, FoundationAccess identity,
            ThongBaoDotReferencePort ref, ThongBaoDotRepository repo, DotRepository dots,
            MauRepository templates, MauRequests validator, ObjectProvider<ManagedFiles> files,
            org.springframework.core.env.Environment env, ObjectMapper json, ShcnNoticeAccess access) {
        return new ThongBaoDotService(tx, identity, ref, repo, dots, templates, validator,
                files.getIfAvailable(), new PhuLucLichPdfGenerator(), new ThongBaoPdfMerger(),
                new LichHopExcelExporter(), new PhanCongSigningOptions(env), json, Clock.systemUTC(), access);
    }
}
