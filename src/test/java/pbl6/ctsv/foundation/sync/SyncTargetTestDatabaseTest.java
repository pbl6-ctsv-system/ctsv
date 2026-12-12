package pbl6.ctsv.foundation.sync;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SyncTargetTestDatabaseTest {

    @Test
    void refusesToOpenWithoutExplicitSyncOptIn() {
        String previous = System.getProperty("sync.test.enabled");
        try {
            System.clearProperty("sync.test.enabled");
            assertThatThrownBy(SyncTargetTestDatabase::dataSource)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("-Dsync.test.enabled=true");
        } finally {
            if (previous != null) {
                System.setProperty("sync.test.enabled", previous);
            }
        }
    }

    @Test
    void resolvesVerifiedTcpPortAndRejectsInvalidValues() {
        assertThat(SyncTargetTestDatabase.resolvePort("61300", null)).isEqualTo("61300");
        assertThat(SyncTargetTestDatabase.resolvePort(null, "1433")).isEqualTo("1433");
        assertThat(SyncTargetTestDatabase.resolvePort(" ", "61300")).isEqualTo("61300");

        for (String bad : new String[] {null, "", "0", "70000", "abc", "1433;databaseName=ctsv_dev"}) {
            assertThatThrownBy(() -> SyncTargetTestDatabase.resolvePort(bad, null))
                    .isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void targetsDedicatedCtsvSyncTestDatabaseNeverDev() {
        assertThat(SyncTargetTestDatabase.DATABASE_NAME).isEqualTo("ctsv_sync_test");
        assertThat(SyncTargetTestDatabase.DATABASE_NAME).isNotEqualTo("ctsv_dev");
        assertThat(SyncTargetTestDatabase.DATABASE_NAME).isNotEqualTo("sis_dev");
    }
}
