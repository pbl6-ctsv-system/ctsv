package pbl6.ctsv.foundation.sync;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DeploySyncTargetTest {
    private static final String TARGET = "default@sqlserver";
    private final Connection connection = mock(Connection.class);
    private final Statement statement = mock(Statement.class);
    private final ResultSet row = mock(ResultSet.class);

    private void fixture() throws SQLException {
        when(connection.createStatement()).thenReturn(statement);
        when(statement.executeQuery(anyString())).thenReturn(row);
        when(row.next()).thenReturn(true);
        when(row.getString(1)).thenReturn("ctsv_demo");
        when(row.getString(3)).thenReturn("sqlserver");
        when(row.getString(4)).thenReturn("sqlserver");
        when(row.getString(5)).thenReturn("MSSQLSERVER");
        when(row.getString(6)).thenReturn("ctsv_demo");
        when(row.getString(7)).thenReturn("ctsv_runtime");
        var metadata = mock(DatabaseMetaData.class);
        when(connection.getMetaData()).thenReturn(metadata);
        when(metadata.getURL()).thenReturn("jdbc:sqlserver://sqlserver:1433;connectRetryCount=0;");
    }

    @Test void acceptsOnlyExplicitDefault() throws SQLException {
        fixture();
        SyncLockProtocol.verifyDedicatedTarget(connection, "ctsv_demo", TARGET);
        assertThrows(IllegalStateException.class, () -> SyncLockProtocol.verifyDedicatedTarget(connection, "ctsv_demo", "DEV2022"));
        when(row.getString(2)).thenReturn("DEV2022");
        SyncLockProtocol.verifyDedicatedTarget(connection, "ctsv_demo", "dev2022");
    }

    @ParameterizedTest @ValueSource(ints={1,2,3,4,5,6,7})
    void rejectsMismatches(int column) throws SQLException {
        fixture();
        when(row.getString(column)).thenReturn("wrong");
        assertThrows(IllegalStateException.class, () -> SyncLockProtocol.verifyDedicatedTarget(connection, "ctsv_demo", TARGET));
        verify(connection, never()).commit();
        verify(statement, never()).executeUpdate(anyString());
    }

    @Test void wrongMachineStopsDispatchAndStartupBeforeAnyLock() throws SQLException {
        fixture();
        when(row.getString(3)).thenReturn("another-machine");
        var data = mock(javax.sql.DataSource.class);
        when(data.getConnection()).thenReturn(connection);
        var manager = mock(org.springframework.transaction.PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenReturn(new org.springframework.transaction.support.SimpleTransactionStatus());
        var props = new SyncOrchestratorProperties(true, "SIMULATED", java.net.URI.create("https://daotao-api:9443"),
                "fixture", "ctsv_demo", TARGET, null, 30000, 2, 120000);
        var pool = SyncDedicatedDataSource.wrapExternal(data);
        try (var orchestrator = new SyncGroupOrchestrator(data, manager, pool, props, new SyncReconciler(),
                mock(SyncReadinessInspector.class), mock(SyncGroupOrchestrator.ResourceRunner.class))) {
            var command = new SyncGroupOrchestrator.DispatchCommand(1, SyncResourceRegistry.Scope.ALL,
                    java.util.List.of(), "D4 synthetic guard test", 1L, java.util.UUID.randomUUID(), "target-test");
            assertThrows(IllegalStateException.class, () -> orchestrator.dispatch(command));
            assertThrows(IllegalStateException.class, () -> orchestrator.reconcileStaleRuns(1, "STARTUP"));
        }
        verify(statement, times(2)).executeQuery(contains("MachineName"));
        verify(connection, never()).prepareStatement(anyString());
        verify(manager).rollback(any());
        verify(manager, never()).commit(any());
    }

    @Test void identityFailureStopsBeforeWrites() throws SQLException {
        fixture();
        when(statement.executeQuery(anyString())).thenThrow(new SQLException("identity unavailable"));
        assertThrows(SQLException.class, () -> SyncLockProtocol.verifyDedicatedTarget(connection, "ctsv_demo", TARGET));
        verify(connection, never()).commit();
    }
}
