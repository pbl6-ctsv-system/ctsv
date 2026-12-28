package pbl6.ctsv.shcn.phathanh.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.shared.access.ShcnManagementAccess;
import pbl6.ctsv.shcn.dotsinhhoat.reference.DotReference;
import pbl6.ctsv.shcn.dotsinhhoat.repository.*;
import pbl6.ctsv.shcn.dotsinhhoat.validation.MauRequests;
import pbl6.ctsv.shcn.phathanh.repository.*;
import pbl6.ctsv.shcn.phathanh.service.PhatHanhDotService;
import pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "ctsv.shcn.persistence.enabled", havingValue = "true")
public class PhatHanhConfiguration {
    @Bean
    PhatHanhRepository shcnPhatHanhRepository(EntityManager em, JdbcTemplate jdbc, ObjectMapper json,
            Environment env) {
        return new PhatHanhRepository(em, jdbc, json,
                env.getProperty("ctsv.shcn.dot.source-code",
                        env.getProperty("ctsv.shcn.phan-cong-khoa.source-code")),
                env.getProperty("ctsv.auth.issuer"));
    }

    @Bean
    ShcnNotificationWriter shcnNotificationWriter(JdbcTemplate jdbc) {
        return new ShcnNotificationWriter(jdbc);
    }

    @Bean
    PhatHanhDotService shcnPhatHanhService(PlatformTransactionManager manager, FoundationAccess access,
            DotRepository dots, MauRepository templates, MauRequests validator, DotReference audience,
            ShcnParticipantRolePort roles, PhatHanhRepository repo, ShcnNotificationWriter writer,
            ShcnManagementAccess permissions) {
        return new PhatHanhDotService(manager, access, dots, templates, validator, audience, roles, repo,
                writer, Clock.systemUTC(), permissions);
    }
}
