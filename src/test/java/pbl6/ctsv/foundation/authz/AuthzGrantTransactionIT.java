package pbl6.ctsv.foundation.authz;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies atomic SQL transaction behavior for grant + default DENY + authz_version + audit + receipt
 * on the guarded upgrade test database. All probe transactions roll back.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AuthzGrantTransactionIT {

    private final ObjectMapper mapper = new ObjectMapper();
    private DataSource source;
    private List<Long> baselineAuditIds;

    @BeforeAll
    void guardedUpgradeTarget() throws Exception {
        new AuthzUpgradeIT().genuineUpgradeOrVerifyRecordedRun();
        source = AuthzTestDatabase.source(AuthzTestDatabase.UPGRADE);
        var jdbc = new JdbcTemplate(source);
        assertThat(jdbc.queryForObject(
                "SELECT MAX(CONVERT(int, version)) FROM dbo.flyway_schema_history WHERE success = 1",
                Integer.class)).isEqualTo(AuthzTestDatabase.LATEST_VERSION);
        AuthzRetainedAuditBaseline.assertOnlyRetainedAuthz05Audit(jdbc);
        baselineAuditIds = jdbc.queryForList("SELECT id FROM dbo.nhat_ky_phan_quyen ORDER BY id", Long.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"OMITTED", "NULL", "EMPTY", "EXPLICIT_DENY"})
    void grantDenyVersionAuditReceiptAreAtomicForDefaultAndExplicitSelection(String selection) throws Exception {
        var outside = new JdbcTemplate(source);
        long initialGrants = count(outside, "phan_quyen_nguoi_dung");
        long initialAudits = count(outside, "nhat_ky_phan_quyen");

        try (var connection = source.getConnection()) {
            connection.setAutoCommit(false);
            var jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            try {
                long userId = lockTargetUser(jdbc);
                long versionBefore = authzVersion(jdbc, userId);
                UUID idempotencyKey = UUID.randomUUID();

                long grantId = createOrReplay(jdbc, userId, idempotencyKey, selection, null);

                boolean expectDenied = !"EMPTY".equals(selection);
                assertThat(jdbc.queryForObject(
                        "SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung_tu_choi WHERE grant_id = ?",
                        Integer.class, grantId)).isEqualTo(expectDenied ? 1 : 0);
                assertThat(jdbc.queryForList("""
                        SELECT p.ma
                        FROM dbo.phan_quyen_nguoi_dung_tu_choi d
                        JOIN dbo.quyen p ON p.id = d.quyen_id
                        WHERE d.grant_id = ?
                        """, String.class, grantId))
                        .containsExactlyElementsOf(expectDenied ? List.of("drl.signing.reconcile") : List.of());
                assertThat(authzVersion(jdbc, userId)).isEqualTo(versionBefore + 1);
                assertThat(jdbc.queryForObject(
                        "SELECT COUNT(*) FROM dbo.nhat_ky_phan_quyen WHERE correlation_id = ? AND target_id = ?",
                        Integer.class, idempotencyKey, Long.toString(grantId))).isEqualTo(1);
                String afterSnapshot = jdbc.queryForObject(
                        "SELECT after_snapshot FROM dbo.nhat_ky_phan_quyen WHERE correlation_id = ?",
                        String.class, idempotencyKey);
                assertThat(mapper.readTree(afterSnapshot).path("selection").asText()).isEqualTo(selection);
                assertThat(jdbc.queryForObject(
                        "SELECT COUNT(*) FROM dbo.authz_idempotency_receipt WHERE idempotency_key = ? AND status = 'COMPLETED'",
                        Integer.class, idempotencyKey)).isEqualTo(1);
            } finally {
                connection.rollback();
            }
        }

        assertThat(count(outside, "phan_quyen_nguoi_dung")).isEqualTo(initialGrants);
        assertThat(count(outside, "nhat_ky_phan_quyen")).isEqualTo(initialAudits);
        assertNoTemporaryWrites(outside);
    }

    @ParameterizedTest
    @ValueSource(strings = {"GRANT", "DENY", "VERSION", "AUDIT", "RECEIPT", "INVALID_AUDIT"})
    void failureAtEachStepRollsBackGrantDenyVersionAuditAndReceipt(String failureStage) throws Exception {
        var outside = new JdbcTemplate(source);
        long grantsBefore = count(outside, "phan_quyen_nguoi_dung");
        long userId = outside.queryForObject(
                "SELECT id FROM dbo.nguoi_dung WHERE dia_chi_email = ?", Long.class, AuthzUpgradeIT.EMAIL);
        long versionBefore = authzVersion(outside, userId);

        try (var connection = source.getConnection()) {
            connection.setAutoCommit(false);
            var jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            try {
                lockTargetUser(jdbc);
                Class<? extends Throwable> expectedType =
                        "INVALID_AUDIT".equals(failureStage) ? DataAccessException.class : IllegalStateException.class;
                assertThatThrownBy(() -> createOrReplay(jdbc, userId, UUID.randomUUID(), "OMITTED", failureStage))
                        .isInstanceOf(expectedType);
            } finally {
                connection.rollback();
            }
        }

        assertThat(count(outside, "phan_quyen_nguoi_dung")).isEqualTo(grantsBefore);
        assertThat(authzVersion(outside, userId)).isEqualTo(versionBefore);
        assertNoTemporaryWrites(outside);
    }

    @Test
    void replayPreservesExplicitlyAuditedReconcileInsteadOfReapplyingDefaultDeny() throws Exception {
        try (var connection = source.getConnection()) {
            connection.setAutoCommit(false);
            var jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            try {
                long userId = lockTargetUser(jdbc);
                UUID idempotencyKey = UUID.randomUUID();
                long grantId = createOrReplay(jdbc, userId, idempotencyKey, "EMPTY", null);
                long versionAfterCreate = authzVersion(jdbc, userId);
                String auditSnapshot = jdbc.queryForObject(
                        "SELECT after_snapshot FROM dbo.nhat_ky_phan_quyen WHERE correlation_id = ?",
                        String.class, idempotencyKey);

                // Replaying the same intent must return the recorded grant without reapplying default DENY.
                assertThat(createOrReplay(jdbc, userId, idempotencyKey, "OMITTED", null)).isEqualTo(grantId);
                assertThat(jdbc.queryForObject(
                        "SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung_tu_choi WHERE grant_id = ?",
                        Integer.class, grantId)).isZero();
                assertThat(authzVersion(jdbc, userId)).isEqualTo(versionAfterCreate);
                assertThat(jdbc.queryForList(
                        "SELECT after_snapshot FROM dbo.nhat_ky_phan_quyen WHERE correlation_id = ?",
                        String.class, idempotencyKey)).containsExactly(auditSnapshot);
                assertThat(mapper.readTree(auditSnapshot).path("explicitReconcile").asBoolean()).isTrue();
                assertThat(jdbc.queryForObject(
                        "SELECT COUNT(*) FROM dbo.authz_idempotency_receipt WHERE idempotency_key = ?",
                        Integer.class, idempotencyKey)).isEqualTo(1);
            } finally {
                connection.rollback();
            }
        }

        assertNoTemporaryWrites(new JdbcTemplate(source));
    }

    private long createOrReplay(
            JdbcTemplate jdbc, long userId, UUID idempotencyKey, String selection, String faultStage) throws Exception {
        List<String> existingTargets = jdbc.queryForList("""
                SELECT target_id
                FROM dbo.nhat_ky_phan_quyen
                WHERE correlation_id = ? AND action = 'CREATE' AND target_type = 'GRANT'
                """, String.class, idempotencyKey);
        if (!existingTargets.isEmpty()) {
            assertThat(existingTargets).hasSize(1);
            assertThat(jdbc.queryForObject("""
                    SELECT COUNT(*)
                    FROM dbo.authz_idempotency_receipt
                    WHERE actor_user_id = ? AND idempotency_key = ? AND status = 'COMPLETED'
                    """, Integer.class, userId, idempotencyKey)).isEqualTo(1);
            return Long.parseLong(existingTargets.getFirst());
        }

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
        failIfStageMatches("GRANT", faultStage);

        List<Long> deniedPermissionIds = "EMPTY".equals(selection)
                ? List.of()
                : jdbc.queryForList("""
                        SELECT c.quyen_id
                        FROM dbo.vai_tro_tran_quyen c
                        JOIN dbo.vai_tro r ON r.id = c.vai_tro_id
                        JOIN dbo.quyen p ON p.id = c.quyen_id
                        WHERE r.ma = 'cv_ctsv'
                          AND c.ma_phan_he_ap_dung = 'DRL'
                          AND ((? IN ('OMITTED', 'NULL') AND c.mac_dinh_chan = 1)
                               OR (? = 'EXPLICIT_DENY' AND p.ma = 'drl.signing.reconcile'))
                        """, Long.class, selection, selection);
        for (long permissionId : deniedPermissionIds) {
            jdbc.update("""
                    INSERT dbo.phan_quyen_nguoi_dung_tu_choi(grant_id, quyen_id, nguoi_tao_id)
                    VALUES (?, ?, ?)
                    """, grantId, permissionId, userId);
        }
        failIfStageMatches("DENY", faultStage);

        jdbc.update("UPDATE dbo.nguoi_dung SET authz_version = authz_version + 1 WHERE id = ?", userId);
        failIfStageMatches("VERSION", faultStage);

        String afterSnapshot = mapper.writeValueAsString(Map.of(
                "grantId", Long.toString(grantId),
                "selection", selection,
                "explicitReconcile", "EMPTY".equals(selection),
                "deniedPermissionIds", deniedPermissionIds));
        String reason = "INVALID_AUDIT".equals(faultStage) ? null : "SYNTHETIC authorized provisioning fixture";
        jdbc.update("""
                INSERT dbo.nhat_ky_phan_quyen(
                    actor_user_id, target_type, target_id, action, after_snapshot, reason, correlation_id)
                VALUES (?, 'GRANT', ?, 'CREATE', ?, ?, ?)
                """, userId, Long.toString(grantId), afterSnapshot, reason, idempotencyKey);
        failIfStageMatches("AUDIT", faultStage);

        jdbc.update("""
                INSERT dbo.authz_idempotency_receipt(
                    actor_user_id, http_method, path_template, idempotency_key,
                    payload_hash, status, response_status, response_body, created_at, expires_at)
                VALUES (?, 'POST', '/cap-quyen', ?,
                        'aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa',
                        'COMPLETED', 201, ?, '2099-01-01', '2099-01-02')
                """, userId, idempotencyKey, afterSnapshot);
        failIfStageMatches("RECEIPT", faultStage);
        return grantId;
    }

    private long lockTargetUser(JdbcTemplate jdbc) {
        return jdbc.queryForObject(
                "SELECT id FROM dbo.nguoi_dung WITH(UPDLOCK, HOLDLOCK) WHERE dia_chi_email = ?",
                Long.class, AuthzUpgradeIT.EMAIL);
    }

    private long authzVersion(JdbcTemplate jdbc, long userId) {
        return jdbc.queryForObject("SELECT authz_version FROM dbo.nguoi_dung WHERE id = ?", Long.class, userId);
    }

    private long count(JdbcTemplate jdbc, String tableName) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM dbo." + tableName, Long.class);
    }

    private void failIfStageMatches(String stage, String requestedFault) {
        if (stage.equals(requestedFault)) {
            throw new IllegalStateException("Synthetic fault after " + stage);
        }
    }

    private void assertNoTemporaryWrites(JdbcTemplate jdbc) {
        assertThat(count(jdbc, "phan_quyen_nguoi_dung_tu_choi")).isZero();
        AuthzRetainedAuditBaseline.assertOnlyRetainedAuthz05Audit(jdbc);
        assertThat(jdbc.queryForList("SELECT id FROM dbo.nhat_ky_phan_quyen ORDER BY id", Long.class))
                .containsExactlyElementsOf(baselineAuditIds);
        assertThat(count(jdbc, "authz_idempotency_receipt")).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung WHERE la_grant_chuan = 1", Long.class)).isZero();
    }
}
