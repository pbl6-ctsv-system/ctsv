package pbl6.ctsv.shcn.lichhop;

import com.fasterxml.jackson.databind.ObjectMapper;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.shcn.lichhop.config.*;
import pbl6.ctsv.shcn.lichhop.port.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Spring binding/bean replacement only; the datasource never connects. */
class LichHopSchedulingConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(LichHopSchedulingConfiguration.class))
        .withBean(JdbcTemplate.class, () -> new JdbcTemplate(mock(DataSource.class)))
        .withBean(ObjectMapper.class, ObjectMapper::new);

    @Test void disabledPersistenceDoesNotRegisterSchedulingPorts() {
        runner.run(context -> assertThat(context).doesNotHaveBean(GvcnTimetablePort.class).doesNotHaveBean(RoomAllocationPort.class));
    }
    @Test void enabledPersistenceBindsAndRegistersBothPorts() {
        runner.withPropertyValues("ctsv.shcn.persistence.enabled=true", "ctsv.shcn.scheduling.fallback-buildings=S,B")
            .run(context -> {
                assertThat(context).hasNotFailed().hasSingleBean(GvcnTimetablePort.class).hasSingleBean(RoomAllocationPort.class);
                assertThat(context.getBean(LichHopSchedulingProperties.class).getFallbackBuildings()).containsExactly("S", "B");
            });
    }
    @Test void invalidSessionConfigurationPreventsSchedulingStartup() {
        runner.withPropertyValues("ctsv.shcn.persistence.enabled=true", "ctsv.shcn.scheduling.afternoon-periods=5,6,7,8,9,10")
            .run(context -> assertThat(context).hasFailed());
    }
    @Test void futureProviderBeansReplaceJdbcWithoutChangingConsumers() {
        runner.withUserConfiguration(FutureProvider.class).withPropertyValues("ctsv.shcn.persistence.enabled=true")
            .run(context -> {
                assertThat(context).hasNotFailed().hasSingleBean(GvcnTimetablePort.class).hasSingleBean(RoomAllocationPort.class);
                assertThat(context.getBean(GvcnTimetablePort.class)).isSameAs(context.getBean("futureTeachers"));
                assertThat(context.getBean(RoomAllocationPort.class)).isSameAs(context.getBean("futureRooms"));
            });
    }
    @Configuration(proxyBeanMethods = false)
    static class FutureProvider {
        @Bean GvcnTimetablePort futureTeachers() { return mock(GvcnTimetablePort.class); }
        @Bean RoomAllocationPort futureRooms() { return mock(RoomAllocationPort.class); }
    }
}
