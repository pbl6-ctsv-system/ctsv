package pbl6.ctsv.shcn;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * SQL_SERVER_REAL, opt-in only. Migrations run only on two owner-provisioned databases with
 * shcn_phase1_owner=SHCN-P0-02. No database creation, cleanup or DEV fallback.
 * SHCN_PHASE1_RBAC_FRESH_DATABASE must be empty; SHCN_PHASE1_RBAC_UPGRADE_DATABASE empty or V68.
 */
@EnabledIfSystemProperty(named = "shcn.test.enabled", matches = "true")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ShcnPhase1RbacIT {
    private static final String[] ROLES = {"shcn_truong_khoa", "shcn_giang_vien", "shcn_chuyen_vien",
            "shcn_pho_phong", "shcn_pho_hieu_truong"};
    private static final Map<String, List<String>> MATRIX = Map.of(
            "shcn_truong_khoa", List.of("shcn.phanCongKhoa.read", "shcn.phanCongKhoa.prepare", "shcn.phanCongKhoa.submit"),
            "shcn_giang_vien", List.of(),
            "shcn_chuyen_vien", List.of("shcn.dot.read", "shcn.dot.prepare", "shcn.reference.read",
                    "shcn.phanCongTongHop.read", "shcn.phanCongTongHop.prepare", "shcn.phanCongTongHop.submit",
                    "shcn.lichHop.read", "shcn.lichHop.schedule"),
            "shcn_pho_phong", List.of("shcn.phanCongTongHop.read", "shcn.phanCongTongHop.confirm", "shcn.dot.read", "shcn.lichHop.read"),
            "shcn_pho_hieu_truong", List.of("shcn.phanCongTongHop.read", "shcn.phanCongTongHop.sign"));
    private JdbcTemplate jdbc;
    private TransactionTemplate tx;
    private String script;

    @BeforeAll
    void migrateFreshAndUpgradeWithoutChangingSchemaAccountsOrStandbyAuthz() throws Exception {
        var fresh = guardedSource(System.getenv("SHCN_PHASE1_RBAC_FRESH_DATABASE"));
        var upgrade = guardedSource(System.getenv("SHCN_PHASE1_RBAC_UPGRADE_DATABASE"));
        var freshJdbc = new JdbcTemplate(fresh);
        var upgradeJdbc = new JdbcTemplate(upgrade);
        assertThat(freshJdbc.queryForObject("SELECT DB_NAME()", String.class))
                .isNotEqualTo(upgradeJdbc.queryForObject("SELECT DB_NAME()", String.class));
        assertThat(freshJdbc.queryForObject("SELECT COUNT(*) FROM sys.tables WHERE is_ms_shipped=0", Integer.class)).isZero();
        var at68 = flyway(upgrade, "68");
        var current = at68.info().current();
        if (current == null) {
            assertThat(upgradeJdbc.queryForObject("SELECT COUNT(*) FROM sys.tables WHERE is_ms_shipped=0", Integer.class)).isZero();
        } else assertThat(current.getVersion().getVersion()).isEqualTo("68");
        at68.migrate();
        at68.validate();
        var before = snapshot(upgradeJdbc);
        var at70 = flyway(upgrade, "70");
        at70.migrate();
        at70.validate();
        assertThat(at70.info().current().getVersion().getVersion()).isEqualTo("70");
        assertThat(snapshot(upgradeJdbc)).isEqualTo(before);
        var fresh70 = flyway(fresh, "70");
        fresh70.migrate();
        fresh70.validate();
        verifyMatrix(freshJdbc);
        verifyMatrix(upgradeJdbc);
        jdbc = upgradeJdbc;
        tx = new TransactionTemplate(new DataSourceTransactionManager(upgrade));
        try (var input = Objects.requireNonNull(getClass().getResourceAsStream("/db/migration/V70__shcn_phase1_rbac_catalog.sql"))) {
            script = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static DataSource guardedSource(String name) throws Exception {
        if (!Boolean.getBoolean("shcn.test.enabled") || name == null || !name.matches("ctsv_shcn_rbac_test_[A-Za-z0-9_]{1,80}"))
            throw new IllegalStateException("Explicit owner-provisioned SHCN RBAC test database required");
        String port = System.getenv("P00_SQL_PORT");
        if (port == null || !port.matches("[1-9][0-9]{0,4}") || Integer.parseInt(port) > 65535)
            throw new IllegalStateException("Verified SQL TCP port required");
        var options = new Properties();
        options.setProperty("integratedSecurity", "true");
        options.setProperty("encrypt", "true");
        options.setProperty("trustServerCertificate", "true");
        var source = new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),
                "jdbc:sqlserver://localhost:" + port + ";databaseName=" + name
                        + ";connectRetryCount=0;loginTimeout=5;socketTimeout=30000", options);
        try (var connection = source.getConnection(); var command = connection.createStatement();
             var rows = command.executeQuery("""
                     SELECT DB_NAME(),CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')),
                            SUSER_SNAME(owner_sid),SUSER_SNAME(),compatibility_level,collation_name,
                            (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties
                             WHERE class=0 AND name=N'shcn_phase1_owner')
                     FROM sys.databases WHERE database_id=DB_ID()
                     """)) {
            if (!rows.next() || !name.equals(rows.getString(1)) || !"DEV2022".equals(rows.getString(2))
                    || !Objects.equals(rows.getString(3), rows.getString(4)) || rows.getInt(5) != 160
                    || !"Vietnamese_100_CI_AS_SC".equals(rows.getString(6)) || !"SHCN-P0-02".equals(rows.getString(7)))
                throw new IllegalStateException("SHCN RBAC database/owner/marker mismatch; no migration allowed");
        }
        return source;
    }

    private static Flyway flyway(DataSource source, String target) {
        return Flyway.configure().dataSource(source).target(target).cleanDisabled(true).baselineOnMigrate(false).load();
    }

    private static Map<String, Object> snapshot(JdbcTemplate source) {
        return Map.of(
                "columns", source.queryForList("""
                        SELECT s.name schema_name,t.name table_name,c.name column_name,c.column_id,c.system_type_id,
                               c.max_length,c.precision,c.scale,c.is_nullable,c.is_identity
                        FROM sys.tables t JOIN sys.schemas s ON s.schema_id=t.schema_id
                        JOIN sys.columns c ON c.object_id=t.object_id ORDER BY s.name,t.name,c.column_id
                        """),
                "roles", stableRows(source, """
                        SELECT * FROM dbo.vai_tro WHERE ma IN
                        (N'admin_ctsv',N'pho_hieu_truong',N'pho_truong_phong',N'cv_ctsv',N'khoa',N'gvcn',N'lop_truong',N'sinh_vien') ORDER BY id
                        """),
                "permissions", stableRows(source, "SELECT * FROM dbo.quyen ORDER BY id"),
                "ceilings", stableRows(source, "SELECT * FROM dbo.vai_tro_tran_quyen ORDER BY vai_tro_id,quyen_id,ma_phan_he_ap_dung"),
                "templates", stableRows(source, "SELECT * FROM dbo.vai_tro_quyen ORDER BY vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau"),
                "accountCount", source.queryForObject("SELECT COUNT(*) FROM dbo.TaiKhoan", Integer.class),
                "accountRoleCount", source.queryForObject("SELECT COUNT(*) FROM dbo.TaiKhoan_VaiTro", Integer.class),
                "scopeCount", source.queryForObject("SELECT COUNT(*) FROM dbo.phan_quyen_nguoi_dung", Integer.class),
                "courseCount", source.queryForObject("SELECT COUNT(*) FROM shcn.shcn_lop_hoc_phan", Integer.class));
    }

    private static List<Map<String, Object>> stableRows(JdbcTemplate source, String sql) {
        return source.queryForList(sql).stream().<Map<String, Object>>map(row -> {
            var normalized = new LinkedHashMap<String, Object>();
            row.forEach((key, value) -> normalized.put(key,
                    value instanceof byte[] bytes ? HexFormat.of().formatHex(bytes) : value));
            return normalized;
        }).toList();
    }

    private static List<String> permissions(JdbcTemplate source, String role) {
        return source.queryForList("""
                SELECT c.MaChucNang FROM dbo.VaiTro r
                JOIN dbo.VaiTro_ChucNang m ON m.VaiTroID=r.ID JOIN dbo.ChucNang c ON c.ID=m.ChucNangID
                WHERE r.MaVaiTro=? COLLATE Latin1_General_100_BIN2 AND c.MaChucNang LIKE N'shcn.%'
                """, String.class, role);
    }

    private static void verifyMatrix(JdbcTemplate source) {
        for (String role : ROLES) {
            assertThat(source.queryForList("SELECT MaVaiTro FROM dbo.VaiTro WHERE MaVaiTro=? COLLATE Latin1_General_100_BIN2 AND TrangThai=1", String.class, role)).containsExactly(role);
            assertThat(source.queryForList("SELECT ma FROM dbo.vai_tro WHERE ma COLLATE Latin1_General_100_BIN2=? AND dang_hoat_dong=1", String.class, role)).containsExactly(role);
            assertThat(permissions(source, role)).containsExactlyInAnyOrderElementsOf(MATRIX.get(role));
        }
        assertThat(permissions(source, "AUTH_ADMIN")).isEmpty();
    }

    @Test
    void exactRolePermissionMatrixAndNegativeRoles() {
        verifyMatrix(jdbc);
    }

    @Test
    void retainsFacultySigningPermissionCatalogueButRemovesOnlyItsAssignment() {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ChucNang WHERE MaChucNang=N'shcn.phanCongKhoa.sign' COLLATE Latin1_General_100_BIN2", Integer.class)).isEqualTo(1);
        assertThat(permissions(jdbc, "shcn_truong_khoa")).doesNotContain("shcn.phanCongKhoa.sign");
    }

    @Test
    void writesOneMigrationAuditWithNoAccountsOrBusinessFixtures() {
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.NhatKyAuth WHERE TacNhanHeThong='migration' AND HanhDong='RBAC_SEEDED'
                AND LyDo LIKE N'SHCN-P0-02 V70%'
                """, Integer.class)).isEqualTo(1);
    }

    @Test
    void catalogueCanBeReplayedWithoutDuplicateRolesPermissionsOrAssignments() {
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var before = jdbc.queryForList("SELECT VaiTroID,ChucNangID FROM dbo.VaiTro_ChucNang ORDER BY VaiTroID,ChucNangID");
            int roleCount = jdbc.queryForObject("SELECT COUNT(*) FROM dbo.VaiTro", Integer.class);
            int permissionCount = jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ChucNang", Integer.class);
            jdbc.execute(script);
            verifyMatrix(jdbc);
            assertThat(jdbc.queryForList("SELECT VaiTroID,ChucNangID FROM dbo.VaiTro_ChucNang ORDER BY VaiTroID,ChucNangID")).isEqualTo(before);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.VaiTro", Integer.class)).isEqualTo(roleCount);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ChucNang", Integer.class)).isEqualTo(permissionCount);
        });
    }

    @Test
    void canonicalCaseCollisionIsRejectedBeforeCatalogueMutation() {
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            jdbc.update("INSERT dbo.VaiTro(MaVaiTro,TenVaiTro,TrangThai) VALUES(N'SHCN_PHO_PHONG',N'Synthetic noncanonical role',1)");
            jdbc.execute(script);
        })).hasStackTraceContaining("SHCN role code is not canonical");
    }
}
