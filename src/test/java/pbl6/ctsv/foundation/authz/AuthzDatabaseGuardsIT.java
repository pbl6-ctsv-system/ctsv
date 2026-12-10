package pbl6.ctsv.foundation.authz;

import java.sql.Connection;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static pbl6.ctsv.foundation.authz.AuthzTestDatabase.assertSqlError;

/**
 * Verifies SQL Server constraints, unique indexes, and triggers for AUTHZ at V79.
 * All synthetic grants and catalogue mutations execute inside rollback-only transactions.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AuthzDatabaseGuardsIT {
    private DataSource source;
    private Connection connection;
    private JdbcTemplate sql;
    private long user;
    private String email;

    @BeforeAll
    void connect() throws Exception {
        source = AuthzTestDatabase.migrateFresh();
    }

    @BeforeEach
    void fixture() throws Exception {
        connection = source.getConnection();
        connection.setAutoCommit(false);
        sql = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
        assertThat(sql.queryForObject(
                "SELECT COUNT(*) FROM dbo.vai_tro WHERE cach_gan IS NOT NULL", Integer.class)).isEqualTo(8);
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM dbo.quyen", Integer.class)).isEqualTo(19);
        email = "SYNTHETIC-AUTHZ-" + UUID.randomUUID() + "@example.invalid";
        user = sql.queryForObject(
                "INSERT dbo.nguoi_dung(dia_chi_email) OUTPUT inserted.id VALUES (?)", Long.class, email);
        sql.update("INSERT dbo.can_bo(ma_cb, nguoi_dung_id) VALUES (?, ?)", "SYNTHETIC-" + UUID.randomUUID(), user);
        // Required protocol: lock target user before grant DML, never rely on AFTER-trigger locks.
        sql.queryForObject("SELECT id FROM dbo.nguoi_dung WITH(UPDLOCK, HOLDLOCK) WHERE id = ?", Long.class, user);
    }

    @AfterEach
    void rollback() throws Exception {
        if (connection != null) {
            try {
                connection.rollback();
            } finally {
                connection.close();
            }
        }
    }

    private long role(String code) {
        return sql.queryForObject("SELECT id FROM dbo.vai_tro WHERE ma = ?", Long.class, code);
    }

    private long permission(String code) {
        return sql.queryForObject("SELECT id FROM dbo.quyen WHERE ma = ?", Long.class, code);
    }

    private long grant(String roleCode, String moduleCode, String from, String to) {
        long roleId = role(roleCode);
        return sql.queryForObject("""
                SET NOCOUNT ON;
                INSERT dbo.phan_quyen_nguoi_dung(
                    nguoi_dung_id, vai_tro_id, ma_phan_he, hieu_luc_tu, hieu_luc_den,
                    nguoi_cap_quyen_id, thoi_diem_tao, bao_gom_don_vi_con, la_grant_chuan)
                VALUES (?, ?, ?, ?, ?, ?, SYSUTCDATETIME(), 0, 1);
                SELECT CAST(SCOPE_IDENTITY() AS bigint)
                """, Long.class, user, roleId, moduleCode, from, to, user);
    }

    private void ceiling(
            String roleCode, String permissionCode, String moduleCode, String scope, boolean mandatory) {
        long roleId = role(roleCode);
        long permissionId = permission(permissionCode);
        int existingBindings = sql.queryForObject("""
                SELECT COUNT(*) FROM dbo.vai_tro_tran_quyen
                WHERE vai_tro_id = ? AND quyen_id = ? AND ma_phan_he_ap_dung = ?
                """, Integer.class, roleId, permissionId, moduleCode);
        if (existingBindings == 0) {
            sql.update("INSERT dbo.vai_tro_tran_quyen VALUES (?, ?, ?, ?, ?)",
                    roleId, permissionId, moduleCode, scope, mandatory);
        }

        assertThat(sql.queryForMap("""
                SELECT pham_vi_yeu_cau, la_bat_buoc FROM dbo.vai_tro_tran_quyen
                WHERE vai_tro_id = ? AND quyen_id = ? AND ma_phan_he_ap_dung = ?
                """, roleId, permissionId, moduleCode))
                .containsEntry("pham_vi_yeu_cau", scope)
                .containsEntry("la_bat_buoc", mandatory);
    }

    private void template(String roleCode, String permissionCode, String moduleCode, String scope) {
        long roleId = role(roleCode);
        long permissionId = permission(permissionCode);
        sql.update("""
                INSERT dbo.vai_tro_quyen SELECT ?, ?, ?, ? WHERE NOT EXISTS (
                    SELECT 1 FROM dbo.vai_tro_quyen
                    WHERE vai_tro_id = ? AND quyen_id = ? AND ma_phan_he_ap_dung = ? AND pham_vi_yeu_cau = ?
                )
                """, roleId, permissionId, moduleCode, scope, roleId, permissionId, moduleCode, scope);
        assertThat(sql.queryForObject("""
                SELECT COUNT(*) FROM dbo.vai_tro_quyen
                WHERE vai_tro_id = ? AND quyen_id = ? AND ma_phan_he_ap_dung = ? AND pham_vi_yeu_cau = ?
                """, Integer.class, roleId, permissionId, moduleCode, scope))
                .isEqualTo(1);
    }

    private void rejected(String statement, int expectedErrorCode, Object... parameters) {
        assertSqlError(() -> sql.update(statement, parameters), expectedErrorCode);
    }

    @Test
    void canonicalFiniteIntervalsAllowConcurrentDifferentRolesAndRejectSameRoleOverlap() {
        grant("cv_ctsv", "DRL", "2099-01-01", "2099-02-01");
        // Concurrent different canonical direct roles on the same module are allowed.
        grant("pho_truong_phong", "DRL", "2099-01-01", "2099-02-01");
        // Adjacent and cancelled empty intervals for the same role are allowed.
        grant("cv_ctsv", "DRL", "2099-02-01", "2099-03-01");
        grant("cv_ctsv", "DRL", "2099-01-15", "2099-01-15");
        assertThat(sql.queryForObject(
                "SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung WHERE nguoi_dung_id = ?", Integer.class, user))
                .isEqualTo(4);
        // Overlapping interval for the SAME (user, role, module) must be rejected.
        rejected("""
                INSERT dbo.phan_quyen_nguoi_dung(
                    nguoi_dung_id, vai_tro_id, ma_phan_he, hieu_luc_tu, hieu_luc_den,
                    nguoi_cap_quyen_id, thoi_diem_tao, bao_gom_don_vi_con, la_grant_chuan)
                VALUES (?, ?, 'DRL', '2099-01-31', '2099-02-02', ?, SYSUTCDATETIME(), 0, 1)
                """, 56064, user, role("cv_ctsv"), user);
    }

    @Test
    void multiRowInsertChecksSameRolePairAndRollsBackWholeTransaction() throws Exception {
        sql.update("UPDATE dbo.nguoi_dung SET authz_version = authz_version + 1 WHERE id = ?", user);
        rejected("""
                INSERT dbo.phan_quyen_nguoi_dung(
                    nguoi_dung_id, vai_tro_id, ma_phan_he, hieu_luc_tu, hieu_luc_den,
                    nguoi_cap_quyen_id, thoi_diem_tao, bao_gom_don_vi_con, la_grant_chuan)
                VALUES (?, ?, 'DRL', '2099-01-01', '2099-04-01', ?, SYSUTCDATETIME(), 0, 1),
                       (?, ?, 'DRL', '2099-02-01', '2099-03-01', ?, SYSUTCDATETIME(), 0, 1)
                """, 56064, user, role("cv_ctsv"), user, user, role("cv_ctsv"), user);
        connection.rollback();
        assertThat(new JdbcTemplate(source).queryForObject(
                "SELECT COUNT(*) FROM dbo.nguoi_dung WHERE dia_chi_email = ?", Integer.class, email)).isZero();
    }

    @Test
    void multiRowValidInsertAndMixedUpdateAreCheckedAsSets() {
        sql.update("""
                INSERT dbo.phan_quyen_nguoi_dung(
                    nguoi_dung_id, vai_tro_id, ma_phan_he, hieu_luc_tu, hieu_luc_den,
                    nguoi_cap_quyen_id, thoi_diem_tao, bao_gom_don_vi_con, la_grant_chuan)
                VALUES (?, ?, 'DRL', '2099-01-01', '2099-02-01', ?, SYSUTCDATETIME(), 0, 1),
                       (?, ?, 'DRL', '2099-02-01', '2099-03-01', ?, SYSUTCDATETIME(), 0, 1),
                       (?, ?, 'DRL', '2099-01-01', '2099-03-01', ?, SYSUTCDATETIME(), 0, 1)
                """, user, role("cv_ctsv"), user, user, role("cv_ctsv"), user, user, role("pho_truong_phong"), user);
        long secondCvGrant = sql.queryForObject("""
                SELECT MAX(id) FROM dbo.phan_quyen_nguoi_dung
                WHERE nguoi_dung_id = ? AND vai_tro_id = ?
                """, Long.class, user, role("cv_ctsv"));
        sql.update("""
                UPDATE dbo.phan_quyen_nguoi_dung
                SET hieu_luc_tu = DATEADD(year, 1, hieu_luc_tu), hieu_luc_den = DATEADD(year, 1, hieu_luc_den)
                WHERE nguoi_dung_id = ?
                """, user);
        rejected("""
                UPDATE dbo.phan_quyen_nguoi_dung
                SET hieu_luc_tu = '2100-01-15'
                WHERE id = ?
                """, 56064, secondCvGrant);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "ma_phan_he=NULL", "hieu_luc_tu=NULL", "nguoi_cap_quyen_id=NULL",
            "thoi_diem_tao=NULL", "bao_gom_don_vi_con=NULL", "bao_gom_don_vi_con=1", "ma_phan_he='INVALID'"})
    void canonicalNullAndModuleAbuseFailsClosed(String change) {
        long id = grant("cv_ctsv", "DRL", "2099-01-01", "2099-02-01");
        rejected("UPDATE dbo.phan_quyen_nguoi_dung SET " + change + " WHERE id = ?", 547, id);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "la_grant_chuan=0", "nguoi_dung_id=(SELECT MAX(id) FROM dbo.nguoi_dung)",
            "vai_tro_id=(SELECT id FROM dbo.vai_tro WHERE ma='pho_truong_phong')", "ma_phan_he='MGHP'"})
    void canonicalIdentityAndMarkerAreImmutable(String change) {
        long id = grant("cv_ctsv", "DRL", "2099-01-01", "2099-02-01");
        sql.update("INSERT dbo.nguoi_dung(dia_chi_email) VALUES (?)", "SYNTHETIC-" + UUID.randomUUID() + "@example.invalid");
        rejected("UPDATE dbo.phan_quyen_nguoi_dung SET " + change + " WHERE id = ?", 56060, id);
    }

    @Test
    void legacyCannotBePromotedAndCanonicalRoleCannotBypassMarker() {
        long legacy = sql.queryForObject("""
                SET NOCOUNT ON;
                INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id, vai_tro_id) VALUES (?, ?);
                SELECT CAST(SCOPE_IDENTITY() AS bigint)
                """, Long.class, user, role("mghp_chuyen_vien"));
        rejected("""
                UPDATE dbo.phan_quyen_nguoi_dung
                SET la_grant_chuan = 1, ma_phan_he = 'DRL', hieu_luc_tu = '2099-01-01',
                    nguoi_cap_quyen_id = ?, thoi_diem_tao = SYSUTCDATETIME(), bao_gom_don_vi_con = 0
                WHERE id = ?
                """, 56060, user, legacy);
    }

    @Test
    void canonicalRoleRequiresExplicitMarkerAtInsert() {
        rejected("INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id, vai_tro_id) VALUES (?, ?)", 56061, user, role("cv_ctsv"));
    }

    @Test
    void dynamicRoleCannotBeGrantedAndAdminOnlyUsesCtsv() {
        rejected("""
                INSERT dbo.phan_quyen_nguoi_dung(
                    nguoi_dung_id, vai_tro_id, ma_phan_he, hieu_luc_tu,
                    nguoi_cap_quyen_id, thoi_diem_tao, bao_gom_don_vi_con, la_grant_chuan)
                VALUES (?, ?, 'DRL', '2099-01-01', ?, SYSUTCDATETIME(), 0, 1)
                """, 56062, user, role("khoa"), user);
    }

    @Test
    void businessDirectRoleRequiresStaffIdentity() {
        sql.update("DELETE dbo.can_bo WHERE nguoi_dung_id = ?", user);
        rejected("""
                INSERT dbo.phan_quyen_nguoi_dung(
                    nguoi_dung_id, vai_tro_id, ma_phan_he, hieu_luc_tu,
                    nguoi_cap_quyen_id, thoi_diem_tao, bao_gom_don_vi_con, la_grant_chuan)
                VALUES (?, ?, 'DRL', '2099-01-01', ?, SYSUTCDATETIME(), 0, 1)
                """, 56063, user, role("cv_ctsv"), user);
    }

    @Test
    void legacyGlobalAndScopedRemainNullableAndCoexistWithCanonicalUnique() {
        for (String code : new String[]{"mghp_chuyen_vien", "mghp_pho_phong"}) {
            sql.update("""
                    INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id, vai_tro_id, ma_phan_he)
                    VALUES (?, ?, 'MGHP')
                    """, user, role(code));
        }
        long unit = sql.queryForObject(
                "INSERT dbo.don_vi(ma) OUTPUT inserted.id VALUES (?)", Long.class, "SYNTHETIC-" + UUID.randomUUID());
        sql.update("""
                INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id, vai_tro_id, ma_phan_he, don_vi_id)
                VALUES (?, ?, 'MGHP', ?)
                """, user, role("mghp_chuyen_vien"), unit);
        grant("cv_ctsv", "MGHP", "2099-01-01", null);
        grant("pho_truong_phong", "MGHP", "2099-01-01", null);
        assertThat(sql.queryForObject(
                "SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung WHERE nguoi_dung_id = ?", Integer.class, user))
                .isEqualTo(5);
        rejected("INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id, vai_tro_id, ma_phan_he) VALUES (?, ?, 'MGHP')",
                2601, user, role("mghp_chuyen_vien"));
    }

    @Test
    void canonicalIndefiniteUniqueAllowsDifferentRolesAndRejectsSameRole() {
        grant("cv_ctsv", "DRL", "2099-01-01", null);
        grant("pho_truong_phong", "DRL", "2099-01-01", null);
        assertThat(sql.queryForObject(
                "SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung WHERE nguoi_dung_id = ? AND ma_phan_he = 'DRL'",
                Integer.class, user)).isEqualTo(2);
        rejected("""
                INSERT dbo.phan_quyen_nguoi_dung(
                    nguoi_dung_id, vai_tro_id, ma_phan_he, hieu_luc_tu,
                    nguoi_cap_quyen_id, thoi_diem_tao, bao_gom_don_vi_con, la_grant_chuan)
                VALUES (?, ?, 'DRL', '2100-01-01', ?, SYSUTCDATETIME(), 0, 1)
                """, 2601, user, role("cv_ctsv"), user);
    }

    @Test
    void fkFourColumnsRejectsScopeOutsideCeiling() {
        ceiling("cv_ctsv", "drl.signing.reconcile", "DRL", "TOAN_TRUONG", false);
        template("cv_ctsv", "drl.signing.reconcile", "DRL", "TOAN_TRUONG");
        rejected("INSERT dbo.vai_tro_quyen VALUES (?, ?, 'DRL', 'DON_VI')",
                547, role("cv_ctsv"), permission("drl.signing.reconcile"));
    }

    @Test
    void onlyProtectedAdminBindingMayBeMandatory() {
        rejected("INSERT dbo.vai_tro_tran_quyen VALUES (?, ?, 'CTSV', 'TOAN_TRUONG', 1)",
                56067, role("admin_ctsv"), permission("ctsv.files.uploadEvidence"));
    }

    @Test
    void denySurvivesTemplateRemovalAndKillSwitch() {
        ceiling("cv_ctsv", "drl.signing.reconcile", "DRL", "TOAN_TRUONG", false);
        template("cv_ctsv", "drl.signing.reconcile", "DRL", "TOAN_TRUONG");
        long id = grant("cv_ctsv", "DRL", "2099-01-01", null);
        sql.update("INSERT dbo.phan_quyen_nguoi_dung_tu_choi(grant_id, quyen_id, nguoi_tao_id) VALUES (?, ?, ?)",
                id, permission("drl.signing.reconcile"), user);
        sql.update("DELETE dbo.vai_tro_quyen WHERE vai_tro_id = ?", role("cv_ctsv"));
        sql.update("UPDATE dbo.quyen SET dang_hoat_dong = 0 WHERE ma = 'drl.signing.reconcile'");
        assertThat(sql.queryForObject(
                "SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung_tu_choi WHERE grant_id = ?", Integer.class, id))
                .isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PERMISSION", "CEILING"})
    void catalogueGuardsRejectOrdinaryDeletes(String target) {
        if ("PERMISSION".equals(target)) {
            // uploadEvidence has no seeded binding, so the AFTER trigger (56065) rather than FK rejects DELETE.
            rejected("DELETE dbo.quyen WHERE ma = 'ctsv.files.uploadEvidence'", 56065);
        } else {
            sql.update("""
                    DELETE t
                    FROM dbo.vai_tro_quyen t
                    JOIN dbo.vai_tro r ON r.id = t.vai_tro_id
                    JOIN dbo.quyen p ON p.id = t.quyen_id
                    WHERE r.ma = 'cv_ctsv' AND p.ma = 'drl.config.manage'
                    """);
            rejected("""
                    DELETE c
                    FROM dbo.vai_tro_tran_quyen c
                    JOIN dbo.vai_tro r ON r.id = c.vai_tro_id
                    JOIN dbo.quyen p ON p.id = c.quyen_id
                    WHERE r.ma = 'cv_ctsv' AND p.ma = 'drl.config.manage'
                    """, 56066);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "DELETE dbo.vai_tro_quyen",
            "UPDATE dbo.vai_tro_tran_quyen SET la_bat_buoc = 0",
            "DELETE dbo.vai_tro_tran_quyen"})
    void mandatoryBindingCannotBeRemovedOrDemoted(String statement) {
        ceiling("admin_ctsv", "ctsv.roles.manage", "CTSV", "TOAN_TRUONG", true);
        template("admin_ctsv", "ctsv.roles.manage", "CTSV", "TOAN_TRUONG");
        int expectedErrorCode = statement.startsWith("DELETE dbo.vai_tro_tran")
                ? 547
                : statement.startsWith("DELETE") ? 56068 : 56066;
        rejected(statement, expectedErrorCode);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "UPDATE dbo.vai_tro SET dang_hoat_dong = NULL WHERE ma = 'admin_ctsv'",
            "UPDATE dbo.vai_tro SET dang_hoat_dong = 0 WHERE ma = 'admin_ctsv'",
            "UPDATE dbo.vai_tro SET la_vai_tro_bao_ve = 0 WHERE ma = 'admin_ctsv'",
            "UPDATE dbo.quyen SET dang_hoat_dong = 0 WHERE ma = 'ctsv.roles.manage'",
            "UPDATE dbo.quyen SET la_quyen_bao_ve = 0 WHERE ma = 'ctsv.roles.manage'"})
    void protectedFlagsFailClosed(String statement) {
        rejected(statement, 547);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "UPDATE dbo.vai_tro SET ma = 'renamed' WHERE ma = 'admin_ctsv'",
            "DELETE dbo.vai_tro WHERE ma = 'admin_ctsv'",
            "UPDATE dbo.vai_tro SET cach_gan = 'SUY_DIEN_DONG', pham_vi_mac_dinh = 'DON_VI' WHERE ma = 'cv_ctsv'",
            "UPDATE dbo.quyen SET ma = 'renamed' WHERE ma = 'ctsv.roles.manage'",
            "UPDATE dbo.quyen SET chi_doc = 1 WHERE ma = 'ctsv.roles.manage'",
            "DELETE dbo.quyen WHERE ma = 'ctsv.roles.manage'"})
    void parentMetadataCannotInvalidateChildren(String statement) {
        int expectedErrorCode = statement.contains("cach_gan")
                || statement.contains("chi_doc")
                || statement.startsWith("DELETE") ? 547 : 56065;
        rejected(statement, expectedErrorCode);
    }

    @Test
    void protectedPermissionCannotBeDeniedEvenInMixedBatch() {
        ceiling("admin_ctsv", "ctsv.roles.manage", "CTSV", "TOAN_TRUONG", true);
        ceiling("admin_ctsv", "ctsv.sync.manage", "CTSV", "TOAN_TRUONG", false);
        sql.update("DELETE dbo.can_bo WHERE nguoi_dung_id = ?", user); // admin is allowed without staff identity
        long id = grant("admin_ctsv", "CTSV", "2099-01-01", null);
        rejected("INSERT dbo.phan_quyen_nguoi_dung_tu_choi(grant_id, quyen_id, nguoi_tao_id) VALUES (?, ?, ?), (?, ?, ?)",
                56069, id, permission("ctsv.sync.manage"), user, id, permission("ctsv.roles.manage"), user);
    }

    @Test
    void denyRequiresCeilingOfExactGrantModule() {
        ceiling("cv_ctsv", "ctsv.sync.manage", "MGHP", "TOAN_TRUONG", false);
        long id = grant("cv_ctsv", "DRL", "2099-01-01", null);
        rejected("INSERT dbo.phan_quyen_nguoi_dung_tu_choi(grant_id, quyen_id, nguoi_tao_id) VALUES (?, ?, ?)",
                56069, id, permission("ctsv.sync.manage"), user);
    }

    @ParameterizedTest
    @ValueSource(strings = {"hieu_luc_den='2098-01-01'", "don_vi_id=(SELECT MIN(id) FROM dbo.don_vi)"})
    void canonicalRejectsReverseIntervalAndUnitScope(String change) {
        sql.update("INSERT dbo.don_vi(ma) VALUES (?)", "SYNTHETIC-" + UUID.randomUUID());
        long id = grant("cv_ctsv", "DRL", "2099-01-01", null);
        rejected("UPDATE dbo.phan_quyen_nguoi_dung SET " + change + " WHERE id = ?", 547, id);
    }

    @ParameterizedTest
    @ValueSource(strings = {"admin_ctsv", "cv_ctsv"})
    void roleModulePairCannotBeSwapped(String code) {
        rejected("""
                INSERT dbo.phan_quyen_nguoi_dung(
                    nguoi_dung_id, vai_tro_id, ma_phan_he, hieu_luc_tu,
                    nguoi_cap_quyen_id, thoi_diem_tao, bao_gom_don_vi_con, la_grant_chuan)
                VALUES (?, ?, ?, '2099-01-01', ?, SYSUTCDATETIME(), 0, 1)
                """, 56062, user, role(code), "admin_ctsv".equals(code) ? "DRL" : "CTSV", user);
    }

    @Test
    void ceilingParentCannotBecomeDynamicEvenForNoncanonicalRole() {
        sql.update("INSERT dbo.vai_tro(ma, cach_gan, pham_vi_mac_dinh) VALUES ('SYNTHETIC-TT', 'GAN_TRUC_TIEP', 'TOAN_TRUONG')");
        ceiling("SYNTHETIC-TT", "drl.signing.reconcile", "DRL", "TOAN_TRUONG", false);
        rejected("UPDATE dbo.vai_tro SET cach_gan = 'SUY_DIEN_DONG' WHERE ma = 'SYNTHETIC-TT'", 56065);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ma_phan_he_ap_dung='MGHP'", "pham_vi_yeu_cau='DON_VI'", "la_bat_buoc=1"})
    void ceilingMetadataIsImmutableEvenWithoutTemplateOrDeny(String change) {
        ceiling("cv_ctsv", "ctsv.sync.manage", "DRL", "TOAN_TRUONG", false);
        rejected("UPDATE dbo.vai_tro_tran_quyen SET " + change
                + " WHERE vai_tro_id = ? AND quyen_id = ? AND ma_phan_he_ap_dung = 'DRL'",
                56066, role("cv_ctsv"), permission("ctsv.sync.manage"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "INSERT dbo.authz_catalog_meta(id) VALUES (2)",
            "UPDATE dbo.authz_catalog_meta SET catalog_version = -1",
            "UPDATE dbo.nguoi_dung SET authz_version = -1"})
    void versionAndSingletonChecksRejectInvalidValues(String statement) {
        rejected(statement, 547);
    }

    @Test
    void singletonCannotBeDeleted() {
        rejected("DELETE dbo.authz_catalog_meta", 56070);
    }

    @ParameterizedTest
    @ValueSource(strings = {"UPDATE dbo.nhat_ky_phan_quyen SET reason = 'changed'", "DELETE dbo.nhat_ky_phan_quyen"})
    void auditIsAppendOnly(String statement) {
        sql.update("""
                INSERT dbo.nhat_ky_phan_quyen(
                    actor_user_id, target_type, target_id, action, after_snapshot, reason, correlation_id)
                VALUES (?, 'GRANT', '1', 'CREATE', '{}', 'SYNTHETIC', NEWID())
                """, user);
        rejected(statement, 56071);
    }

    @Test
    void auditRequiresSnapshot() {
        rejected("""
                INSERT dbo.nhat_ky_phan_quyen(actor_user_id, target_type, target_id, action, reason, correlation_id)
                VALUES (?, 'GRANT', '1', 'CREATE', 'SYNTHETIC', NEWID())
                """, 547, user);
    }

    @ParameterizedTest
    @ValueSource(strings = {"status='UNKNOWN'", "status='COMPLETED'", "response_status=200", "expires_at=created_at"})
    void receiptChecksRejectInvalidStateResponseAndRetention(String change) {
        receipt();
        rejected("UPDATE dbo.authz_idempotency_receipt SET " + change, 547);
    }

    private void receipt() {
        sql.update("""
                INSERT dbo.authz_idempotency_receipt(
                    actor_user_id, http_method, path_template, idempotency_key,
                    payload_hash, status, created_at, expires_at)
                VALUES (?, 'POST', '/cap-quyen', ?,
                        'aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa',
                        'IN_PROGRESS', '2099-01-01', '2099-01-02')
                """, user, UUID.fromString("00000000-0000-4000-8000-000000000001"));
    }

    @Test
    void receiptUniqueAndCompletedResponseAreStored() {
        receipt();
        sql.update("UPDATE dbo.authz_idempotency_receipt SET status = 'COMPLETED', response_status = 201, response_body = '{}'");
        assertThat(sql.queryForObject("SELECT response_status FROM dbo.authz_idempotency_receipt", Integer.class))
                .isEqualTo(201);
        assertSqlError(this::receipt, 2627);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "UPDATE dbo.quyen SET ma_phan_he = '*'",
            "UPDATE dbo.vai_tro SET cach_gan = '*'",
            "UPDATE dbo.vai_tro SET pham_vi_mac_dinh = '*'",
            "UPDATE dbo.vai_tro SET ten = NULL WHERE ma = 'cv_ctsv'"})
    void catalogueEnumAndCanonicalNullChecksRejectInvalidValues(String statement) {
        rejected(statement, 547);
    }

    @Test
    void ceilingRejectsWildcardModule() {
        rejected("INSERT dbo.vai_tro_tran_quyen VALUES (?, ?, '*', 'TOAN_TRUONG', 0)",
                547, role("cv_ctsv"), permission("drl.signing.reconcile"));
    }

    @Test
    void ceilingRejectsWildcardScope() {
        // Use an unseeded tuple so the scope CHECK, rather than PK uniqueness, rejects it.
        rejected("INSERT dbo.vai_tro_tran_quyen VALUES (?, ?, 'DRL', '*', 0)",
                547, role("cv_ctsv"), permission("ctsv.sync.manage"));
    }

    @Test
    void denyCannotAttachToLegacyGrant() {
        ceiling("cv_ctsv", "drl.signing.reconcile", "DRL", "TOAN_TRUONG", false);
        long legacy = sql.queryForObject("""
                SET NOCOUNT ON;
                INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id, vai_tro_id) VALUES (?, ?);
                SELECT CAST(SCOPE_IDENTITY() AS bigint)
                """, Long.class, user, role("mghp_chuyen_vien"));
        rejected("INSERT dbo.phan_quyen_nguoi_dung_tu_choi(grant_id, quyen_id, nguoi_tao_id) VALUES (?, ?, ?)",
                56069, legacy, permission("drl.signing.reconcile"), user);
    }
}
