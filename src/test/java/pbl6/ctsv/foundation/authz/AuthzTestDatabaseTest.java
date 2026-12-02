package pbl6.ctsv.foundation.authz;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuthzTestDatabaseTest {

    @Test
    void upgradeRejectsAnyMilestoneOutsideAuthorizedRangeBeforeConnecting() {
        String[] invalidVersions = {"26", "58", Integer.toString(AuthzTestDatabase.LATEST_VERSION + 1), "latest"};
        for (String version : invalidVersions) {
            assertThatThrownBy(() -> AuthzTestDatabase.migrateUpgrade(version))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining(AuthzTestDatabase.MIN_UPGRADE_VERSION + " through " + AuthzTestDatabase.LATEST_VERSION);
        }
    }

    @Test
    void everyAuthorizedMilestoneRequiresOptInBeforeConnecting() {
        withOptIn("false", () -> {
            for (int version = AuthzTestDatabase.MIN_UPGRADE_VERSION;
                 version <= AuthzTestDatabase.LATEST_VERSION;
                 version++) {
                String milestone = Integer.toString(version);
                assertThatThrownBy(() -> AuthzTestDatabase.migrateUpgrade(milestone))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("opt-in");
            }
        });
    }

    @Test
    void optInIsRequiredBeforeOpeningConnection() {
        withOptIn("false", () -> assertThatThrownBy(() -> AuthzTestDatabase.source(AuthzTestDatabase.FRESH))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("opt-in"));
    }

    @Test
    void devAndHistoricalTargetsAreRejectedEvenWithOptIn() {
        withOptIn("true", () -> {
            for (String disallowedTarget : new String[]{"ctsv_dev", "ctsv_drl_fresh_test", "master", "CTSV_AUTHZ_FRESH_TEST"}) {
                assertThatThrownBy(() -> AuthzTestDatabase.source(disallowedTarget))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("allowlisted");
            }
        });
    }

    private void withOptIn(String value, Runnable action) {
        String previous = System.getProperty("authz.test.enabled");
        try {
            System.setProperty("authz.test.enabled", value);
            action.run();
        } finally {
            if (previous == null) {
                System.clearProperty("authz.test.enabled");
            } else {
                System.setProperty("authz.test.enabled", previous);
            }
        }
    }
}
