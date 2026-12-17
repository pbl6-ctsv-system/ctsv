package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.foundation.entity.CanBo;
import pbl6.ctsv.foundation.entity.ChuongTrinhDaoTao;
import pbl6.ctsv.foundation.entity.LopHocPhan;
import pbl6.ctsv.foundation.entity.PhanCongCoVanLop;
import pbl6.ctsv.foundation.repository.NhomCtdtDanhMucRepository;
import pbl6.ctsv.foundation.sync.SyncContractAndSchemaTest.CourseMapping;
import pbl6.ctsv.foundation.units.entity.DonVi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/** Consolidated SQL Server ITs for SYNC migrations (V2..V93), constraints, upgrade safety, and Hibernate validation. */
class SyncSchemaAndMigrationIT {

    private static final String ORIGINAL_COURSE = "9000000000000000101";
    private static final String EQUIVALENT_COURSE = "9000000000000000102";
    private static final String UNMAPPED_COURSE = "9000000000000000103";
    private static final String SEMESTER = "9000000000000000201";
    private static final String STUDENT = "9000000000000000301";

    @Test
    void exactTechnicalDdlSupportsNonemptyUpgradeAndTransactionalRollback() throws Exception {
        var ds = SyncTargetTestDatabase.ensureLatestSchema();
        String schema = "p02_probe_" + UUID.randomUUID().toString().replace("-", "");
        long source;
        try (var c = ds.getConnection();
             var q = c.prepareStatement(
                     "INSERT dbo.he_thong_ngoai(ma,ten) VALUES(?,N'P02 migration fixture');SELECT CAST(SCOPE_IDENTITY() AS bigint)")) {
            q.setString(1, "P02-MIG-" + schema);
            try (var r = q.executeQuery()) {
                r.next();
                source = r.getLong(1);
            }
        }
        try (var c = ds.getConnection()) {
            c.setAutoCommit(false);
            try {
                try (var q = c.createStatement()) {
                    q.execute("CREATE SCHEMA [" + schema + "]");
                }
                for (String script : List.of("V3__durable_resource_sync.sql", "V4__pin_sync_export_metadata.sql")) {
                    if (script.startsWith("V4")) {
                        try (var q = c.createStatement()) {
                            q.execute("INSERT " + schema + ".dong_bo_trang_thai(he_thong_nguon_id,tai_nguyen,source_epoch,ct_version)"
                                    + " VALUES(" + source + ",N'ethnicities','11111111-aaaa-4444-bbbb-111111111111',7)");
                        }
                    }
                    String ddl = new ClassPathResource("db/migration/" + script)
                            .getContentAsString(StandardCharsets.UTF_8)
                            .replace("dbo.dong_bo", schema + ".dong_bo");
                    for (String batch : ddl.split("(?im)^GO\\s*$")) {
                        if (!batch.isBlank()) {
                            try (var statement = c.createStatement()) {
                                statement.execute(batch);
                            }
                        }
                    }
                }
                assertThat(SyncTestSupport.scalar(c,
                        "SELECT ct_version FROM " + schema + ".dong_bo_trang_thai WHERE he_thong_nguon_id=" + source))
                        .isEqualTo(7);
                assertThat(SyncTestSupport.scalar(c,
                        "SELECT COUNT(*) FROM sys.tables WHERE schema_id=SCHEMA_ID('" + schema + "')"))
                        .isEqualTo(5);
            } finally {
                c.rollback();
                c.setAutoCommit(true);
            }
            assertThat(SyncTestSupport.scalar(c, "SELECT COUNT(*) FROM sys.schemas WHERE name='" + schema + "'")).isZero();
            assertThat(SyncTestSupport.scalar(c, "SELECT COUNT(*) FROM dbo.he_thong_ngoai WHERE id=" + source)).isEqualTo(1);
        }
    }

    @Test
    void presenceMigrationKeepsNonemptyRowsAndProbeRollbackRemovesOnlyOwnedSchema() throws Exception {
        var ds = SyncTargetTestDatabase.ensureLatestSchema();
        String probe = "p02_presence_" + UUID.randomUUID().toString().replace("-", "");
        String ddl = new ClassPathResource("db/migration/V5__foundation_resource_presence.sql")
                .getContentAsString(StandardCharsets.UTF_8)
                .replace("dbo.[", probe + ".[");
        // The immutable V5 script references the original eleven tables, including the retired catalogue.
        var tables = List.of(
                "dan_toc", "quoc_tich", "dia_phuong", "hoc_ky", "khoa_hoc",
                "nganh_quoc_gia", "nganh_noi_bo", "chuong_trinh_dao_tao",
                "lop_sinh_hoat", "sinh_vien", "du_lieu_hoc_vu_dong_bo");
        try (var c = ds.getConnection()) {
            c.setAutoCommit(false);
            try {
                try (var s = c.createStatement()) {
                    s.execute("CREATE SCHEMA [" + probe + "]");
                    for (var table : tables) {
                        s.execute("CREATE TABLE [" + probe + "].[" + table + "](id bigint PRIMARY KEY,note nvarchar(128));"
                                + "INSERT [" + probe + "].[" + table + "] VALUES(1,N'RETAINED')");
                    }
                    s.execute(ddl);
                }
                for (var table : tables) {
                    assertThat(SyncTestSupport.scalar(c,
                            "SELECT COUNT(*) FROM [" + probe + "].[" + table + "] WHERE id=1 AND note=N'RETAINED' AND dang_hien_dien_nguon=1"))
                            .isEqualTo(1);
                }
            } finally {
                c.rollback();
                c.setAutoCommit(true);
            }
            assertThat(SyncTestSupport.scalar(c, "SELECT COUNT(*) FROM sys.schemas WHERE name=N'" + probe + "'")).isZero();
        }
    }

    @Test
    void freshSchemaSupportsOneGroupReferenceForAllResourcesAndValidatesHibernateEntities() throws Exception {
        var flyway = SyncTargetTestDatabase.resetAndMigrate(null);
        flyway.validate();
        var ds = SyncTargetTestDatabase.dataSource();
        var jdbc = new JdbcTemplate(ds);
        assertThat(jdbc.queryForObject("SELECT COL_LENGTH('dbo.dot_dong_bo','goi_id')", Integer.class)).isNull();
        assertThat(jdbc.queryForObject("SELECT COL_LENGTH('dbo.dong_bo_luot','goi_id')", Integer.class)).isEqualTo(16);
        assertThat(jdbc.queryForList("""
                SELECT OBJECT_NAME(parent_object_id) FROM sys.foreign_keys
                WHERE referenced_object_id=OBJECT_ID('dbo.dot_dong_bo') AND is_not_trusted=0 AND is_disabled=0
                """, String.class)).contains("du_lieu_hoc_vu_dong_bo", "dong_bo_goi_muc");
        assertCoveringIndexes(jdbc);

        var factoryBean = new LocalContainerEntityManagerFactoryBean();
        factoryBean.setDataSource(ds);
        factoryBean.setPackagesToScan("pbl6.ctsv");
        factoryBean.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factoryBean.setJpaPropertyMap(Map.of(
                "hibernate.hbm2ddl.auto", "validate",
                "hibernate.physical_naming_strategy", "pbl6.ctsv.drl.config.DrlPhysicalNamingStrategy",
                "hibernate.hbm2ddl.jdbc_metadata_extraction_strategy", "individually"));
        factoryBean.afterPropertiesSet();
        try {
            var emf = factoryBean.getObject();
            assertThat(emf).isNotNull();
            var metamodel = emf.getMetamodel();
            SyncContractAndSchemaTest.equivalentCourseMappings()
                    .forEach(mapping -> assertThat(metamodel.entity(mapping.entity())).isNotNull());
        } finally {
            factoryBean.destroy();
        }
    }

    static Stream<String> uniqueTables() {
        return Stream.of("phong_hoc", "phan_lop_ren_luyen", "ghep_lop_sinh_hoat", "phan_cong_lop");
    }

    @ParameterizedTest
    @MethodSource("uniqueTables")
    void everyBusinessUniqueConstraintRejectsAnotherSourceIdWithoutMerging(String table) throws Exception {
        var ds = SyncTargetTestDatabase.ensureLatestSchema();
        try (var c = ds.getConnection()) {
            long source = insert(c, "he_thong_ngoai", "ma,ten", "N'P02-" + UUID.randomUUID() + "',N'P02 SYNTHETIC'");
            long plan = insert(c, "hoc_ky", "ma,he_thong_nguon_id,ma_dinh_danh_ben_ngoai",
                    "N'PLAN-" + source + "'," + source + ",N'101'");
            long student = insert(c, "sinh_vien", "mssv,he_thong_nguon_id,ma_dinh_danh_ben_ngoai",
                    "N'SV-" + source + "'," + source + ",N'201'");
            long cl = insert(c, "lop_sinh_hoat", "ma,he_thong_nguon_id,ma_dinh_danh_ben_ngoai",
                    "N'LOP-" + source + "'," + source + ",N'301'");
            String cols = "he_thong_nguon_id,ma_dinh_danh_ben_ngoai";
            String tailColumns;
            String tailValues;
            switch (table) {
                case "phong_hoc" -> {
                    tailColumns = ",ma_phong_nguon";
                    tailValues = ",'P02-SAME'";
                }
                case "phan_lop_ren_luyen" -> {
                    tailColumns = ",hoc_ky_id,sinh_vien_id,lop_ren_luyen_id";
                    tailValues = "," + plan + "," + student + "," + cl;
                }
                case "ghep_lop_sinh_hoat" -> {
                    tailColumns = ",hoc_ky_id,lop_goc_id,lop_nhan_id";
                    tailValues = "," + plan + "," + cl + "," + cl;
                }
                case "phan_cong_lop" -> {
                    tailColumns = ",hoc_ky_id,sinh_vien_id,lop_id,ma_chuc_vu_nguon";
                    tailValues = "," + plan + "," + student + "," + cl + ",N'LT'";
                }
                default -> throw new AssertionError(table);
            }
            insert(c, table, cols + tailColumns, source + ",N'1001'" + tailValues);
            assertThatThrownBy(() -> insert(c, table, cols + tailColumns, source + ",N'1002'" + tailValues))
                    .isInstanceOfSatisfying(SQLException.class, e -> assertThat(e.getErrorCode()).isIn(2601, 2627));
            assertThat(SyncTestSupport.scalar(c,
                    "SELECT COUNT(*) FROM dbo.[" + table + "] WHERE he_thong_nguon_id=" + source)).isEqualTo(1);
        }
    }

    @Test
    void stagedUpgradeFromV2ThroughV84V85V86V93ToLatestPreservesDataConstraintsAndHibernateValidate()
            throws Exception {
        // Stage 1: V2 -> V82 additive sync ledger & presence columns without replacing don_vi.
        SyncTargetTestDatabase.resetAndMigrate("2");
        DataSource ds = SyncTargetTestDatabase.dataSource();
        var jdbc = new JdbcTemplate(ds);
        long unitsAtV2 = Objects.requireNonNull(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.don_vi", Long.class));

        SyncTargetTestDatabase.migrateTo("82").validate();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys.tables
                WHERE name IN (N'dong_bo_trang_thai', N'dong_bo_luot', N'dong_bo_da_thay',
                               N'dong_bo_trang_tam', N'dong_bo_hien_dien')
                """, Integer.class)).isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.don_vi", Long.class)).isEqualTo(unitsAtV2);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys.columns
                WHERE name = N'dang_hien_dien_nguon'
                  AND object_id IN (
                      OBJECT_ID('dbo.dan_toc'), OBJECT_ID('dbo.quoc_tich'), OBJECT_ID('dbo.dia_phuong'),
                      OBJECT_ID('dbo.hoc_ky'), OBJECT_ID('dbo.khoa_hoc'), OBJECT_ID('dbo.nganh_quoc_gia'),
                      OBJECT_ID('dbo.chuong_trinh_dao_tao'), OBJECT_ID('dbo.lop_sinh_hoat'),
                      OBJECT_ID('dbo.sinh_vien'), OBJECT_ID('dbo.du_lieu_hoc_vu_dong_bo'))
                """, Integer.class)).isEqualTo(10);

        // Stage 2: V82 -> V83 -> V84 staff external ID backfill, unit presence unification, and fail-fast guards.
        long sourceId = SyncTestSupport.insertActiveSource(jdbc, "SYNC04-UPG-" + SyncTestSupport.shortId());
        long userId = SyncTestSupport.insertUser(jdbc, "legacy.staff." + SyncTestSupport.shortId() + "@dut.udn.vn");
        long legacyStaff1 = insertLegacyStaffAtV82(jdbc, sourceId, userId, "CB-LEG-1-" + SyncTestSupport.shortId(), "LEG-EXT-1");
        long legacyStaff2 = insertLegacyStaffAtV82(jdbc, sourceId, null, "CB-LEG-2-" + SyncTestSupport.shortId(), null);
        long legacyAdvisorId = jdbc.queryForObject(
                """
                SET NOCOUNT ON;
                INSERT dbo.phan_cong_co_van_lop(he_thong_nguon_id, ma_dinh_danh_ben_ngoai, vai_tro_co_van, hieu_luc_tu, hieu_luc_den)
                VALUES (?, N'LEG-ADV-1', N'CVHT', '2026-09-01', '2027-06-30');
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """,
                Long.class,
                sourceId);

        long unitSrcZero = insertLegacyUnitAtV82(jdbc, sourceId, "U-SZ-" + SyncTestSupport.shortId(), 1, 0);
        long unitLocalZeroSrcOne = insertLegacyUnitAtV82(jdbc, sourceId, "U-01-" + SyncTestSupport.shortId(), 0, 1);
        long unitLegacyOne = insertLegacyUnitAtV82(jdbc, sourceId, "U-L1-" + SyncTestSupport.shortId(), 1, null);
        long unitLegacyZero = insertLegacyUnitAtV82(jdbc, sourceId, "U-L0-" + SyncTestSupport.shortId(), 0, null);
        long unitBothNull = insertLegacyUnitAtV82(jdbc, sourceId, "U-BN-" + SyncTestSupport.shortId(), null, null);

        var flywayV83 = SyncTargetTestDatabase.migrateTo("83");
        assertThat(flywayV83.info().current().getVersion().getVersion()).isEqualTo("83");

        long sourceId2 = SyncTestSupport.insertActiveSource(jdbc, "SYNC04-UPG2-" + SyncTestSupport.shortId());
        long sameBothStaff = insertStaffAtV83(jdbc, sourceId, "CB-SAME-" + SyncTestSupport.shortId(), "SAME-EXT-1", "SAME-EXT-1");
        long emptyFallbackStaff = insertStaffAtV83(jdbc, sourceId, "CB-EMP-" + SyncTestSupport.shortId(), "", "LEG-EMP-1");
        long bothEmptyStaff = insertStaffAtV83(jdbc, sourceId2, "CB-BEMP-" + SyncTestSupport.shortId(), "", "");

        long conflictStaff = insertStaffAtV83(jdbc, sourceId, "CB-CONF-" + SyncTestSupport.shortId(), "CONF-A", "CONF-B");
        SyncTargetTestDatabase.assertRootSqlError(() -> SyncTargetTestDatabase.migrateTo("84"), 51401);
        jdbc.update("DELETE FROM dbo.can_bo WHERE id = ?", conflictStaff);

        long caseConflictStaff = insertStaffAtV83(jdbc, sourceId, "CB-CASE-" + SyncTestSupport.shortId(), "CONF-A", "conf-a");
        SyncTargetTestDatabase.assertRootSqlError(() -> SyncTargetTestDatabase.migrateTo("84"), 51401);
        jdbc.update("DELETE FROM dbo.can_bo WHERE id = ?", caseConflictStaff);

        long dupStaff = insertStaffAtV83(jdbc, sourceId, "CB-DUP-" + SyncTestSupport.shortId(), null, "LEG-EXT-1");
        SyncTargetTestDatabase.assertRootSqlError(() -> SyncTargetTestDatabase.migrateTo("84"), 51402);
        jdbc.update("DELETE FROM dbo.can_bo WHERE id = ?", dupStaff);

        long crossCaseDupStaff = insertStaffAtV83(jdbc, sourceId, "CB-XDUP-" + SyncTestSupport.shortId(), null, "same-ext-1");
        SyncTargetTestDatabase.assertRootSqlError(() -> SyncTargetTestDatabase.migrateTo("84"), 51402);
        jdbc.update("DELETE FROM dbo.can_bo WHERE id = ?", crossCaseDupStaff);

        var flywayV84 = SyncTargetTestDatabase.migrateTo("84");
        assertThat(flywayV84.info().current().getVersion().getVersion()).isEqualTo("84");

        Map<String, Object> staffRow1 = jdbc.queryForMap(
                "SELECT nguoi_dung_id, ma_dinh_danh_ben_ngoai, dang_hien_dien_nguon FROM dbo.can_bo WHERE id = ?",
                legacyStaff1);
        assertThat(((Number) staffRow1.get("nguoi_dung_id")).longValue()).isEqualTo(userId);
        assertThat(staffRow1.get("ma_dinh_danh_ben_ngoai")).isEqualTo("LEG-EXT-1");
        assertThat(staffRow1.get("dang_hien_dien_nguon")).isEqualTo(Boolean.TRUE);

        Map<String, Object> staffRow2 = jdbc.queryForMap(
                "SELECT ma_dinh_danh_ben_ngoai, dang_hien_dien_nguon FROM dbo.can_bo WHERE id = ?",
                legacyStaff2);
        assertThat(staffRow2.get("ma_dinh_danh_ben_ngoai")).isNull();
        assertThat(staffRow2.get("dang_hien_dien_nguon")).isEqualTo(Boolean.TRUE);

        assertThat(jdbc.queryForObject("SELECT ma_dinh_danh_ben_ngoai FROM dbo.can_bo WHERE id = ?", String.class, sameBothStaff))
                .isEqualTo("SAME-EXT-1");
        assertThat(jdbc.queryForObject("SELECT ma_dinh_danh_ben_ngoai FROM dbo.can_bo WHERE id = ?", String.class, emptyFallbackStaff))
                .isEqualTo("LEG-EMP-1");
        assertThat(jdbc.queryForObject("SELECT ma_dinh_danh_ben_ngoai FROM dbo.can_bo WHERE id = ?", String.class, bothEmptyStaff))
                .isNull();
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.phan_cong_co_van_lop WHERE id = ?",
                Boolean.class, legacyAdvisorId)).isTrue();

        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.don_vi WHERE id = ?", Boolean.class, unitSrcZero)).isFalse();
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.don_vi WHERE id = ?", Boolean.class, unitLocalZeroSrcOne)).isTrue();
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.don_vi WHERE id = ?", Boolean.class, unitLegacyOne)).isTrue();
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.don_vi WHERE id = ?", Boolean.class, unitLegacyZero)).isFalse();
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.don_vi WHERE id = ?", Boolean.class, unitBothNull)).isTrue();
        long defaultUnitId = jdbc.queryForObject(
                "SET NOCOUNT ON; INSERT dbo.don_vi(ma, ten) VALUES (?, N'Default Presence Unit'); SELECT CAST(SCOPE_IDENTITY() AS bigint);",
                Long.class, "U-DEF-" + SyncTestSupport.shortId());
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.don_vi WHERE id = ?", Boolean.class, defaultUnitId))
                .isTrue();

        assertThat(jdbc.queryForObject(
                """
                SELECT COUNT(*) FROM sys.columns
                WHERE (object_id = OBJECT_ID(N'dbo.can_bo')
                       AND name IN (N'can_bo_ben_ngoai_id', N'la_giang_vien', N'ma_gv', N'hoc_ham', N'so_dien_thoai'))
                   OR (object_id = OBJECT_ID(N'dbo.phan_cong_co_van_lop')
                       AND name IN (N'vai_tro_co_van', N'hieu_luc_tu', N'hieu_luc_den'))
                   OR (object_id = OBJECT_ID(N'dbo.don_vi')
                       AND name IN (N'dang_hoat_dong', N'dang_hoat_dong_nguon'))
                """, Integer.class)).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys.check_constraints WHERE name = N'ck_phan_cong_co_van_lop_hieu_luc_tu_order'",
                Integer.class)).isZero();

        List<String> activeTables = new ArrayList<>();
        SyncResourceRegistry.all().stream()
                .filter(r -> !r.spec().aggregationInput() && !r.targetTable().equals("lop_hoc_phan"))
                .forEach(r -> activeTables.add(r.targetTable()));
        assertThat(activeTables).hasSize(24).doesNotContain("nganh_noi_bo");
        var v84Tables = new ArrayList<>(activeTables);
        v84Tables.add("nganh_noi_bo");
        assertThat(v84Tables).hasSize(25).doesNotHaveDuplicates();
        for (String table : v84Tables) {
            Integer extCount = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM sys.columns WHERE object_id = OBJECT_ID(N'dbo." + table + "') AND name = N'ma_dinh_danh_ben_ngoai'",
                    Integer.class);
            Integer presenceNotNullCount = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM sys.columns WHERE object_id = OBJECT_ID(N'dbo." + table + "') AND name = N'dang_hien_dien_nguon' AND is_nullable = 0",
                    Integer.class);
            assertThat(extCount).as(table + ".ma_dinh_danh_ben_ngoai").isEqualTo(1);
            assertThat(presenceNotNullCount).as(table + ".dang_hien_dien_nguon NOT NULL").isEqualTo(1);
        }

        SyncTargetTestDatabase.assertRootSqlError(
                () -> jdbc.update("UPDATE dbo.can_bo SET ma_dinh_danh_ben_ngoai = N'LEG-EXT-1' WHERE id = ?", legacyStaff2),
                2601);

        // Stage 3: V84 -> V85 orchestration tables, filtered indexes, and check constraints.
        long v85SourceId = SyncTestSupport.insertActiveSource(jdbc, "SYNC05-UPG-" + SyncTestSupport.shortId());
        UUID v85Epoch = UUID.randomUUID();
        UUID oldRun = UUID.randomUUID();
        jdbc.update(
                "INSERT dbo.dong_bo_trang_thai(he_thong_nguon_id, tai_nguyen, source_epoch, ct_version, luot_thanh_cong)"
                        + " VALUES (?, N'ethnicities', ?, 12, ?)",
                v85SourceId, v85Epoch, oldRun);
        jdbc.update(
                "INSERT dbo.dong_bo_luot(id, he_thong_nguon_id, tai_nguyen, the_he, chu_so_huu, export_id,"
                        + " source_epoch, che_do, tu_version, den_version, as_of, trang_thai)"
                        + " VALUES (?, ?, N'ethnicities', 1, ?, ?, ?, 'full', NULL, 12, SYSUTCDATETIME(), 'SUCCESS')",
                oldRun, v85SourceId, UUID.randomUUID(), UUID.randomUUID(), v85Epoch);
        jdbc.update(
                "INSERT dbo.dot_dong_bo(he_thong_nguon_id, loai_doi_tuong, che_do_dong_bo, con_tro_sau, trang_thai)"
                        + " VALUES (?, N'units', N'full', ?, N'success')",
                v85SourceId, v85Epoch + ":5");

        var flywayV85 = SyncTargetTestDatabase.migrateTo("85");
        assertThat(flywayV85.info().current().getVersion().getVersion()).isEqualTo("85");

        assertThat(jdbc.queryForObject(
                "SELECT dang_ghi_do FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ? AND tai_nguyen = N'ethnicities'",
                Boolean.class, v85SourceId)).isFalse();
        assertThat(jdbc.queryForObject(
                "SELECT goi_id FROM dbo.dong_bo_luot WHERE id = ?", String.class, oldRun)).isNull();
        assertThat(jdbc.queryForObject(
                "SELECT bootstrap_source_epoch FROM dbo.dot_dong_bo WHERE he_thong_nguon_id = ? AND loai_doi_tuong = N'units'",
                String.class, v85SourceId)).isNull();

        Integer indexCount = jdbc.queryForObject(
                """
                SELECT COUNT(*)
                FROM sys.indexes
                WHERE name IN (
                    N'ix_dong_bo_goi_active',
                    N'ix_dong_bo_goi_history',
                    N'ix_dong_bo_goi_muc_dot',
                    N'ix_dong_bo_luot_running',
                    N'ix_dot_dong_bo_units_state'
                )
                """, Integer.class);
        assertThat(indexCount).isEqualTo(5);

        SyncTargetTestDatabase.assertRootSqlError(() -> jdbc.update(
                """
                INSERT dbo.dong_bo_goi(
                    id, he_thong_nguon_id, pham_vi, tai_nguyen_yeu_cau_json, trang_thai,
                    chu_so_huu, tong_so_muc, thoi_diem_ket_thuc)
                VALUES (?, ?, N'CUSTOM', N'["units"]', N'RUNNING', ?, 1, SYSUTCDATETIME())
                """, UUID.randomUUID(), v85SourceId, UUID.randomUUID()), 547);
        SyncTargetTestDatabase.assertRootSqlError(() -> jdbc.update(
                """
                INSERT dbo.dong_bo_goi(
                    id, he_thong_nguon_id, pham_vi, tai_nguyen_yeu_cau_json, trang_thai,
                    chu_so_huu, tong_so_muc, so_muc_thanh_cong, thoi_diem_ket_thuc)
                VALUES (?, ?, N'CUSTOM', N'["units","ethnicities"]', N'INTERRUPTED', ?, 2, 1, SYSUTCDATETIME())
                """, UUID.randomUUID(), v85SourceId, UUID.randomUUID()), 547);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.indexes WHERE name LIKE 'ix_sync_read[_]%'",
                Integer.class)).isZero();

        // Stage 4: V85 -> V86 six covering presence indexes.
        SyncTargetTestDatabase.migrateTo("86").validate();
        assertCoveringIndexes(jdbc);

        // Stage 5: V86 -> V92 -> V93 active-group guards, retired internal-majors physical drop, and history preservation.
        var v93Source = SyncReadFixture.create(jdbc, Set.of("internal-majors", "programs"));
        jdbc.update("""
                UPDATE dbo.dong_bo_trang_thai SET ct_version=CASE tai_nguyen WHEN N'programs' THEN 11 ELSE 7 END
                WHERE he_thong_nguon_id=?
                """, v93Source.sourceId());
        var groupId = UUID.randomUUID();
        jdbc.update("""
                INSERT dbo.dong_bo_goi(id,he_thong_nguon_id,pham_vi,tai_nguyen_yeu_cau_json,trang_thai,
                    chu_so_huu,tong_so_muc)
                VALUES(?,?,N'CUSTOM',N'["internal-majors"]',N'RUNNING',NEWID(),1)
                """, groupId, v93Source.sourceId());
        jdbc.update("""
                INSERT dbo.dong_bo_goi_muc(goi_id,tai_nguyen,thu_tu,trang_thai)
                VALUES(?,N'internal-majors',1,N'RUNNING')
                """, groupId);
        Long national = jdbc.queryForObject("""
                INSERT dbo.nganh_quoc_gia(ma,he_thong_nguon_id,ma_dinh_danh_ben_ngoai)
                OUTPUT INSERTED.id VALUES(N'QG-UP',?,N'7001')
                """, Long.class, v93Source.sourceId());
        Long internal = jdbc.queryForObject("""
                INSERT dbo.nganh_noi_bo(ma,nganh_quoc_gia_id,he_thong_nguon_id,ma_dinh_danh_ben_ngoai)
                OUTPUT INSERTED.id VALUES(N'NB-UP',?,?,N'8001')
                """, Long.class, national, v93Source.sourceId());
        var programmeIds = jdbc.queryForList("""
                INSERT dbo.chuong_trinh_dao_tao(ma,nganh_noi_bo_id,nganh_quoc_gia_id,nganh_quoc_gia_id_goc_nguon,
                    he_thong_nguon_id,ma_dinh_danh_ben_ngoai)
                OUTPUT INSERTED.id
                VALUES(N'CT-UP',?,?,N'7001',?,N'9001'),(N'CT-NULL',?,NULL,NULL,?,N'9002')
                """, Long.class, internal, national, v93Source.sourceId(), internal, v93Source.sourceId());

        SyncTargetTestDatabase.migrateTo("92").validate();
        SyncTargetTestDatabase.assertRootSqlError(() -> SyncTargetTestDatabase.migrateTo("93"), 51993);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.nganh_noi_bo WHERE id=?", Integer.class, internal))
                .isOne();

        jdbc.update("""
                UPDATE dbo.dong_bo_goi_muc SET trang_thai=N'SUCCESS',thoi_diem_ket_thuc=SYSUTCDATETIME()
                WHERE goi_id=?
                """, groupId);
        jdbc.update("""
                UPDATE dbo.dong_bo_goi SET trang_thai=N'SUCCESS',so_muc_thanh_cong=1,thoi_diem_ket_thuc=SYSUTCDATETIME()
                WHERE id=?
                """, groupId);

        UUID run = UUID.randomUUID();
        jdbc.update("""
                INSERT dbo.dong_bo_luot(id,he_thong_nguon_id,tai_nguyen,the_he,chu_so_huu,export_id,
                        source_epoch,che_do,tu_version,den_version,as_of,trang_thai)
                VALUES(?,?,N'programs',1,NEWID(),NEWID(),?,N'full',NULL,12,SYSUTCDATETIME(),N'RUNNING')
                """, run, v93Source.sourceId(), v93Source.epoch());
        SyncTargetTestDatabase.assertRootSqlError(() -> SyncTargetTestDatabase.migrateTo("93"), 51993);
        jdbc.update("UPDATE dbo.dong_bo_luot SET trang_thai=N'SUCCESS' WHERE id=?", run);

        var flywayV93 = SyncTargetTestDatabase.migrateTo("93");
        flywayV93.validate();
        assertThat(flywayV93.info().current().getVersion().getVersion()).isEqualTo("93");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys.columns WHERE object_id=OBJECT_ID('dbo.nganh_noi_bo')
                    OR (object_id=OBJECT_ID('dbo.chuong_trinh_dao_tao')
                        AND name IN ('nganh_noi_bo_id','nganh_noi_bo_id_goc_nguon'))
                """, Integer.class)).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id=? AND source_epoch=?
                    AND ((tai_nguyen=N'internal-majors' AND ct_version=7) OR (tai_nguyen=N'programs' AND ct_version=11))
                """, Integer.class, v93Source.sourceId(), v93Source.epoch())).isEqualTo(2);
        try (var connection = ds.getConnection()) {
            var detail = new SyncGroupStore().readGroupDetail(connection, groupId);
            assertThat(detail.items()).singleElement().satisfies(item -> {
                assertThat(item.resource()).isEqualTo("internal-majors");
                assertThat(item.status()).isEqualTo("SUCCESS");
            });
        }
        assertThat(jdbc.queryForObject("""
                SELECT nganh_quoc_gia_id_goc_nguon FROM dbo.chuong_trinh_dao_tao
                WHERE he_thong_nguon_id=? AND ma_dinh_danh_ben_ngoai=N'9001'
                """, String.class, v93Source.sourceId())).isEqualTo("7001");
        assertThat(jdbc.queryForObject("SELECT trang_thai FROM dbo.dong_bo_luot WHERE id=?", String.class, run))
                .isEqualTo("SUCCESS");

        var catalog = new NhomCtdtDanhMucRepository(jdbc, new ObjectMapper());
        var tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        var programmes = tx.execute(status -> catalog.doc().programmes());
        assertThat(programmes).filteredOn(p -> programmeIds.contains(p.id()))
                .extracting(p -> p.code(), p -> p.nationalMajorId())
                .containsExactlyInAnyOrder(tuple("CT-UP", national), tuple("CT-NULL", null));

        // Stage 6: V93 -> latest (V107) + V107 schema/constraint checks + Hibernate ddl-auto=validate & JPA entity round-trip.
        SyncTargetTestDatabase.migrateTo(null).validate();
        assertThat(jdbc.queryForObject("SELECT ct_version FROM dbo.dong_bo_trang_thai WHERE luot_thanh_cong = ?",
                Long.class, oldRun)).isEqualTo(12L);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys.columns
                WHERE object_id = OBJECT_ID(N'dbo.chuong_trinh_dao_tao')
                  AND name IN (N'khoa_quan_ly_id', N'khoa_quan_ly_id_goc_nguon')
                  AND is_nullable = 1
                """, Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys.columns
                WHERE object_id = OBJECT_ID(N'dbo.lop_hoc_phan')
                  AND ((name = N'ma_dinh_danh_ben_ngoai' AND is_nullable = 0)
                    OR (name = N'dang_hien_dien_nguon' AND is_nullable = 0)
                    OR (name = N'ma_lop_hoc_phan' AND is_nullable = 0)
                    OR (name = N'ngay_cap_nhat_nguon' AND is_nullable = 0))
                """, Integer.class)).isEqualTo(4);
        UUID v107Group = UUID.randomUUID();
        jdbc.update("""
                INSERT dbo.dong_bo_goi(id, he_thong_nguon_id, pham_vi, tai_nguyen_yeu_cau_json, trang_thai, chu_so_huu, tong_so_muc)
                VALUES (?, ?, N'ALL', N'["course-sections"]', N'RUNNING', NEWID(), 27)
                """, v107Group, v85SourceId);
        jdbc.update("""
                INSERT dbo.dong_bo_goi_muc(goi_id, tai_nguyen, thu_tu, trang_thai)
                VALUES (?, N'course-sections', 27, N'PENDING')
                """, v107Group);
        SyncTargetTestDatabase.assertRootSqlError(() -> jdbc.update("""
                INSERT dbo.dong_bo_goi(id, he_thong_nguon_id, pham_vi, tai_nguyen_yeu_cau_json, trang_thai, chu_so_huu, tong_so_muc)
                VALUES (?, ?, N'ALL', N'["course-sections"]', N'RUNNING', NEWID(), 28)
                """, UUID.randomUUID(), v85SourceId), 547);
        SyncTargetTestDatabase.assertRootSqlError(() -> jdbc.update("""
                INSERT dbo.dong_bo_goi_muc(goi_id, tai_nguyen, thu_tu, trang_thai)
                VALUES (?, N'units', 28, N'PENDING')
                """, v107Group), 547);
        jdbc.update("DELETE dbo.dong_bo_goi_muc WHERE goi_id = ?; DELETE dbo.dong_bo_goi WHERE id = ?", v107Group, v107Group);
        long v107PlanId = jdbc.queryForObject(
                "INSERT dbo.hoc_ky(ma, he_thong_nguon_id, ma_dinh_danh_ben_ngoai) OUTPUT INSERTED.id VALUES (N'HK-V107', ?, N'V107-P1')",
                Long.class, v85SourceId);
        for (String badCode : List.of("", "   ", "\t  \r\n  ", "SHORT10CHR")) {
            SyncTargetTestDatabase.assertRootSqlError(() -> jdbc.update("""
                    INSERT dbo.lop_hoc_phan(he_thong_nguon_id, ma_dinh_danh_ben_ngoai, ma_lop_hoc_phan, hoc_ky_id, ngay_cap_nhat_nguon)
                    VALUES (?, N'V107-BAD', ?, ?, TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00'))
                    """, v85SourceId, badCode, v107PlanId), 547);
        }
        assertHibernateValidateAndEntityRoundTrip(ds, unitLegacyOne, legacyStaff1, legacyAdvisorId);
    }

    @Test
    void programmeSyncUsesDirectNationalMajorAfterPhysicalDropAndRejectsDeprecatedParent() throws Exception {
        var ds = SyncTargetTestDatabase.ensureLatestSchema();
        try (var c = ds.getConnection()) {
            c.setAutoCommit(false);
            try {
                var jdbc = new JdbcTemplate(new SingleConnectionDataSource(c, true));
                long source = jdbc.queryForObject("INSERT dbo.he_thong_ngoai(ma) OUTPUT INSERTED.id VALUES(?)",
                        Long.class, "SYN-NCTDT07-SYNC-" + UUID.randomUUID());
                long unit = jdbc.queryForObject(
                        "INSERT dbo.don_vi(ma,ten,he_thong_nguon_id,ma_dinh_danh_ben_ngoai) OUTPUT INSERTED.id VALUES(?,N'Khoa CNTT',?,N'9000')",
                        Long.class, "SYN-UNIT-" + UUID.randomUUID(), source);
                long national = jdbc.queryForObject(
                        "INSERT dbo.nganh_quoc_gia(ma,he_thong_nguon_id,ma_dinh_danh_ben_ngoai) OUTPUT INSERTED.id VALUES(?,?,N'9001')",
                        Long.class, "SYN-NCTDT07-" + UUID.randomUUID(), source);
                UUID epoch = UUID.randomUUID();
                UUID owner = UUID.randomUUID();
                for (String resource : List.of("units", "national-majors", "programs")) {
                    jdbc.update("""
                            INSERT dbo.dong_bo_trang_thai(he_thong_nguon_id,tai_nguyen,the_he,chu_so_huu,source_epoch,ct_version,dang_ghi_do)
                            VALUES(?,?,1,?,?,10,0)
                            """, source, resource, owner, epoch);
                }
                jdbc.update("""
                        INSERT dbo.dong_bo_luot(id,he_thong_nguon_id,tai_nguyen,the_he,chu_so_huu,export_id,
                                source_epoch,che_do,den_version,as_of,trang_thai)
                        VALUES(?,?,N'programs',1,?,?,?,N'full',10,SYSUTCDATETIME(),N'RUNNING')
                        """, UUID.randomUUID(), source, owner, UUID.randomUUID(), epoch);

                var data = SyncTestSupport.emptyData("programs")
                        .put("code", "SYN-DIRECT")
                        .put("name", "CTĐT liên kết trực tiếp")
                        .put("national_major_source_id", "9001")
                        .put("management_unit_source_id", "9000")
                        .put("internal_major_source_id", "999999");
                var item = SyncTestSupport.upsertItem(9002L, null, data);
                var page = SyncTestSupport.fullPage(epoch, UUID.randomUUID(), 10L, null, item);

                var schema = new CtSchema("programs");
                assertThatThrownBy(() -> schema.validate(page))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("CT response schema mismatch");
                data.remove("internal_major_source_id");
                schema.validate(page);

                long local = new JdbcFoundationTarget("programs").apply(c, source, item);
                assertThat(local).isNotEqualTo(9002L);
                assertThat(jdbc.queryForObject("SELECT nganh_quoc_gia_id FROM dbo.chuong_trinh_dao_tao WHERE id=?",
                        Long.class, local)).isEqualTo(national);
                assertThat(jdbc.queryForObject("SELECT khoa_quan_ly_id FROM dbo.chuong_trinh_dao_tao WHERE id=?",
                        Long.class, local)).isEqualTo(unit);
                assertThat(jdbc.queryForObject("SELECT khoa_quan_ly_id_goc_nguon FROM dbo.chuong_trinh_dao_tao WHERE id=?",
                        String.class, local)).isEqualTo("9000");
                assertThat(jdbc.queryForObject("SELECT phien_ban_anh_xa FROM dbo.chuong_trinh_dao_tao WHERE id=?",
                        String.class, local)).isEqualTo("ct26-programs-management-unit-1");
                assertThat(jdbc.queryForObject("SELECT OBJECT_ID(N'dbo.nganh_noi_bo',N'U')", Integer.class)).isNull();
                assertThat(new JdbcFoundationTarget("programs").apply(c, source, item)).isEqualTo(local);
            } finally {
                c.rollback();
            }
        }
    }

    @Test
    void retiredFailureIsReadableButCannotAdvertiseOrCreateRetryAndMixedHistoryIsUnchanged() throws Exception {
        var ds = SyncTargetTestDatabase.ensureLatestSchema();
        try (var c = ds.getConnection()) {
            c.setAutoCommit(false);
            try {
                var jdbc = new JdbcTemplate(new SingleConnectionDataSource(c, true));
                long source = jdbc.queryForObject("INSERT dbo.he_thong_ngoai(ma) OUTPUT INSERTED.id VALUES(?)",
                        Long.class, "SYN-NCTDT07-HISTORY-" + UUID.randomUUID());
                var store = new SyncGroupStore();
                for (boolean retiredFailed : List.of(true, false)) {
                    UUID group = UUID.randomUUID();
                    String request = "[\"internal-majors\",\"programs\"]";
                    jdbc.update("""
                            INSERT dbo.dong_bo_goi(id,he_thong_nguon_id,pham_vi,tai_nguyen_yeu_cau_json,trang_thai,
                                chu_so_huu,tong_so_muc,so_muc_thanh_cong,so_muc_that_bai,thoi_diem_ket_thuc)
                            VALUES(?,?,N'CUSTOM',?,N'PARTIAL',?,2,1,1,SYSUTCDATETIME())
                            """, group, source, request, UUID.randomUUID());
                    jdbc.update("""
                            INSERT dbo.dong_bo_goi_muc(goi_id,tai_nguyen,thu_tu,trang_thai,thoi_diem_ket_thuc)
                            VALUES(?,N'internal-majors',8,?,SYSUTCDATETIME()),(?,N'programs',11,?,SYSUTCDATETIME())
                            """, group, retiredFailed ? "FAILED" : "SUCCESS", group, retiredFailed ? "SUCCESS" : "FAILED");

                    var detail = store.readGroupDetail(c, group);
                    assertThat(detail.items()).extracting(SyncGroupOrchestrator.GroupItemView::resource)
                            .containsExactly("internal-majors", "programs");
                    assertThat(detail.items().getFirst().order()).isEqualTo(8);
                    assertThat(detail.retryable()).isEqualTo(!retiredFailed);
                    if (retiredFailed) {
                        assertThatThrownBy(() -> store.lockAndLoadRetryContext(c, source, group))
                                .isInstanceOfSatisfying(SyncErrors.SyncException.class,
                                        e -> assertThat(e.errorCode()).isEqualTo("SYNC_GROUP_NOT_RETRYABLE"));
                    } else {
                        assertThat(store.lockAndLoadRetryContext(c, source, group).retryableItems())
                                .containsExactly("programs");
                    }
                    assertThat(jdbc.queryForObject("SELECT tai_nguyen_yeu_cau_json FROM dbo.dong_bo_goi WHERE id=?",
                            String.class, group)).isEqualTo(request);
                }
            } finally {
                c.rollback();
            }
        }
    }

    @Test
    void v28NullableAlterPreservesPreexistingEquivalentCourseForeignKeys() throws Exception {
        var ds = SyncTargetTestDatabase.ensureLatestSchema();
        var mappings = SyncContractAndSchemaTest.equivalentCourseMappings().toList();
        String migration = new ClassPathResource("db/migration/V28__hoc_bong_training_combinations.sql")
                .getContentAsString(StandardCharsets.UTF_8);
        String nullableBatch = migration.split("(?m)^GO\\s*$", 2)[0];

        try (var connection = ds.getConnection()) {
            connection.setAutoCommit(false);
            var jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            try {
                var fixtureIds = new ArrayList<Long>();
                var expected = new ArrayList<CourseKeys>();
                for (var mapping : mappings) {
                    var page = SyncTestSupport.wirePage(courseSourceData(mapping).put(mapping.wireField(), EQUIVALENT_COURSE));
                    var fixture = createCourseParentsAndCheckpoints(jdbc, mapping.resource(), page.get("source_epoch").asText());
                    long id = new JdbcFoundationTarget(mapping.resource())
                            .apply(connection, fixture.sourceId(), page.get("items").get(0));
                    fixtureIds.add(id);
                    expected.add(new CourseKeys(fixture.originalId(), fixture.equivalentId()));
                }
                var before = mappings.stream().map(mapping -> readCourseRows(jdbc, mapping)).toList();

                jdbc.execute(nullableBatch);

                for (int i = 0; i < mappings.size(); i++) {
                    var mapping = mappings.get(i);
                    assertThat(isColumnNullable(jdbc, mapping)).as(mapping.column()).isTrue();
                    assertThat(readCourseKeys(jdbc, mapping, fixtureIds.get(i))).isEqualTo(expected.get(i));
                    assertThat(readCourseRows(jdbc, mapping)).isEqualTo(before.get(i));
                }
            } finally {
                connection.rollback();
            }
        }
    }

    @ParameterizedTest
    @MethodSource("pbl6.ctsv.foundation.sync.SyncContractAndSchemaTest#equivalentCourseMappings")
    void equivalentCourseSyncPersistsNullOrResolvedForeignKeyAndEnforcesSqlFk(CourseMapping mapping) throws Exception {
        var ds = SyncTargetTestDatabase.ensureLatestSchema();
        var data = courseSourceData(mapping);
        var page = SyncTestSupport.wirePage(data);
        String epoch = page.get("source_epoch").asText();
        var validator = new CtSchema(mapping.resource());
        var syncTarget = new JdbcFoundationTarget(mapping.resource());

        try (var connection = ds.getConnection()) {
            connection.setAutoCommit(false);
            var jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            try {
                jdbc.execute("SET XACT_ABORT OFF");
                var fixture = createCourseParentsAndCheckpoints(jdbc, mapping.resource(), epoch);

                data.putNull(mapping.wireField());
                validator.validate(page);
                long id = syncTarget.apply(connection, fixture.sourceId(), page.get("items").get(0));
                assertThat(readCourseKeys(jdbc, mapping, id)).isEqualTo(new CourseKeys(fixture.originalId(), null));

                data.put(mapping.wireField(), EQUIVALENT_COURSE);
                validator.validate(page);
                assertThat(syncTarget.apply(connection, fixture.sourceId(), page.get("items").get(0))).isEqualTo(id);
                var expected = new CourseKeys(fixture.originalId(), fixture.equivalentId());
                assertThat(readCourseKeys(jdbc, mapping, id)).isEqualTo(expected);

                data.put(mapping.wireField(), UNMAPPED_COURSE);
                validator.validate(page);
                assertThatThrownBy(() -> syncTarget.apply(connection, fixture.sourceId(), page.get("items").get(0)))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("FK_MAPPING_REQUIRED: " + mapping.wireField());
                assertThat(readCourseKeys(jdbc, mapping, id)).isEqualTo(expected);

                assertThatThrownBy(() -> jdbc.update("UPDATE dbo.%s SET %s = ? WHERE id = ?"
                        .formatted(mapping.table(), mapping.column()), -1L, id))
                        .hasRootCauseInstanceOf(SQLException.class)
                        .rootCause().satisfies(cause -> {
                            assertThat(((SQLException) cause).getErrorCode()).isEqualTo(547);
                            assertThat(cause.getMessage()).contains("fk_" + mapping.table() + "_" + mapping.column());
                        });
                assertThat(readCourseKeys(jdbc, mapping, id)).isEqualTo(expected);

                data.putNull(mapping.wireField());
                validator.validate(page);
                assertThat(syncTarget.apply(connection, fixture.sourceId(), page.get("items").get(0))).isEqualTo(id);
                assertThat(readCourseKeys(jdbc, mapping, id)).isEqualTo(new CourseKeys(fixture.originalId(), null));
                assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hoc_phan WHERE he_thong_nguon_id = ?",
                        Long.class, fixture.sourceId())).isEqualTo(2L);
            } finally {
                connection.rollback();
            }
        }
    }

    // ---- Helpers ----

    private static long insert(Connection c, String table, String columns, String expressions) throws Exception {
        try (var s = c.createStatement();
             var q = s.executeQuery("INSERT dbo.[" + table + "](" + columns + ") OUTPUT INSERTED.id VALUES(" + expressions + ")")) {
            q.next();
            return q.getLong(1);
        }
    }

    private static ObjectNode courseSourceData(CourseMapping mapping) throws Exception {
        var data = SyncTestSupport.wireFixture(mapping.resource()).put("course_source_id", ORIGINAL_COURSE);
        if (data.has("plan_source_id")) {
            data.put("plan_source_id", SEMESTER).put("student_source_id", STUDENT);
        }
        return data;
    }

    private static CourseFixture createCourseParentsAndCheckpoints(JdbcTemplate jdbc, String resource, String epoch) {
        String syntheticCode = "SYN-HB-COMB-" + UUID.randomUUID();
        long source = jdbc.queryForObject("INSERT dbo.he_thong_ngoai (ma) OUTPUT INSERTED.id VALUES (?)",
                Long.class, syntheticCode);
        jdbc.update("INSERT dbo.hoc_ky (ma, he_thong_nguon_id, ma_dinh_danh_ben_ngoai) VALUES (?, ?, ?)",
                syntheticCode, source, SEMESTER);
        jdbc.update("INSERT dbo.sinh_vien (mssv, he_thong_nguon_id, ma_dinh_danh_ben_ngoai) VALUES (?, ?, ?)",
                syntheticCode, source, STUDENT);
        long originalId = insertCourse(jdbc, source, ORIGINAL_COURSE);
        long equivalentId = insertCourse(jdbc, source, EQUIVALENT_COURSE);

        for (String parent : List.of("plans", "students", "courses")) {
            jdbc.update("""
                    INSERT dbo.dong_bo_trang_thai (he_thong_nguon_id, tai_nguyen, source_epoch, ct_version)
                    VALUES (?, ?, ?, 12)
                    """, source, parent, epoch);
        }
        String owner = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT dbo.dong_bo_trang_thai (he_thong_nguon_id, tai_nguyen, the_he, chu_so_huu)
                VALUES (?, ?, 1, ?)
                """, source, resource, owner);
        jdbc.update("""
                INSERT dbo.dong_bo_luot (id, he_thong_nguon_id, tai_nguyen, the_he, chu_so_huu, export_id,
                                         source_epoch, che_do, den_version, as_of, trang_thai)
                VALUES (?, ?, ?, 1, ?, ?, ?, 'full', 12, SYSUTCDATETIME(), 'RUNNING')
                """, UUID.randomUUID().toString(), source, resource, owner, UUID.randomUUID().toString(), epoch);
        return new CourseFixture(source, originalId, equivalentId);
    }

    private static long insertCourse(JdbcTemplate jdbc, long sourceId, String courseSourceId) {
        return jdbc.queryForObject("""
                INSERT dbo.hoc_phan (he_thong_nguon_id, ma_dinh_danh_ben_ngoai, dang_hien_dien_nguon)
                OUTPUT INSERTED.id VALUES (?, ?, 1)
                """, Long.class, sourceId, courseSourceId);
    }

    private static CourseKeys readCourseKeys(JdbcTemplate jdbc, CourseMapping mapping, long id) {
        return jdbc.queryForObject("SELECT hoc_phan_id, %s FROM dbo.%s WHERE id = ?"
                        .formatted(mapping.column(), mapping.table()),
                (row, index) -> new CourseKeys(row.getLong(1), row.getObject(2, Long.class)), id);
    }

    private static List<ExistingCourseRow> readCourseRows(JdbcTemplate jdbc, CourseMapping mapping) {
        return jdbc.query("SELECT id, he_thong_nguon_id, ma_dinh_danh_ben_ngoai, hoc_phan_id, %s FROM dbo.%s ORDER BY id"
                        .formatted(mapping.column(), mapping.table()),
                (row, index) -> new ExistingCourseRow(row.getLong(1), row.getLong(2), row.getString(3),
                        new CourseKeys(row.getLong(4), row.getObject(5, Long.class))));
    }

    private static Boolean isColumnNullable(JdbcTemplate jdbc, CourseMapping mapping) {
        return jdbc.queryForObject("SELECT COLUMNPROPERTY(OBJECT_ID(?), ?, 'AllowsNull')",
                Boolean.class, "dbo." + mapping.table(), mapping.column());
    }

    private static void assertHibernateValidateAndEntityRoundTrip(
            DataSource ds, long unitId, long staffId, long advisorId) {
        var factoryBean = new LocalContainerEntityManagerFactoryBean();
        factoryBean.setDataSource(ds);
        factoryBean.setPackagesToScan("pbl6.ctsv");
        factoryBean.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factoryBean.setJpaPropertyMap(Map.of(
                "hibernate.hbm2ddl.auto", "validate",
                "hibernate.physical_naming_strategy", "pbl6.ctsv.drl.config.DrlPhysicalNamingStrategy",
                "hibernate.hbm2ddl.jdbc_metadata_extraction_strategy", "individually"));
        factoryBean.afterPropertiesSet();
        try {
            var emf = Objects.requireNonNull(factoryBean.getObject());
            assertThat(emf.getMetamodel().entity(DonVi.class)).isNotNull();
            assertThat(emf.getMetamodel().entity(CanBo.class)).isNotNull();
            assertThat(emf.getMetamodel().entity(PhanCongCoVanLop.class)).isNotNull();
            assertThat(emf.getMetamodel().entity(ChuongTrinhDaoTao.class)).isNotNull();
            assertThat(emf.getMetamodel().entity(LopHocPhan.class)).isNotNull();
            try (var em = emf.createEntityManager()) {
                DonVi unit = em.find(DonVi.class, unitId);
                assertThat(unit).isNotNull();
                assertThat(unit.getDangHienDienNguon()).isTrue();

                CanBo staff = em.find(CanBo.class, staffId);
                assertThat(staff).isNotNull();
                assertThat(staff.getDangHienDienNguon()).isTrue();
                assertThat(staff.getMaDinhDanhBenNgoai()).isEqualTo("LEG-EXT-1");

                PhanCongCoVanLop advisor = em.find(PhanCongCoVanLop.class, advisorId);
                assertThat(advisor).isNotNull();
                assertThat(advisor.getDangHienDienNguon()).isTrue();
            }
        } finally {
            factoryBean.destroy();
        }
    }

    private static long insertLegacyStaffAtV82(
            JdbcTemplate jdbc, long sourceId, Long userId, String staffCode, String legacyExternalId) {
        return Objects.requireNonNull(jdbc.queryForObject(
                """
                SET NOCOUNT ON;
                INSERT dbo.can_bo(he_thong_nguon_id, nguoi_dung_id, ma_cb, ho_ten, la_giang_vien,
                                  so_dien_thoai, ma_gv, hoc_ham, can_bo_ben_ngoai_id)
                VALUES (?, ?, ?, N'Can bo legacy', 1, N'0901000001', N'GV-LEG-1', N'TS', ?);
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """,
                Long.class, sourceId, userId, staffCode, legacyExternalId));
    }

    private static long insertStaffAtV83(
            JdbcTemplate jdbc, long sourceId, String staffCode, String syncedId, String legacyId) {
        return Objects.requireNonNull(jdbc.queryForObject(
                """
                SET NOCOUNT ON;
                INSERT dbo.can_bo(he_thong_nguon_id, ma_cb, ho_ten, ma_dinh_danh_ben_ngoai, can_bo_ben_ngoai_id)
                VALUES (?, ?, N'Can bo V83', ?, ?);
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """,
                Long.class, sourceId, staffCode, syncedId, legacyId));
    }

    private static long insertLegacyUnitAtV82(
            JdbcTemplate jdbc, long sourceId, String code, Integer localActive, Integer sourceActive) {
        return Objects.requireNonNull(jdbc.queryForObject(
                """
                SET NOCOUNT ON;
                INSERT dbo.don_vi(he_thong_nguon_id, ma, ten, dang_hoat_dong, dang_hoat_dong_nguon)
                VALUES (?, ?, N'Don vi legacy V82', ?, ?);
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """,
                Long.class, sourceId, code, localActive, sourceActive));
    }

    private static void assertCoveringIndexes(JdbcTemplate jdbc) {
        assertThat(jdbc.queryForList("""
                SELECT OBJECT_NAME(i.object_id)
                FROM sys.indexes i
                JOIN sys.index_columns k ON k.object_id=i.object_id AND k.index_id=i.index_id
                WHERE i.name LIKE N'ix_sync_read[_]%' AND i.has_filter=1
                  AND i.filter_definition LIKE N'%dang_hien_dien_nguon%1%'
                  AND COL_NAME(k.object_id,k.column_id) = 'he_thong_nguon_id'
                  AND k.is_included_column=1
                """, String.class)).containsExactlyInAnyOrder(
                "du_lieu_hoc_vu_dong_bo", "phan_lop_ren_luyen", "sinh_vien", "phan_cong_co_van_lop", "phan_cong_lop", "can_bo");
    }

    private record ExistingCourseRow(long id, long sourceId, String sourceRecord, CourseKeys keys) {}
    private record CourseKeys(long originalId, Long equivalentId) {}
    private record CourseFixture(long sourceId, long originalId, long equivalentId) {}
}
