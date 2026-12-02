package pbl6.ctsv.foundation.authz;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuthzTestDatabaseTest {
    @Test void upgradeRejectsAnyMilestoneOutsideTheAuthorizedSequenceBeforeConnecting() {
        for (String version : new String[]{"26","58","67","latest"})
            assertThatThrownBy(() -> AuthzTestDatabase.migrateUpgrade(version))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("59 through 66");
    }
    @Test void everyAuthorizedMilestoneStillRequiresOptInBeforeConnecting() {
        withOptIn("false", () -> {
            for (String version : new String[]{"59","60","61","62","63","64","65","66"})
                assertThatThrownBy(() -> AuthzTestDatabase.migrateUpgrade(version))
                        .isInstanceOf(IllegalStateException.class).hasMessageContaining("opt-in");
        });
    }

    @Test void optInIsRequiredBeforeOpeningConnection() {
        withOptIn("false", () -> assertThatThrownBy(() -> AuthzTestDatabase.source(AuthzTestDatabase.FRESH))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("opt-in"));
    }

    @Test void devAndHistoricalTargetsAreRejectedEvenWithOptIn() {
        withOptIn("true", () -> {
            for (String name : new String[]{"ctsv_dev", "ctsv_drl_fresh_test", "master", "CTSV_AUTHZ_FRESH_TEST"})
                assertThatThrownBy(() -> AuthzTestDatabase.source(name))
                        .isInstanceOf(IllegalStateException.class).hasMessageContaining("allowlisted");
        });
    }

    void withOptIn(String value, Runnable action) {
        String previous = System.getProperty("authz.test.enabled");
        try { System.setProperty("authz.test.enabled",value); action.run(); }
        finally {
            if (previous == null) System.clearProperty("authz.test.enabled");
            else System.setProperty("authz.test.enabled",previous);
        }
    }
}
