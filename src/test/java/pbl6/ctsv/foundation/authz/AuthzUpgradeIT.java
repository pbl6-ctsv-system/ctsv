package pbl6.ctsv.foundation.authz;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

/** Exercises the shared upgrade scenario without coupling other suites to JUnit lifecycle methods. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AuthzUpgradeIT {
    private AuthzUpgradeScenario upgrade;

    @BeforeAll
    void genuineUpgradeOrVerifyRecordedRun() throws Exception {
        upgrade = AuthzUpgradeScenario.prepare();
    }

    @Test
    void allSevenLegacyMigrationsKeepExactPkFkPayloadAndAuthPermissions() {
        upgrade.assertLegacyMigrationsPreserved();
    }

    @Test
    void upgradedSchemaPassesSameHibernateValidationAndLegacyJpaRollback() throws Exception {
        var schema = new AuthzSchemaAssertions(upgrade.dataSource());
        schema.assertHibernateValidationAndLegacyJpaRollback();
        schema.assertEntityColumnsMatchPhysicalSchema();
        schema.assertL1IndexesPreserveLegacyAndCanonicalGrants();
    }

    @Test
    void newCanonicalGrantCoexistsWithLegacyGlobalAndScopedAndRollsBack() throws Exception {
        upgrade.assertCanonicalGrantCoexistsAndRollsBack();
    }
}
