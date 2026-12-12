package pbl6.ctsv.foundation.sync;

import java.net.URI;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.transaction.PlatformTransactionManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Verifies SYNC-05 Spring wiring: opt-in only, single primary DataSource, zero background schedulers. */
class SyncOrchestratorConfigTest {

    @Configuration(proxyBeanMethods = false)
    @Import(SyncOrchestratorConfiguration.class)
    static class BaseContext {
        @Bean
        DataSource primaryDataSource() {
            return mock(DataSource.class);
        }

        @Bean
        PlatformTransactionManager transactionManager() {
            return mock(PlatformTransactionManager.class);
        }
    }

    @Test
    void disabledByDefaultRegistersZeroOrchestratorBeans() {
        new ApplicationContextRunner()
                .withUserConfiguration(BaseContext.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(SyncGroupOrchestrator.class);
                    assertThat(context).doesNotHaveBean(SyncDedicatedDataSource.class);
                    assertThat(context.getBeansOfType(DataSource.class)).hasSize(1);
                });
    }

    @Test
    void enabledWiresOrchestratorAndDedicatedHolderWithoutSecondRawDataSourceOrScheduler() {
        new ApplicationContextRunner()
                .withUserConfiguration(BaseContext.class)
                .withPropertyValues(
                        "ctsv.sync.enabled=true",
                        "ctsv.sync.authoritative-source-code=DEV-SIS-SYNC",
                        "ctsv.sync.base-url=http://127.0.0.1:18081",
                        "ctsv.sync.service-key=TEST-ONLY-KEY",
                        "ctsv.sync.expected-database=ctsv_sync_test",
                        "ctsv.sync.expected-instance=DEV2022",
                        "ctsv.sync.jdbc-url=jdbc:sqlserver://localhost:61300;databaseName=ctsv_sync_test;integratedSecurity=true;encrypt=true;trustServerCertificate=true")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(SyncGroupOrchestrator.class);
                    assertThat(context).hasSingleBean(SyncDedicatedDataSource.class);
                    assertThat(context).hasSingleBean(SyncReconciler.class);
                    assertThat(context).hasSingleBean(SyncReadinessInspector.class);
                    // Must NEVER register a second raw DataSource bean or any TaskScheduler!
                    assertThat(context.getBeansOfType(DataSource.class)).hasSize(1);
                    assertThat(context.getBeansOfType(TaskScheduler.class)).isEmpty();
                });
    }

    @Test
    void startupReconcilerHandlesSourceNotOpenAndProviderUnavailableWhileClosingFirstConnectionFirst() throws Exception {
        var config = new SyncOrchestratorConfiguration();
        var props = new SyncOrchestratorProperties(
                false, "DEV-SIS-SYNC", URI.create("http://127.0.0.1:18081"), "KEY",
                "ctsv_sync_test", "DEV2022", null, 30000, 2, 120000, 100);

        // Case 1: authoritative source not active -> closes lookup connection cleanly and does not crash startup.
        DataSource dsNotOpen = mock(DataSource.class);
        Connection connNotOpen = mock(Connection.class);
        PreparedStatement stmtNotOpen = mock(PreparedStatement.class);
        ResultSet rsNotOpen = mock(ResultSet.class);
        when(dsNotOpen.getConnection()).thenReturn(connNotOpen);
        when(connNotOpen.prepareStatement(anyString())).thenReturn(stmtNotOpen);
        when(stmtNotOpen.executeQuery()).thenReturn(rsNotOpen);
        when(rsNotOpen.next()).thenReturn(false);

        try (var dedicated = SyncDedicatedDataSource.wrapExternal(dsNotOpen);
             var orchestrator = new SyncGroupOrchestrator(
                     dsNotOpen, mock(PlatformTransactionManager.class), dedicated,
                     props, new SyncReconciler(), new SyncReadinessInspector())) {
            var listener = config.syncStartupReconciler(dsNotOpen, orchestrator);
            assertThatCode(() -> listener.onApplicationEvent(mock(ApplicationReadyEvent.class)))
                    .doesNotThrowAnyException();
            verify(connNotOpen).close();
        }

        // Case 2: active source found, lookup conn closed BEFORE reconcileStandalone opens second connection and fails with SQLException.
        DataSource dsFail = mock(DataSource.class);
        Connection connLookup = mock(Connection.class);
        PreparedStatement stmtLookup = mock(PreparedStatement.class);
        ResultSet rsLookup = mock(ResultSet.class);
        when(dsFail.getConnection())
                .thenReturn(connLookup)
                .thenThrow(new SQLException("simulated DB timeout during reconcile"));
        when(connLookup.prepareStatement(anyString())).thenReturn(stmtLookup);
        when(stmtLookup.executeQuery()).thenReturn(rsLookup);
        when(rsLookup.next()).thenReturn(true);
        when(rsLookup.getObject(2)).thenReturn(Boolean.TRUE);
        when(rsLookup.getLong(1)).thenReturn(99L);

        try (var dedicated = SyncDedicatedDataSource.wrapExternal(dsFail);
             var orchestrator = new SyncGroupOrchestrator(
                     dsFail, mock(PlatformTransactionManager.class), dedicated,
                     props, new SyncReconciler(), new SyncReadinessInspector())) {
            var listener = config.syncStartupReconciler(dsFail, orchestrator);
            assertThatCode(() -> listener.onApplicationEvent(mock(ApplicationReadyEvent.class)))
                    .doesNotThrowAnyException();
            InOrder order = inOrder(dsFail, connLookup);
            order.verify(dsFail).getConnection();
            order.verify(connLookup).close();
            order.verify(dsFail).getConnection();
        }
    }
}
