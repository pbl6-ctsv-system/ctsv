package pbl6.ctsv.foundation.authz;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies atomic SQL transaction behavior on the dedicated AUTHZ test database:
 * grant without/with manual DENY, DB constraint rollback, idempotency replay,
 * untick/re-tick DENY audit, and concurrent multi-role UNION semantics.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AuthzGrantTransactionIT {

    private final ObjectMapper mapper = new ObjectMapper();
    private DataSource source;

    @BeforeAll
    void connectFreshDatabase() throws Exception {
        source = AuthzTestDatabase.migrateFresh();
        var jdbc = new JdbcTemplate(source);
        assertThat(jdbc.queryForObject(
                "SELECT MAX(CONVERT(int, version)) FROM dbo.flyway_schema_history WHERE success = 1",
                Integer.class)).isGreaterThanOrEqualTo(79);
        assertCleanDatabaseBaseline(jdbc);
    }

    @Test
    void grantWithoutDenyUpdatesVersionAuditAndReceiptAtomically() throws Exception {
        assertAtomicGrant(false);
    }

    @Test
    void grantWithManualDenyUpdatesVersionAuditAndReceiptAtomically() throws Exception {
        assertAtomicGrant(true);
    }

    @Test
    void databaseConstraintFailureRollsBackGrantDenyVersionAndReceipt() throws Exception {
        try (var connection = source.getConnection()) {
            connection.setAutoCommit(false);
            var jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            try {
                long userId = createAndLockSyntheticStaffUser(jdbc);
                assertThatThrownBy(() -> createOrReplay(jdbc, userId, "cv_ctsv", UUID.randomUUID(), true, true))
                        .isInstanceOf(DataAccessException.class);
            } finally {
                connection.rollback();
            }
        }

        assertCleanDatabaseBaseline(new JdbcTemplate(source));
    }

    @Test
    void replayPreservesRecordedGrantWithoutMutatingDenyOrAudit() throws Exception {
        try (var connection = source.getConnection()) {
            connection.setAutoCommit(false);
            var jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            try {
                long userId = createAndLockSyntheticStaffUser(jdbc);
                UUID idempotencyKey = UUID.randomUUID();
                long grantId = createOrReplay(jdbc, userId, "cv_ctsv", idempotencyKey, true, false);
                long versionAfterCreate = authzVersion(jdbc, userId);
                String auditSnapshot = jdbc.queryForObject(
                        "SELECT after_snapshot FROM dbo.nhat_ky_phan_quyen WHERE correlation_id = ?",
                        String.class, idempotencyKey);

                // Replaying the same intent returns the recorded grant without altering DENY or version.
                assertThat(createOrReplay(jdbc, userId, "cv_ctsv", idempotencyKey, false, false)).isEqualTo(grantId);
                assertThat(jdbc.queryForObject(
                        "SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung_tu_choi WHERE grant_id = ?",
                        Integer.class, grantId)).isEqualTo(1);
                assertThat(authzVersion(jdbc, userId)).isEqualTo(versionAfterCreate);
                assertThat(jdbc.queryForList(
                        "SELECT after_snapshot FROM dbo.nhat_ky_phan_quyen WHERE correlation_id = ?",
                        String.class, idempotencyKey)).containsExactly(auditSnapshot);
                assertThat(jdbc.queryForObject(
                        "SELECT COUNT(*) FROM dbo.authz_idempotency_receipt WHERE idempotency_key = ?",
                        Integer.class, idempotencyKey)).isEqualTo(1);
            } finally {
                connection.rollback();
            }
        }

        assertCleanDatabaseBaseline(new JdbcTemplate(source));
    }

    @Test
    void untickAndRetickDenyRecordsAuditAtomicallyAndAnotherRoleCanStillAllowPermission() throws Exception {
        try (var connection = source.getConnection()) {
            connection.setAutoCommit(false);
            var jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            try {
                long userId = createAndLockSyntheticStaffUser(jdbc);
                long cvGrantId = createOrReplay(jdbc, userId, "cv_ctsv", UUID.randomUUID(), false, false);
                long ptpGrantId = createOrReplay(jdbc, userId, "pho_truong_phong", UUID.randomUUID(), false, false);
                assertThat(ptpGrantId).isNotEqualTo(cvGrantId);

                // Untick drl.round.read on cv_ctsv grant -> inserts exact DENY row.
                long roundReadId = jdbc.queryForObject(
                        "SELECT id FROM dbo.quyen WHERE ma = 'drl.round.read'", Long.class);
                jdbc.update("""
                        INSERT dbo.phan_quyen_nguoi_dung_tu_choi(grant_id, quyen_id, nguoi_tao_id)
                        VALUES (?, ?, ?)
                        """, cvGrantId, roundReadId, userId);

                // Union across active grants still permits drl.round.read via pho_truong_phong.
                List<String> unionEffective = jdbc.queryForList("""
                        SELECT DISTINCT p.ma
                        FROM dbo.phan_quyen_nguoi_dung g
                        JOIN dbo.vai_tro r ON r.id = g.vai_tro_id AND r.dang_hoat_dong = 1
                        JOIN dbo.vai_tro_quyen t ON t.vai_tro_id = g.vai_tro_id AND t.ma_phan_he_ap_dung = g.ma_phan_he
                        JOIN dbo.quyen p ON p.id = t.quyen_id AND p.dang_hoat_dong = 1
                        WHERE g.nguoi_dung_id = ?
                          AND g.ma_phan_he = 'DRL'
                          AND g.la_grant_chuan = 1
                          AND NOT EXISTS (
                              SELECT 1 FROM dbo.phan_quyen_nguoi_dung_tu_choi d
                              WHERE d.grant_id = g.id AND d.quyen_id = p.id
                          )
                        """, String.class, userId);
                assertThat(unionEffective).contains("drl.round.read", "drl.round.approve", "drl.signing.reconcile");

                // Re-tick drl.round.read on cv_ctsv -> deletes exact DENY row and audits in same TX.
                long versionBeforeRetick = authzVersion(jdbc, userId);
                UUID retickCorrelation = UUID.randomUUID();
                int deleted = jdbc.update("""
                        DELETE FROM dbo.phan_quyen_nguoi_dung_tu_choi
                        WHERE grant_id = ? AND quyen_id = ?
                        """, cvGrantId, roundReadId);
                assertThat(deleted).isEqualTo(1);
                jdbc.update("UPDATE dbo.nguoi_dung SET authz_version = authz_version + 1 WHERE id = ?", userId);
                jdbc.update("""
                        INSERT dbo.nhat_ky_phan_quyen(
                            actor_user_id, target_type, target_id, action, before_snapshot, after_snapshot, reason, correlation_id)
                        VALUES (?, 'GRANT', ?, 'UPDATE_DENY', '{"denied":["drl.round.read"]}', '{"denied":[]}',
                                'SYNTHETIC retick permission', ?)
                        """, userId, Long.toString(cvGrantId), retickCorrelation);

                assertThat(jdbc.queryForObject(
                        "SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung_tu_choi WHERE grant_id = ?",
                        Integer.class, cvGrantId)).isZero();
                assertThat(authzVersion(jdbc, userId)).isEqualTo(versionBeforeRetick + 1);
                assertThat(jdbc.queryForObject(
                        "SELECT COUNT(*) FROM dbo.nhat_ky_phan_quyen WHERE correlation_id = ? AND action = 'UPDATE_DENY'",
                        Integer.class, retickCorrelation)).isEqualTo(1);
            } finally {
                connection.rollback();
            }
        }

        assertCleanDatabaseBaseline(new JdbcTemplate(source));
    }

    private void assertAtomicGrant(boolean denyReconcile) throws Exception {
        try (var connection = source.getConnection()) {
            connection.setAutoCommit(false);
            var jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            try {
                long userId = createAndLockSyntheticStaffUser(jdbc);
                long versionBefore = authzVersion(jdbc, userId);
                UUID idempotencyKey = UUID.randomUUID();

                long grantId = createOrReplay(jdbc, userId, "cv_ctsv", idempotencyKey, denyReconcile, false);

                assertThat(jdbc.queryForList("""
                        SELECT p.ma
                        FROM dbo.phan_quyen_nguoi_dung_tu_choi d
                        JOIN dbo.quyen p ON p.id = d.quyen_id
                        WHERE d.grant_id = ?
                        """, String.class, grantId))
                        .containsExactlyElementsOf(denyReconcile ? List.of("drl.signing.reconcile") : List.of());
                assertThat(authzVersion(jdbc, userId)).isEqualTo(versionBefore + 1);
                assertThat(jdbc.queryForObject(
                        "SELECT COUNT(*) FROM dbo.nhat_ky_phan_quyen WHERE correlation_id = ? AND target_id = ?",
                        Integer.class, idempotencyKey, Long.toString(grantId))).isEqualTo(1);
                String afterSnapshot = jdbc.queryForObject(
                        "SELECT after_snapshot FROM dbo.nhat_ky_phan_quyen WHERE correlation_id = ?",
                        String.class, idempotencyKey);
                assertThat(mapper.readTree(afterSnapshot).path("denyReconcile").asBoolean()).isEqualTo(denyReconcile);
                assertThat(jdbc.queryForObject(
                        "SELECT COUNT(*) FROM dbo.authz_idempotency_receipt WHERE idempotency_key = ? AND status = 'COMPLETED'",
                        Integer.class, idempotencyKey)).isEqualTo(1);
            } finally {
                connection.rollback();
            }
        }

        assertCleanDatabaseBaseline(new JdbcTemplate(source));
    }

    private long createAndLockSyntheticStaffUser(JdbcTemplate jdbc) {
        String token = UUID.randomUUID().toString();
        long userId = jdbc.queryForObject(
                "INSERT dbo.nguoi_dung(dia_chi_email, dang_hoat_dong) OUTPUT inserted.id VALUES (?, 1)",
                Long.class, "SYNTHETIC-AUTHZ-TX-" + token + "@example.invalid");
        jdbc.update("INSERT dbo.can_bo(ma_cb, nguoi_dung_id) VALUES (?, ?)", "SYNTHETIC-TX-" + token, userId);
        return jdbc.queryForObject(
                "SELECT id FROM dbo.nguoi_dung WITH(UPDLOCK, HOLDLOCK) WHERE id = ?", Long.class, userId);
    }

    private long createOrReplay(
            JdbcTemplate jdbc, long userId, String roleCode, UUID idempotencyKey,
            boolean denyReconcile, boolean forceInvalidAudit) throws Exception {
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
                WHERE ma = ?;
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """, Long.class, userId, userId, roleCode);

        List<Long> deniedPermissionIds = denyReconcile
                ? jdbc.queryForList("""
                        SELECT c.quyen_id
                        FROM dbo.vai_tro_tran_quyen c
                        JOIN dbo.vai_tro r ON r.id = c.vai_tro_id
                        JOIN dbo.quyen p ON p.id = c.quyen_id
                        WHERE r.ma = ?
                          AND c.ma_phan_he_ap_dung = 'DRL'
                          AND p.ma = 'drl.signing.reconcile'
                        """, Long.class, roleCode)
                : List.of();
        for (long permissionId : deniedPermissionIds) {
            jdbc.update("""
                    INSERT dbo.phan_quyen_nguoi_dung_tu_choi(grant_id, quyen_id, nguoi_tao_id)
                    VALUES (?, ?, ?)
                    """, grantId, permissionId, userId);
        }

        jdbc.update("UPDATE dbo.nguoi_dung SET authz_version = authz_version + 1 WHERE id = ?", userId);

        String afterSnapshot = mapper.writeValueAsString(Map.of(
                "grantId", Long.toString(grantId),
                "roleCode", roleCode,
                "denyReconcile", denyReconcile,
                "deniedPermissionIds", deniedPermissionIds));
        String reason = forceInvalidAudit ? null : "SYNTHETIC authorized provisioning fixture";
        jdbc.update("""
                INSERT dbo.nhat_ky_phan_quyen(
                    actor_user_id, target_type, target_id, action, after_snapshot, reason, correlation_id)
                VALUES (?, 'GRANT', ?, 'CREATE', ?, ?, ?)
                """, userId, Long.toString(grantId), afterSnapshot, reason, idempotencyKey);

        jdbc.update("""
                INSERT dbo.authz_idempotency_receipt(
                    actor_user_id, http_method, path_template, idempotency_key,
                    payload_hash, status, response_status, response_body, created_at, expires_at)
                VALUES (?, 'POST', '/cap-quyen', ?,
                        'aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa',
                        'COMPLETED', 201, ?, '2099-01-01', '2099-01-02')
                """, userId, idempotencyKey, afterSnapshot);
        return grantId;
    }

    private long authzVersion(JdbcTemplate jdbc, long userId) {
        return jdbc.queryForObject("SELECT authz_version FROM dbo.nguoi_dung WHERE id = ?", Long.class, userId);
    }

    private long count(JdbcTemplate jdbc, String tableName) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM dbo." + tableName, Long.class);
    }

    private void assertCleanDatabaseBaseline(JdbcTemplate jdbc) {
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys.triggers
                WHERE name = 'TR_nkpq_append_only'
                  AND parent_id = OBJECT_ID('dbo.nhat_ky_phan_quyen')
                  AND is_disabled = 0
                """, Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys.foreign_keys
                WHERE name = 'FK_nkpq_actor'
                  AND parent_object_id = OBJECT_ID('dbo.nhat_ky_phan_quyen')
                  AND referenced_object_id = OBJECT_ID('dbo.nguoi_dung')
                  AND is_disabled = 0
                  AND is_not_trusted = 0
                """, Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.nguoi_dung WHERE thoi_diem_xoa IS NULL", Long.class)).isZero();
        assertThat(count(jdbc, "phan_quyen_nguoi_dung")).isZero();
        assertThat(count(jdbc, "phan_quyen_nguoi_dung_tu_choi")).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.nhat_ky_phan_quyen WHERE reason NOT LIKE N'SYNTHETIC-AUTHZ-RACE%'",
                Long.class)).isZero();
        assertThat(count(jdbc, "authz_idempotency_receipt")).isZero();
    }
}
