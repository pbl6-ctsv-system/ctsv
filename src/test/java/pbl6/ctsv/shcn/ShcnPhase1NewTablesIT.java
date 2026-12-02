package pbl6.ctsv.shcn;

import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.sql.Statement;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Properties;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurationPackages;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.context.annotation.Import;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.config.DrlConfiguration;
import pbl6.ctsv.shcn.lichhop.entity.LichHopLop;
import pbl6.ctsv.shcn.lichhop.entity.LopHocPhan;
import pbl6.ctsv.shcn.phancongtonghop.entity.DanhSachPhanCongTongHop;
import pbl6.ctsv.shcn.phancongtonghop.entity.TongHopNguonKhoa;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * SQL_SERVER_REAL, never DEV. Requires explicit shcn.test.enabled=true, P00_SQL_PORT,
 * SHCN_PHASE1_FRESH_DATABASE and SHCN_PHASE1_UPGRADE_DATABASE. Both databases must be
 * provisioned by the owner with database extended property shcn_phase1_owner=SHCN-P0-01.
 * Fresh must be empty; upgrade must be empty or exactly V67. This test runs migrations,
 * never creates/cleans/resets a database, and rolls back every synthetic fixture.
 */
@EnabledIfSystemProperty(named = "shcn.test.enabled", matches = "true")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ShcnPhase1NewTablesIT {
    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-12-02T08:00:00Z");
    private AnnotationConfigApplicationContext context;
    private EntityManagerFactory factory;
    private EntityManager em;
    private JdbcTemplate jdbc;
    private TransactionTemplate tx;

    @BeforeAll
    void migrateFreshAndUpgradeThenValidateAllEntities() throws Exception {
        String freshName = System.getenv("SHCN_PHASE1_FRESH_DATABASE");
        String upgradeName = System.getenv("SHCN_PHASE1_UPGRADE_DATABASE");
        var fresh = guardedSource(freshName, "ctsv_shcn_fresh_test_");
        var upgrade = guardedSource(upgradeName, "ctsv_shcn_persistence_test_");
        assertThat(freshName).isNotEqualTo(upgradeName);
        var freshJdbc = new JdbcTemplate(fresh);
        assertThat(freshJdbc.queryForObject("SELECT COUNT(*) FROM sys.tables WHERE is_ms_shipped=0", Integer.class))
                .as("Fresh database must really be empty before V1 -> V68").isZero();

        var beforeUpgrade = flyway(upgrade, "67");
        var current = beforeUpgrade.info().current();
        if (current == null) {
            assertThat(new JdbcTemplate(upgrade).queryForObject(
                    "SELECT COUNT(*) FROM sys.tables WHERE is_ms_shipped=0", Integer.class)).isZero();
        } else {
            assertThat(current.getVersion().getVersion()).as("Upgrade starts exactly at V67").isEqualTo("67");
        }
        beforeUpgrade.migrate();
        beforeUpgrade.validate();
        assertThat(beforeUpgrade.info().current().getVersion().getVersion()).isEqualTo("67");
        var upgradeJdbc = new JdbcTemplate(upgrade);
        String dboColumns = """
                SELECT t.name table_name,c.name column_name,c.column_id,ty.name type_name,
                       c.max_length,c.precision,c.scale,c.is_nullable,c.is_identity,c.is_computed
                FROM sys.tables t JOIN sys.schemas s ON s.schema_id=t.schema_id
                JOIN sys.columns c ON c.object_id=t.object_id
                JOIN sys.types ty ON ty.user_type_id=c.user_type_id
                WHERE s.name='dbo' AND t.name<>'flyway_schema_history' ORDER BY t.name,c.column_id
                """;
        var dboBefore = upgradeJdbc.queryForList(dboColumns);
        assertThat(dboBefore).isNotEmpty();
        var upgradeFlyway = flyway(upgrade, "68");
        assertThat(upgradeFlyway.migrate().migrationsExecuted).isEqualTo(1);
        upgradeFlyway.validate();
        assertThat(upgradeJdbc.queryForList(dboColumns)).isEqualTo(dboBefore);

        var freshFlyway = flyway(fresh, "68");
        freshFlyway.migrate();
        freshFlyway.validate();
        assertThat(freshFlyway.info().current().getVersion().getVersion()).isEqualTo("68");
        try (var freshContext = bootJpa(fresh)) {
            assertAllEntitiesValidated(freshContext);
        }
        context = bootJpa(upgrade);
        assertAllEntitiesValidated(context);
        factory = context.getBean(EntityManagerFactory.class);
        em = SharedEntityManagerCreator.createSharedEntityManager(factory);
        jdbc = context.getBean(JdbcTemplate.class);
        tx = new TransactionTemplate(context.getBean(JpaTransactionManager.class));
    }

    @AfterAll
    void close() {
        if (context != null) context.close();
    }

    private static DataSource guardedSource(String name, String prefix) throws Exception {
        if (!Boolean.getBoolean("shcn.test.enabled") || name == null
                || !name.matches(prefix + "[A-Za-z0-9_]{1,80}"))
            throw new IllegalStateException("Explicit SHCN Phase 1 test target required; no DEV fallback");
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
        try (var connection = source.getConnection(); var statement = connection.createStatement();
             var rows = statement.executeQuery("""
                     SELECT DB_NAME(),CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')),
                            SUSER_SNAME(owner_sid),SUSER_SNAME(),compatibility_level,collation_name,
                            (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties
                             WHERE class=0 AND name=N'shcn_phase1_owner')
                     FROM sys.databases WHERE database_id=DB_ID()
                     """)) {
            if (!rows.next() || !name.equals(rows.getString(1)) || !"DEV2022".equals(rows.getString(2))
                    || !Objects.equals(rows.getString(3), rows.getString(4)) || rows.getInt(5) != 160
                    || !"Vietnamese_100_CI_AS_SC".equals(rows.getString(6))
                    || !"SHCN-P0-01".equals(rows.getString(7)))
                throw new IllegalStateException("SHCN Phase 1 database/instance/owner/marker mismatch");
        }
        return source;
    }

    private static Flyway flyway(DataSource source, String target) {
        return Flyway.configure().dataSource(source).cleanDisabled(true).baselineOnMigrate(false)
                .target(target).load();
    }

    @TestConfiguration(proxyBeanMethods = false)
    @ImportAutoConfiguration({HibernateJpaAutoConfiguration.class, JdbcTemplateAutoConfiguration.class,
            TransactionAutoConfiguration.class})
    @Import(DrlConfiguration.class)
    static class SqlConfiguration {}

    private static AnnotationConfigApplicationContext bootJpa(DataSource source) {
        var application = new AnnotationConfigApplicationContext();
        TestPropertyValues.of("spring.jpa.hibernate.ddl-auto=validate", "spring.jpa.open-in-view=false",
                "spring.flyway.enabled=false").applyTo(application);
        AutoConfigurationPackages.register(application, "pbl6.ctsv");
        application.registerBean(DataSource.class, () -> source);
        application.register(SqlConfiguration.class);
        try {
            application.refresh();
            return application;
        } catch (RuntimeException failure) {
            application.close();
            throw failure;
        }
    }

    private static void assertAllEntitiesValidated(AnnotationConfigApplicationContext application) {
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(Entity.class));
        var expected = scanner.findCandidateComponents("pbl6.ctsv").stream()
                .map(definition -> definition.getBeanClassName()).toList();
        var emf = application.getBean(EntityManagerFactory.class);
        assertThat(emf.getMetamodel().getEntities()).extracting(entity -> entity.getJavaType().getName())
                .containsExactlyInAnyOrderElementsOf(expected);
        assertThat(emf.getProperties()).containsEntry("hibernate.hbm2ddl.auto", "validate");
        assertThat(application.getEnvironment().getProperty("spring.jpa.open-in-view")).isEqualTo("false");
    }

    private void rollback(Runnable action) {
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            action.run();
        });
    }

    private long insert(String sql, Object... args) {
        var keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int index = 0; index < args.length; index++) statement.setObject(index + 1, args[index]);
            return statement;
        }, keys);
        return Objects.requireNonNull(keys.getKey()).longValue();
    }

    private String year() { return "SYN-" + UUID.randomUUID().toString().substring(0, 12); }

    private long aggregate(String year, int version, String state) {
        boolean confirmed = List.of("BI_TRA_LAI", "CHO_BGH_KY", "CO_HIEU_LUC", "DA_THAY_THE").contains(state);
        boolean effective = List.of("CO_HIEU_LUC", "DA_THAY_THE").contains(state);
        return insert("""
                INSERT shcn.shcn_danh_sach_phan_cong_tong_hop
                (nam_hoc,phien_ban,trang_thai,ma_nguoi_tong_hop,ma_nguoi_xac_nhan,ngay_xac_nhan,
                 ly_do_tra_lai,ma_ho_so_tai_lieu,ngay_co_hieu_luc,ngay_tao,ngay_cap_nhat)
                VALUES(?,?,?,'synthetic-cv',?,?,?,?,?,?,?)
                """, year, version, state, confirmed ? "synthetic-pp" : null, confirmed ? NOW : null,
                state.equals("BI_TRA_LAI") ? "Dữ liệu giả trả lại" : null,
                effective ? "synthetic-document" : null, effective ? NOW : null, NOW, NOW);
    }

    private record Fixture(long aggregate, long faculty, long assignment, long round, long audience, String khoa) {}

    private Fixture fixture() {
        String khoa = "SYN-" + UUID.randomUUID().toString().substring(0, 12);
        long faculty = insert("""
                INSERT shcn.shcn_danh_sach_phan_cong_khoa
                (ma_khoa,nam_hoc,phien_ban,hieu_luc_tu,trang_thai,ma_nguoi_lap,ngay_tao,ngay_cap_nhat)
                VALUES(?,N'2098-2099',1,?,'NHAP','synthetic-tk',?,?)
                """, khoa, NOW, NOW, NOW);
        long assignment = insert("""
                INSERT shcn.shcn_phan_cong_gvcn_khoa
                (ma_danh_sach_khoa,ma_lop,ma_giao_vien,ngay_tao,ngay_cap_nhat)
                VALUES(?,'SYN-LOP','SYN-GV',?,?)
                """, faculty, NOW, NOW);
        long round = insert("""
                INSERT shcn.shcn_dot_sinh_hoat
                (ma_hoc_ky,ten_dot,khung_ngay_bat_dau,khung_ngay_ket_thuc,khung_tiet_cho_phep,
                 han_chot_dang_ky_lich,trang_thai,ma_nguoi_tao,trang_thai_phan_cong,
                 trang_thai_lich_tong_hop,ngay_tao,ngay_cap_nhat)
                VALUES('2610',N'SHCN-P0-01 — dữ liệu giả','2099-01-01','2099-01-31',N'[11,12]',
                       ?,'NHAP','synthetic-cv','CHUA_DONG_BO','DANG_CHOT',?,?)
                """, NOW, NOW, NOW);
        long audience = insert("""
                INSERT shcn.shcn_doi_tuong_ap_dung
                (ma_dot,loai_doi_tuong,ma_doi_tuong,hinh_thuc_cho_phep,ngay_tao,ngay_cap_nhat)
                VALUES(?,'LOP','SYN-LOP','OFFLINE',?,?)
                """, round, NOW, NOW);
        return new Fixture(aggregate(year(), 1, "NHAP"), faculty, assignment, round, audience, khoa);
    }

    private long source(Fixture f) {
        return insert("""
                INSERT shcn.shcn_tong_hop_nguon_khoa(ma_danh_sach_tong_hop,ma_danh_sach_khoa,ma_khoa)
                VALUES(?,?,?)
                """, f.aggregate(), f.faculty(), f.khoa());
    }

    private long schedule(Fixture f) {
        return insert("""
                INSERT shcn.shcn_lich_hop_lop
                (ma_dot,ma_phan_cong_khoa,ma_doi_tuong_ap_dung,ma_lop,ma_giao_vien,ma_khoa,
                 hinh_thuc,trang_thai_xep_lich,ngay_tao,ngay_cap_nhat)
                VALUES(?,?,?,'SYN-LOP','SYN-GV',?,'OFFLINE','CHUA_XEP_LICH',?,?)
                """, f.round(), f.assignment(), f.audience(), f.khoa(), NOW, NOW);
    }

    @Test
    void createsFourTablesWithSixSingleColumnNoActionForeignKeys() {
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys.tables WHERE schema_id=SCHEMA_ID('shcn') AND name IN
                ('shcn_danh_sach_phan_cong_tong_hop','shcn_tong_hop_nguon_khoa','shcn_lich_hop_lop','shcn_lop_hoc_phan')
                """, Integer.class)).isEqualTo(4);
        var keys = jdbc.queryForList("""
                SELECT fk.delete_referential_action delete_action,fk.update_referential_action update_action,
                       COUNT(*) column_count,MIN(rc.name) referenced_column
                FROM sys.foreign_keys fk JOIN sys.foreign_key_columns fc ON fc.constraint_object_id=fk.object_id
                JOIN sys.columns rc ON rc.object_id=fc.referenced_object_id AND rc.column_id=fc.referenced_column_id
                WHERE fk.parent_object_id IN (OBJECT_ID('shcn.shcn_danh_sach_phan_cong_tong_hop'),
                      OBJECT_ID('shcn.shcn_tong_hop_nguon_khoa'),OBJECT_ID('shcn.shcn_lich_hop_lop'))
                GROUP BY fk.object_id,fk.delete_referential_action,fk.update_referential_action
                """);
        assertThat(keys).hasSize(6);
        keys.forEach(key -> {
            assertThat(((Number) key.get("delete_action")).intValue()).isZero();
            assertThat(((Number) key.get("update_action")).intValue()).isZero();
            assertThat(((Number) key.get("column_count")).intValue()).isEqualTo(1);
            assertThat(key.get("referenced_column")).isEqualTo("id");
        });
    }

    @ParameterizedTest
    @CsvSource({"NHAP,uq_shcn_pc_tong_hop_nhap", "CO_HIEU_LUC,uq_shcn_pc_tong_hop_hieu_luc"})
    void rejectsSecondDraftOrEffectiveAggregateInSameYear(String state, String constraint) {
        assertThatThrownBy(() -> rollback(() -> {
            String year = year();
            aggregate(year, 1, state);
            aggregate(year, 2, state);
        })).hasStackTraceContaining(constraint);
    }

    @Test
    void allowsDeletingDraftThenRecreatingItInTheSameYear() {
        rollback(() -> {
            String year = year();
            long id = aggregate(year, 1, "NHAP");
            assertThat(jdbc.update("DELETE shcn.shcn_danh_sach_phan_cong_tong_hop WHERE id=?", id)).isEqualTo(1);
            assertThat(aggregate(year, 2, "NHAP")).isGreaterThan(id);
        });
    }

    @Test
    void rejectsDuplicateYearVersionEvenWhenDraftIndexDoesNotApply() {
        assertThatThrownBy(() -> rollback(() -> {
            String year = year();
            aggregate(year, 1, "CHO_PHO_PHONG_XAC_NHAN");
            aggregate(year, 1, "CHO_PHO_PHONG_XAC_NHAN");
        })).hasStackTraceContaining("uq_shcn_pc_tong_hop_phien_ban");
    }

    @Test
    void rejectsNonPositiveBusinessVersion() {
        assertThatThrownBy(() -> rollback(() -> aggregate(year(), 0, "NHAP")))
                .hasStackTraceContaining("ck_shcn_pc_tong_hop_phien_ban");
    }

    @Test
    void rejectsSelfReferencingPredecessor() {
        assertThatThrownBy(() -> rollback(() -> {
            long id = aggregate(year(), 1, "NHAP");
            jdbc.update("UPDATE shcn.shcn_danh_sach_phan_cong_tong_hop SET ma_danh_sach_truoc=id WHERE id=?", id);
        })).hasStackTraceContaining("ck_shcn_pc_tong_hop_truoc");
    }

    @ParameterizedTest
    @CsvSource({"BI_TRA_LAI,ly_do_tra_lai,ck_shcn_pc_tong_hop_tra_lai",
            "CHO_BGH_KY,ma_nguoi_xac_nhan,ck_shcn_pc_tong_hop_xac_nhan",
            "CO_HIEU_LUC,ngay_co_hieu_luc,ck_shcn_pc_tong_hop_hieu_luc"})
    void requiresApprovalAndSigningMetadata(String state, String column, String constraint) {
        assertThatThrownBy(() -> rollback(() -> {
            long id = aggregate(year(), 1, state);
            jdbc.update("UPDATE shcn.shcn_danh_sach_phan_cong_tong_hop SET " + column + "=NULL WHERE id=?", id);
        })).hasStackTraceContaining(constraint);
    }

    @ParameterizedTest
    @CsvSource({"tiet_dau=11,ck_shcn_lich_hop_tiet", "tiet_cuoi=12,ck_shcn_lich_hop_tiet",
            "tiet_dau=0;tiet_cuoi=1,ck_shcn_lich_hop_tiet", "tiet_dau=12;tiet_cuoi=11,ck_shcn_lich_hop_tiet",
            "hinh_thuc='ONLINE';ma_phong='SYN-F101',ck_shcn_lich_hop_online",
            "hinh_thuc='ONLINE';ma_dat_phong='SYN-RESERVATION',ck_shcn_lich_hop_online",
            "trang_thai_xep_lich='DA_XEP_LICH',ck_shcn_lich_hop_da_xep",
            "ngay_hop='2099-01-02';tiet_dau=11;tiet_cuoi=12;trang_thai_xep_lich='DA_XEP_LICH',ck_shcn_lich_hop_offline"})
    void rejectsInvalidScheduleAndHalfFilledPeriods(String assignments, String constraint) {
        assertThatThrownBy(() -> rollback(() -> {
            long id = schedule(fixture());
            jdbc.update("UPDATE shcn.shcn_lich_hop_lop SET " + assignments.replace(';', ',') + " WHERE id=?", id);
        })).hasStackTraceContaining(constraint);
    }

    @ParameterizedTest
    @ValueSource(strings = {"NHAP", "BI_TRA_LAI"})
    void acceptsCompleteOnlineScheduleAndOfflineScheduleWithRoomInEditableRound(String state) {
        rollback(() -> {
            var f = fixture();
            long id = schedule(f);
            jdbc.update("UPDATE shcn.shcn_dot_sinh_hoat SET trang_thai=? WHERE id=?", state, f.round());
            jdbc.update("""
                    UPDATE shcn.shcn_lich_hop_lop SET hinh_thuc='ONLINE',ngay_hop='2099-01-02',
                    tiet_dau=11,tiet_cuoi=12,trang_thai_xep_lich='DA_XEP_LICH' WHERE id=?
                    """, id);
            jdbc.update("""
                    UPDATE shcn.shcn_lich_hop_lop SET hinh_thuc='OFFLINE',ma_phong='SYN-F101',
                    ma_dat_phong=? WHERE id=?
                    """, "SYN-" + UUID.randomUUID(), id);
            assertThat(jdbc.queryForObject("SELECT trang_thai_xep_lich FROM shcn.shcn_lich_hop_lop WHERE id=?",
                    String.class, id)).isEqualTo("DA_XEP_LICH");
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"INSERT", "UPDATE", "DELETE"})
    void freezesFacultySourcesOnceAggregateLeavesDraft(String operation) {
        assertThatThrownBy(() -> rollback(() -> {
            var f = fixture();
            if (!operation.equals("INSERT")) source(f);
            jdbc.update("UPDATE shcn.shcn_danh_sach_phan_cong_tong_hop SET trang_thai='CHO_PHO_PHONG_XAC_NHAN' WHERE id=?", f.aggregate());
            if (operation.equals("INSERT")) source(f);
            else if (operation.equals("UPDATE")) jdbc.update("UPDATE shcn.shcn_tong_hop_nguon_khoa SET ma_khoa='SYN-OTHER' WHERE ma_danh_sach_tong_hop=?", f.aggregate());
            else jdbc.update("DELETE shcn.shcn_tong_hop_nguon_khoa WHERE ma_danh_sach_tong_hop=?", f.aggregate());
        })).hasStackTraceContaining("writable only while the parent is draft");
    }

    @ParameterizedTest
    @ValueSource(strings = {"INSERT", "UPDATE", "DELETE"})
    void freezesSchedulesWhenRoundIsClosed(String operation) {
        assertThatThrownBy(() -> rollback(() -> {
            var f = fixture();
            Long id = operation.equals("INSERT") ? null : schedule(f);
            jdbc.update("UPDATE shcn.shcn_dot_sinh_hoat SET trang_thai='CHO_DUYET' WHERE id=?", f.round());
            if (operation.equals("INSERT")) schedule(f);
            else if (operation.equals("UPDATE")) jdbc.update("UPDATE shcn.shcn_lich_hop_lop SET ma_giao_vien='SYN-OTHER' WHERE id=?", id);
            else jdbc.update("DELETE shcn.shcn_lich_hop_lop WHERE id=?", id);
        })).hasStackTraceContaining("writable only while the round is draft or returned");
    }

    @ParameterizedTest
    @CsvSource({"phien_ban=2,identity and provenance are immutable",
            "trang_thai='NHAP',cannot be edited or reopened",
            "ghi_chu=N'Changed',cannot be edited or reopened",
            "ma_hoc_ky='2620',cannot be edited or reopened"})
    void protectsAggregateIdentityAndSubmittedContent(String assignments, String message) {
        assertThatThrownBy(() -> rollback(() -> {
            long id = aggregate(year(), 1, "CHO_PHO_PHONG_XAC_NHAN");
            jdbc.update("UPDATE shcn.shcn_danh_sach_phan_cong_tong_hop SET " + assignments + " WHERE id=?", id);
        })).hasStackTraceContaining(message);
    }

    @Test
    void rejectsDeletionOfNonDraftAggregate() {
        assertThatThrownBy(() -> rollback(() -> {
            long id = aggregate(year(), 1, "CHO_PHO_PHONG_XAC_NHAN");
            jdbc.update("DELETE shcn.shcn_danh_sach_phan_cong_tong_hop WHERE id=?", id);
        })).hasStackTraceContaining("cannot be deleted");
    }

    @Test
    void bulkSourceWritesRotateEveryAffectedAggregateToken() {
        rollback(() -> {
            var first = fixture();
            var second = fixture();
            byte[] firstToken = jdbc.queryForObject("SELECT phien_ban_ghi FROM shcn.shcn_danh_sach_phan_cong_tong_hop WHERE id=?", byte[].class, first.aggregate());
            byte[] secondToken = jdbc.queryForObject("SELECT phien_ban_ghi FROM shcn.shcn_danh_sach_phan_cong_tong_hop WHERE id=?", byte[].class, second.aggregate());
            jdbc.update("INSERT shcn.shcn_tong_hop_nguon_khoa(ma_danh_sach_tong_hop,ma_danh_sach_khoa,ma_khoa) VALUES(?,?,?),(?,?,?)",
                    first.aggregate(), first.faculty(), first.khoa(), second.aggregate(), second.faculty(), second.khoa());
            assertThat(jdbc.queryForObject("SELECT phien_ban_ghi FROM shcn.shcn_danh_sach_phan_cong_tong_hop WHERE id=?", byte[].class, first.aggregate())).isNotEqualTo(firstToken);
            assertThat(jdbc.queryForObject("SELECT phien_ban_ghi FROM shcn.shcn_danh_sach_phan_cong_tong_hop WHERE id=?", byte[].class, second.aggregate())).isNotEqualTo(secondToken);
        });
    }

    @Test
    void bulkSourceWriteCannotHideAClosedParentAmongDraftParents() {
        assertThatThrownBy(() -> rollback(() -> {
            var first = fixture();
            var second = fixture();
            jdbc.update("UPDATE shcn.shcn_danh_sach_phan_cong_tong_hop SET trang_thai='CHO_PHO_PHONG_XAC_NHAN' WHERE id=?", second.aggregate());
            jdbc.update("INSERT shcn.shcn_tong_hop_nguon_khoa(ma_danh_sach_tong_hop,ma_danh_sach_khoa,ma_khoa) VALUES(?,?,?),(?,?,?)",
                    first.aggregate(), first.faculty(), first.khoa(), second.aggregate(), second.faculty(), second.khoa());
        })).hasStackTraceContaining("writable only while the parent is draft");
    }

    @Test
    void cannotMoveSourceFromClosedAggregateToDraftAggregate() {
        assertThatThrownBy(() -> rollback(() -> {
            var first = fixture();
            var second = fixture();
            long source = source(first);
            jdbc.update("UPDATE shcn.shcn_danh_sach_phan_cong_tong_hop SET trang_thai='CHO_PHO_PHONG_XAC_NHAN' WHERE id=?", first.aggregate());
            jdbc.update("UPDATE shcn.shcn_tong_hop_nguon_khoa SET ma_danh_sach_tong_hop=? WHERE id=?", second.aggregate(), source);
        })).hasStackTraceContaining("writable only while the parent is draft");
    }

    @Test
    void cannotMoveScheduleFromClosedRoundToEditableRound() {
        assertThatThrownBy(() -> rollback(() -> {
            var first = fixture();
            var second = fixture();
            long schedule = schedule(first);
            jdbc.update("UPDATE shcn.shcn_dot_sinh_hoat SET trang_thai='CHO_DUYET' WHERE id=?", first.round());
            jdbc.update("UPDATE shcn.shcn_lich_hop_lop SET ma_dot=? WHERE id=?", second.round(), schedule);
        })).hasStackTraceContaining("writable only while the round is draft or returned");
    }

    @Test
    void jpaRoundTripsUnicodeNullableFieldsTokensAndLazyAssociations() {
        rollback(() -> {
            var f = fixture();
            var root = DanhSachPhanCongTongHop.nhap(year(), "2610", 1, null, "synthetic-cv", "Tổng hợp — giả lập", NOW);
            em.persist(root);
            em.flush();
            var source = new TongHopNguonKhoa(root.getId(), f.faculty(), f.khoa());
            var schedule = new LichHopLop(f.round(), f.assignment(), f.audience(), "SYN-LOP", "SYN-GV", f.khoa(), "ONLINE", NOW);
            var course = new LopHocPhan("SYN-" + UUID.randomUUID(), "2610", "Lập trình hướng đối tượng", null, NOW);
            em.persist(source);
            em.persist(schedule);
            em.persist(course);
            em.flush();
            Long rootId = root.getId(), sourceId = source.getId(), scheduleId = schedule.getId(), courseId = course.getId();
            assertThat(List.of(rootId, sourceId, scheduleId, courseId)).allSatisfy(id -> assertThat(id).isPositive());
            em.clear();
            var loaded = em.find(DanhSachPhanCongTongHop.class, rootId);
            assertThat(loaded.getGhiChu()).isEqualTo("Tổng hợp — giả lập");
            assertThat(loaded.getPhienBanGhi()).hasSize(8);
            assertThat(loaded.getNgayTao().toInstant()).isEqualTo(NOW.toInstant());
            var loadedSource = em.find(TongHopNguonKhoa.class, sourceId);
            assertThat(factory.getPersistenceUnitUtil().isLoaded(loadedSource, "danhSachKhoa")).isFalse();
            assertThat(loadedSource.getDanhSachKhoa().getMaKhoa()).isEqualTo(f.khoa());
            var loadedSchedule = em.find(LichHopLop.class, scheduleId);
            assertThat(loadedSchedule.getPhienBanGhi()).hasSize(8);
            assertThat(loadedSchedule.getMaPhong()).isNull();
            assertThat(loadedSchedule.getNgayHop()).isNull();
            assertThat(factory.getPersistenceUnitUtil().isLoaded(loadedSchedule, "dot")).isFalse();
            assertThat(factory.getPersistenceUnitUtil().getIdentifier(loadedSchedule.getDot())).isEqualTo(f.round());
            assertThat(em.find(LopHocPhan.class, courseId).getTenLopHocPhan()).isEqualTo("Lập trình hướng đối tượng");
            assertThat(em.find(LopHocPhan.class, courseId).getMaGiaoVien()).isNull();
        });
    }
}
