package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import pbl6.ctsv.foundation.entity.CanBo;
import pbl6.ctsv.foundation.entity.PhanCongCoVanLop;
import pbl6.ctsv.foundation.repository.FoundationRepository;
import pbl6.ctsv.foundation.units.entity.DonVi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static pbl6.ctsv.foundation.sync.SyncTargetTestSupport.applyFull;
import static pbl6.ctsv.foundation.sync.SyncTargetTestSupport.applyIncremental;
import static pbl6.ctsv.foundation.sync.SyncTargetTestSupport.applyIncrementalWithTarget;
import static pbl6.ctsv.foundation.sync.SyncTargetTestSupport.assertTimestampsEqual;
import static pbl6.ctsv.foundation.sync.SyncTargetTestSupport.backdateSyncTimestamps;
import static pbl6.ctsv.foundation.sync.SyncTargetTestSupport.deleteItem;
import static pbl6.ctsv.foundation.sync.SyncTargetTestSupport.emptyData;
import static pbl6.ctsv.foundation.sync.SyncTargetTestSupport.localId;
import static pbl6.ctsv.foundation.sync.SyncTargetTestSupport.readSyncTimestamp;
import static pbl6.ctsv.foundation.sync.SyncTargetTestSupport.upsertItem;

/**
 * Real SQL Server 2022 integration tests on dedicated {@code ctsv_sync_test} for SYNC-04 (SYNC-M1 / V83 + V84):
 * V82 -> V83 -> V84 upgrade (backfill, fail-fast 51401/51402, active table unification, Hibernate ddl-auto=validate),
 * staff/class-advisors/class-officers mapping & local-column preservation, anti-redundant thoi_diem_dong_bo
 * across all 4 presence transitions + mapping version + case + decimal + tuition + units, and unified external ID
 * lookup in FoundationRepository.
 */
class SyncTargetSchemaAndMappingIT {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String INSTANCE = "DEV2022";

    @Test
    void upgradeV82ToV84UnifiesActiveTablesBackfillsLegacyStaffEnforcesFailFastAndPassesHibernateValidate()
            throws Exception {
        SyncTargetTestDatabase.resetAndMigrate("82");
        DataSource ds = SyncTargetTestDatabase.dataSource();
        var jdbc = new JdbcTemplate(ds);

        long sourceId = insertSourceSystem(jdbc, "SYNC04-UPG-" + shortId());
        long userId = insertLocalUser(jdbc, "legacy.staff." + shortId() + "@dut.udn.vn");
        long legacyStaff1 = insertLegacyStaffAtV82(jdbc, sourceId, userId, "CB-LEG-1-" + shortId(), "LEG-EXT-1");
        long legacyStaff2 = insertLegacyStaffAtV82(jdbc, sourceId, null, "CB-LEG-2-" + shortId(), null);
        long legacyAdvisorId = jdbc.queryForObject(
                """
                SET NOCOUNT ON;
                INSERT dbo.phan_cong_co_van_lop(he_thong_nguon_id, ma_dinh_danh_ben_ngoai, vai_tro_co_van, hieu_luc_tu, hieu_luc_den)
                VALUES (?, N'LEG-ADV-1', N'CVHT', '2026-09-01', '2027-06-30');
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """,
                Long.class,
                sourceId);

        long unitSrcZero = insertLegacyUnitAtV82(jdbc, sourceId, "U-SZ-" + shortId(), 1, 0);
        long unitLocalZeroSrcOne = insertLegacyUnitAtV82(jdbc, sourceId, "U-01-" + shortId(), 0, 1);
        long unitLegacyOne = insertLegacyUnitAtV82(jdbc, sourceId, "U-L1-" + shortId(), 1, null);
        long unitLegacyZero = insertLegacyUnitAtV82(jdbc, sourceId, "U-L0-" + shortId(), 0, null);
        long unitBothNull = insertLegacyUnitAtV82(jdbc, sourceId, "U-BN-" + shortId(), null, null);

        var flywayV83 = SyncTargetTestDatabase.migrateTo("83");
        assertThat(flywayV83.info().current().getVersion().getVersion()).isEqualTo("83");

        // At V83, seed dual-column identical & empty-string rows, then verify V84 fail-fast guards (51401/51402).
        long sourceId2 = insertSourceSystem(jdbc, "SYNC04-UPG2-" + shortId());
        long sameBothStaff = insertStaffAtV83(jdbc, sourceId, "CB-SAME-" + shortId(), "SAME-EXT-1", "SAME-EXT-1");
        long emptyFallbackStaff = insertStaffAtV83(jdbc, sourceId, "CB-EMP-" + shortId(), "", "LEG-EMP-1");
        long bothEmptyStaff = insertStaffAtV83(jdbc, sourceId2, "CB-BEMP-" + shortId(), "", "");

        long conflictStaff = insertStaffAtV83(jdbc, sourceId, "CB-CONF-" + shortId(), "CONF-A", "CONF-B");
        SyncTargetTestDatabase.assertRootSqlError(() -> SyncTargetTestDatabase.migrateTo("84"), 51401);
        jdbc.update("DELETE FROM dbo.can_bo WHERE id = ?", conflictStaff);

        long caseConflictStaff = insertStaffAtV83(jdbc, sourceId, "CB-CASE-" + shortId(), "CONF-A", "conf-a");
        SyncTargetTestDatabase.assertRootSqlError(() -> SyncTargetTestDatabase.migrateTo("84"), 51401);
        jdbc.update("DELETE FROM dbo.can_bo WHERE id = ?", caseConflictStaff);

        long dupStaff = insertStaffAtV83(jdbc, sourceId, "CB-DUP-" + shortId(), null, "LEG-EXT-1");
        SyncTargetTestDatabase.assertRootSqlError(() -> SyncTargetTestDatabase.migrateTo("84"), 51402);
        jdbc.update("DELETE FROM dbo.can_bo WHERE id = ?", dupStaff);

        long crossCaseDupStaff = insertStaffAtV83(jdbc, sourceId, "CB-XDUP-" + shortId(), null, "same-ext-1");
        SyncTargetTestDatabase.assertRootSqlError(() -> SyncTargetTestDatabase.migrateTo("84"), 51402);
        jdbc.update("DELETE FROM dbo.can_bo WHERE id = ?", crossCaseDupStaff);

        var flyway = SyncTargetTestDatabase.migrateTo("84");
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("84");

        // Verify can_bo backfill, dual-column preservation, empty-string normalization, and dropped columns.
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

        assertThat(jdbc.queryForObject(
                "SELECT ma_dinh_danh_ben_ngoai FROM dbo.can_bo WHERE id = ?", String.class, sameBothStaff))
                .isEqualTo("SAME-EXT-1");
        assertThat(jdbc.queryForObject(
                "SELECT ma_dinh_danh_ben_ngoai FROM dbo.can_bo WHERE id = ?", String.class, emptyFallbackStaff))
                .isEqualTo("LEG-EMP-1");
        assertThat(jdbc.queryForObject(
                "SELECT ma_dinh_danh_ben_ngoai FROM dbo.can_bo WHERE id = ?", String.class, bothEmptyStaff))
                .isNull();

        assertThat(jdbc.queryForObject(
                "SELECT dang_hien_dien_nguon FROM dbo.phan_cong_co_van_lop WHERE id = ?",
                Boolean.class,
                legacyAdvisorId)).isTrue();

        // Verify don_vi unified dang_hien_dien_nguon backfill precedence: COALESCE(dang_hoat_dong_nguon, dang_hoat_dong, 1)
        // and DEFAULT (1) when omitted on INSERT.
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.don_vi WHERE id = ?", Boolean.class, unitSrcZero))
                .isFalse();
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.don_vi WHERE id = ?", Boolean.class, unitLocalZeroSrcOne))
                .isTrue();
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.don_vi WHERE id = ?", Boolean.class, unitLegacyOne))
                .isTrue();
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.don_vi WHERE id = ?", Boolean.class, unitLegacyZero))
                .isFalse();
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.don_vi WHERE id = ?", Boolean.class, unitBothNull))
                .isTrue();
        long defaultUnitId = jdbc.queryForObject(
                "SET NOCOUNT ON; INSERT dbo.don_vi(ma, ten) VALUES (?, N'Default Presence Unit'); SELECT CAST(SCOPE_IDENTITY() AS bigint);",
                Long.class,
                "U-DEF-" + shortId());
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.don_vi WHERE id = ?", Boolean.class, defaultUnitId))
                .isTrue();

        // Verify all 10 dropped columns and the advisor effective-date CHECK constraint no longer exist.
        assertThat(jdbc.queryForObject(
                """
                SELECT COUNT(*) FROM sys.columns
                WHERE (object_id = OBJECT_ID(N'dbo.can_bo')
                       AND name IN (N'can_bo_ben_ngoai_id', N'la_giang_vien', N'ma_gv', N'hoc_ham', N'so_dien_thoai'))
                   OR (object_id = OBJECT_ID(N'dbo.phan_cong_co_van_lop')
                       AND name IN (N'vai_tro_co_van', N'hieu_luc_tu', N'hieu_luc_den'))
                   OR (object_id = OBJECT_ID(N'dbo.don_vi')
                       AND name IN (N'dang_hoat_dong', N'dang_hoat_dong_nguon'))
                """,
                Integer.class)).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM sys.check_constraints WHERE name = N'ck_phan_cong_co_van_lop_hieu_luc_tu_order'",
                Integer.class)).isZero();

        // Verify the 24 active target tables share identical ma_dinh_danh_ben_ngoai + dang_hien_dien_nguon NOT NULL.
        List<String> activeTables = new ArrayList<>();
        FoundationResourceCatalog.all().forEach(r -> activeTables.add(r.target()));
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

        // Filtered unique index allows multiple NULL ma_dinh_danh_ben_ngoai (legacyStaff2 & bothEmptyStaff),
        // while rejecting duplicate non-null (he_thong_nguon_id, ma_dinh_danh_ben_ngoai).
        SyncTargetTestDatabase.assertRootSqlError(
                () -> jdbc.update("UPDATE dbo.can_bo SET ma_dinh_danh_ben_ngoai = N'LEG-EXT-1' WHERE id = ?", legacyStaff2),
                2601);

        // V88 adds hoc_phi. Check the same V84 row identities against the complete current model.
        SyncTargetTestDatabase.migrateTo(null).validate();
        assertHibernateValidateAndEntityRoundTrip(ds, unitLegacyOne, legacyStaff1, legacyAdvisorId);
    }

    @Test
    void staffClassAdvisorsAndClassOfficersSyncPreservesLocalColumnsAndEnforcesParents() throws Exception {
        DataSource ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE);

        String tag = shortId();
        long sourceId = insertSourceSystem(jdbc, "SYNC04-MAP-" + tag);
        UUID epoch = UUID.randomUUID();

        // Seed the parent chain through the same durable writer for all resources.
        applyFull(store, sourceId, "units", epoch, 10L,
                upsertItem(1001, null, unit("K-CNTT-" + tag, "Khoa CNTT", "10", false)),
                upsertItem(1002, null, unit("K-DT-" + tag, "Khoa Dien tu", "20", true)));
        long unit1Local = localId(jdbc, "don_vi", sourceId, "1001");
        long unit2Local = localId(jdbc, "don_vi", sourceId, "1002");

        applyFull(store, sourceId, "plans", epoch, 10L,
                upsertItem(2001L, null, emptyData("plans").put("code", "HK-" + tag).put("name", "HK1 2025-2026")));
        applyFull(store, sourceId, "ethnicities", epoch, 10L);
        applyFull(store, sourceId, "nationalities", epoch, 10L);
        applyFull(store, sourceId, "localities", epoch, 10L);
        applyFull(store, sourceId, "cohorts", epoch, 10L,
                upsertItem(2101L, null, emptyData("cohorts").put("code", "K22-" + tag)));
        applyFull(store, sourceId, "national-majors", epoch, 10L,
                upsertItem(2201L, null, emptyData("national-majors").put("code", "7480201-" + tag).put("name", "CNTT")));
        applyFull(store, sourceId, "programs", epoch, 10L,
                upsertItem(2401L, null, emptyData("programs")
                        .put("code", "CT-CNTT-" + tag)
                        .put("name", "CT CNTT")
                        .put("national_major_source_id", "2201")
                        .put("start_plan_source_id", "2001")));
        applyFull(store, sourceId, "classes", epoch, 10L,
                upsertItem(2501L, null, emptyData("classes")
                        .put("code", "22T1-" + tag)
                        .put("name", "Lop 22T1")
                        .put("program_source_id", "2401")
                        .put("management_unit_source_id", "1001")
                        .put("cohort_source_id", "2101")));

        long planLocal = localId(jdbc, "hoc_ky", sourceId, "2001");
        long classLocal = localId(jdbc, "lop_sinh_hoat", sourceId, "2501");

        // 2. Sync staff (2 staff members) and verify field mapping + non-local FK resolution.
        ObjectNode staff1Data = emptyData("staff")
                .put("staff_code", "CB01-" + tag)
                .put("unit_source_id", "1001")
                .put("full_name", "Nguyen Van Co Van")
                .put("position_code", "CV1209")
                .put("email", "cv." + tag + "@dut.udn.vn")
                .put("retirement_status", "0")
                .put("expiry_status", "0")
                .put("unit_affiliation_code", "DV01")
                .put("department_code", "102");
        ObjectNode staff2Data = emptyData("staff")
                .put("staff_code", "CB02-" + tag)
                .put("unit_source_id", "1002")
                .put("full_name", "Tran Thi Chu Nhiem")
                .put("position_code", "CV1210")
                .put("email", "gvcn." + tag + "@dut.udn.vn");
        applyFull(store, sourceId, "staff", epoch, 10L,
                upsertItem(3001L, null, staff1Data),
                upsertItem(3002L, null, staff2Data));

        long staff1Local = localId(jdbc, "can_bo", sourceId, "3001");
        long staff2Local = localId(jdbc, "can_bo", sourceId, "3002");
        assertThat(staff1Local).isNotEqualTo(3001L);
        assertThat(staff2Local).isNotEqualTo(3002L);

        assertThat(jdbc.queryForObject("SELECT don_vi_nguon_id FROM dbo.can_bo WHERE id=?", Long.class, staff1Local))
                .isEqualTo(unit1Local);
        assertThat(jdbc.queryForObject("SELECT khoa_quan_ly_id FROM dbo.lop_sinh_hoat WHERE id=?", Long.class, classLocal))
                .isEqualTo(unit1Local);

        // Set local-only nguoi_dung_id on staff1; sync must NEVER overwrite it.
        long localUserId = insertLocalUser(jdbc, "local.cb." + tag + "@dut.udn.vn");
        jdbc.update("UPDATE dbo.can_bo SET nguoi_dung_id = ? WHERE id = ?", localUserId, staff1Local);

        // Incremental update + delete + recovery on staff1 preserves PK and local nguoi_dung_id.
        ObjectNode staff1Updated = staff1Data.deepCopy().put("full_name", "Nguyen Van Co Van Moi").put("unit_source_id", "1002");
        applyIncremental(store, sourceId, "staff", epoch, 10L, 11L, upsertItem(3001L, 11L, staff1Updated));
        applyIncremental(store, sourceId, "staff", epoch, 11L, 12L, deleteItem(3001L, 12L));
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.can_bo WHERE id = ?", Boolean.class, staff1Local))
                .isFalse();
        applyIncremental(store, sourceId, "staff", epoch, 12L, 13L, upsertItem(3001L, 13L, staff1Updated));

        assertThat(localId(jdbc, "can_bo", sourceId, "3001")).isEqualTo(staff1Local);
        Map<String, Object> staff1After = jdbc.queryForMap(
                """
                SELECT ma_cb, ho_ten, don_vi_nguon_id, don_vi_nguon_id_goc_nguon, ma_chuc_vu_nguon,
                       dang_hien_dien_nguon, nguoi_dung_id, ma_dinh_danh_ben_ngoai
                FROM dbo.can_bo WHERE id = ?
                """,
                staff1Local);
        assertThat(staff1After.get("ma_cb")).isEqualTo("CB01-" + tag);
        assertThat(staff1After.get("ho_ten")).isEqualTo("Nguyen Van Co Van Moi");
        assertThat(((Number) staff1After.get("don_vi_nguon_id")).longValue()).isEqualTo(unit2Local);
        assertThat(staff1After.get("don_vi_nguon_id_goc_nguon")).isEqualTo("1002");
        assertThat(staff1After.get("ma_chuc_vu_nguon")).isEqualTo("CV1209");
        assertThat(staff1After.get("dang_hien_dien_nguon")).isEqualTo(Boolean.TRUE);
        assertThat(((Number) staff1After.get("nguoi_dung_id")).longValue()).isEqualTo(localUserId);
        assertThat(staff1After.get("ma_dinh_danh_ben_ngoai")).isEqualTo("3001");

        // Conflicting ma_cb with different source_id fails on uq_can_bo_ma_cb and rolls back entire page (no silent merge).
        ObjectNode dupCodeStaff = staff1Updated.deepCopy().put("full_name", "Duplicate Code");
        ObjectNode cleanExtraStaff = emptyData("staff").put("staff_code", "CB-ROLLBACK-" + tag).put("full_name", "Should Rollback");
        SyncTargetTestDatabase.assertRootSqlError(
                () -> applyIncremental(store, sourceId, "staff", epoch, 13L, 14L,
                        upsertItem(3003L, 14L, cleanExtraStaff),
                        upsertItem(3004L, 14L, dupCodeStaff)),
                2601);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.can_bo WHERE he_thong_nguon_id = ? AND ma_dinh_danh_ben_ngoai IN (N'3003', N'3004')",
                Integer.class, sourceId)).isZero();

        // 3. Sync class-advisors: distinct advisor vs homeroom teacher, plus NULL homeroom teacher, plus local preservation.
        ObjectNode advisor1 = emptyData("class-advisors")
                .put("class_source_id", "2501")
                .put("plan_source_id", "2001")
                .put("staff_source_id", "3001")
                .put("assigned_at", "2026-09-01T07:00:00Z")
                .put("assigned_by_source", "phongdaotao")
                .put("homeroom_staff_source_id", "3002");
        ObjectNode advisor2NullGvcn = emptyData("class-advisors")
                .put("class_source_id", "2501")
                .put("plan_source_id", "2001")
                .put("staff_source_id", "3001")
                .put("assigned_at", "2026-09-02T07:00:00Z");
        applyFull(store, sourceId, "class-advisors", epoch, 13L,
                upsertItem(4001L, null, advisor1),
                upsertItem(4002L, null, advisor2NullGvcn));

        long adv1Local = localId(jdbc, "phan_cong_co_van_lop", sourceId, "4001");
        long adv2Local = localId(jdbc, "phan_cong_co_van_lop", sourceId, "4002");

        applyIncremental(store, sourceId, "class-advisors", epoch, 13L, 14L,
                upsertItem(4001L, 14L, advisor1.deepCopy().put("assigned_by_source", "daotao-v2")));
        Map<String, Object> adv1After = jdbc.queryForMap(
                """
                SELECT lop_id, hoc_ky_id, can_bo_id, can_bo_id_goc_nguon, can_bo_chu_nhiem_id,
                       can_bo_chu_nhiem_id_goc_nguon, ngay_gan_nguon, nguoi_gan_nguon, dang_hien_dien_nguon
                FROM dbo.phan_cong_co_van_lop WHERE id = ?
                """,
                adv1Local);
        assertThat(((Number) adv1After.get("lop_id")).longValue()).isEqualTo(classLocal);
        assertThat(((Number) adv1After.get("hoc_ky_id")).longValue()).isEqualTo(planLocal);
        assertThat(((Number) adv1After.get("can_bo_id")).longValue()).isEqualTo(staff1Local);
        assertThat(adv1After.get("can_bo_id_goc_nguon")).isEqualTo("3001");
        assertThat(((Number) adv1After.get("can_bo_chu_nhiem_id")).longValue()).isEqualTo(staff2Local);
        assertThat(adv1After.get("can_bo_chu_nhiem_id_goc_nguon")).isEqualTo("3002");
        assertThat(adv1After.get("ngay_gan_nguon")).isEqualTo("2026-09-01T07:00:00Z");
        assertThat(adv1After.get("nguoi_gan_nguon")).isEqualTo("daotao-v2");
        assertThat(adv1After.get("dang_hien_dien_nguon")).isEqualTo(Boolean.TRUE);

        Map<String, Object> adv2After = jdbc.queryForMap(
                "SELECT can_bo_id, can_bo_chu_nhiem_id, can_bo_chu_nhiem_id_goc_nguon FROM dbo.phan_cong_co_van_lop WHERE id = ?",
                adv2Local);
        assertThat(((Number) adv2After.get("can_bo_id")).longValue()).isEqualTo(staff1Local);
        assertThat(adv2After.get("can_bo_chu_nhiem_id")).isNull();
        assertThat(adv2After.get("can_bo_chu_nhiem_id_goc_nguon")).isNull();

        // Never-mapped staff ID fails with FK_MAPPING_REQUIRED and rolls back entire page.
        ObjectNode badAdvisor = advisor1.deepCopy().put("homeroom_staff_source_id", "999999");
        assertThatThrownBy(() -> applyIncremental(store, sourceId, "class-advisors", epoch, 14L, 15L,
                upsertItem(4003L, 15L, advisor2NullGvcn),
                upsertItem(4004L, 15L, badAdvisor)))
                .hasMessageContaining("FK_MAPPING_REQUIRED");
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.phan_cong_co_van_lop WHERE he_thong_nguon_id = ? AND ma_dinh_danh_ben_ngoai IN (N'4003', N'4004')",
                Integer.class, sourceId)).isZero();

        // 4. Student local fields survive updates. Positions are per class and term.
        ObjectNode sv1 = emptyData("students")
                .put("student_code", "102220001-" + tag)
                .put("full_name", "Lop Truong")
                .put("current_class_source_id", "2501")
                .put("management_unit_source_id", "1001")
                .put("cohort_source_id", "2101")
                .put("program_source_id", "2401");
        ObjectNode sv2 = emptyData("students")
                .put("student_code", "102220002-" + tag)
                .put("full_name", "Sinh Vien Thuong")
                .put("current_class_source_id", "2501");
        applyFull(store, sourceId, "students", epoch, 13L,
                upsertItem(5001L, null, sv1),
                upsertItem(5002L, null, sv2));

        long sv1Local = localId(jdbc, "sinh_vien", sourceId, "5001");
        long sv2Local = localId(jdbc, "sinh_vien", sourceId, "5002");
        assertThat(jdbc.queryForObject("SELECT khoa_quan_ly_hien_tai_id FROM dbo.sinh_vien WHERE id=?",
                Long.class, sv1Local)).isEqualTo(unit1Local);
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.don_vi WHERE id=?",
                Boolean.class, unit1Local)).isFalse();
        assertThat(jdbc.queryForObject("""
                SELECT IIF(COL_LENGTH('dbo.sinh_vien','ma_chuc_vu_nguon') IS NULL
                    AND OBJECT_ID('dbo.diem_mien') IS NULL AND OBJECT_ID('dbo.tien_do_sinh_vien') IS NULL,1,0)
                """, Integer.class)).isOne();
        jdbc.update("UPDATE dbo.sinh_vien SET ten_ngan_hang = N'LOCAL-BANK' WHERE id = ?", sv1Local);
        applyIncremental(store, sourceId, "students", epoch, 13L, 14L,
                upsertItem(5001L, 14L, sv1.deepCopy().put("full_name", "Updated")));
        var officer = emptyData("class-officers")
                .put("class_source_id", "2501").put("plan_source_id", "2001")
                .put("student_source_id", "5001").put("position_code", "LT")
                .put("assigned_at", "2026-09-01T07:00:00Z").put("assigned_by_source", "pdt");
        applyFull(store, sourceId, "class-officers", epoch, 14L, upsertItem(5101L, null, officer));
        long officerLocal = localId(jdbc, "phan_cong_lop", sourceId, "5101");
        var assignment = jdbc.queryForMap("SELECT * FROM dbo.phan_cong_lop WHERE id=?", officerLocal);
        assertThat(assignment).containsEntry("lop_id", classLocal).containsEntry("hoc_ky_id", planLocal)
                .containsEntry("sinh_vien_id", sv1Local).containsEntry("ma_chuc_vu_nguon", "LT")
                .containsEntry("lop_id_goc_nguon", "2501").containsEntry("hoc_ky_id_goc_nguon", "2001")
                .containsEntry("sinh_vien_id_goc_nguon", "5001").containsEntry("nguoi_gan_nguon", "pdt")
                .containsEntry("ngay_gan_nguon", "2026-09-01T07:00:00Z");
        applyIncremental(store, sourceId, "class-officers", epoch, 14L, 15L,
                upsertItem(5101L, 15L, officer.deepCopy().put("student_source_id", "5002")));
        assertThat(jdbc.queryForObject("SELECT sinh_vien_id FROM dbo.phan_cong_lop WHERE id=?", Long.class, officerLocal))
                .isEqualTo(sv2Local);
        applyIncremental(store, sourceId, "class-officers", epoch, 15L, 16L, deleteItem(5101L, 16L));
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.phan_cong_lop WHERE id=?", Boolean.class, officerLocal))
                .isFalse();
        assertThat(jdbc.queryForObject("SELECT ten_ngan_hang FROM dbo.sinh_vien WHERE id = ?", String.class, sv1Local))
                .isEqualTo("LOCAL-BANK");
    }

    @Test
    void antiRedundantUpdateCoversAllFourTransitionsMappingVersionCaseDecimalTuitionAndUnits() throws Exception {
        DataSource ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE);

        String tag = shortId();
        long sourceId = insertSourceSystem(jdbc, "SYNC04-ANTI-" + tag);
        UUID epoch = UUID.randomUUID();

        // A. CT-26 ethnicities: 1->1 unchanged, mapping version bump (unchanged vs changed), CI_AS case change, 1->0, 0->0, 0->1.
        ObjectNode eth = emptyData("ethnicities").put("code", "DT-" + tag).put("name", "kinh");
        applyFull(store, sourceId, "ethnicities", epoch, 10L, upsertItem(6001L, null, eth));
        long ethLocal = localId(jdbc, "dan_toc", sourceId, "6001");
        OffsetDateTime sentinel = backdateSyncTimestamps(jdbc, "dan_toc", ethLocal);

        // 1 -> 1 unchanged: thoi_diem_dong_bo & thoi_diem_cap_nhat MUST stay identical.
        applyIncremental(store, sourceId, "ethnicities", epoch, 10L, 11L, upsertItem(6001L, 11L, eth));
        assertTimestampsEqual(jdbc, "dan_toc", ethLocal, sentinel);

        // 1 -> 1 mapping version bump with unchanged mapped result: MUST keep sentinel AND old mapping version.
        applyIncrementalWithTarget(store, sourceId,
                new JdbcFoundationTarget(FoundationResourceCatalog.resource("ethnicities"), "ct26-0.2.0"),
                epoch, 11L, 12L, upsertItem(6001L, 12L, eth));
        assertTimestampsEqual(jdbc, "dan_toc", ethLocal, sentinel);
        assertThat(jdbc.queryForObject("SELECT phien_ban_anh_xa FROM dbo.dan_toc WHERE id = ?", String.class, ethLocal))
                .isEqualTo("ct26-0.1.0");

        // 1 -> 1 case-only change under Vietnamese_100_CI_AS_SC ("kinh" -> "Kinh") + mapping version bump: MUST update!
        ObjectNode ethCapitalized = eth.deepCopy().put("name", "Kinh");
        applyIncrementalWithTarget(store, sourceId,
                new JdbcFoundationTarget(FoundationResourceCatalog.resource("ethnicities"), "ct26-0.2.0"),
                epoch, 12L, 13L, upsertItem(6001L, 13L, ethCapitalized));
        assertThat(readSyncTimestamp(jdbc, "dan_toc", ethLocal).isAfter(sentinel)).isTrue();
        assertThat(jdbc.queryForObject("SELECT ten FROM dbo.dan_toc WHERE id = ?", String.class, ethLocal))
                .isEqualTo("Kinh");
        assertThat(jdbc.queryForObject("SELECT phien_ban_anh_xa FROM dbo.dan_toc WHERE id = ?", String.class, ethLocal))
                .isEqualTo("ct26-0.2.0");

        // 1 -> 0 delete: MUST update dang_hien_dien_nguon=0 AND thoi_diem_dong_bo!
        sentinel = backdateSyncTimestamps(jdbc, "dan_toc", ethLocal);
        applyIncremental(store, sourceId, "ethnicities", epoch, 13L, 14L, deleteItem(6001L, 14L));
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.dan_toc WHERE id = ?", Boolean.class, ethLocal))
                .isFalse();
        assertThat(readSyncTimestamp(jdbc, "dan_toc", ethLocal).isAfter(sentinel)).isTrue();

        // 0 -> 0 second delete: MUST NOT update thoi_diem_dong_bo or thoi_diem_cap_nhat!
        sentinel = backdateSyncTimestamps(jdbc, "dan_toc", ethLocal);
        applyIncremental(store, sourceId, "ethnicities", epoch, 14L, 15L, deleteItem(6001L, 15L));
        assertTimestampsEqual(jdbc, "dan_toc", ethLocal, sentinel);

        // 0 -> 1 absent row returns with identical data: MUST update dang_hien_dien_nguon=1 AND thoi_diem_dong_bo!
        applyIncremental(store, sourceId, "ethnicities", epoch, 15L, 16L, upsertItem(6001L, 16L, ethCapitalized));
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.dan_toc WHERE id = ?", Boolean.class, ethLocal))
                .isTrue();
        assertThat(readSyncTimestamp(jdbc, "dan_toc", ethLocal).isAfter(sentinel)).isTrue();

        // B. Decimal scale equivalence (Java "1.5" vs SQL decimal(28,10) 1.5000000000), raw text change, NULL vs 0,
        // and strict scale > 10 rejection on academic-results (seed DAG ancestor checkpoints at matching epoch).
        for (String parent : List.of(
                "units", "nationalities", "localities", "plans", "cohorts",
                "national-majors", "programs", "classes", "students")) {
            jdbc.update("""
                    INSERT dbo.dong_bo_trang_thai(he_thong_nguon_id, tai_nguyen, source_epoch, ct_version, dang_ghi_do, thoi_diem_thanh_cong_cuoi)
                    VALUES (?, ?, ?, 10, 0, SYSUTCDATETIME())
                    """, sourceId, parent, epoch);
        }
        ObjectNode ac = emptyData("academic-results")
                .put("credit_ratio", "1.5")
                .put("study_average_10", "0");
        applyFull(store, sourceId, "academic-results", epoch, 10L, upsertItem(6101L, null, ac));
        long acLocal = localId(jdbc, "du_lieu_hoc_vu_dong_bo", sourceId, "6101");
        sentinel = backdateSyncTimestamps(jdbc, "du_lieu_hoc_vu_dong_bo", acLocal);

        // Replaying identical "1.5" / "0" matches SQL decimal(28,10) 1.5000000000 / 0.0000000000 AND raw text -> NO UPDATE.
        applyIncremental(store, sourceId, "academic-results", epoch, 10L, 11L,
                upsertItem(6101L, 11L, emptyData("academic-results")
                        .put("credit_ratio", "1.5")
                        .put("study_average_10", "0")));
        assertTimestampsEqual(jdbc, "du_lieu_hoc_vu_dong_bo", acLocal, sentinel);

        // Changing raw string "1.5" -> "1.5000000000" changes tc_ty_le_goc_nguon -> MUST update.
        applyIncremental(store, sourceId, "academic-results", epoch, 11L, 12L,
                upsertItem(6101L, 12L, emptyData("academic-results")
                        .put("credit_ratio", "1.5000000000")
                        .put("study_average_10", "0")));
        assertThat(readSyncTimestamp(jdbc, "du_lieu_hoc_vu_dong_bo", acLocal).isAfter(sentinel)).isTrue();
        assertThat(jdbc.queryForObject(
                "SELECT tc_ty_le_goc_nguon FROM dbo.du_lieu_hoc_vu_dong_bo WHERE id = ?", String.class, acLocal))
                .isEqualTo("1.5000000000");

        // 0 -> NULL MUST trigger UPDATE and clear diem_tb_hoc_tap_he_10.
        sentinel = backdateSyncTimestamps(jdbc, "du_lieu_hoc_vu_dong_bo", acLocal);
        applyIncremental(store, sourceId, "academic-results", epoch, 12L, 13L,
                upsertItem(6101L, 13L, emptyData("academic-results")
                        .put("credit_ratio", "1.5000000000")
                        .putNull("study_average_10")));
        assertThat(readSyncTimestamp(jdbc, "du_lieu_hoc_vu_dong_bo", acLocal).isAfter(sentinel)).isTrue();
        assertThat(jdbc.queryForObject(
                "SELECT diem_tb_hoc_tap_he_10 FROM dbo.du_lieu_hoc_vu_dong_bo WHERE id = ?", BigDecimal.class, acLocal))
                .isNull();

        // scale > 10 MUST be refused at both CtSchema (layer 1) and JdbcFoundationTarget (layer 2, G7).
        ObjectNode overScaleItem = upsertItem(
                6101L, 14L, emptyData("academic-results").put("credit_ratio", "1.12345678901"));
        assertThatThrownBy(() -> applyIncremental(store, sourceId, "academic-results", epoch, 13L, 14L, overScaleItem))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("CT response schema mismatch");
        try (Connection c = ds.getConnection()) {
            c.setAutoCommit(false);
            assertThatThrownBy(() -> new JdbcFoundationTarget("academic-results").apply(c, sourceId, overScaleItem))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Decimal outside baseline");
            c.rollback();
        }

        // C. Direct consumer-stability check on sinh_vien (MGHP observedAt & HocVuHocBong metadata digest):
        // unchanged replay + mapping version bump with non-null birth_date keeps thoi_diem_dong_bo, sha256, phien_ban_anh_xa.
        ObjectNode studentWithDob = emptyData("students")
                .put("student_code", "SV-HP-" + tag)
                .put("student_record_code", "HS-" + tag)
                .put("birth_date", "2004-05-15");
        applyFull(store, sourceId, "students", epoch, 10L, upsertItem(6301L, null, studentWithDob));
        long studentLocal = localId(jdbc, "sinh_vien", sourceId, "6301");
        sentinel = backdateSyncTimestamps(jdbc, "sinh_vien", studentLocal);
        Map<String, Object> studentMetaBefore = jdbc.queryForMap(
                "SELECT sha256_ban_ghi_nguon, phien_ban_anh_xa, trang_thai_chuan_hoa, loi_chuan_hoa FROM dbo.sinh_vien WHERE id = ?",
                studentLocal);

        applyIncrementalWithTarget(store, sourceId,
                new JdbcFoundationTarget(FoundationResourceCatalog.resource("students"), "ct26-0.2.0"),
                epoch, 10L, 11L, upsertItem(6301L, 11L, studentWithDob));
        assertTimestampsEqual(jdbc, "sinh_vien", studentLocal, sentinel);
        assertThat(jdbc.queryForMap(
                "SELECT sha256_ban_ghi_nguon, phien_ban_anh_xa, trang_thai_chuan_hoa, loi_chuan_hoa FROM dbo.sinh_vien WHERE id = ?",
                studentLocal)).isEqualTo(studentMetaBefore);

        // Changing birth_date MUST update ngay_sinh and thoi_diem_dong_bo.
        applyIncremental(store, sourceId, "students", epoch, 11L, 12L,
                upsertItem(6301L, 12L, studentWithDob.deepCopy().put("birth_date", "2004-05-16")));
        assertThat(readSyncTimestamp(jdbc, "sinh_vien", studentLocal).isAfter(sentinel)).isTrue();
        assertThat(jdbc.queryForObject("SELECT ngay_sinh FROM dbo.sinh_vien WHERE id = ?", LocalDate.class, studentLocal))
                .isEqualTo(LocalDate.of(2004, 5, 16));

        // D. HocPhiNguonAdapter.dichDongBo() (hoc_phi_sinh_vien_ky): 1->1, 1->0, 0->0, 0->1.
        // Clean synthetic global-unique semester code '2520' before and after so this test is 100% reentrant/order-independent.
        cleanupSyntheticSemesterCode(jdbc, "2520");
        try {
            applyFull(store, sourceId, "plans", epoch, 10L,
                    upsertItem(6201L, null, emptyData("plans").put("code", "2520").put("name", "HK2")));

            SyncTarget tuitionTarget = HocPhiNguonAdapter.dichDongBo();
            ObjectNode tuitionItem = HocPhiNguonAdapter.chuanHoa(JSON.createObjectNode()
                    .put("ID", "6401")
                    .put("MaHS", "HS-" + tag)
                    .put("IDCode", "2520")
                    .put("SoTien", "7800000.50"));
            Long tuitionLocal;
            try (Connection c = ds.getConnection()) {
                c.setAutoCommit(false);
                seedRunningTuitionRun(c, sourceId, epoch);
                tuitionLocal = tuitionTarget.apply(c, sourceId, tuitionItem);
                c.commit();
            }
            assertThat(tuitionLocal).isNotNull();

            sentinel = backdateSyncTimestamps(jdbc, "hoc_phi_sinh_vien_ky", tuitionLocal);
            ObjectNode sameTuitionDifferentScale = HocPhiNguonAdapter.chuanHoa(JSON.createObjectNode()
                    .put("ID", "6401")
                    .put("MaHS", "HS-" + tag)
                    .put("IDCode", "2520")
                    .put("SoTien", "7800000.5000000000"));
            try (Connection c = ds.getConnection()) {
                c.setAutoCommit(false);
                assertThat(tuitionTarget.apply(c, sourceId, sameTuitionDifferentScale)).isEqualTo(tuitionLocal);
                c.commit();
            }
            assertTimestampsEqual(jdbc, "hoc_phi_sinh_vien_ky", tuitionLocal, sentinel);

            // 1 -> 0 markAbsent updates thoi_diem_dong_bo; 0 -> 0 leaves it unchanged; 0 -> 1 updates it.
            try (Connection c = ds.getConnection()) {
                c.setAutoCommit(false);
                tuitionTarget.markAbsent(c, sourceId, 6401L);
                c.commit();
            }
            assertThat(readSyncTimestamp(jdbc, "hoc_phi_sinh_vien_ky", tuitionLocal).isAfter(sentinel)).isTrue();

            sentinel = backdateSyncTimestamps(jdbc, "hoc_phi_sinh_vien_ky", tuitionLocal);
            try (Connection c = ds.getConnection()) {
                c.setAutoCommit(false);
                tuitionTarget.markAbsent(c, sourceId, 6401L);
                c.commit();
            }
            assertTimestampsEqual(jdbc, "hoc_phi_sinh_vien_ky", tuitionLocal, sentinel);

            try (Connection c = ds.getConnection()) {
                c.setAutoCommit(false);
                tuitionTarget.apply(c, sourceId, tuitionItem);
                c.commit();
            }
            assertThat(readSyncTimestamp(jdbc, "hoc_phi_sinh_vien_ky", tuitionLocal).isAfter(sentinel)).isTrue();
        } finally {
            cleanupSyntheticSemesterCode(jdbc, "2520");
        }

        // Units use source activity as presence, including when replaying an identical change.
        var data = unit("DV-ANTI-" + tag, "Don vi A", "10", true);
        applyFull(store, sourceId, "units", epoch, 10, upsertItem(6501, null, data));
        long unitLocal = localId(jdbc, "don_vi", sourceId, "6501");

        // 1 -> 1 unchanged: keeps sentinel.
        sentinel = backdateSyncTimestamps(jdbc, "don_vi", unitLocal);
        applyFull(store, sourceId, "units", epoch, 11, upsertItem(6501, null, data));
        assertTimestampsEqual(jdbc, "don_vi", unitLocal, sentinel);

        // 1 -> 0 via reconcileMissing: updates dang_hien_dien_nguon=0 AND thoi_diem_dong_bo.
        applyFull(store, sourceId, "units", epoch, 12);
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.don_vi WHERE id = ?", Boolean.class, unitLocal))
                .isFalse();
        assertThat(readSyncTimestamp(jdbc, "don_vi", unitLocal).isAfter(sentinel)).isTrue();

        // 0 -> 0 via reconcileMissing AND explicit delete: keeps sentinel.
        sentinel = backdateSyncTimestamps(jdbc, "don_vi", unitLocal);
        applyFull(store, sourceId, "units", epoch, 13);
        applyIncremental(store, sourceId, "units", epoch, 13, 20, deleteItem(6501, 20));
        assertTimestampsEqual(jdbc, "don_vi", unitLocal, sentinel);

        // 0 -> 1 upsert returns: updates dang_hien_dien_nguon=1 AND thoi_diem_dong_bo.
        applyIncremental(store, sourceId, "units", epoch, 20, 21, upsertItem(6501, 21L, data));
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.don_vi WHERE id = ?", Boolean.class, unitLocal))
                .isTrue();
        assertThat(readSyncTimestamp(jdbc, "don_vi", unitLocal).isAfter(sentinel)).isTrue();

        // 1 -> 0 via explicit upsertPage(delete): updates dang_hien_dien_nguon=0 AND thoi_diem_dong_bo.
        sentinel = backdateSyncTimestamps(jdbc, "don_vi", unitLocal);
        applyIncremental(store, sourceId, "units", epoch, 21, 23, deleteItem(6501, 22), deleteItem(6599, 23));
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.don_vi WHERE id = ?", Boolean.class, unitLocal))
                .isFalse();
        assertThat(readSyncTimestamp(jdbc, "don_vi", unitLocal).isAfter(sentinel)).isTrue();
    }

    @Test
    void unifiedStaffExternalIdLookupInFoundationRepositoryExcludesNullAndEmptyRows() throws Exception {
        DataSource ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);

        String tag = shortId();
        String sourceCode = "DAOTAO-G4-" + tag;
        long sourceId = insertSourceSystem(jdbc, sourceCode);

        jdbc.update(
                """
                INSERT dbo.can_bo(he_thong_nguon_id, ma_cb, ho_ten, ma_dinh_danh_ben_ngoai)
                VALUES (?, ?, N'Can bo dong bo 1', N'EXT-SYNCED-1'),
                       (?, ?, N'Can bo dong bo 2', N'EXT-SYNCED-2'),
                       (?, ?, N'Can bo thieu ma', NULL),
                       (?, ?, N'Can bo rong', N'')
                """,
                sourceId, "G4-1-" + tag,
                sourceId, "G4-2-" + tag,
                sourceId, "G4-3-" + tag,
                sourceId, "G4-4-" + tag);

        var repo = new FoundationRepository(null, jdbc);
        var page = repo.profileChoices("staff", "G4-", Set.of(sourceCode), 0, 20, 0);

        assertThat(page.totalElements()).isEqualTo(2L);
        assertThat(page.items()).extracting(m -> m.get("code") + "->" + m.get("sourceId"))
                .containsExactly(
                        "G4-1-" + tag + "->EXT-SYNCED-1",
                        "G4-2-" + tag + "->EXT-SYNCED-2");
    }

    private static void assertHibernateValidateAndEntityRoundTrip(
            DataSource ds, long unitId, long staffId, long advisorId) throws Exception {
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

    static ObjectNode unit(String code, String name, String department, boolean active) {
        return emptyData("units").put("unit_code", code).put("unit_name", name)
                .put("department_code", department).put("updated_at", "2026-11-12T00:00:00.1234567Z")
                .put("is_active", active).put("unit_classification", "K");
    }

    @Test
    void deletedParentKeepsItsSourceScopedIdentityForNewLinksAndReplay() throws Exception {
        var ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE);
        String tag = shortId();
        long source = insertSourceSystem(jdbc, "DEL-" + tag);
        long other = insertSourceSystem(jdbc, "OTHER-" + tag);
        UUID epoch = UUID.randomUUID();
        var original = unit("DV-" + tag, "Old unit", null, true);
        applyFull(store, source, "units", epoch, 1, upsertItem(51001, null, original));
        applyFull(store, other, "units", epoch, 1,
                upsertItem(51001, null, unit("ALT-" + tag, "Other unit", null, true)));
        long unitId = localId(jdbc, "don_vi", source, "51001");
        applyIncremental(store, source, "units", epoch, 1, 2, deleteItem(51001, 2));

        var staff = emptyData("staff").put("staff_code", "CB-" + tag).put("unit_source_id", "51001");
        applyFull(store, source, "staff", epoch, 2, upsertItem(61001, null, staff));
        long id = localId(jdbc, "can_bo", source, "61001");
        assertThat(jdbc.queryForObject("SELECT don_vi_nguon_id FROM dbo.can_bo WHERE id=?", Long.class, id))
                .isEqualTo(unitId);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.don_vi d JOIN dbo.dong_bo_hien_dien h
                  ON h.he_thong_nguon_id=d.he_thong_nguon_id AND h.local_id=d.id
                WHERE d.id=? AND h.tai_nguyen='units' AND h.source_id=51001
                  AND d.dang_hien_dien_nguon=0 AND h.dang_hien_dien=0
                """, Integer.class, unitId)).isOne();

        var stamp = backdateSyncTimestamps(jdbc, "can_bo", id);
        applyIncremental(store, source, "staff", epoch, 2, 3, upsertItem(61001, 3L, staff));
        assertTimestampsEqual(jdbc, "can_bo", id, stamp);
        applyIncremental(store, source, "units", epoch, 2, 4, upsertItem(51001, 4L, original));
        assertThat(localId(jdbc, "don_vi", source, "51001")).isEqualTo(unitId);
        assertTimestampsEqual(jdbc, "can_bo", id, stamp);
    }

    @Test
    void inactiveUnitsKeepTheirLocalIdentityAndBothPresenceFlagsAgree() throws Exception {
        var ds = SyncTargetTestDatabase.ensureLatestSchema();
        var jdbc = new JdbcTemplate(ds);
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE);
        var src = insertSourceSystem(jdbc, "SYNC06A-" + shortId());
        var epoch = UUID.randomUUID();
        var data = unit("K-" + shortId(), "Tên ĐV", null, false).put("archive_status", "raw");
        applyFull(store, src, "units", epoch, 1, upsertItem(51001, null, data));
        long id = localId(jdbc, "don_vi", src, "51001");
        assertThat(id).isNotEqualTo(51001L);
        String flags = """
                SELECT CONVERT(int,d.dang_hien_dien_nguon)*10 + CONVERT(int,h.dang_hien_dien)
                FROM dbo.don_vi d JOIN dbo.dong_bo_hien_dien h ON d.id=h.local_id
                  AND d.he_thong_nguon_id=h.he_thong_nguon_id
                WHERE h.tai_nguyen=N'units' AND h.source_id=51001 AND d.id=?
                """;
        assertThat(jdbc.queryForObject(flags, Integer.class, id)).isZero();
        jdbc.update("UPDATE dbo.don_vi SET loai_don_vi=N'local' WHERE id=?", id);
        var stamp = backdateSyncTimestamps(jdbc, "don_vi", id);
        applyIncremental(store, src, "units", epoch, 1, 2, upsertItem(51001, 2L, data));
        assertTimestampsEqual(jdbc, "don_vi", id, stamp);
        data.put("is_active", true);
        applyIncremental(store, src, "units", epoch, 2, 3, upsertItem(51001, 3L, data));
        assertThat(jdbc.queryForObject(flags, Integer.class, id)).isEqualTo(11);
        applyIncremental(store, src, "units", epoch, 3, 4, upsertItem(51001, 4L, data.put("is_active", false)));
        assertThat(jdbc.queryForObject(flags, Integer.class, id)).isZero();
        applyFull(store, src, "units", epoch, 5, upsertItem(51001, null, data.put("is_active", true)));
        assertThat(jdbc.queryForObject(flags, Integer.class, id)).isEqualTo(11);
        applyFull(store, src, "units", epoch, 6);
        assertThat(jdbc.queryForObject(flags, Integer.class, id)).isZero();
        applyIncremental(store, src, "units", epoch, 6, 7, deleteItem(51999, 7));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.dong_bo_hien_dien WHERE he_thong_nguon_id=?",
                Integer.class, src)).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.don_vi WHERE he_thong_nguon_id=?",
                Integer.class, src)).isOne();
        assertThat(jdbc.queryForObject("SELECT CONCAT(loai_don_vi,luu_tru_nguon,is_us_nguon) FROM dbo.don_vi WHERE id=?",
                String.class, id)).isEqualTo("localrawK");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.dot_dong_bo WHERE he_thong_nguon_id=?",
                Integer.class, src)).isZero();
    }

    private static void seedRunningTuitionRun(Connection c, long sourceId, UUID epoch) throws SQLException {
        UUID owner = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT dbo.dong_bo_trang_thai(he_thong_nguon_id,tai_nguyen,the_he,chu_so_huu) VALUES(?,N'tuition-payments',1,?)")) {
            ps.setLong(1, sourceId);
            ps.setObject(2, owner);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = c.prepareStatement(
                """
                INSERT dbo.dong_bo_luot(id,he_thong_nguon_id,tai_nguyen,the_he,chu_so_huu,export_id,source_epoch,
                                        che_do,tu_version,den_version,as_of,trang_thai,anchor_json)
                VALUES(?, ?, N'tuition-payments', 1, ?, ?, ?, 'full', NULL, 10, '2026-11-12T00:00:00Z', 'RUNNING', N'{}')
                """)) {
            ps.setObject(1, runId);
            ps.setLong(2, sourceId);
            ps.setObject(3, owner);
            ps.setObject(4, UUID.randomUUID());
            ps.setObject(5, epoch);
            ps.executeUpdate();
        }
    }

    private static long insertSourceSystem(JdbcTemplate jdbc, String code) {
        return Objects.requireNonNull(jdbc.queryForObject(
                """
                SET NOCOUNT ON;
                INSERT dbo.he_thong_ngoai(ma, ten) VALUES (?, N'Synthetic SYNC-04 source');
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """,
                Long.class,
                code));
    }

    private static long insertLocalUser(JdbcTemplate jdbc, String email) {
        return Objects.requireNonNull(jdbc.queryForObject(
                """
                SET NOCOUNT ON;
                INSERT dbo.nguoi_dung(ho_ten, dia_chi_email, dang_hoat_dong, authz_version)
                VALUES (N'Synthetic User', ?, 1, 0);
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """,
                Long.class,
                email));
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
                Long.class,
                sourceId, userId, staffCode, legacyExternalId));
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
                Long.class,
                sourceId, staffCode, syncedId, legacyId));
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
                Long.class,
                sourceId, code, localActive, sourceActive));
    }

    private static void cleanupSyntheticSemesterCode(JdbcTemplate jdbc, String semesterCode) {
        jdbc.update(
                "DELETE FROM dbo.hoc_phi_sinh_vien_ky WHERE hoc_ky_id IN (SELECT id FROM dbo.hoc_ky WHERE ma = ?)",
                semesterCode);
        jdbc.update("DELETE FROM dbo.hoc_ky WHERE ma = ?", semesterCode);
    }

    private static String shortId() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
