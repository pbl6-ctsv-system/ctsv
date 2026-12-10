package pbl6.ctsv.foundation.authz;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuthzTestDatabaseTest {

    @Test
    void optInIsRequiredBeforeOpeningConnection() {
        withOptIn("false", () -> assertThatThrownBy(() -> AuthzTestDatabase.source(AuthzTestDatabase.FRESH))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("opt-in"));
    }

    @Test
    void devAndNonAllowlistedTargetsAreRejectedEvenWithOptIn() {
        withOptIn("true", () -> {
            for (String disallowedTarget : new String[]{
                    "ctsv_dev", "ctsv_authz_upgrade_test", "ctsv_drl_fresh_test", "master", "CTSV_AUTHZ_FRESH_TEST"}) {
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
