package pbl6.ctsv.shcn.shared.access;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.util.List;
import java.util.UUID;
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
    @Test void classPresidentWithoutEmailIsStillSelectable() throws Exception {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(jdbc.query(anyString(), any(RowMapper.class), eq("SIS"))).thenReturn(List.of(1L));
        when(jdbc.query(anyString(), any(RowMapper.class), eq(1L), eq("2610"))).thenReturn(List.of(2L));
        var row = mock(ResultSet.class);
        when(row.getLong(1)).thenReturn(11L);
        when(row.getLong(2)).thenReturn(12L);
        when(row.getString(3)).thenReturn(UUID.randomUUID().toString());
        when(row.getString(4)).thenReturn("000000012");
        when(row.getString(5)).thenReturn("Synthetic student");
        when(row.getString(6)).thenReturn(null);
        when(row.getString(7)).thenReturn("L01");
        when(jdbc.query(argThat((String sql)->sql.contains("u.dia_chi_email")&&sql.contains("MAX(a.hp_dang_ky)>0")&&sql.contains("FROM eligible e")&&sql.contains("officer.hoc_ky_id=e.hoc_ky_id")&&sql.contains("officer.lop_id=e.class_id")), any(RowMapper.class), eq(1L), eq(2L), anyString(), anyString())).thenAnswer(call ->
                    List.of(call.getArgument(1, RowMapper.class).mapRow(row, 0)));
        var result = adapter("SIS").findActiveClassPresidentsByClasses("2610", List.of("L01"));
        assertThat(result.get("L01")).singleElement().satisfies(person -> {
            assertThat(person.userId()).isEqualTo(11L);
            assertThat(person.email()).isNull();
        });
    }
    @Test void aUserOutsideTheSemesterRosterGetsNoStudentOrPresidentAccess(){
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(jdbc.query(anyString(),any(RowMapper.class),eq("SIS"))).thenReturn(List.of(1L));
        when(jdbc.query(anyString(),any(RowMapper.class),eq(1L),eq("2610"))).thenReturn(List.of(2L));
        assertThat(adapter("SIS").resolveStudentClass(3,"2610")).isEmpty();
        verify(jdbc).query(argThat((String sql)->sql.contains("FROM eligible e")
            &&sql.contains("MAX(a.hp_dang_ky)>0")&&sql.contains("WHERE e.nguoi_dung_id=?")),
            any(RowMapper.class),eq(1L),eq(2L),eq(3L));
    }
    @Test void participantBeanFollowsTheExistingModuleToggle(){
        var runner=new ApplicationContextRunner().withUserConfiguration(ShcnParticipantAccessConfiguration.class)
            .withBean(org.springframework.transaction.PlatformTransactionManager.class,()->mock(org.springframework.transaction.PlatformTransactionManager.class))
             .withBean(pbl6.ctsv.foundation.api.FoundationAuthzPort.class,()->mock(pbl6.ctsv.foundation.api.FoundationAuthzPort.class))
            .withBean(pbl6.ctsv.foundation.api.FoundationSyncReadPort.class,()->mock(pbl6.ctsv.foundation.api.FoundationSyncReadPort.class))
            .withBean(pbl6.ctsv.foundation.api.StaffReferenceSource.class,()->mock(pbl6.ctsv.foundation.api.StaffReferenceSource.class))
            .withBean(JdbcTemplate.class,()->jdbc).withBean(ObjectMapper.class,ObjectMapper::new);
        runner.withPropertyValues("ctsv.shcn.persistence.enabled=false").run(c->assertThat(c).doesNotHaveBean(ShcnParticipantRolePort.class));
        runner.withPropertyValues("ctsv.shcn.phan-cong-khoa.source-code=TEST-SIS","ctsv.auth.issuer=https://issuer.test","ctsv.shcn.persistence.enabled=true").run(c->assertThat(c).hasSingleBean(ShcnParticipantRolePort.class));
    }
}
