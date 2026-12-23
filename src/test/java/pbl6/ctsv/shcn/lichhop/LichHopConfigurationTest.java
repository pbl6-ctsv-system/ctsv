package pbl6.ctsv.shcn.lichhop;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.shcn.dotsinhhoat.repository.DotRepository;
import pbl6.ctsv.shcn.lichhop.config.*;
import pbl6.ctsv.shcn.lichhop.service.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class LichHopConfigurationTest {
    @Test void wiresLocalPortsServiceExecutorAndLazyRunnerWithoutConnectingToSql(){
        var source=mock(DataSource.class);
        new ApplicationContextRunner().withUserConfiguration(LichHopConfiguration.class)
            .withConfiguration(AutoConfigurations.of(LichHopSchedulingConfiguration.class))
            .withPropertyValues("ctsv.shcn.persistence.enabled=true")
            .withBean(JdbcTemplate.class,()->new JdbcTemplate(source)).withBean(ObjectMapper.class,ObjectMapper::new)
            .withBean(EntityManager.class,()->mock(EntityManager.class)).withBean(PlatformTransactionManager.class,LichHopServiceTest.LocalTx::new)
            .withBean(FoundationAuthzPort.class,()->mock(FoundationAuthzPort.class))
            .withBean(FoundationAccess.class,()->mock(FoundationAccess.class)).withBean(DotRepository.class,()->mock(DotRepository.class))
            .run(context->assertThat(context).hasNotFailed().hasSingleBean(LichHopService.class).hasSingleBean(LichHopAsyncRunner.class));
        try{verify(source,never()).getConnection();}catch(java.sql.SQLException e){throw new AssertionError(e);}
    }
}
