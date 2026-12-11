package pbl6.ctsv.shcn.shared.access;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Boundary/configuration only; role and source behavior is verified by SQL IT. */
class JdbcShcnParticipantRoleAdapterTest {
    final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    JdbcShcnParticipantRoleAdapter adapter(String code){return new JdbcShcnParticipantRoleAdapter(jdbc,new ObjectMapper(),code,"https://issuer.example.invalid");}
    @AfterEach void clear(){TransactionSynchronizationManager.setActualTransactionActive(false);}
    @Test void refusesReadsOutsideTheCallersTransaction(){
        assertThatThrownBy(()->adapter("SIS").resolveStaffIdentity(7)).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(jdbc);
    }
    @Test void missingSourceConfigurationNeverSelectsAnotherSource(){
        TransactionSynchronizationManager.setActualTransactionActive(true);
        assertThatThrownBy(()->adapter(null).resolveStaffIdentity(7)).isInstanceOf(ShcnParticipantRolePort.Failure.class);
        verifyNoInteractions(jdbc);
    }
    @Test void ambiguousSourceIsA503RatherThanEmptyAuthorization(){
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(jdbc.query(anyString(),any(RowMapper.class),eq("SIS"))).thenReturn(List.of(1L,2L));
        assertThatThrownBy(()->adapter("SIS").resolveStaffIdentity(7))
            .isInstanceOfSatisfying(ShcnParticipantRolePort.Failure.class,f->assertThat(f.status()).isEqualTo(503));
    }
    @Test void emptyBatchAvoidsSemesterAndRoleQueries(){
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(jdbc.query(anyString(),any(RowMapper.class),eq("SIS"))).thenReturn(List.of(1L));
        assertThat(adapter("SIS").findActiveClassPresidentsByClasses("2610",List.of())).isEmpty();
        verify(jdbc,times(1)).query(anyString(),any(RowMapper.class),eq("SIS"));verifyNoMoreInteractions(jdbc);
    }
    @Test void participantBeanFollowsTheExistingModuleToggle(){
        var runner=new ApplicationContextRunner().withUserConfiguration(ShcnParticipantAccessConfiguration.class)
            .withBean(JdbcTemplate.class,()->jdbc).withBean(ObjectMapper.class,ObjectMapper::new);
        runner.withPropertyValues("ctsv.shcn.persistence.enabled=false").run(c->assertThat(c).doesNotHaveBean(ShcnParticipantRolePort.class));
        runner.withPropertyValues("ctsv.shcn.persistence.enabled=true").run(c->assertThat(c).hasSingleBean(ShcnParticipantRolePort.class));
    }
}
