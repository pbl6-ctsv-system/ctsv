package pbl6.ctsv.foundation.authz;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.IntStream;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies upgrade compatibility from V59 legacy grants (V7..V33) through V60/V61, V65 -> V66 retirement,
 * and up to the latest repository schema version without breaking historical milestone evidence.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AuthzUpgradeIT {

    static final String EMAIL = "SYNTHETIC-AUTHZ-UPGRADE-7@example.invalid";
    static final String UNIT = "SYNTHETIC-AUTHZ-UPGRADE-7";
    static final Path EVIDENCE = Path.of("target/authz-upgrade-evidence.json");

    private static final String[] PROTECTED_ID_TABLES = {
            "nguoi_dung", "can_bo", "sinh_vien", "vai_tro",
            "phan_quyen_nguoi_dung", "nhat_ky_phan_quyen", "authz_idempotency_receipt", "hb_nhat_ky",
            "VaiTro", "ChucNang", "NhatKyAuth", "LienKetHoSo"
    };

    private final ObjectMapper mapper = new ObjectMapper();
    private DataSource source;
    private JdbcTemplate sql;
    private ObjectNode evidence;

    @BeforeAll
    void genuineUpgradeOrVerifyRecordedRun() throws Exception {
        source = AuthzTestDatabase.source(AuthzTestDatabase.UPGRADE);
        sql = new JdbcTemplate(source);

        if (sql.queryForObject("SELECT COUNT(*) FROM sys.tables", Integer.class) == 0) {
            initializeLegacyBaselineAt59();
        } else {
            loadExistingMilestoneEvidence();
        }

        verifyHistoricalV59ToV61Milestones();
        verifyV65ToV66RetirementAndLatestSchema();
    }

    private void initializeLegacyBaselineAt59() throws Exception {
        assertThat(Files.exists(EVIDENCE))
                .as("Do not overwrite evidence belonging to another upgrade run")
                .isFalse();
        evidence = mapper.createObjectNode();
        evidence.put("database", AuthzTestDatabase.UPGRADE)
                .put("initialTables", 0)
                .put("startedAt", Instant.now().toString());
        saveEvidence();

        AuthzTestDatabase.migrateUpgrade("59");
        seedLegacyAt59();
        assertThat(appliedVersion()).isEqualTo(59);

        ObjectNode snapshot = evidence.putObject("legacyAt59");
        legacySnapshots().forEach(snapshot::put);
        evidence.put("v59At", Instant.now().toString());
        saveEvidence();
    }

    private void loadExistingMilestoneEvidence() throws Exception {
        assertThat(Files.isRegularFile(EVIDENCE))
                .as("Existing upgrade DB requires its original milestone evidence file")
                .isTrue();
        evidence = (ObjectNode) mapper.readTree(EVIDENCE.toFile());
        assertThat(evidence.path("database").asText()).isEqualTo(AuthzTestDatabase.UPGRADE);
        assertThat(evidence.has("legacyAt59"))
                .as("Never infer a V59 baseline from an already-upgraded database")
                .isTrue();
    }

    private void verifyHistoricalV59ToV61Milestones() throws Exception {
        if (appliedVersion() == 59) {
            assertLegacyUnchanged();
            AuthzTestDatabase.migrateUpgrade("60");
            assertThat(appliedVersion()).isEqualTo(60);
            assertLegacyUnchanged();
            assertThat(sql.queryForObject(
                    "SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung WHERE la_grant_chuan <> 0",
                    Integer.class)).isZero();
            evidence.put("v60At", Instant.now().toString());
            saveEvidence();
        }

        if (appliedVersion() == 60) {
            assertThat(evidence.has("v60At")).isTrue();
            AuthzTestDatabase.migrateUpgrade("61");
            assertThat(appliedVersion()).isEqualTo(61);
            assertLegacyUnchanged();
            evidence.put("v61At", Instant.now().toString());
            saveEvidence();
            System.out.println("AUTHZ UPGRADE REAL: V59 + legacy -> V60 -> V61; evidence=" + EVIDENCE);
        } else {
            assertThat(appliedVersion()).isBetween(61, AuthzTestDatabase.LATEST_VERSION);
            assertThat(evidence.has("v61At")).isTrue();
            System.out.println("AUTHZ HISTORICAL REVALIDATION: recorded V59 -> V61; evidence=" + EVIDENCE);
        }
        assertLegacyUnchanged();
    }

    private void verifyV65ToV66RetirementAndLatestSchema() throws Exception {
        if (appliedVersion() < 65) {
            AuthzTestDatabase.migrateUpgrade("65");
            assertThat(appliedVersion()).isEqualTo(65);
            assertLegacyUnchanged();
            evidence.put("v65At", Instant.now().toString());
            saveEvidence();
        }

        if (appliedVersion() == 65) {
            Map<String, String> beforeV66 = protectedDataSnapshot();
            String guardsBefore = guardDefinitionsSnapshot();
            long revisionBefore = sql.queryForObject(
                    "SELECT catalog_version FROM dbo.authz_catalog_meta WHERE id = 1", Long.class);
            assertThat(count("quyen")).isEqualTo(21);
            assertThat(count("vai_tro_tran_quyen")).isEqualTo(26);
            assertThat(count("vai_tro_quyen")).isEqualTo(26);

            ObjectNode snapshot = evidence.putObject("retirementAt65");
            snapshot.put("catalogVersion", revisionBefore)
                    .put("permissions", 21)
                    .put("ceilings", 26)
                    .put("templates", 26);
            ObjectNode preserved = snapshot.putObject("protectedData");
            beforeV66.forEach(preserved::put);
            snapshot.put("guardDefinitions", guardsBefore);
            saveEvidence();

            AuthzTestDatabase.migrateUpgrade("66");
            assertThat(appliedVersion()).isEqualTo(66);
            assertThat(sql.queryForObject("SELECT catalog_version FROM dbo.authz_catalog_meta WHERE id = 1", Long.class))
                    .isEqualTo(revisionBefore + 1);
            assertThat(count("quyen")).isEqualTo(19);
            assertThat(count("vai_tro_tran_quyen")).isEqualTo(22);
            assertThat(count("vai_tro_quyen")).isEqualTo(22);
            assertThat(protectedDataSnapshot()).isEqualTo(beforeV66);
            assertThat(guardDefinitionsSnapshot()).isEqualTo(guardsBefore);
            evidence.put("v66At", Instant.now().toString());
            saveEvidence();
            System.out.println("AUTHZ RETIREMENT REAL: V65 -> V66; evidence=" + EVIDENCE);
        } else {
            assertThat(appliedVersion()).isBetween(66, AuthzTestDatabase.LATEST_VERSION);
            assertThat(evidence.has("v66At") && evidence.has("retirementAt65"))
                    .as("Never infer a V65 -> V66 retirement without its recorded snapshot")
                    .isTrue();
        }

        if (appliedVersion() < AuthzTestDatabase.LATEST_VERSION) {
            AuthzTestDatabase.migrateUpgrade(Integer.toString(AuthzTestDatabase.LATEST_VERSION));
            assertThat(appliedVersion()).isEqualTo(AuthzTestDatabase.LATEST_VERSION);
            evidence.put("v" + AuthzTestDatabase.LATEST_VERSION + "At", Instant.now().toString());
            saveEvidence();
        } else {
            AuthzTestDatabase.migrateUpgrade(Integer.toString(AuthzTestDatabase.LATEST_VERSION));
        }

        assertLegacyUnchanged();
        assertThat(guardDefinitionsSnapshot())
                .isEqualTo(evidence.path("retirementAt65").path("guardDefinitions").asText());
        protectedDataSnapshot().forEach((table, payload) -> assertThat(payload)
                .as("Protected V65 data must remain unchanged for " + table)
                .isEqualTo(evidence.path("retirementAt65").path("protectedData").path(table).asText()));
        assertThat(sql.queryForObject("SELECT catalog_version FROM dbo.authz_catalog_meta WHERE id = 1", Long.class))
                .isEqualTo(evidence.path("retirementAt65").path("catalogVersion").asLong() + 1);
    }

    @Test
    void allSevenLegacyMigrationsKeepExactPkFkPayloadAndAuthPermissions() {
        assertLegacyUnchanged();
        assertAuthPermissionEdges(sql);
        assertThat(evidence.path("initialTables").asInt()).isZero();
        assertThat(evidence.has("v59At") && evidence.has("v60At") && evidence.has("v61At")).isTrue();
        assertThat(sql.queryForList(
                "SELECT version FROM dbo.flyway_schema_history WHERE success = 1 ORDER BY installed_rank",
                String.class))
                .containsExactlyElementsOf(
                        IntStream.rangeClosed(1, AuthzTestDatabase.LATEST_VERSION).mapToObj(Integer::toString).toList());
        assertThat(sql.queryForObject(
                "SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung WHERE la_grant_chuan = 0", Integer.class))
                .isEqualTo(10);
        assertThat(sql.queryForObject(
                "SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung WHERE la_grant_chuan = 1", Integer.class))
                .isZero();
        assertThat(sql.queryForObject(
                "SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung WHERE don_vi_id IS NOT NULL AND bao_gom_don_vi_con = 1",
                Integer.class)).isEqualTo(1);
    }

    @Test
    void upgradedSchemaPassesSameHibernateValidationAndLegacyJpaRollback() throws Exception {
        var schemaCheck = new AuthzM1SchemaIT();
        schemaCheck.source = source;
        schemaCheck.jdbc = sql;
        schemaCheck.hibernateValidatesCtsvAndLegacyWritesStillUseDatabaseDefaultsAndRollback();
        schemaCheck.affectedEntityColumnsMatchPhysicalNullabilityWidthAndIdentity();
        schemaCheck.l1IndexesPreserveLegacyUniqueAndCanonicalPredicate();
    }

    @Test
    void newCanonicalGrantCoexistsWithLegacyGlobalAndScopedAndRollsBack() throws Exception {
        try (var connection = source.getConnection()) {
            connection.setAutoCommit(false);
            var jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            try {
                long userId = jdbc.queryForObject(
                        "SELECT id FROM dbo.nguoi_dung WITH(UPDLOCK, HOLDLOCK) WHERE dia_chi_email = ?",
                        Long.class, EMAIL);
                jdbc.update("""
                        INSERT dbo.phan_quyen_nguoi_dung(
                            nguoi_dung_id, vai_tro_id, ma_phan_he, hieu_luc_tu,
                            nguoi_cap_quyen_id, thoi_diem_tao, bao_gom_don_vi_con, la_grant_chuan)
                        SELECT ?, id, 'SHCN', '2099-01-01', ?, SYSUTCDATETIME(), 0, 1
                        FROM dbo.vai_tro
                        WHERE ma = 'cv_ctsv'
                        """, userId, userId);
                assertThat(jdbc.queryForObject(
                        "SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung WHERE nguoi_dung_id = ?",
                        Integer.class, userId)).isEqualTo(11);
                assertThat(jdbc.queryForObject(
                        "SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung WHERE nguoi_dung_id = ? AND la_grant_chuan = 1",
                        Integer.class, userId)).isEqualTo(1);
            } finally {
                connection.rollback();
            }
        }
        assertLegacyUnchanged();
    }

    private void seedLegacyAt59() throws Exception {
        try (var connection = source.getConnection()) {
            connection.setAutoCommit(false);
            var jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            try {
                long userId = jdbc.queryForObject(
                        "INSERT dbo.nguoi_dung(dia_chi_email, dang_hoat_dong) OUTPUT inserted.id VALUES (?, 1)",
                        Long.class, EMAIL);
                long unitId = jdbc.queryForObject(
                        "INSERT dbo.don_vi(ma) OUTPUT inserted.id VALUES (?)",
                        Long.class, UNIT);
                jdbc.update("INSERT dbo.can_bo(ma_cb, nguoi_dung_id) VALUES (?, ?)", UNIT, userId);

                // V7, V15, V16, V18, V25, V32 legacy global grants.
                String[][] legacyGrants = {
                        {"mghp_chuyen_vien", "MGHP"}, {"mghp_pho_phong", "MGHP"}, {"ctsv.roles.manage", "CTSV"},
                        {"shcn_truong_khoa", "SHCN"}, {"shcn_giang_vien", "SHCN"}, {"hoc_bong_chuyen_vien", "HOC_BONG"},
                        {"shcn_chuyen_vien", "SHCN"}, {"mghp_pho_hieu_truong", "MGHP"}, {"mghp_quan_tri_ky", "MGHP"}
                };
                for (String[] grant : legacyGrants) {
                    jdbc.update("""
                            INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id, vai_tro_id, ma_phan_he)
                            SELECT ?, id, ? FROM dbo.vai_tro WHERE ma = ?
                            """, userId, grant[1], grant[0]);
                }
                // Scoped SHCN faculty grant with child units.
                jdbc.update("""
                        INSERT dbo.phan_quyen_nguoi_dung(
                            nguoi_dung_id, vai_tro_id, ma_phan_he, don_vi_id,
                            bao_gom_don_vi_con, hieu_luc_tu, nguoi_cap_quyen_id, thoi_diem_tao)
                        SELECT ?, id, 'SHCN', ?, 1, '2099-01-01', ?, SYSUTCDATETIME()
                        FROM dbo.vai_tro
                        WHERE ma = 'shcn_truong_khoa'
                        """, userId, unitId, userId);
                jdbc.update("""
                        INSERT dbo.hb_nhat_ky(
                            nguoi_dung_id, vai_tro_id, loai_doi_tuong, doi_tuong_id,
                            pham_vi, hanh_dong, du_lieu_sau, ly_do, thoi_diem, correlation_id)
                        SELECT ?, id, 'SYNTHETIC_AUTHZ_UPGRADE', 1, 'HOC_BONG', 'CREATE',
                               '{}', 'SYNTHETIC seven migration upgrade', SYSUTCDATETIME(), NEWID()
                        FROM dbo.vai_tro
                        WHERE ma = 'hoc_bong_chuyen_vien'
                        """, userId);

                assertThat(jdbc.queryForObject(
                        "SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung WHERE nguoi_dung_id = ?",
                        Integer.class, userId)).isEqualTo(10);
                assertThat(jdbc.queryForObject(
                        "SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung WHERE nguoi_dung_id = ? AND hieu_luc_tu IS NULL",
                        Integer.class, userId)).isEqualTo(9);
                assertAuthPermissionEdges(jdbc);
                connection.commit();
            } catch (Throwable failure) {
                connection.rollback();
                throw failure;
            }
        }
    }

    private Map<String, String> legacySnapshots() {
        var result = new LinkedHashMap<String, String>();
        String roleFilter = appliedVersion() >= 60 ? " WHERE cach_gan IS NULL" : "";
        result.put("roles", queryJson("SELECT id,ma,ten,mo_ta,dang_hoat_dong FROM dbo.vai_tro" + roleFilter + " ORDER BY id"));
        result.put("grants", queryJson(
                "SELECT id,nguoi_dung_id,vai_tro_id,ma_phan_he,don_vi_id,bao_gom_don_vi_con,hieu_luc_tu,hieu_luc_den,nguoi_cap_quyen_id,thoi_diem_tao FROM dbo.phan_quyen_nguoi_dung ORDER BY id"));
        result.put("hbAudit", queryJson("SELECT * FROM dbo.hb_nhat_ky ORDER BY id"));
        result.put("authRoles", queryJson("SELECT * FROM dbo.VaiTro ORDER BY ID"));
        result.put("authPermissions", queryJson("SELECT * FROM dbo.ChucNang ORDER BY ID"));
        result.put("authEdges", queryJson("SELECT * FROM dbo.VaiTro_ChucNang ORDER BY VaiTroID,ChucNangID"));
        result.put("authAudit", queryJson("SELECT * FROM dbo.NhatKyAuth ORDER BY ID"));
        return result;
    }

    private Map<String, String> protectedDataSnapshot() {
        var result = new LinkedHashMap<String, String>();
        for (String table : PROTECTED_ID_TABLES) {
            result.put(table, queryJson("SELECT * FROM dbo." + table + " ORDER BY id"));
        }
        result.put("denies", queryJson("SELECT * FROM dbo.phan_quyen_nguoi_dung_tu_choi ORDER BY grant_id,quyen_id"));
        result.put("authRoleBindings", queryJson("SELECT * FROM dbo.TaiKhoan_VaiTro ORDER BY TaiKhoanID,VaiTroID"));
        result.put("authPermissionBindings", queryJson("SELECT * FROM dbo.VaiTro_ChucNang ORDER BY VaiTroID,ChucNangID"));
        return result;
    }

    private String guardDefinitionsSnapshot() {
        return queryJson(
                "SELECT name,is_disabled,OBJECT_DEFINITION(object_id) definition FROM sys.triggers WHERE name IN ('TR_quyen_authz_guard','TR_vttq_authz_guard') ORDER BY name");
    }

    private void assertLegacyUnchanged() {
        legacySnapshots().forEach((name, value) -> assertThat(value)
                .as("Exact legacy snapshot must stay unchanged for " + name)
                .isEqualTo(evidence.path("legacyAt59").path(name).asText()));
    }

    private void assertAuthPermissionEdges(JdbcTemplate jdbc) {
        assertThat(jdbc.queryForList("""
                SELECT r.MaVaiTro + ':' + p.MaChucNang
                FROM dbo.VaiTro_ChucNang e
                JOIN dbo.VaiTro r ON r.ID = e.VaiTroID
                JOIN dbo.ChucNang p ON p.ID = e.ChucNangID
                WHERE p.MaChucNang LIKE 'shcn.%'
                """, String.class))
                .containsExactlyInAnyOrder(
                        "shcn_truong_khoa:shcn.phanCongKhoa.read",
                        "shcn_truong_khoa:shcn.phanCongKhoa.prepare",
                        "shcn_chuyen_vien:shcn.dot.read",
                        "shcn_chuyen_vien:shcn.dot.prepare",
                        "shcn_chuyen_vien:shcn.reference.read",
                        "shcn_truong_khoa:shcn.phanCongKhoa.sign",
                        "shcn_truong_khoa:shcn.phanCongKhoa.submit");
    }

    private void saveEvidence() throws Exception {
        mapper.writerWithDefaultPrettyPrinter().writeValue(EVIDENCE.toFile(), evidence);
    }

    private int appliedVersion() {
        return sql.queryForObject(
                "SELECT MAX(CONVERT(int, version)) FROM dbo.flyway_schema_history WHERE success = 1", Integer.class);
    }

    private int count(String tableName) {
        return sql.queryForObject("SELECT COUNT(*) FROM dbo." + tableName, Integer.class);
    }

    private String queryJson(String query) {
        return String.join("", sql.queryForList(query + " FOR JSON PATH,INCLUDE_NULL_VALUES", String.class));
    }
}
