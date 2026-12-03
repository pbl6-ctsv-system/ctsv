package pbl6.ctsv.foundation.authz;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies the canonical AUTHZ catalogue (8 roles, 19 permissions, 22 ceilings/templates after V66)
 * and the transactional safety of V66 auxiliary-permission retirement on real SQL Server test DBs.
 */
class AuthzM2CatalogueIT {

    private static final Path V66_SCRIPT =
            Path.of("src/main/resources/db/migration/V66__authz_remove_unused_aux_permissions.sql");
    private static final String RETIRED_CODES_SQL = "N'ctsv.student.read', N'ctsv.foundation.verify'";

    private static final List<String> EXPECTED_ROLES = List.of(
            "admin_ctsv:GAN_TRUC_TIEP:TOAN_TRUONG:1:1",
            "cv_ctsv:GAN_TRUC_TIEP:TOAN_TRUONG:0:1",
            "gvcn:SUY_DIEN_DONG:LOP:0:1",
            "khoa:SUY_DIEN_DONG:DON_VI:0:1",
            "lop_truong:SUY_DIEN_DONG:LOP:0:1",
            "pho_hieu_truong:GAN_TRUC_TIEP:TOAN_TRUONG:0:1",
            "pho_truong_phong:GAN_TRUC_TIEP:TOAN_TRUONG:0:1",
            "sinh_vien:SUY_DIEN_DONG:CA_NHAN:0:1");

    private static final List<String> EXPECTED_PERMISSIONS = List.of(
            "ctsv.roles.manage:CTSV:0:1:1",
            "ctsv.sync.manage:CTSV:0:0:1",
            "ctsv.files.uploadDocument:CTSV:0:0:1",
            "ctsv.files.uploadEvidence:CTSV:0:0:1",
            "drl.config.manage:DRL:0:0:1",
            "drl.round.manage:DRL:0:0:1",
            "drl.round.read:DRL:1:0:1",
            "drl.record.review:DRL:0:0:1",
            "drl.record.adjust:DRL:0:0:1",
            "drl.signing.reconcile:DRL:0:0:1",
            "drl.approval.read:DRL:1:0:1",
            "drl.round.approve:DRL:0:0:1",
            "drl.unit.read:DRL:1:0:1",
            "drl.unit.manage:DRL:0:0:1",
            "drl.signing.sign:DRL:0:0:1",
            "drl.class.read:DRL:1:0:1",
            "drl.class.manage:DRL:0:0:1",
            "drl.self.read:DRL:1:0:1",
            "drl.self.interact:DRL:0:0:1");

    private static final List<String> EXPECTED_BINDINGS = List.of(
            "admin_ctsv:CTSV:ctsv.roles.manage:TOAN_TRUONG:1:0",
            "admin_ctsv:CTSV:ctsv.sync.manage:TOAN_TRUONG:0:0",
            "cv_ctsv:DRL:drl.config.manage:TOAN_TRUONG:0:0",
            "cv_ctsv:DRL:drl.round.manage:TOAN_TRUONG:0:0",
            "cv_ctsv:DRL:drl.round.read:TOAN_TRUONG:0:0",
            "cv_ctsv:DRL:drl.record.review:TOAN_TRUONG:0:0",
            "cv_ctsv:DRL:drl.record.adjust:TOAN_TRUONG:0:0",
            "cv_ctsv:DRL:drl.signing.reconcile:TOAN_TRUONG:0:1",
            "cv_ctsv:DRL:ctsv.files.uploadDocument:TOAN_TRUONG:0:0",
            "pho_truong_phong:DRL:drl.round.read:TOAN_TRUONG:0:0",
            "pho_truong_phong:DRL:drl.approval.read:TOAN_TRUONG:0:0",
            "pho_truong_phong:DRL:drl.round.approve:TOAN_TRUONG:0:0",
            "khoa:DRL:drl.unit.read:DON_VI:0:0",
            "khoa:DRL:drl.unit.manage:DON_VI:0:0",
            "khoa:DRL:drl.signing.sign:DON_VI:0:0",
            "gvcn:DRL:drl.class.read:LOP:0:0",
            "gvcn:DRL:drl.signing.sign:LOP:0:0",
            "lop_truong:DRL:drl.class.read:LOP:0:0",
            "lop_truong:DRL:drl.class.manage:LOP:0:0",
            "lop_truong:DRL:drl.signing.sign:LOP:0:0",
            "sinh_vien:DRL:drl.self.read:CA_NHAN:0:0",
            "sinh_vien:DRL:drl.self.interact:CA_NHAN:0:0");

    @Test
    void standbyCatalogueMatchesApprovedRolesPermissionsAndBindingsAfterV66() throws Exception {
        var jdbc = new JdbcTemplate(AuthzTestDatabase.migrateFresh());

        List<String> actualRoles = jdbc.queryForList("""
                SELECT ma + ':' + cach_gan + ':' + pham_vi_mac_dinh + ':'
                       + CONVERT(varchar, la_vai_tro_bao_ve) + ':' + CONVERT(varchar, dang_hoat_dong)
                FROM dbo.vai_tro
                WHERE cach_gan IS NOT NULL
                ORDER BY ma
                """, String.class);
        assertThat(actualRoles).containsExactlyElementsOf(EXPECTED_ROLES);

        List<String> actualPermissions = jdbc.queryForList("""
                SELECT ma + ':' + ma_phan_he + ':' + CONVERT(varchar, chi_doc) + ':'
                       + CONVERT(varchar, la_quyen_bao_ve) + ':' + CONVERT(varchar, dang_hoat_dong)
                FROM dbo.quyen
                """, String.class);
        assertThat(actualPermissions).containsExactlyInAnyOrderElementsOf(EXPECTED_PERMISSIONS);

        List<String> actualCeilings = jdbc.queryForList("""
                SELECT r.ma + ':' + c.ma_phan_he_ap_dung + ':' + p.ma + ':' + c.pham_vi_yeu_cau + ':'
                       + CONVERT(varchar, c.la_bat_buoc) + ':' + CONVERT(varchar, c.mac_dinh_chan)
                FROM dbo.vai_tro_tran_quyen c
                JOIN dbo.vai_tro r ON r.id = c.vai_tro_id
                JOIN dbo.quyen p ON p.id = c.quyen_id
                """, String.class);
        assertThat(actualCeilings).containsExactlyInAnyOrderElementsOf(EXPECTED_BINDINGS);

        List<String> actualTemplates = jdbc.queryForList("""
                SELECT r.ma + ':' + t.ma_phan_he_ap_dung + ':' + p.ma + ':' + t.pham_vi_yeu_cau + ':'
                       + CONVERT(varchar, c.la_bat_buoc) + ':' + CONVERT(varchar, c.mac_dinh_chan)
                FROM dbo.vai_tro_quyen t
                JOIN dbo.vai_tro_tran_quyen c
                  ON c.vai_tro_id = t.vai_tro_id
                 AND c.quyen_id = t.quyen_id
                 AND c.ma_phan_he_ap_dung = t.ma_phan_he_ap_dung
                JOIN dbo.vai_tro r ON r.id = t.vai_tro_id
                JOIN dbo.quyen p ON p.id = t.quyen_id
                """, String.class);
        assertThat(actualTemplates).containsExactlyInAnyOrderElementsOf(EXPECTED_BINDINGS);

        assertThat(jdbc.queryForList("SELECT ma FROM dbo.quyen WHERE ma IN (" + RETIRED_CODES_SQL + ")", String.class))
                .isEmpty();
        assertThat(count(jdbc, "phan_quyen_nguoi_dung")).isZero();
        AuthzRetainedAuditBaseline.assertFreshUsersAreOnlyRetiredAuthz05Actors(jdbc);
        assertThat(catalogVersion(jdbc)).isEqualTo(2L);
        assertCatalogueGuardsEnabled(jdbc);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PERMISSION", "CEILING"})
    void catalogueGuardsStillRejectOrdinaryDeletesAfterV66(String target) throws Exception {
        DataSource dataSource = AuthzTestDatabase.migrateFresh();
        var outside = new JdbcTemplate(dataSource);
        Map<String, String> baseline = relevantStateSnapshot(outside);

        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            var jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            try {
                if ("PERMISSION".equals(target)) {
                    // uploadEvidence has no seeded binding, so the AFTER trigger (56065) rather than FK rejects DELETE.
                    assertSqlError(() -> jdbc.update("DELETE dbo.quyen WHERE ma = 'ctsv.files.uploadEvidence'"), 56065);
                } else {
                    jdbc.update("""
                            DELETE t
                            FROM dbo.vai_tro_quyen t
                            JOIN dbo.vai_tro r ON r.id = t.vai_tro_id
                            JOIN dbo.quyen p ON p.id = t.quyen_id
                            WHERE r.ma = 'cv_ctsv' AND p.ma = 'drl.config.manage'
                            """);
                    assertSqlError(() -> jdbc.update("""
                            DELETE c
                            FROM dbo.vai_tro_tran_quyen c
                            JOIN dbo.vai_tro r ON r.id = c.vai_tro_id
                            JOIN dbo.quyen p ON p.id = c.quyen_id
                            WHERE r.ma = 'cv_ctsv' AND p.ma = 'drl.config.manage'
                            """), 56066);
                }
            } finally {
                connection.rollback();
            }
        }

        assertThat(relevantStateSnapshot(outside))
                .as("Rejected DELETE must leave the persistent baseline unchanged")
                .isEqualTo(baseline);
    }

    @Test
    void v66RetirementPreservesCustomTemplatesKillSwitchesAndHistoricalPayloads() throws Exception {
        DataSource dataSource = upgradedSource();
        var outside = new JdbcTemplate(dataSource);
        Map<String, String> baseline = relevantStateSnapshot(outside);

        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            var jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            try {
                reinsertPreV66RetiredDelta(jdbc);
                // Simulate legitimate admin customizations before V66 runs.
                assertThat(jdbc.update("""
                        DELETE t
                        FROM dbo.vai_tro_quyen t
                        JOIN dbo.vai_tro r ON r.id = t.vai_tro_id
                        JOIN dbo.quyen p ON p.id = t.quyen_id
                        WHERE r.ma = 'cv_ctsv' AND p.ma = 'drl.config.manage'
                        """)).isEqualTo(1);
                jdbc.update("UPDATE dbo.quyen SET dang_hoat_dong = 0 WHERE ma = 'ctsv.sync.manage'");
                jdbc.update("UPDATE dbo.vai_tro SET dang_hoat_dong = 0 WHERE ma = 'cv_ctsv'");
                jdbc.update("UPDATE dbo.authz_catalog_meta SET catalog_version = 73 WHERE id = 1");
                seedHistoricalAuditAndReceipt(jdbc);

                long permissionsBefore = count(jdbc, "quyen");
                long ceilingsBefore = count(jdbc, "vai_tro_tran_quyen");
                long templatesBefore = count(jdbc, "vai_tro_quyen");
                Map<String, String> retainedBefore = retainedCatalogueSnapshot(jdbc);
                Map<String, String> historyBefore = historyAndGrantsSnapshot(jdbc);
                String guardsBefore = guardDefinitionsSnapshot(jdbc);
                int callerTxDepth = jdbc.queryForObject("SELECT @@TRANCOUNT", Integer.class);

                executeV66Script(connection);

                assertThat(count(jdbc, "quyen")).isEqualTo(permissionsBefore - 2);
                assertThat(count(jdbc, "vai_tro_tran_quyen")).isEqualTo(ceilingsBefore - 4);
                assertThat(count(jdbc, "vai_tro_quyen")).isEqualTo(templatesBefore - 4).isEqualTo(21);
                assertThat(catalogVersion(jdbc)).isEqualTo(74L);
                assertThat(jdbc.queryForObject("SELECT @@TRANCOUNT", Integer.class))
                        .as("V66 must not commit the caller's transaction")
                        .isEqualTo(callerTxDepth);
                assertThat(jdbc.queryForList("SELECT ma FROM dbo.quyen WHERE ma IN (" + RETIRED_CODES_SQL + ")", String.class))
                        .isEmpty();
                assertThat(retainedCatalogueSnapshot(jdbc))
                        .as("Remaining permissions, custom template omissions and kill-switches stay intact")
                        .isEqualTo(retainedBefore);
                assertThat(historyAndGrantsSnapshot(jdbc))
                        .as("Legacy grants, audit logs and idempotency receipts stay unchanged")
                        .isEqualTo(historyBefore);
                assertThat(guardDefinitionsSnapshot(jdbc)).isEqualTo(guardsBefore);
                assertCatalogueGuardsEnabled(jdbc);
            } finally {
                connection.rollback();
            }
        }

        assertThat(relevantStateSnapshot(outside)).isEqualTo(baseline);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ctsv.student.read", "ctsv.foundation.verify"})
    void v66FailsFastWith56601WhenAnyDenyReferencesARetiredCode(String retiredCode) throws Exception {
        DataSource dataSource = upgradedSource();
        var outside = new JdbcTemplate(dataSource);
        Map<String, String> baseline = relevantStateSnapshot(outside);

        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            var jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            try {
                reinsertPreV66RetiredDelta(jdbc);
                long userId = jdbc.queryForObject(
                        "SELECT id FROM dbo.nguoi_dung WITH(UPDLOCK, HOLDLOCK) WHERE dia_chi_email = ?",
                        Long.class, AuthzUpgradeIT.EMAIL);
                long grantId = jdbc.queryForObject("""
                        SET NOCOUNT ON;
                        INSERT dbo.phan_quyen_nguoi_dung(
                            nguoi_dung_id, vai_tro_id, ma_phan_he, hieu_luc_tu,
                            nguoi_cap_quyen_id, thoi_diem_tao, bao_gom_don_vi_con, la_grant_chuan)
                        SELECT ?, id, 'DRL', '2099-01-01', ?, SYSUTCDATETIME(), 0, 1
                        FROM dbo.vai_tro
                        WHERE ma = 'cv_ctsv';
                        SELECT CAST(SCOPE_IDENTITY() AS bigint);
                        """, Long.class, userId, userId);
                jdbc.update("""
                        INSERT dbo.phan_quyen_nguoi_dung_tu_choi(grant_id, quyen_id, nguoi_tao_id)
                        SELECT ?, id, ? FROM dbo.quyen WHERE ma = ?
                        """, grantId, userId, retiredCode);
                Map<String, String> beforeExecution = relevantStateSnapshot(jdbc);

                assertSqlError(() -> executeV66Script(connection), 56601);

                int xactState = jdbc.queryForObject("SELECT XACT_STATE()", Integer.class);
                assertThat(xactState)
                        .as("XACT_ABORT either rolls back the batch or marks the caller TX uncommittable")
                        .isIn(0, -1);
                if (xactState == 0) {
                    assertThat(relevantStateSnapshot(jdbc)).isEqualTo(baseline);
                } else {
                    assertThat(relevantStateSnapshot(jdbc)).isEqualTo(beforeExecution);
                }
                assertCatalogueGuardsEnabled(jdbc);
            } finally {
                connection.rollback();
            }
        }

        assertThat(relevantStateSnapshot(outside)).isEqualTo(baseline);
    }

    @Test
    void v66FailureAfterCatalogueDeletesRollsBackBothDataAndTriggerDdl() throws Exception {
        DataSource dataSource = upgradedSource();
        var outside = new JdbcTemplate(dataSource);
        Map<String, String> baseline = relevantStateSnapshot(outside);

        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            var jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            try {
                reinsertPreV66RetiredDelta(jdbc);
                jdbc.update("UPDATE dbo.authz_catalog_meta SET catalog_version = 73 WHERE id = 1");
                jdbc.execute("""
                        ALTER TABLE dbo.authz_catalog_meta
                        ADD CONSTRAINT SYNTHETIC_CK_AUTHZ66_REVISION CHECK (catalog_version = 73)
                        """);

                // V66 disables guards and deletes rows before hitting the synthetic revision constraint (547).
                assertSqlError(() -> executeV66Script(connection), 547);

                int xactState = jdbc.queryForObject("SELECT XACT_STATE()", Integer.class);
                assertThat(xactState).isIn(0, -1);
                if (xactState == 0) {
                    assertThat(relevantStateSnapshot(jdbc)).isEqualTo(baseline);
                }
            } finally {
                connection.rollback();
            }
        }

        assertThat(relevantStateSnapshot(outside)).isEqualTo(baseline);
        assertThat(outside.queryForObject(
                "SELECT COUNT(*) FROM sys.check_constraints WHERE name = 'SYNTHETIC_CK_AUTHZ66_REVISION'",
                Integer.class)).isZero();
        assertCatalogueGuardsEnabled(outside);
    }

    @Test
    void v66AutocommitInvocationOnAlreadyRetiredCatalogueRollsBackCleanly() throws Exception {
        DataSource dataSource = AuthzTestDatabase.migrateFresh();
        var outside = new JdbcTemplate(dataSource);
        Map<String, String> baseline = relevantStateSnapshot(outside);

        try (Connection connection = dataSource.getConnection()) {
            assertThat(connection.getAutoCommit()).isTrue();
            var jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            assertThat(jdbc.queryForObject("SELECT @@TRANCOUNT", Integer.class)).isZero();

            assertSqlError(() -> executeV66Script(connection), 56602);

            assertThat(jdbc.queryForObject("SELECT XACT_STATE()", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT @@TRANCOUNT", Integer.class)).isZero();
        }

        assertThat(relevantStateSnapshot(outside)).isEqualTo(baseline);
        assertCatalogueGuardsEnabled(outside);
    }

    @Test
    void appliedLatestUpgradeCannotBeTargetedBackToHistoricalMilestone() throws Exception {
        var jdbc = new JdbcTemplate(upgradedSource());
        String historyBefore = queryJson(jdbc, "SELECT * FROM dbo.flyway_schema_history ORDER BY installed_rank");

        assertThatThrownBy(() -> AuthzTestDatabase.migrateUpgrade("61"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("below the applied AUTHZ database version " + AuthzTestDatabase.LATEST_VERSION);

        assertThat(queryJson(jdbc, "SELECT * FROM dbo.flyway_schema_history ORDER BY installed_rank"))
                .isEqualTo(historyBefore);
    }

    private static DataSource upgradedSource() throws Exception {
        new AuthzUpgradeIT().genuineUpgradeOrVerifyRecordedRun();
        return AuthzTestDatabase.source(AuthzTestDatabase.UPGRADE);
    }

    /** Reconstructs only the 2 retired permissions and 4 bindings inside a rollback-only probe transaction. */
    private static void reinsertPreV66RetiredDelta(JdbcTemplate jdbc) {
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.quyen WHERE ma IN (" + RETIRED_CODES_SQL + ")", Integer.class)).isZero();
        jdbc.update("""
                INSERT dbo.quyen(ma, ma_phan_he, chi_doc, la_quyen_bao_ve, dang_hoat_dong)
                VALUES ('ctsv.student.read', 'CTSV', 1, 0, 1),
                       ('ctsv.foundation.verify', 'CTSV', 1, 0, 1)
                """);
        assertThat(jdbc.update("""
                INSERT dbo.vai_tro_tran_quyen(vai_tro_id, quyen_id, ma_phan_he_ap_dung, pham_vi_yeu_cau, la_bat_buoc, mac_dinh_chan)
                SELECT r.id, p.id, CASE WHEN r.ma = 'admin_ctsv' THEN 'CTSV' ELSE 'DRL' END, 'TOAN_TRUONG', 0, 0
                FROM dbo.vai_tro r
                CROSS JOIN dbo.quyen p
                WHERE r.ma IN ('admin_ctsv', 'cv_ctsv')
                  AND p.ma IN ('ctsv.student.read', 'ctsv.foundation.verify')
                """)).isEqualTo(4);
        assertThat(jdbc.update("""
                INSERT dbo.vai_tro_quyen(vai_tro_id, quyen_id, ma_phan_he_ap_dung, pham_vi_yeu_cau)
                SELECT c.vai_tro_id, c.quyen_id, c.ma_phan_he_ap_dung, c.pham_vi_yeu_cau
                FROM dbo.vai_tro_tran_quyen c
                JOIN dbo.quyen p ON p.id = c.quyen_id
                WHERE p.ma IN ('ctsv.student.read', 'ctsv.foundation.verify')
                """)).isEqualTo(4);
    }

    private static void seedHistoricalAuditAndReceipt(JdbcTemplate jdbc) {
        long userId = jdbc.queryForObject(
                "SELECT id FROM dbo.nguoi_dung WHERE dia_chi_email = ?", Long.class, AuthzUpgradeIT.EMAIL);
        String payload = "{\"permissionCodes\":[\"ctsv.student.read\",\"ctsv.foundation.verify\",\"ctsv.files.uploadEvidence\"]}";
        UUID correlationId = UUID.randomUUID();
        jdbc.update("""
                INSERT dbo.nhat_ky_phan_quyen(actor_user_id, target_type, target_id, action, after_snapshot, reason, correlation_id)
                VALUES (?, 'CATALOG', '1', 'UPDATE', ?, 'SYNTHETIC historical catalogue payload', ?)
                """, userId, payload, correlationId);
        jdbc.update("""
                INSERT dbo.authz_idempotency_receipt(
                    actor_user_id, http_method, path_template, idempotency_key,
                    payload_hash, status, response_status, response_body, created_at, expires_at)
                VALUES (?, 'POST', '/cap-quyen', ?,
                        'bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb',
                        'COMPLETED', 201, ?, '2099-01-01', '2099-01-02')
                """, userId, correlationId, payload);
    }

    private static void executeV66Script(Connection connection) throws Exception {
        try (var statement = connection.createStatement()) {
            boolean hasResultSet = statement.execute(Files.readString(V66_SCRIPT));
            while (true) {
                if (hasResultSet) {
                    try (var rows = statement.getResultSet()) {
                        while (rows.next()) {
                            // Drain every result set so any subsequent SQL THROW surfaces.
                        }
                    }
                } else if (statement.getUpdateCount() == -1) {
                    break;
                }
                hasResultSet = statement.getMoreResults();
            }
        }
    }

    private static void assertSqlError(ThrowingCallable action, int expectedErrorCode) {
        assertThatThrownBy(action).satisfies(failure -> {
            Throwable root = failure;
            while (root.getCause() != null) {
                root = root.getCause();
            }
            assertThat(root).isInstanceOf(SQLException.class);
            assertThat(((SQLException) root).getErrorCode()).isEqualTo(expectedErrorCode);
        });
    }

    private static void assertCatalogueGuardsEnabled(JdbcTemplate jdbc) {
        assertThat(jdbc.queryForList("""
                SELECT name
                FROM sys.triggers
                WHERE name IN ('TR_quyen_authz_guard', 'TR_vttq_authz_guard')
                  AND is_disabled = 0
                ORDER BY name
                """, String.class))
                .containsExactly("TR_quyen_authz_guard", "TR_vttq_authz_guard");
    }

    private static String guardDefinitionsSnapshot(JdbcTemplate jdbc) {
        return queryJson(jdbc, """
                SELECT name, is_disabled, OBJECT_DEFINITION(object_id) AS definition
                FROM sys.triggers
                WHERE name IN ('TR_quyen_authz_guard', 'TR_vttq_authz_guard')
                ORDER BY name
                """);
    }

    private static Map<String, String> retainedCatalogueSnapshot(JdbcTemplate jdbc) {
        var snapshot = new LinkedHashMap<String, String>();
        snapshot.put("permissions", queryJson(jdbc,
                "SELECT * FROM dbo.quyen WHERE ma NOT IN (" + RETIRED_CODES_SQL + ") ORDER BY id"));
        snapshot.put("ceilings", queryJson(jdbc, """
                SELECT c.* FROM dbo.vai_tro_tran_quyen c
                JOIN dbo.quyen p ON p.id = c.quyen_id
                WHERE p.ma NOT IN (%s)
                ORDER BY c.vai_tro_id, c.quyen_id, c.ma_phan_he_ap_dung
                """.formatted(RETIRED_CODES_SQL)));
        snapshot.put("templates", queryJson(jdbc, """
                SELECT t.* FROM dbo.vai_tro_quyen t
                JOIN dbo.quyen p ON p.id = t.quyen_id
                WHERE p.ma NOT IN (%s)
                ORDER BY t.vai_tro_id, t.quyen_id, t.ma_phan_he_ap_dung, t.pham_vi_yeu_cau
                """.formatted(RETIRED_CODES_SQL)));
        return snapshot;
    }

    private static Map<String, String> historyAndGrantsSnapshot(JdbcTemplate jdbc) {
        var snapshot = new LinkedHashMap<String, String>();
        snapshot.put("grants", queryJson(jdbc, "SELECT * FROM dbo.phan_quyen_nguoi_dung ORDER BY id"));
        snapshot.put("denies", queryJson(jdbc, "SELECT * FROM dbo.phan_quyen_nguoi_dung_tu_choi ORDER BY grant_id, quyen_id"));
        snapshot.put("audits", queryJson(jdbc, "SELECT * FROM dbo.nhat_ky_phan_quyen ORDER BY id"));
        snapshot.put("receipts", queryJson(jdbc, "SELECT * FROM dbo.authz_idempotency_receipt ORDER BY id"));
        return snapshot;
    }

    private static Map<String, String> relevantStateSnapshot(JdbcTemplate jdbc) {
        var snapshot = new LinkedHashMap<>(historyAndGrantsSnapshot(jdbc));
        snapshot.put("permissions", queryJson(jdbc, "SELECT * FROM dbo.quyen ORDER BY id"));
        snapshot.put("ceilings", queryJson(jdbc,
                "SELECT * FROM dbo.vai_tro_tran_quyen ORDER BY vai_tro_id, quyen_id, ma_phan_he_ap_dung"));
        snapshot.put("templates", queryJson(jdbc,
                "SELECT * FROM dbo.vai_tro_quyen ORDER BY vai_tro_id, quyen_id, ma_phan_he_ap_dung, pham_vi_yeu_cau"));
        snapshot.put("meta", queryJson(jdbc, "SELECT * FROM dbo.authz_catalog_meta ORDER BY id"));
        snapshot.put("guards", guardDefinitionsSnapshot(jdbc));
        return snapshot;
    }

    private static long catalogVersion(JdbcTemplate jdbc) {
        return jdbc.queryForObject("SELECT catalog_version FROM dbo.authz_catalog_meta WHERE id = 1", Long.class);
    }

    private static long count(JdbcTemplate jdbc, String tableName) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM dbo." + tableName, Long.class);
    }

    private static String queryJson(JdbcTemplate jdbc, String query) {
        return String.join("", jdbc.queryForList(query + " FOR JSON PATH, INCLUDE_NULL_VALUES", String.class));
    }
}
