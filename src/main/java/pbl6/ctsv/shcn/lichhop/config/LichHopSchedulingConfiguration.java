package pbl6.ctsv.shcn.lichhop.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.*;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.shcn.lichhop.adapter.*;
import pbl6.ctsv.shcn.lichhop.port.*;

// Deferred until application/provider bean definitions exist, so missing-bean checks are reliable.
@AutoConfiguration(after = { JdbcTemplateAutoConfiguration.class, JacksonAutoConfiguration.class })
@ConditionalOnProperty(name = "ctsv.shcn.persistence.enabled", havingValue = "true")
@EnableConfigurationProperties(LichHopSchedulingProperties.class)
public class LichHopSchedulingConfiguration {
    private JdbcTemplate reader(JdbcTemplate shared, LichHopSchedulingProperties properties) {
        properties.validate();
        var reader = new JdbcTemplate(java.util.Objects.requireNonNull(shared.getDataSource()));
        reader.setQueryTimeout(properties.getQueryTimeoutSeconds());
        return reader;
    }

    @Bean
    @ConditionalOnMissingBean(GvcnTimetablePort.class)
    GvcnTimetablePort shcnGvcnTimetablePort(JdbcTemplate jdbc, ObjectMapper json,
            LichHopSchedulingProperties properties,
            @Value("${ctsv.shcn.scheduling.source-code:${ctsv.shcn.dot.source-code:${ctsv.shcn.phan-cong-khoa.source-code:}}}") String source) {
        return new JdbcGvcnTimetableAdapter(reader(jdbc, properties), json, properties, source);
    }

    @Bean
    @ConditionalOnMissingBean(RoomAllocationPort.class)
    RoomAllocationPort shcnRoomAllocationPort(JdbcTemplate jdbc, LichHopSchedulingProperties properties,
            @Value("${ctsv.shcn.scheduling.source-code:${ctsv.shcn.dot.source-code:${ctsv.shcn.phan-cong-khoa.source-code:}}}") String source) {
        return new JdbcLocalRoomAllocationAdapter(reader(jdbc, properties), properties, source);
    }
}
