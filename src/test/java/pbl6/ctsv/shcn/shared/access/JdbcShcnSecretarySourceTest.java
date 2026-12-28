package pbl6.ctsv.shcn.shared.access;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SuppressWarnings("unchecked")
class JdbcShcnSecretarySourceTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final FoundationSyncReadPort gate = mock(FoundationSyncReadPort.class);
    private final ShcnSecretarySource reader = new JdbcShcnSecretarySource(jdbc, gate, "source", "issuer");
    private final ShcnSecretarySource.Duty duty = new ShcnSecretarySource.Duty(7, 13, 9, "CNTT");

    @BeforeEach void start() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(gate.acquireVerifiedSnapshotGate(Set.of("staff","units")))
            .thenReturn(new FoundationSyncReadPort.VerifiedSourceContext(5, UUID.randomUUID(), null));
    }
    @AfterEach void end() { TransactionSynchronizationManager.clear(); }

    @Test void requiresTransaction() {
        end();
        assertThatThrownBy(() -> reader.resolve(7)).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(gate, jdbc);
    }
    @Test void consistentSnapshotAndNoCachingAcrossRevocation() {
        when(jdbc.query(anyString(), any(RowMapper.class), eq(7L), eq(5L), eq("source"), eq("issuer")))
                .thenReturn(List.of(duty), List.of());
        assertThat(reader.resolve(7)).containsExactly(duty);
        assertThat(reader.resolve(7)).isEmpty();
        var order = inOrder(gate, jdbc);
        for (int i=0; i<2; i++) {
            order.verify(gate).acquireVerifiedSnapshotGate(Set.of("staff","units"));
            order.verify(jdbc).query(anyString(), any(RowMapper.class), eq(7L), eq(5L), eq("source"), eq("issuer"));
        }
    }
    @Test void rejectsAmbiguousDuty() {
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of(duty,duty));
        assertThatThrownBy(() -> reader.resolve(7)).isInstanceOf(ShcnParticipantRolePort.Failure.class);
    }
    @Test void unavailableSnapshotFailsClosed() {
        when(gate.acquireVerifiedSnapshotGate(any())).thenThrow(new FoundationSyncReadPort.ReadUnavailable("SYNC_BASELINE_REQUIRED","test"));
        assertThatThrownBy(() -> reader.resolve(7)).isInstanceOf(ShcnParticipantRolePort.Failure.class);
        verifyNoInteractions(jdbc);
    }
    @Test void databaseFailureCannotSupplyDuty() {
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenThrow(new DataAccessResourceFailureException("test"));
        assertThatThrownBy(() -> reader.resolve(7)).isInstanceOf(ShcnParticipantRolePort.Failure.class);
    }
}
