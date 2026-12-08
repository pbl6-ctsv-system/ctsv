package pbl6.ctsv.foundation.authz;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AuthzM1SchemaIT {
    private AuthzSchemaAssertions schema;

    @BeforeAll
    void migrateAndValidate() throws Exception {
        schema = new AuthzSchemaAssertions(AuthzTestDatabase.migrateFresh());
    }

    @Test
    void freshMigrationProvidesVersionAndSevenAuthzTables() throws Exception {
        schema.assertM1TablesAndCatalogue();
    }

    @Test
    void l2IndexesMatchRealForeignKeysDirectionFilterAndIncludes() {
        schema.assertL2IndexesMatchAssignmentKeys();
    }

    @Test
    void l1IndexesPreserveLegacyUniqueAndCanonicalPredicate() {
        schema.assertL1IndexesPreserveLegacyAndCanonicalGrants();
    }

    @Test
    void ceilingHasPkThreeUkFourAndTemplateHasExactFkFour() {
        schema.assertCeilingAndTemplateKeys();
    }

    @Test
    void affectedEntityColumnsMatchPhysicalNullabilityWidthAndIdentity() {
        schema.assertEntityColumnsMatchPhysicalSchema();
    }

    @Test
    void hibernateValidatesCtsvAndLegacyWritesStillUseDatabaseDefaultsAndRollback() throws Exception {
        schema.assertHibernateValidationAndLegacyJpaRollback();
    }

    @Test
    void upgradeTargetRemainsWithinAuthorizedBoundary() throws Exception {
        schema.assertUpgradeTargetMarker();
    }
}
