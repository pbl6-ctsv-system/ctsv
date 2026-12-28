package pbl6.ctsv.shcn.lichhop.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.shcn.shared.access.ShcnSchedulingAccess;
import pbl6.ctsv.shcn.dotsinhhoat.repository.DotRepository;
import pbl6.ctsv.shcn.lichhop.port.*;
import pbl6.ctsv.shcn.lichhop.reference.*;
import pbl6.ctsv.shcn.lichhop.repository.LichHopRepository;
import pbl6.ctsv.shcn.lichhop.service.*;
import pbl6.ctsv.shcn.lichhop.validation.LichHopRequests;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "ctsv.shcn.persistence.enabled", havingValue = "true")
public class LichHopConfiguration {
    @Bean
    LichHopRequests shcnLichHopRequests(ObjectMapper json) {
        return new LichHopRequests(json);
    }

    @Bean
    LichHopRepository shcnLichHopRepository(EntityManager em, JdbcTemplate jdbc, ObjectMapper json) {
        return new LichHopRepository(em, jdbc, json);
    }

    @Bean
    LichHopReference shcnLichHopReference(JdbcTemplate jdbc,
            @Value("${ctsv.shcn.scheduling.source-code:${ctsv.shcn.dot.source-code:${ctsv.shcn.phan-cong-khoa.source-code:}}}") String source) {
        return new JdbcLichHopReference(jdbc, source);
    }

    @Bean(name = "shcnLichHopExecutor")
    ThreadPoolTaskExecutor shcnLichHopExecutor() {
        var executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(32);
        executor.setThreadNamePrefix("shcn-scheduling-");
        executor.setWaitForTasksToCompleteOnShutdown(false);
        return executor;
    }

    @Bean
    ShcnSchedulingAccess shcnSchedulingAccess(FoundationAuthzPort authz) {
        return new ShcnSchedulingAccess(authz);
    }

    @Bean
    LichHopService shcnLichHopService(PlatformTransactionManager manager, FoundationAccess access,
            LichHopReference reference, DotRepository dots, LichHopRepository repo, GvcnTimetablePort teachers,
            RoomAllocationPort rooms, LichHopSchedulingProperties settings,
            ObjectProvider<LichHopAsyncRunner> runner, ShcnSchedulingAccess permissions) {
        return new LichHopService(manager, access, reference, dots, repo, teachers, rooms, settings,
                Clock.systemUTC(), job -> runner.getObject().submit(job), permissions);
    }

    @Bean
    LichHopAsyncRunner shcnLichHopRunner(LichHopService service,
            @Qualifier("shcnLichHopExecutor") ThreadPoolTaskExecutor executor,
            LichHopSchedulingProperties settings) {
        return new LichHopAsyncRunner(service, executor, settings);
    }
}
