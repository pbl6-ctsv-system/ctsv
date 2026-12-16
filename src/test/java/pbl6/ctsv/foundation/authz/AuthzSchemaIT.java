package pbl6.ctsv.foundation.authz;

import jakarta.persistence.Column;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Table;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;
import org.hibernate.Session;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import pbl6.ctsv.foundation.entity.NguoiDung;
import pbl6.ctsv.foundation.entity.PhanQuyenNguoiDung;
import pbl6.ctsv.foundation.entity.VaiTro;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the fresh AUTHZ schema including HOC_BONG and M3: canonical catalogue, optional email,
 * L1/L2 indexes, foreign keys, entity mapping, and
 * Hibernate ddl-auto=validate across pbl6.ctsv.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AuthzSchemaIT {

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
            "ctsv.users.manage:CTSV:0:0:1",
            "hocbong.kkht.round.read:HOC_BONG:1:0:1",
            "hocbong.kkht.config.manage:HOC_BONG:0:0:1",
            "hocbong.kkht.round.manage:HOC_BONG:0:0:1",
            "hocbong.kkht.decision.manage:HOC_BONG:0:0:1",
            "hocbong.kkht.decision.confirm:HOC_BONG:0:0:1",
            "ctsv.files.uploadDocument:CTSV:0:0:1",
            "ctsv.files.uploadEvidence:CTSV:0:0:1",
            "drl.round.manage:DRL:0:0:1",
            "drl.round.read:DRL:1:0:1",
            "drl.record.review:DRL:0:0:1",
            "drl.record.adjust:DRL:0:0:1",
            "drl.signing.reconcile:DRL:0:0:1",
            "drl.round.approve:DRL:0:0:1",
            "drl.unit.read:DRL:1:0:1",
            "drl.signing.sign:DRL:0:0:1",
            "drl.class.read:DRL:1:0:1",
            "drl.class.manage:DRL:0:0:1",
            "drl.self.read:DRL:1:0:1",
            "drl.self.interact:DRL:0:0:1");

    private static final List<String> EXPECTED_BINDINGS = List.of(
            "admin_ctsv:CTSV:ctsv.roles.manage:TOAN_TRUONG:1",
            "admin_ctsv:CTSV:ctsv.sync.manage:TOAN_TRUONG:0",
            "admin_ctsv:CTSV:ctsv.users.manage:TOAN_TRUONG:0",
            "cv_ctsv:HOC_BONG:hocbong.kkht.round.read:TOAN_TRUONG:0",
            "cv_ctsv:HOC_BONG:hocbong.kkht.config.manage:TOAN_TRUONG:0",
            "cv_ctsv:HOC_BONG:hocbong.kkht.round.manage:TOAN_TRUONG:0",
            "cv_ctsv:HOC_BONG:hocbong.kkht.decision.manage:TOAN_TRUONG:0",
            "cv_ctsv:HOC_BONG:ctsv.files.uploadDocument:TOAN_TRUONG:0",
            "pho_truong_phong:HOC_BONG:hocbong.kkht.decision.confirm:TOAN_TRUONG:0",
            "cv_ctsv:DRL:drl.round.manage:TOAN_TRUONG:0",
            "cv_ctsv:DRL:drl.round.read:TOAN_TRUONG:0",
            "cv_ctsv:DRL:drl.record.review:TOAN_TRUONG:0",
            "cv_ctsv:DRL:drl.record.adjust:TOAN_TRUONG:0",
            "cv_ctsv:DRL:drl.signing.reconcile:TOAN_TRUONG:0",
            "pho_truong_phong:DRL:drl.round.read:TOAN_TRUONG:0",
            "pho_truong_phong:DRL:drl.round.approve:TOAN_TRUONG:0",
            "khoa:DRL:drl.unit.read:DON_VI:0",
            "khoa:DRL:drl.signing.sign:DON_VI:0",
            "gvcn:DRL:drl.class.read:LOP:0",
            "gvcn:DRL:drl.signing.sign:LOP:0",
            "lop_truong:DRL:drl.class.read:LOP:0",
            "lop_truong:DRL:drl.class.manage:LOP:0",
            "lop_truong:DRL:drl.signing.sign:LOP:0",
            "sinh_vien:DRL:drl.self.read:CA_NHAN:0",
            "sinh_vien:DRL:drl.self.interact:CA_NHAN:0");

    private DataSource source;
    private JdbcTemplate jdbc;

    @BeforeAll
    void migrateAndValidate() throws Exception {
        source = AuthzTestDatabase.migrateFresh();
        jdbc = new JdbcTemplate(source);
    }

    @Test
    void freshMigrationProvidesLatestVersionSevenTablesAndCleanBaseline() {
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys.columns
                WHERE object_id = OBJECT_ID('dbo.nguoi_dung') AND name = 'authz_version'
                """, Integer.class))
                .as("user authorization version column")
                .isEqualTo(1);

        for (String table : List.of(
                "quyen", "vai_tro_tran_quyen", "vai_tro_quyen", "phan_quyen_nguoi_dung_tu_choi",
                "authz_catalog_meta", "nhat_ky_phan_quyen", "authz_idempotency_receipt")) {
            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM sys.tables WHERE object_id = OBJECT_ID(?)",
                    Integer.class, "dbo." + table))
                    .as(table)
                    .isEqualTo(1);
        }

        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE success = 0", Integer.class))
                .as("no failed Flyway migrations")
                .isZero();
        assertThat(jdbc.queryForList(
                "SELECT version FROM dbo.flyway_schema_history WHERE success = 1", String.class))
                .contains("60", "61", "66", "79", "87", "94", "97", "98", "99");
        assertThat(jdbc.queryForObject(
                "SELECT MAX(CONVERT(int, version)) FROM dbo.flyway_schema_history WHERE success = 1", Integer.class))
                .isGreaterThanOrEqualTo(99);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.nguoi_dung WHERE thoi_diem_xoa IS NULL", Long.class)).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.nhat_ky_phan_quyen WHERE reason NOT LIKE N'SYNTHETIC-AUTHZ-RACE%'",
                Long.class)).isZero();
    }

    @Test
    void canonicalCatalogueMatchesApprovedRolesPermissionsBindingsAndDropsMacDinhChan() {
        assertCanonicalCatalogue(jdbc);
    }

    @Test
    void usersMayOmitEmailButCannotReuseAnExistingAddress() throws Exception {
        assertIndex(jdbc, "nguoi_dung", "uq_nguoi_dung_dia_chi_email",
                List.of("dia_chi_email ASC"), Set.of(), "dia_chi_emailISNOTNULL", true);
        try (var connection = source.getConnection()) {
            connection.setAutoCommit(false);
            try {
                var tx = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
                assertThat(tx.update("INSERT dbo.nguoi_dung(dia_chi_email) VALUES (NULL),(NULL)")).isEqualTo(2);
                String insert = "INSERT dbo.nguoi_dung(dia_chi_email) VALUES (?)";
                String email = UUID.randomUUID() + "@example.invalid";
                tx.update(insert, email);
                AuthzTestDatabase.assertSqlError(() -> tx.update(insert, email.toUpperCase(Locale.ROOT)), 2601);
            } finally {
                connection.rollback();
            }
        }
    }

    @Test
    void l2IndexesMatchRealForeignKeysDirectionFilterAndIncludes() {
        assertIndex(jdbc,
                "RLKhoaDot", "IX_RLKhoaDot_Authz_DaiDien",
                List.of("DaiDienKhoaID ASC", "DotID DESC"), Set.of("KhoaID"),
                "DaiDienKhoaIDISNOTNULL", false);
        assertIndex(jdbc,
                "RLLopDot", "IX_RLLopDot_Authz_GVCN",
                List.of("GVCNID ASC", "KhoaDotID DESC"), Set.of("LopID", "LopTruongID"),
                "GVCNIDISNOTNULL", false);
        assertIndex(jdbc,
                "RLLopDot", "IX_RLLopDot_Authz_LopTruong",
                List.of("LopTruongID ASC", "KhoaDotID DESC"), Set.of("LopID", "GVCNID"),
                "LopTruongIDISNOTNULL", false);
        assertIndex(jdbc,
                "RLDot", "IX_RLDot_Authz_TrangThai",
                List.of("TrangThai ASC", "ID DESC"), Set.of(), "", false);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys.columns
                WHERE object_id = OBJECT_ID('dbo.RLLopDot') AND name = 'DotID'
                """, Integer.class)).isZero();
    }

    @Test
    void l1IndexesPreserveLegacyUniqueAndSupportConcurrentDirectRoles() {
        assertL1IndexesPreserveLegacyAndCanonicalGrants(jdbc);
    }

    @Test
    void ceilingHasPkThreeUkFourAndTemplateHasExactFkFour() {
        assertThat(keyColumns(jdbc, "vai_tro_tran_quyen", "PK_vai_tro_tran_quyen"))
                .containsExactly("vai_tro_id", "quyen_id", "ma_phan_he_ap_dung");
        assertThat(keyColumns(jdbc, "vai_tro_tran_quyen", "UQ_vttq_scope"))
                .containsExactly("vai_tro_id", "quyen_id", "ma_phan_he_ap_dung", "pham_vi_yeu_cau");
        assertThat(keyColumns(jdbc, "vai_tro_quyen", "PK_vai_tro_quyen"))
                .containsExactly("vai_tro_id", "quyen_id", "ma_phan_he_ap_dung", "pham_vi_yeu_cau");
        assertThat(jdbc.queryForList("""
                SELECT COL_NAME(f.parent_object_id, f.parent_column_id) + N'='
                       + COL_NAME(f.referenced_object_id, f.referenced_column_id)
                FROM sys.foreign_key_columns f
                WHERE constraint_object_id = OBJECT_ID('dbo.FK_vtq_ceiling')
                ORDER BY constraint_column_id
                """, String.class))
                .containsExactly(
                        "vai_tro_id=vai_tro_id", "quyen_id=quyen_id",
                        "ma_phan_he_ap_dung=ma_phan_he_ap_dung", "pham_vi_yeu_cau=pham_vi_yeu_cau");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys.foreign_keys
                WHERE name IN ('FK_vtq_ceiling', 'FK_pqndtc_grant', 'FK_pqndtc_permission',
                               'FK_pqndtc_actor', 'FK_nkpq_actor', 'FK_authz_receipt_actor')
                  AND (delete_referential_action <> 0 OR update_referential_action <> 0
                       OR is_not_trusted = 1 OR is_disabled = 1)
                """, Integer.class)).isZero();
    }

    @Test
    void affectedEntityColumnsMatchPhysicalNullabilityWidthAndIdentity() {
        assertEntityColumnsMatchPhysicalSchema(jdbc);
    }

    @Test
    void hibernateValidatesCtsvAndLegacyWritesStillUseDatabaseDefaultsAndRollback() throws Exception {
        assertHibernateValidationAndLegacyJpaRollback(source);
    }

    @Test
    void v99FailsClosedOnDrlDenyAndPreservesHocBongUploadDocumentDeny() throws Exception {
        String v99Sql;
        try (var stream = AuthzSchemaIT.class.getResourceAsStream(
                "/db/migration/V99__drl_retire_redundant_permissions.sql")) {
            assertThat(stream).as("V99 migration script on classpath").isNotNull();
            v99Sql = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }

        // Case 1: Persisted DENY on a retired DRL permission must fail closed with 59901.
        withPreV99DrlState((tx, userId) -> {
            long drlGrantId = insertCanonicalGrant(tx, userId, "cv_ctsv", "DRL");
            insertDeny(tx, drlGrantId, "drl.config.manage", userId);
            AuthzTestDatabase.assertSqlError(() -> tx.execute(v99Sql), 59901);
        });

        // Case 2: Persisted DENY on ctsv.files.uploadDocument attached to a DRL grant must fail closed with 59901.
        withPreV99DrlState((tx, userId) -> {
            long drlGrantId = insertCanonicalGrant(tx, userId, "cv_ctsv", "DRL");
            insertDeny(tx, drlGrantId, "ctsv.files.uploadDocument", userId);
            AuthzTestDatabase.assertSqlError(() -> tx.execute(v99Sql), 59901);
        });

        // Case 3: Persisted DENY on ctsv.files.uploadDocument attached to HOC_BONG must succeed and stay preserved.
        withPreV99DrlState((tx, userId) -> {
            long hocBongGrantId = insertCanonicalGrant(tx, userId, "cv_ctsv", "HOC_BONG");
            insertDeny(tx, hocBongGrantId, "ctsv.files.uploadDocument", userId);
            long versionBefore = tx.queryForObject(
                    "SELECT catalog_version FROM dbo.authz_catalog_meta WHERE id = 1", Long.class);

            tx.execute(v99Sql);

            assertThat(tx.queryForList("""
                    SELECT ma FROM dbo.quyen
                    WHERE ma IN (N'drl.config.manage', N'drl.approval.read', N'drl.unit.manage')
                    """, String.class)).isEmpty();
            assertThat(tx.queryForObject(
                    "SELECT COUNT(*) FROM dbo.quyen WHERE ma = N'ctsv.files.uploadDocument'", Integer.class))
                    .isEqualTo(1);
            assertThat(tx.queryForObject("""
                    SELECT COUNT(*) FROM dbo.vai_tro_tran_quyen c
                    JOIN dbo.quyen p ON p.id = c.quyen_id
                    WHERE p.ma = N'ctsv.files.uploadDocument' AND c.ma_phan_he_ap_dung = N'DRL'
                    """, Integer.class)).isZero();
            assertThat(tx.queryForObject("""
                    SELECT COUNT(*) FROM dbo.vai_tro_tran_quyen c
                    JOIN dbo.vai_tro r ON r.id = c.vai_tro_id
                    JOIN dbo.quyen p ON p.id = c.quyen_id
                    WHERE r.ma = N'cv_ctsv' AND c.ma_phan_he_ap_dung = N'HOC_BONG'
                      AND p.ma = N'ctsv.files.uploadDocument'
                    """, Integer.class)).isEqualTo(1);
            assertThat(tx.queryForObject("""
                    SELECT COUNT(*) FROM dbo.vai_tro_quyen t
                    JOIN dbo.vai_tro r ON r.id = t.vai_tro_id
                    JOIN dbo.quyen p ON p.id = t.quyen_id
                    WHERE r.ma = N'cv_ctsv' AND t.ma_phan_he_ap_dung = N'HOC_BONG'
                      AND p.ma = N'ctsv.files.uploadDocument'
                    """, Integer.class)).isEqualTo(1);
            assertThat(tx.queryForObject("""
                    SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung_tu_choi d
                    JOIN dbo.quyen p ON p.id = d.quyen_id
                    WHERE d.grant_id = ? AND p.ma = N'ctsv.files.uploadDocument'
                    """, Integer.class, hocBongGrantId)).isEqualTo(1);
            assertThat(tx.queryForObject(
                    "SELECT catalog_version FROM dbo.authz_catalog_meta WHERE id = 1", Long.class))
                    .isEqualTo(versionBefore + 1);
            assertThat(tx.queryForList("""
                    SELECT name FROM sys.triggers
                    WHERE name IN ('TR_quyen_authz_guard', 'TR_vttq_authz_guard') AND is_disabled = 0
                    ORDER BY name
                    """, String.class))
                    .containsExactly("TR_quyen_authz_guard", "TR_vttq_authz_guard");
        });

        assertCanonicalCatalogue(jdbc);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung", Long.class)).isZero();
    }

    @FunctionalInterface
    private interface PreV99Action {
        void run(JdbcTemplate tx, long userId) throws Exception;
    }

    private void withPreV99DrlState(PreV99Action action) throws Exception {
        try (var connection = source.getConnection()) {
            connection.setAutoCommit(false);
            try {
                var tx = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
                tx.update("""
                        INSERT dbo.quyen(ma, ma_phan_he, chi_doc, la_quyen_bao_ve, dang_hoat_dong) VALUES
                            (N'drl.config.manage', N'DRL', 0, 0, 1),
                            (N'drl.approval.read', N'DRL', 1, 0, 1),
                            (N'drl.unit.manage', N'DRL', 0, 0, 1)
                        """);
                tx.update("""
                        INSERT dbo.vai_tro_tran_quyen(vai_tro_id, quyen_id, ma_phan_he_ap_dung, pham_vi_yeu_cau, la_bat_buoc)
                        SELECT r.id, p.id, b.m, b.s, 0
                        FROM (VALUES
                            (N'cv_ctsv', N'DRL', N'drl.config.manage', N'TOAN_TRUONG'),
                            (N'cv_ctsv', N'DRL', N'ctsv.files.uploadDocument', N'TOAN_TRUONG'),
                            (N'pho_truong_phong', N'DRL', N'drl.approval.read', N'TOAN_TRUONG'),
                            (N'khoa', N'DRL', N'drl.unit.manage', N'DON_VI')
                        ) b(r, m, p, s)
                        JOIN dbo.vai_tro r ON r.ma = b.r
                        JOIN dbo.quyen p ON p.ma = b.p
                        """);
                tx.update("""
                        INSERT dbo.vai_tro_quyen(vai_tro_id, quyen_id, ma_phan_he_ap_dung, pham_vi_yeu_cau)
                        SELECT r.id, p.id, b.m, b.s
                        FROM (VALUES
                            (N'cv_ctsv', N'DRL', N'drl.config.manage', N'TOAN_TRUONG'),
                            (N'cv_ctsv', N'DRL', N'ctsv.files.uploadDocument', N'TOAN_TRUONG'),
                            (N'pho_truong_phong', N'DRL', N'drl.approval.read', N'TOAN_TRUONG'),
                            (N'khoa', N'DRL', N'drl.unit.manage', N'DON_VI')
                        ) b(r, m, p, s)
                        JOIN dbo.vai_tro r ON r.ma = b.r
                        JOIN dbo.quyen p ON p.ma = b.p
                        """);

                long userId = tx.queryForObject(
                        "INSERT dbo.nguoi_dung(dia_chi_email) OUTPUT inserted.id VALUES (?)",
                        Long.class, "SYNTHETIC-V99-" + UUID.randomUUID() + "@example.invalid");
                tx.update("INSERT dbo.can_bo(ma_cb, nguoi_dung_id) VALUES (?, ?)",
                        "SYNTHETIC-V99-" + UUID.randomUUID(), userId);
                tx.queryForObject("SELECT id FROM dbo.nguoi_dung WITH (UPDLOCK, HOLDLOCK) WHERE id = ?",
                        Long.class, userId);

                action.run(tx, userId);
            } finally {
                connection.rollback();
            }
        }
    }

    private static long insertCanonicalGrant(JdbcTemplate tx, long userId, String roleCode, String moduleCode) {
        return tx.queryForObject("""
                SET NOCOUNT ON;
                INSERT dbo.phan_quyen_nguoi_dung(
                    nguoi_dung_id, vai_tro_id, ma_phan_he, hieu_luc_tu, hieu_luc_den,
                    nguoi_cap_quyen_id, thoi_diem_tao, bao_gom_don_vi_con, la_grant_chuan)
                SELECT ?, r.id, ?, '2099-01-01', NULL, ?, SYSUTCDATETIME(), 0, 1
                FROM dbo.vai_tro r WHERE r.ma = ?;
                SELECT CAST(SCOPE_IDENTITY() AS bigint)
                """, Long.class, userId, moduleCode, userId, roleCode);
    }

    private static void insertDeny(JdbcTemplate tx, long grantId, String permissionCode, long actorUserId) {
        tx.update("""
                INSERT dbo.phan_quyen_nguoi_dung_tu_choi(grant_id, quyen_id, nguoi_tao_id)
                SELECT ?, p.id, ? FROM dbo.quyen p WHERE p.ma = ?
                """, grantId, actorUserId, permissionCode);
    }

    static void assertCanonicalCatalogue(JdbcTemplate jdbc) {
        assertThat(jdbc.queryForObject("SELECT ten FROM dbo.vai_tro WHERE ma = N'admin_ctsv'", String.class))
                .isEqualTo("Quản trị hệ thống");
        assertThat(jdbc.queryForList("""
                SELECT ma + ':' + cach_gan + ':' + pham_vi_mac_dinh + ':'
                       + CONVERT(varchar, la_vai_tro_bao_ve) + ':' + CONVERT(varchar, dang_hoat_dong)
                FROM dbo.vai_tro
                WHERE cach_gan IS NOT NULL
                ORDER BY ma
                """, String.class))
                .containsExactlyElementsOf(EXPECTED_ROLES);

        assertThat(jdbc.queryForList("""
                SELECT ma + ':' + ma_phan_he + ':' + CONVERT(varchar, chi_doc) + ':'
                       + CONVERT(varchar, la_quyen_bao_ve) + ':' + CONVERT(varchar, dang_hoat_dong)
                FROM dbo.quyen
                """, String.class))
                .containsExactlyInAnyOrderElementsOf(EXPECTED_PERMISSIONS);

        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys.columns
                WHERE object_id = OBJECT_ID('dbo.vai_tro_tran_quyen') AND name = 'mac_dinh_chan'
                """, Integer.class))
                .as("V79 drops mac_dinh_chan completely")
                .isZero();

        assertThat(jdbc.queryForList("""
                SELECT r.ma + ':' + c.ma_phan_he_ap_dung + ':' + p.ma + ':' + c.pham_vi_yeu_cau + ':'
                       + CONVERT(varchar, c.la_bat_buoc)
                FROM dbo.vai_tro_tran_quyen c
                JOIN dbo.vai_tro r ON r.id = c.vai_tro_id
                JOIN dbo.quyen p ON p.id = c.quyen_id
                """, String.class))
                .containsExactlyInAnyOrderElementsOf(EXPECTED_BINDINGS);

        assertThat(jdbc.queryForList("""
                SELECT r.ma + ':' + t.ma_phan_he_ap_dung + ':' + p.ma + ':' + t.pham_vi_yeu_cau + ':'
                       + CONVERT(varchar, c.la_bat_buoc)
                FROM dbo.vai_tro_quyen t
                JOIN dbo.vai_tro_tran_quyen c
                  ON c.vai_tro_id = t.vai_tro_id
                 AND c.quyen_id = t.quyen_id
                 AND c.ma_phan_he_ap_dung = t.ma_phan_he_ap_dung
                JOIN dbo.vai_tro r ON r.id = t.vai_tro_id
                JOIN dbo.quyen p ON p.id = t.quyen_id
                """, String.class))
                .containsExactlyInAnyOrderElementsOf(EXPECTED_BINDINGS);

        assertThat(jdbc.queryForList("""
                SELECT ma FROM dbo.quyen
                WHERE ma IN (N'ctsv.student.read', N'ctsv.foundation.verify',
                             N'drl.config.manage', N'drl.approval.read', N'drl.unit.manage')
                """, String.class)).isEmpty();
        assertThat(jdbc.queryForObject(
                "SELECT catalog_version FROM dbo.authz_catalog_meta WHERE id = 1", Long.class))
                .as("Each catalogue migration increments the baseline exactly once")
                .isEqualTo(jdbc.queryForObject("""
                        SELECT COUNT_BIG(*) FROM dbo.flyway_schema_history WHERE success=1
                          AND version IN ('61','66','79','87','94','97','98','99')
                        """, Long.class));
        assertThat(jdbc.queryForList("""
                SELECT name FROM sys.triggers
                WHERE name IN ('TR_quyen_authz_guard', 'TR_vttq_authz_guard', 'TR_pqnd_authz_guard')
                  AND is_disabled = 0
                ORDER BY name
                """, String.class))
                .containsExactly("TR_pqnd_authz_guard", "TR_quyen_authz_guard", "TR_vttq_authz_guard");
    }

    private static void assertL1IndexesPreserveLegacyAndCanonicalGrants(JdbcTemplate jdbc) {
        assertIndex(jdbc,
                "phan_quyen_nguoi_dung", "ux_foundation_current_role",
                List.of("nguoi_dung_id ASC", "vai_tro_id ASC", "ma_phan_he ASC"), Set.of(),
                "hieu_luc_denISNULLANDdon_vi_idISNULL", true);
        assertIndex(jdbc,
                "phan_quyen_nguoi_dung", "UX_pqnd_user_role_module_indefinite",
                List.of("nguoi_dung_id ASC", "vai_tro_id ASC", "ma_phan_he ASC"), Set.of(),
                "la_grant_chuan=1ANDhieu_luc_denISNULL", true);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys.indexes
                WHERE object_id = OBJECT_ID('dbo.phan_quyen_nguoi_dung')
                  AND name = 'UX_pqnd_user_module_indefinite'
                """, Integer.class))
                .as("Legacy single-role unique index must be replaced in V79")
                .isZero();
        assertIndex(jdbc,
                "phan_quyen_nguoi_dung", "IX_pqnd_user_lookup",
                List.of("nguoi_dung_id ASC", "ma_phan_he ASC", "hieu_luc_tu ASC", "hieu_luc_den ASC"),
                Set.of("id", "vai_tro_id", "rowversion", "la_grant_chuan"), "", false);
        assertIndex(jdbc,
                "phan_quyen_nguoi_dung", "IX_pqnd_admin_ctsv_active",
                List.of("vai_tro_id ASC", "hieu_luc_tu ASC", "nguoi_dung_id ASC"), Set.of(),
                "ma_phan_he=N'CTSV'ANDhieu_luc_denISNULLANDla_grant_chuan=1", false);
        assertIndex(jdbc,
                "nhat_ky_phan_quyen", "IX_nkpq_created",
                List.of("created_at DESC", "id DESC"), Set.of(), "", false);
        assertIndex(jdbc,
                "nhat_ky_phan_quyen", "IX_nkpq_target",
                List.of("target_type ASC", "target_id ASC", "created_at DESC"), Set.of(), "", false);
        assertIndex(jdbc,
                "phan_quyen_nguoi_dung_tu_choi", "PK_pqnd_tu_choi",
                List.of("grant_id ASC", "quyen_id ASC"), Set.of(), "", true);
        assertThat(jdbc.queryForObject("""
                SELECT type FROM sys.indexes
                WHERE object_id = OBJECT_ID('dbo.phan_quyen_nguoi_dung_tu_choi') AND is_primary_key = 1
                """, Integer.class)).isEqualTo(1);
    }

    private static void assertEntityColumnsMatchPhysicalSchema(JdbcTemplate jdbc) {
        for (Class<?> entityType : List.of(NguoiDung.class, VaiTro.class, PhanQuyenNguoiDung.class)) {
            String table = entityType.getAnnotation(Table.class).name();
            var columns = jdbc.queryForList("""
                    SELECT name, is_nullable, max_length, is_identity, system_type_id
                    FROM sys.columns WHERE object_id = OBJECT_ID(?)
                    """, "dbo." + table);
            var mappedColumns = new HashSet<String>();

            for (var field : entityType.getDeclaredFields()) {
                var column = field.getAnnotation(Column.class);
                if (column == null) {
                    continue;
                }

                mappedColumns.add(column.name());
                var actual = columns.stream()
                        .filter(metadata -> column.name().equals(metadata.get("name")))
                        .findFirst()
                        .orElseThrow();
                assertThat(actual.get("is_nullable"))
                        .as(table + "." + column.name())
                        .isEqualTo(column.nullable());
                assertThat(actual.get("is_identity"))
                        .isEqualTo(field.isAnnotationPresent(GeneratedValue.class));
                if (field.getType() == String.class && !column.columnDefinition().contains("(max)")) {
                    assertThat(((Number) actual.get("max_length")).intValue()).isEqualTo(column.length() * 2);
                }
                if (column.columnDefinition().equals("rowversion")) {
                    assertThat(((Number) actual.get("max_length")).intValue()).isEqualTo(8);
                    assertThat(((Number) actual.get("system_type_id")).intValue()).isEqualTo(189);
                }
            }

            assertThat(mappedColumns).containsExactlyInAnyOrderElementsOf(
                    columns.stream().map(column -> column.get("name").toString()).toList());
        }
    }

    private static void assertHibernateValidationAndLegacyJpaRollback(DataSource source) throws Exception {
        var jdbc = new JdbcTemplate(source);
        var factoryBean = new LocalContainerEntityManagerFactoryBean();
        factoryBean.setDataSource(source);
        factoryBean.setPackagesToScan("pbl6.ctsv");
        factoryBean.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        // Match DrlConfiguration's production metadata strategy as well as its naming strategy.
        factoryBean.setJpaPropertyMap(Map.of(
                "hibernate.hbm2ddl.auto", "validate",
                "hibernate.physical_naming_strategy", "pbl6.ctsv.drl.config.DrlPhysicalNamingStrategy",
                "hibernate.hbm2ddl.jdbc_metadata_extraction_strategy", "individually"));
        factoryBean.afterPropertiesSet();

        try (var entityManager = Objects.requireNonNull(factoryBean.getObject()).createEntityManager()) {
            assertThat(factoryBean.getObject().getMetamodel().getEntities()).isNotEmpty();
            String email = "SYNTHETIC-JPA-AUTHZ-" + UUID.randomUUID() + "@example.invalid";
            entityManager.getTransaction().begin();
            try {
                var user = new NguoiDung();
                user.setDiaChiEmail(email);
                entityManager.persist(user);

                var role = new VaiTro();
                role.setMa("SYNTHETIC-" + UUID.randomUUID());
                entityManager.persist(role);

                var grant = new PhanQuyenNguoiDung();
                grant.setNguoiDungId(user.getId());
                grant.setVaiTroId(role.getId());
                entityManager.persist(grant);

                entityManager.flush();
                entityManager.refresh(user);
                entityManager.refresh(role);
                entityManager.refresh(grant);
                assertThat(user.getAuthzVersion()).isZero();
                assertThat(user.getPhienBan()).hasSize(8);
                assertThat(role.getRowversion()).hasSize(8);
                assertThat(grant.getRowversion()).hasSize(8);
                assertThat(grant.isLaGrantChuan()).isFalse();
                assertThat(grant.getMaPhanHe()).isNull();
                assertThat(grant.getHieuLucTu()).isNull();
                assertThat(grant.getBaoGomDonViCon()).isNull();

                byte[] previousVersion = role.getRowversion();
                role.setMoTa("SYNTHETIC legacy update");
                entityManager.flush();
                entityManager.refresh(role);
                assertThat(role.getRowversion()).isNotEqualTo(previousVersion);

                entityManager.unwrap(Session.class).doWork(connection -> {
                    try (var statement = connection.prepareStatement(
                            "UPDATE dbo.nguoi_dung SET authz_version = authz_version + 1 WHERE id = ?")) {
                        statement.setLong(1, user.getId());
                        statement.executeUpdate();
                    }
                });
                entityManager.refresh(user);
                assertThat(user.getAuthzVersion()).isEqualTo(1L);
            } finally {
                entityManager.getTransaction().rollback();
            }

            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM dbo.nguoi_dung WHERE dia_chi_email = ?", Integer.class, email))
                    .isZero();
        } finally {
            factoryBean.destroy();
        }
    }

    private static void assertIndex(
            JdbcTemplate jdbc, String table, String name, List<String> expectedKeys,
            Set<String> expectedIncludes, String expectedFilter, boolean expectedUnique) {
        var columns = jdbc.queryForList("""
                SELECT c.name, ic.key_ordinal, ic.is_descending_key, ic.is_included_column
                FROM sys.indexes i
                JOIN sys.index_columns ic ON ic.object_id = i.object_id AND ic.index_id = i.index_id
                JOIN sys.columns c ON c.object_id = ic.object_id AND c.column_id = ic.column_id
                WHERE i.object_id = OBJECT_ID(?) AND i.name = ?
                ORDER BY ic.key_ordinal
                """, "dbo." + table, name);
        var keys = columns.stream()
                .filter(column -> ((Number) column.get("key_ordinal")).intValue() > 0)
                .map(column -> column.get("name")
                        + (Boolean.TRUE.equals(column.get("is_descending_key")) ? " DESC" : " ASC"))
                .toList();
        var includes = columns.stream()
                .filter(column -> Boolean.TRUE.equals(column.get("is_included_column")))
                .map(column -> column.get("name").toString())
                .toList();

        assertThat(keys).as(name + " keys").isEqualTo(expectedKeys);
        assertThat(includes).as(name + " INCLUDE").containsExactlyInAnyOrderElementsOf(expectedIncludes);

        var metadata = jdbc.queryForMap("""
                SELECT filter_definition, is_unique, is_disabled FROM sys.indexes
                WHERE object_id = OBJECT_ID(?) AND name = ?
                """, "dbo." + table, name);
        assertThat(metadata.get("is_unique")).isEqualTo(expectedUnique);
        assertThat(metadata.get("is_disabled")).isEqualTo(false);
        String normalizedFilter = Objects.toString(metadata.get("filter_definition"), "")
                .replaceAll("[\\s\\[\\]()]", "");
        assertThat(normalizedFilter).as(name + " filter").isEqualTo(expectedFilter);
    }

    private static List<String> keyColumns(JdbcTemplate jdbc, String table, String key) {
        return jdbc.queryForList("""
                SELECT c.name FROM sys.indexes i
                JOIN sys.index_columns ic ON ic.object_id = i.object_id AND ic.index_id = i.index_id
                JOIN sys.columns c ON c.object_id = ic.object_id AND c.column_id = ic.column_id
                WHERE i.object_id = OBJECT_ID(?) AND i.name = ? AND ic.key_ordinal > 0
                ORDER BY ic.key_ordinal
                """, String.class, "dbo." + table, key);
    }
}
