package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.ReadUnavailable;
import pbl6.ctsv.foundation.repository.FoundationRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.DEFAULT_EPOCH;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.INSTANCE;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.JSON;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.applyFull;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.applyIncremental;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.applyIncrementalWithTarget;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.assertTimestampsEqual;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.awaitTerminalGroup;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.backdateSyncTimestamps;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.ctIncrementalPage;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.ctItem;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.ctPage;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.deleteItem;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.emptyData;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.handleCompleteIfPost;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.insertActiveSource;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.insertUser;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.localId;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.readSyncTimestamp;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.sendJson;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.shortId;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.staffData;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.testProperties;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.unitData;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.unitItem;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.upsertItem;

/** Consolidated SQL Server ITs for target mapping, local-column preservation, presence transitions, anti-redundant writes, and parent recovery. */
class SyncTargetMappingAndPresenceIT {

    private static DataSource ds;

    @BeforeAll
    static void initSchema() throws SQLException {
        ds = SyncTargetTestDatabase.ensureLatestSchema();
    }

    // ---- Core target mapping, local columns, decimal/varchar guards, and absent-parent links ----

    @Test
    void replayKeepsLocalKeyAndHashAndDeleteDoesNotRemoveHistory() throws Exception {
        var jdbc = new JdbcTemplate(ds);
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE);
        long source = insertActiveSource(jdbc, "MAP-REPLAY-" + shortId());

        var d = emptyData("ethnicities").put("code", "P02-ĐT").put("name", "");
        applyFull(store, source, "ethnicities", DEFAULT_EPOCH, 1, upsertItem(90001, null, d));
        long id = localId(jdbc, "dan_toc", source, "90001");
        String hash = jdbc.queryForObject("SELECT sha256_ban_ghi_nguon FROM dbo.dan_toc WHERE id=?", String.class, id);
        applyFull(store, source, "ethnicities", DEFAULT_EPOCH, 2, upsertItem(90001, null, d));
        assertThat(localId(jdbc, "dan_toc", source, "90001")).isEqualTo(id).isNotEqualTo(90001L);
        assertThat(jdbc.queryForObject("SELECT sha256_ban_ghi_nguon FROM dbo.dan_toc WHERE id=?", String.class, id))
                .isEqualTo(hash);
        assertThat(jdbc.queryForObject("SELECT ten FROM dbo.dan_toc WHERE id=?", String.class, id)).isEmpty();
        try (var c = ds.getConnection()) {
            new JdbcFoundationTarget("ethnicities").markAbsent(c, source, 90001);
        }
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.dan_toc WHERE id=?", String.class, id))
                .isEqualTo("0");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.dan_toc WHERE id=?", Integer.class, id)).isOne();
    }

    @Test
    void missingParentRollsBackEntirePageEvenAfterSuccessfulMapping() throws Exception {
        var jdbc = new JdbcTemplate(ds);
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE);
        long source = insertActiveSource(jdbc, "MAP-MISS-" + shortId());

        var parent = emptyData("national-majors").put("code", "NQG-" + shortId()).put("name", "Giả lập");
        applyFull(store, source, "national-majors", DEFAULT_EPOCH, 1, upsertItem(80001, null, parent));
        long parentId = localId(jdbc, "nganh_quoc_gia", source, "80001");
        applyFull(store, source, "plans", DEFAULT_EPOCH, 1);
        var good = emptyData("programs").put("code", "NTQ-" + shortId()).put("national_major_source_id", "80001");
        applyFull(store, source, "programs", DEFAULT_EPOCH, 2, upsertItem(80002, null, good));
        long programId = localId(jdbc, "chuong_trinh_dao_tao", source, "80002");
        assertThat(jdbc.queryForObject("SELECT nganh_quoc_gia_id FROM dbo.chuong_trinh_dao_tao WHERE id=?",
                Long.class, programId)).isEqualTo(parentId);
        var bad = good.deepCopy().put("code", "MISSING-" + shortId()).put("national_major_source_id", "89999");
        assertThatThrownBy(() -> applyFull(store, source, "programs", DEFAULT_EPOCH, 3,
                upsertItem(80003, null, good.deepCopy().put("code", "FIRST-" + shortId())),
                upsertItem(80004, null, bad)))
                .hasMessageContaining("FK_MAPPING_REQUIRED");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.chuong_trinh_dao_tao
                WHERE he_thong_nguon_id=? AND ma_dinh_danh_ben_ngoai IN (N'80003', N'80004')
                """, Integer.class, source)).isZero();
    }

    @Test
    void previouslyMappedParentRemainsLinkableAfterItDisappearsFromFullExport() throws Exception {
        var jdbc = new JdbcTemplate(ds);
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE);
        long source = insertActiveSource(jdbc, "MAP-ABS-" + shortId());

        var parent = emptyData("national-majors").put("code", "OLD-MAJOR-" + shortId());
        applyFull(store, source, "national-majors", DEFAULT_EPOCH, 1, upsertItem(88001, null, parent));
        long parentId = localId(jdbc, "nganh_quoc_gia", source, "88001");
        applyFull(store, source, "national-majors", DEFAULT_EPOCH, 2);
        applyFull(store, source, "plans", DEFAULT_EPOCH, 2);
        var program = emptyData("programs").put("code", "NEW-PROGRAM-" + shortId()).put("national_major_source_id", "88001");

        applyFull(store, source, "programs", DEFAULT_EPOCH, 3, upsertItem(88002, null, program));

        long programId = localId(jdbc, "chuong_trinh_dao_tao", source, "88002");
        assertThat(jdbc.queryForObject("SELECT nganh_quoc_gia_id FROM dbo.chuong_trinh_dao_tao WHERE id=?",
                Long.class, programId)).isEqualTo(parentId);
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.nganh_quoc_gia WHERE id=?",
                Boolean.class, parentId)).isFalse();
    }

    @Test
    void studentSyncNeverRewritesVerifiedProcessOrLocalContactFields() throws Exception {
        var jdbc = new JdbcTemplate(ds);
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE);
        long source = insertActiveSource(jdbc, "MAP-SV-" + shortId());

        for (String p : List.of("units", "ethnicities", "nationalities", "localities", "plans", "national-majors")) {
            applyFull(store, source, p, DEFAULT_EPOCH, 1);
        }
        var a = emptyData("programs").put("code", "PROG-A-" + source);
        var b = emptyData("programs").put("code", "PROG-B-" + source);
        applyFull(store, source, "programs", DEFAULT_EPOCH, 1, upsertItem(77001, null, a));
        applyFull(store, source, "cohorts", DEFAULT_EPOCH, 1,
                upsertItem(77003, null, emptyData("cohorts").put("code", "COHORT-" + source)));
        applyFull(store, source, "classes", DEFAULT_EPOCH, 1);
        long originalProgram = localId(jdbc, "chuong_trinh_dao_tao", source, "77001");
        var d = emptyData("students").put("student_code", "SV-" + UUID.randomUUID()).put("full_name", "SV giả lập")
                .put("program_source_id", "77001").put("cohort_source_id", "77003");
        applyFull(store, source, "students", DEFAULT_EPOCH, 1, upsertItem(70001, null, d));
        long id = localId(jdbc, "sinh_vien", source, "70001");
        jdbc.update("UPDATE dbo.sinh_vien SET ten_ngan_hang=N'LOCAL BANK' WHERE id=?", id);
        jdbc.update("""
                INSERT dbo.qua_trinh_theo_hoc(sinh_vien_id, chuong_trinh_dao_tao_id, ma_qua_trinh_hoc,
                    trang_thai_doi_chieu, can_cu_xac_minh) VALUES (?, ?, ?, N'verified', N'RETAINED')
                """, id, originalProgram, "QT-" + source);
        applyFull(store, source, "programs", DEFAULT_EPOCH, 2, upsertItem(77001, null, a), upsertItem(77002, null, b));
        applyFull(store, source, "students", DEFAULT_EPOCH, 2, upsertItem(70001, null, d.deepCopy()
                .put("education_system_code", "NEW RAW").put("program_source_id", "77002")));

        assertThat(jdbc.queryForObject("SELECT ten_ngan_hang FROM dbo.sinh_vien WHERE id=?", String.class, id))
                .isEqualTo("LOCAL BANK");
        assertThat(jdbc.queryForObject("SELECT can_cu_xac_minh FROM dbo.qua_trinh_theo_hoc WHERE sinh_vien_id=?",
                String.class, id)).isEqualTo("RETAINED");
        assertThat(jdbc.queryForObject("SELECT ma_qua_trinh_hoc FROM dbo.qua_trinh_theo_hoc WHERE sinh_vien_id=?",
                String.class, id)).isEqualTo("QT-" + source);
        assertThat(jdbc.queryForObject("SELECT trang_thai_hoc_tap_nguon FROM dbo.sinh_vien WHERE id=?",
                String.class, id)).isNull();
        long currentProgram = localId(jdbc, "chuong_trinh_dao_tao", source, "77002");
        assertThat(jdbc.queryForObject("SELECT chuong_trinh_hien_tai_id FROM dbo.sinh_vien WHERE id=?",
                Long.class, id)).isEqualTo(currentProgram);
        assertThat(jdbc.queryForObject("SELECT chuong_trinh_dao_tao_id FROM dbo.qua_trinh_theo_hoc WHERE sinh_vien_id=?",
                Long.class, id)).isEqualTo(originalProgram);
    }

    @Test
    void decimalExactnessNullAndUnresolvedReferenceRemainDistinct() throws Exception {
        var jdbc = new JdbcTemplate(ds);
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE);
        long source = insertActiveSource(jdbc, "MAP-DEC-" + shortId());

        for (String p : List.of("units", "ethnicities", "nationalities", "localities", "plans", "cohorts",
                "national-majors", "programs", "classes", "students", "rooms")) {
            applyFull(store, source, p, DEFAULT_EPOCH, 1);
        }
        var d = emptyData("academic-results")
                .put("credit_ratio", "123456789012345678.1234567890").put("study_average_10", "0.0000000000");
        applyFull(store, source, "academic-results", DEFAULT_EPOCH, 1, upsertItem(60001, null, d));
        long id = localId(jdbc, "du_lieu_hoc_vu_dong_bo", source, "60001");
        assertThat(jdbc.queryForObject("SELECT CONVERT(varchar(64), tc_ty_le) FROM dbo.du_lieu_hoc_vu_dong_bo WHERE id=?",
                String.class, id)).isEqualTo("123456789012345678.1234567890");
        assertThat(jdbc.queryForObject("SELECT hp_dang_ky FROM dbo.du_lieu_hoc_vu_dong_bo WHERE id=?",
                String.class, id)).isNull();

        var ref = emptyData("room-usage").put("room_code_reference", "NO-SUCH-ROOM");
        applyFull(store, source, "room-usage", DEFAULT_EPOCH, 1, upsertItem(60002, null, ref));
        long usage = localId(jdbc, "lich_su_dung_phong", source, "60002");
        assertThat(jdbc.queryForObject("SELECT ma_phong_tham_chieu FROM dbo.lich_su_dung_phong WHERE id=?",
                String.class, usage)).isEqualTo("NO-SUCH-ROOM");
        assertThat(jdbc.queryForObject("SELECT trang_thai_chuan_hoa FROM dbo.lich_su_dung_phong WHERE id=?",
                String.class, usage)).isNotEqualTo("normalized");
    }

    @Test
    void varcharCannotSilentlyReplaceUnsupportedCharacters() throws Exception {
        var jdbc = new JdbcTemplate(ds);
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE);
        long source = insertActiveSource(jdbc, "MAP-ENC-" + shortId());

        var d = emptyData("rooms").put("room_code", "😀");
        assertThatThrownBy(() -> applyFull(store, source, "rooms", DEFAULT_EPOCH, 1, upsertItem(50001, null, d)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.phong_hoc WHERE he_thong_nguon_id=?",
                Integer.class, source)).isZero();
    }

    @Test
    void twoCourseRolesResolveDistinctLocalParentsAndDoNotCopyOneRoleIntoTheOther() throws Exception {
        var jdbc = new JdbcTemplate(ds);
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE);
        long source = insertActiveSource(jdbc, "MAP-CRS-" + shortId());

        applyFull(store, source, "courses", DEFAULT_EPOCH, 1,
                upsertItem(88001, null, emptyData("courses").put("course_code", "A-" + shortId())),
                upsertItem(88002, null, emptyData("courses").put("course_code", "B-" + shortId())));
        var item = emptyData("curriculum-items")
                .put("course_source_id", "88001").put("replaced_course_source_id", "88002");
        applyFull(store, source, "curriculum-items", DEFAULT_EPOCH, 1, upsertItem(88003, null, item));
        long child = localId(jdbc, "khung_chuong_trinh", source, "88003");
        long course = localId(jdbc, "hoc_phan", source, "88001");
        long replaced = localId(jdbc, "hoc_phan", source, "88002");
        assertThat(course).isNotEqualTo(replaced);
        assertThat(jdbc.queryForObject("SELECT hoc_phan_id FROM dbo.khung_chuong_trinh WHERE id=?",
                Long.class, child)).isEqualTo(course);
        assertThat(jdbc.queryForObject("SELECT hoc_phan_duoc_thay_the_id FROM dbo.khung_chuong_trinh WHERE id=?",
                Long.class, child)).isEqualTo(replaced);
    }

    // ---- Staff, class-advisors, class-officers, anti-redundant timestamps, and unit presence ----

    @Test
    void staffClassAdvisorsAndClassOfficersSyncPreservesLocalColumnsAndEnforcesParents() throws Exception {
        var jdbc = new JdbcTemplate(ds);
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE);

        String tag = shortId();
        long sourceId = insertActiveSource(jdbc, "SYNC04-MAP-" + tag);
        UUID epoch = UUID.randomUUID();

        applyFull(store, sourceId, "units", epoch, 10L,
                upsertItem(1001, null, unitData("K-CNTT-" + tag, "Khoa CNTT", "10", false)),
                upsertItem(1002, null, unitData("K-DT-" + tag, "Khoa Dien tu", "20", true)));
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
                        .put("code", "CT-CNTT-" + tag).put("name", "CT CNTT")
                        .put("national_major_source_id", "2201").put("start_plan_source_id", "2001")));
        applyFull(store, sourceId, "classes", epoch, 10L,
                upsertItem(2501L, null, emptyData("classes")
                        .put("code", "22T1-" + tag).put("name", "Lop 22T1")
                        .put("program_source_id", "2401").put("management_unit_source_id", "1001")
                        .put("cohort_source_id", "2101")));

        long planLocal = localId(jdbc, "hoc_ky", sourceId, "2001");
        long classLocal = localId(jdbc, "lop_sinh_hoat", sourceId, "2501");

        ObjectNode staff1Data = emptyData("staff")
                .put("staff_code", "CB01-" + tag).put("unit_source_id", "1001")
                .put("full_name", "Nguyen Van Co Van").put("position_code", "CV1209")
                .put("email", "cv." + tag + "@dut.udn.vn").put("retirement_status", "0")
                .put("expiry_status", "0").put("unit_affiliation_code", "DV01").put("department_code", "102");
        ObjectNode staff2Data = emptyData("staff")
                .put("staff_code", "CB02-" + tag).put("unit_source_id", "1002")
                .put("full_name", "Tran Thi Chu Nhiem").put("position_code", "CV1210")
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

        long localUserId = insertUser(jdbc, "local.cb." + tag + "@dut.udn.vn");
        jdbc.update("UPDATE dbo.can_bo SET nguoi_dung_id = ? WHERE id = ?", localUserId, staff1Local);

        ObjectNode staff1Updated = staff1Data.deepCopy().put("full_name", "Nguyen Van Co Van Moi").put("unit_source_id", "1002");
        applyIncremental(store, sourceId, "staff", epoch, 10L, 11L, upsertItem(3001L, 11L, staff1Updated));
        applyIncremental(store, sourceId, "staff", epoch, 11L, 12L, deleteItem(3001L, 12L));
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.can_bo WHERE id = ?", Boolean.class, staff1Local))
                .isFalse();
        applyIncremental(store, sourceId, "staff", epoch, 12L, 13L, upsertItem(3001L, 13L, staff1Updated));

        assertThat(localId(jdbc, "can_bo", sourceId, "3001")).isEqualTo(staff1Local);
        Map<String, Object> staff1After = jdbc.queryForMap("""
                SELECT ma_cb, ho_ten, don_vi_nguon_id, don_vi_nguon_id_goc_nguon, ma_chuc_vu_nguon,
                       dang_hien_dien_nguon, nguoi_dung_id, ma_dinh_danh_ben_ngoai
                FROM dbo.can_bo WHERE id = ?
                """, staff1Local);
        assertThat(staff1After.get("ma_cb")).isEqualTo("CB01-" + tag);
        assertThat(staff1After.get("ho_ten")).isEqualTo("Nguyen Van Co Van Moi");
        assertThat(((Number) staff1After.get("don_vi_nguon_id")).longValue()).isEqualTo(unit2Local);
        assertThat(staff1After.get("don_vi_nguon_id_goc_nguon")).isEqualTo("1002");
        assertThat(staff1After.get("ma_chuc_vu_nguon")).isEqualTo("CV1209");
        assertThat(staff1After.get("dang_hien_dien_nguon")).isEqualTo(Boolean.TRUE);
        assertThat(((Number) staff1After.get("nguoi_dung_id")).longValue()).isEqualTo(localUserId);
        assertThat(staff1After.get("ma_dinh_danh_ben_ngoai")).isEqualTo("3001");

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

        ObjectNode advisor1 = emptyData("class-advisors")
                .put("class_source_id", "2501").put("plan_source_id", "2001").put("staff_source_id", "3001")
                .put("assigned_at", "2026-09-01T07:00:00Z").put("assigned_by_source", "phongdaotao")
                .put("homeroom_staff_source_id", "3002");
        ObjectNode advisor2NullGvcn = emptyData("class-advisors")
                .put("class_source_id", "2501").put("plan_source_id", "2001").put("staff_source_id", "3001")
                .put("assigned_at", "2026-09-02T07:00:00Z");
        applyFull(store, sourceId, "class-advisors", epoch, 13L,
                upsertItem(4001L, null, advisor1),
                upsertItem(4002L, null, advisor2NullGvcn));

        long adv1Local = localId(jdbc, "phan_cong_co_van_lop", sourceId, "4001");
        long adv2Local = localId(jdbc, "phan_cong_co_van_lop", sourceId, "4002");

        applyIncremental(store, sourceId, "class-advisors", epoch, 13L, 14L,
                upsertItem(4001L, 14L, advisor1.deepCopy().put("assigned_by_source", "daotao-v2")));
        Map<String, Object> adv1After = jdbc.queryForMap("""
                SELECT lop_id, hoc_ky_id, can_bo_id, can_bo_id_goc_nguon, can_bo_chu_nhiem_id,
                       can_bo_chu_nhiem_id_goc_nguon, ngay_gan_nguon, nguoi_gan_nguon, dang_hien_dien_nguon
                FROM dbo.phan_cong_co_van_lop WHERE id = ?
                """, adv1Local);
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

        ObjectNode badAdvisor = advisor1.deepCopy().put("homeroom_staff_source_id", "999999");
        assertThatThrownBy(() -> applyIncremental(store, sourceId, "class-advisors", epoch, 14L, 15L,
                upsertItem(4003L, 15L, advisor2NullGvcn),
                upsertItem(4004L, 15L, badAdvisor)))
                .hasMessageContaining("FK_MAPPING_REQUIRED");
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.phan_cong_co_van_lop WHERE he_thong_nguon_id = ? AND ma_dinh_danh_ben_ngoai IN (N'4003', N'4004')",
                Integer.class, sourceId)).isZero();

        ObjectNode sv1 = emptyData("students")
                .put("student_code", "102220001-" + tag).put("full_name", "Lop Truong")
                .put("current_class_source_id", "2501").put("management_unit_source_id", "1001")
                .put("cohort_source_id", "2101").put("program_source_id", "2401");
        ObjectNode sv2 = emptyData("students")
                .put("student_code", "102220002-" + tag).put("full_name", "Sinh Vien Thuong")
                .put("current_class_source_id", "2501");
        applyFull(store, sourceId, "students", epoch, 13L, upsertItem(5001L, null, sv1), upsertItem(5002L, null, sv2));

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
        var jdbc = new JdbcTemplate(ds);
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE);

        String tag = shortId();
        long sourceId = insertActiveSource(jdbc, "SYNC04-ANTI-" + tag);
        UUID epoch = UUID.randomUUID();

        // A. CT-26 ethnicities: 1->1, mapping version bump, CI_AS case change, 1->0, 0->0, 0->1.
        ObjectNode eth = emptyData("ethnicities").put("code", "DT-" + tag).put("name", "kinh");
        applyFull(store, sourceId, "ethnicities", epoch, 10L, upsertItem(6001L, null, eth));
        long ethLocal = localId(jdbc, "dan_toc", sourceId, "6001");
        OffsetDateTime sentinel = backdateSyncTimestamps(jdbc, "dan_toc", ethLocal);

        applyIncremental(store, sourceId, "ethnicities", epoch, 10L, 11L, upsertItem(6001L, 11L, eth));
        assertTimestampsEqual(jdbc, "dan_toc", ethLocal, sentinel);

        applyIncrementalWithTarget(store, sourceId,
                new JdbcFoundationTarget(FoundationResourceCatalog.resource("ethnicities"), "ct26-0.2.0"),
                epoch, 11L, 12L, upsertItem(6001L, 12L, eth));
        assertTimestampsEqual(jdbc, "dan_toc", ethLocal, sentinel);
        assertThat(jdbc.queryForObject("SELECT phien_ban_anh_xa FROM dbo.dan_toc WHERE id = ?", String.class, ethLocal))
                .isEqualTo("ct26-0.1.0");

        ObjectNode ethCapitalized = eth.deepCopy().put("name", "Kinh");
        applyIncrementalWithTarget(store, sourceId,
                new JdbcFoundationTarget(FoundationResourceCatalog.resource("ethnicities"), "ct26-0.2.0"),
                epoch, 12L, 13L, upsertItem(6001L, 13L, ethCapitalized));
        assertThat(readSyncTimestamp(jdbc, "dan_toc", ethLocal).isAfter(sentinel)).isTrue();
        assertThat(jdbc.queryForObject("SELECT ten FROM dbo.dan_toc WHERE id = ?", String.class, ethLocal)).isEqualTo("Kinh");
        assertThat(jdbc.queryForObject("SELECT phien_ban_anh_xa FROM dbo.dan_toc WHERE id = ?", String.class, ethLocal))
                .isEqualTo("ct26-0.2.0");

        sentinel = backdateSyncTimestamps(jdbc, "dan_toc", ethLocal);
        applyIncremental(store, sourceId, "ethnicities", epoch, 13L, 14L, deleteItem(6001L, 14L));
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.dan_toc WHERE id = ?", Boolean.class, ethLocal))
                .isFalse();
        assertThat(readSyncTimestamp(jdbc, "dan_toc", ethLocal).isAfter(sentinel)).isTrue();

        sentinel = backdateSyncTimestamps(jdbc, "dan_toc", ethLocal);
        applyIncremental(store, sourceId, "ethnicities", epoch, 14L, 15L, deleteItem(6001L, 15L));
        assertTimestampsEqual(jdbc, "dan_toc", ethLocal, sentinel);

        applyIncremental(store, sourceId, "ethnicities", epoch, 15L, 16L, upsertItem(6001L, 16L, ethCapitalized));
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.dan_toc WHERE id = ?", Boolean.class, ethLocal))
                .isTrue();
        assertThat(readSyncTimestamp(jdbc, "dan_toc", ethLocal).isAfter(sentinel)).isTrue();

        // B. Decimal scale equivalence, raw text change, NULL vs 0, and strict scale > 10 rejection.
        for (String parent : List.of(
                "units", "nationalities", "localities", "plans", "cohorts",
                "national-majors", "programs", "classes", "students")) {
            jdbc.update("""
                    INSERT dbo.dong_bo_trang_thai(he_thong_nguon_id, tai_nguyen, source_epoch, ct_version, dang_ghi_do, thoi_diem_thanh_cong_cuoi)
                    VALUES (?, ?, ?, 10, 0, SYSUTCDATETIME())
                    """, sourceId, parent, epoch);
        }
        ObjectNode ac = emptyData("academic-results").put("credit_ratio", "1.5").put("study_average_10", "0");
        applyFull(store, sourceId, "academic-results", epoch, 10L, upsertItem(6101L, null, ac));
        long acLocal = localId(jdbc, "du_lieu_hoc_vu_dong_bo", sourceId, "6101");
        sentinel = backdateSyncTimestamps(jdbc, "du_lieu_hoc_vu_dong_bo", acLocal);

        applyIncremental(store, sourceId, "academic-results", epoch, 10L, 11L,
                upsertItem(6101L, 11L, emptyData("academic-results").put("credit_ratio", "1.5").put("study_average_10", "0")));
        assertTimestampsEqual(jdbc, "du_lieu_hoc_vu_dong_bo", acLocal, sentinel);

        applyIncremental(store, sourceId, "academic-results", epoch, 11L, 12L,
                upsertItem(6101L, 12L, emptyData("academic-results").put("credit_ratio", "1.5000000000").put("study_average_10", "0")));
        assertThat(readSyncTimestamp(jdbc, "du_lieu_hoc_vu_dong_bo", acLocal).isAfter(sentinel)).isTrue();
        assertThat(jdbc.queryForObject(
                "SELECT tc_ty_le_goc_nguon FROM dbo.du_lieu_hoc_vu_dong_bo WHERE id = ?", String.class, acLocal))
                .isEqualTo("1.5000000000");

        sentinel = backdateSyncTimestamps(jdbc, "du_lieu_hoc_vu_dong_bo", acLocal);
        applyIncremental(store, sourceId, "academic-results", epoch, 12L, 13L,
                upsertItem(6101L, 13L, emptyData("academic-results").put("credit_ratio", "1.5000000000").putNull("study_average_10")));
        assertThat(readSyncTimestamp(jdbc, "du_lieu_hoc_vu_dong_bo", acLocal).isAfter(sentinel)).isTrue();
        assertThat(jdbc.queryForObject(
                "SELECT diem_tb_hoc_tap_he_10 FROM dbo.du_lieu_hoc_vu_dong_bo WHERE id = ?", BigDecimal.class, acLocal))
                .isNull();

        ObjectNode overScaleItem = upsertItem(6101L, 14L, emptyData("academic-results").put("credit_ratio", "1.12345678901"));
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

        // C. sinh_vien stability for MGHP observedAt & metadata digest.
        ObjectNode studentWithDob = emptyData("students")
                .put("student_code", "SV-HP-" + tag).put("student_record_code", "HS-" + tag).put("birth_date", "2004-05-15");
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

        applyIncremental(store, sourceId, "students", epoch, 11L, 12L,
                upsertItem(6301L, 12L, studentWithDob.deepCopy().put("birth_date", "2004-05-16")));
        assertThat(readSyncTimestamp(jdbc, "sinh_vien", studentLocal).isAfter(sentinel)).isTrue();
        assertThat(jdbc.queryForObject("SELECT ngay_sinh FROM dbo.sinh_vien WHERE id = ?", LocalDate.class, studentLocal))
                .isEqualTo(LocalDate.of(2004, 5, 16));

        // D. HocPhiNguonAdapter.dichDongBo() transitions.
        cleanupSyntheticSemesterCode(jdbc, "2520");
        try {
            applyFull(store, sourceId, "plans", epoch, 10L,
                    upsertItem(6201L, null, emptyData("plans").put("code", "2520").put("name", "HK2")));

            SyncTarget tuitionTarget = HocPhiNguonAdapter.dichDongBo();
            ObjectNode tuitionItem = HocPhiNguonAdapter.chuanHoa(JSON.createObjectNode()
                    .put("ID", "6401").put("MaHS", "HS-" + tag).put("IDCode", "2520").put("SoTien", "7800000.50"));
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
                    .put("ID", "6401").put("MaHS", "HS-" + tag).put("IDCode", "2520").put("SoTien", "7800000.5000000000"));
            try (Connection c = ds.getConnection()) {
                c.setAutoCommit(false);
                assertThat(tuitionTarget.apply(c, sourceId, sameTuitionDifferentScale)).isEqualTo(tuitionLocal);
                c.commit();
            }
            assertTimestampsEqual(jdbc, "hoc_phi_sinh_vien_ky", tuitionLocal, sentinel);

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

        // E. Units transitions: 1->1, 1->0 full reconcile, 0->0, 0->1, 1->0 explicit delete.
        var data = unitData("DV-ANTI-" + tag, "Don vi A", "10", true);
        applyFull(store, sourceId, "units", epoch, 10, upsertItem(6501, null, data));
        long unitLocal = localId(jdbc, "don_vi", sourceId, "6501");

        sentinel = backdateSyncTimestamps(jdbc, "don_vi", unitLocal);
        applyFull(store, sourceId, "units", epoch, 11, upsertItem(6501, null, data));
        assertTimestampsEqual(jdbc, "don_vi", unitLocal, sentinel);

        applyFull(store, sourceId, "units", epoch, 12);
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.don_vi WHERE id = ?", Boolean.class, unitLocal))
                .isFalse();
        assertThat(readSyncTimestamp(jdbc, "don_vi", unitLocal).isAfter(sentinel)).isTrue();

        sentinel = backdateSyncTimestamps(jdbc, "don_vi", unitLocal);
        applyFull(store, sourceId, "units", epoch, 13);
        applyIncremental(store, sourceId, "units", epoch, 13, 20, deleteItem(6501, 20));
        assertTimestampsEqual(jdbc, "don_vi", unitLocal, sentinel);

        applyIncremental(store, sourceId, "units", epoch, 20, 21, upsertItem(6501, 21L, data));
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.don_vi WHERE id = ?", Boolean.class, unitLocal))
                .isTrue();
        assertThat(readSyncTimestamp(jdbc, "don_vi", unitLocal).isAfter(sentinel)).isTrue();

        sentinel = backdateSyncTimestamps(jdbc, "don_vi", unitLocal);
        applyIncremental(store, sourceId, "units", epoch, 21, 23, deleteItem(6501, 22), deleteItem(6599, 23));
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.don_vi WHERE id = ?", Boolean.class, unitLocal))
                .isFalse();
        assertThat(readSyncTimestamp(jdbc, "don_vi", unitLocal).isAfter(sentinel)).isTrue();
    }

    @Test
    void unifiedStaffExternalIdLookupInFoundationRepositoryExcludesNullAndEmptyRows() throws Exception {
        var jdbc = new JdbcTemplate(ds);

        String tag = shortId();
        String sourceCode = "DAOTAO-G4-" + tag;
        long sourceId = insertActiveSource(jdbc, sourceCode);

        jdbc.update("""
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
                .containsExactly("G4-1-" + tag + "->EXT-SYNCED-1", "G4-2-" + tag + "->EXT-SYNCED-2");
    }

    @Test
    void deletedParentKeepsItsSourceScopedIdentityForNewLinksAndReplay() throws Exception {
        var jdbc = new JdbcTemplate(ds);
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE);
        String tag = shortId();
        long source = insertActiveSource(jdbc, "DEL-" + tag);
        long other = insertActiveSource(jdbc, "OTHER-" + tag);
        UUID epoch = UUID.randomUUID();
        var original = unitData("DV-" + tag, "Old unit", null, true);
        applyFull(store, source, "units", epoch, 1, upsertItem(51001, null, original));
        applyFull(store, other, "units", epoch, 1,
                upsertItem(51001, null, unitData("ALT-" + tag, "Other unit", null, true)));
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
        var jdbc = new JdbcTemplate(ds);
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE);
        var src = insertActiveSource(jdbc, "SYNC06A-" + shortId());
        var epoch = UUID.randomUUID();
        var data = unitData("K-" + shortId(), "Tên ĐV", null, false).put("archive_status", "raw");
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

    // ---- Class-officer staged key swap, page isolation, and snapshot-lag recovery ----

    @Test
    void classOfficerFullReplacementAndPagedKeyExchangePreserveIdentityAndRollbackConflicts() throws Exception {
        var jdbc = new JdbcTemplate(ds);
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE);
        var fixture = SyncReadFixture.create(jdbc, Set.of("classes", "plans", "students"));
        long sourceId = fixture.sourceId();
        UUID epoch = fixture.epoch();
        jdbc.update("INSERT dbo.hoc_ky(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,ma) VALUES (?,N'2001',?)",
                sourceId, "TERM-" + sourceId);
        jdbc.update("INSERT dbo.lop_sinh_hoat(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,ma) VALUES (?,N'2501',?)",
                sourceId, "CLASS-" + sourceId);
        jdbc.update("""
                INSERT dbo.sinh_vien(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,mssv)
                VALUES (?,N'5001',?), (?,N'5002',?)
                """, sourceId, "A-" + sourceId, sourceId, "B-" + sourceId);
        long sv1Local = localId(jdbc, "sinh_vien", sourceId, "5001");
        long sv2Local = localId(jdbc, "sinh_vien", sourceId, "5002");
        var officer = emptyData("class-officers")
                .put("class_source_id", "2501").put("plan_source_id", "2001")
                .put("student_source_id", "5001").put("position_code", "LT");
        var replacement = officer.deepCopy().put("student_source_id", "5002");
        applyFull(store, sourceId, "class-officers", epoch, 15L, upsertItem(5101L, null, replacement));
        long officerLocal = localId(jdbc, "phan_cong_lop", sourceId, "5101");

        applyFull(store, sourceId, "class-officers", epoch, 16L,
                upsertItem(5102L, null, replacement), upsertItem(5103L, null, officer));
        assertThat(jdbc.queryForObject("""
                SELECT dang_hien_dien FROM dbo.dong_bo_hien_dien
                WHERE he_thong_nguon_id=? AND tai_nguyen='class-officers' AND source_id=5101
                """, Boolean.class, sourceId)).isFalse();
        long second = localId(jdbc, "phan_cong_lop", sourceId, "5102");
        long third = localId(jdbc, "phan_cong_lop", sourceId, "5103");
        assertOfficerKeyExchangeAcrossPages(store, jdbc, sourceId, epoch, second, third, officer, replacement);
        assertThat(jdbc.queryForObject("SELECT sinh_vien_id FROM dbo.phan_cong_lop WHERE id=?", Long.class, second))
                .isEqualTo(sv1Local);
        assertThat(jdbc.queryForObject("SELECT sinh_vien_id FROM dbo.phan_cong_lop WHERE id=?", Long.class, third))
                .isEqualTo(sv2Local);
        var unchanged = backdateSyncTimestamps(jdbc, "phan_cong_lop", third);
        applyIncremental(store, sourceId, "class-officers", epoch, 17L, 18L,
                deleteItem(5102L, 18L), upsertItem(5103L, 18L, replacement));
        assertTimestampsEqual(jdbc, "phan_cong_lop", third, unchanged);
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.phan_cong_lop WHERE id=?", Boolean.class, second))
                .isFalse();
        assertThat(jdbc.queryForObject("SELECT dang_hien_dien_nguon FROM dbo.phan_cong_lop WHERE id=?", Boolean.class, officerLocal))
                .isFalse();
    }

    @ParameterizedTest(name = "While {0} applies a page the other transaction must wait")
    @ValueSource(strings = {"programs", "national-majors"})
    void parentAndChildCannotCrossInsideAPage(String first) throws Exception {
        var fixture = SyncReadFixture.create(new JdbcTemplate(ds), Set.of("plans"));
        long source = fixture.sourceId();
        var epoch = fixture.epoch();
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 5000);
        applyFull(store, source, "national-majors", epoch, 10L,
                upsertItem(101, null, emptyData("national-majors").put("code", "QG-" + source)));

        var parentPage = JSON.readTree(ctIncrementalPage(epoch, 10, 11, null));
        var childPage = JSON.readTree(ctPage(epoch, 11, null,
                upsertItem(201, null, emptyData("programs").put("code", "CT-" + source)
                        .put("national_major_source_id", "101"))));
        boolean childFirst = first.equals("programs");
        var second = childFirst ? "national-majors" : "programs";
        var firstPage = childFirst ? childPage : parentPage;
        var secondPage = childFirst ? parentPage : childPage;
        var secondTarget = new JdbcFoundationTarget(second);
        try (var owner = store.acquire(source, first);
             var contender = store.acquire(source, second)) {
            var firstRun = store.beginRun(owner, firstPage);
            var secondRun = store.beginRun(contender, secondPage);
            var previous = store.checkpoint(contender);
            var sqlError = new AtomicInteger();
            try (var cmd = contender.connection.createStatement()) {
                cmd.execute("SET LOCK_TIMEOUT 500");
            }
            var overlapping = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 5000) {
                @Override
                protected void fault(String point, Connection connection) throws Exception {
                    if (!"page.afterApply".equals(point)) {
                        return;
                    }
                    try {
                        store.page(contender, secondRun, 1, null, secondPage, secondTarget);
                    } catch (SQLException conflict) {
                        if (conflict.getErrorCode() != 1222) {
                            throw conflict;
                        }
                        sqlError.set(conflict.getErrorCode());
                    }
                }
            };
            assertThat(overlapping.page(owner, firstRun, 1, null, firstPage, new JdbcFoundationTarget(first))
                    .complete()).isTrue();
            assertThat(sqlError.get()).as("SQL Server lock timeout inside the first page").isEqualTo(1222);
            assertThat(store.checkpoint(contender)).isEqualTo(previous);
            assertThat(store.page(contender, secondRun, 1, null, secondPage, secondTarget).complete()).isTrue();
            var expected = new DurableSyncStore.Checkpoint(epoch, 11);
            assertThat(store.checkpoint(owner)).isEqualTo(expected);
            assertThat(store.checkpoint(contender)).isEqualTo(expected);
        }
    }

    @Test
    void cleanButOlderUnitSnapshotNeedsCustomRefreshBeforeStaffRetry() throws Exception {
        var jdbc = new JdbcTemplate(ds);
        String tag = shortId();
        String code = "LAG-" + tag;
        long source = insertActiveSource(jdbc, code);
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE);
        UUID epoch = UUID.randomUUID();
        applyFull(store, source, "units", epoch, 9, unitItem("1001", "A-" + tag, "Unit A"));
        for (String resource : List.of("plans", "national-majors", "cohorts", "programs", "classes")) {
            applyFull(store, source, resource, epoch, 9);
        }

        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/dao-tao/don-vi", ex -> {
            if (handleCompleteIfPost(ex)) return;
            if (ex.getRequestURI().getQuery().contains("since_version=9")) {
                sendJson(ex, 200, ctIncrementalPage(epoch, 9, 10, null));
            } else {
                var newUnit = unitItem("1002", "B-" + tag, "Unit B").put("change_version", "11");
                sendJson(ex, 200, ctIncrementalPage(epoch, 10, 11, null, newUnit));
            }
        });
        var export = new AtomicReference<UUID>();
        server.createContext("/api/dao-tao/can-bo", ex -> {
            if (handleCompleteIfPost(ex)) return;
            String query = ex.getRequestURI().getQuery();
            if (query != null && query.contains("cursor=c2")) {
                sendJson(ex, 200, ctPage(epoch, export.get(), 11, null,
                        ctItem("4002", staffData("B-" + tag, "1002", "Staff B"))));
            } else {
                export.set(UUID.randomUUID());
                sendJson(ex, 200, ctPage(epoch, export.get(), 11, "c2",
                        ctItem("4001", staffData("A-" + tag, "1001", "Staff A"))));
            }
        });
        server.createContext("/api/dao-tao/co-van-lop", ex -> sendJson(ex, 200, ctPage(epoch, 11, null)));
        server.start();
        var timeout = Duration.ofSeconds(20);
        var scope = List.of("units", "staff", "class-advisors");
        try (var worker = new SyncGroupOrchestrator(ds, new DataSourceTransactionManager(ds),
                SyncDedicatedDataSource.wrapExternal(ds), testProperties(server, code, 5000),
                new SyncReconciler(), new SyncReadinessInspector())) {
            var initial = worker.dispatch(new SyncGroupOrchestrator.DispatchCommand(
                    source, SyncResourceRegistry.Scope.CUSTOM, scope, "Snapshot lag", null, null, null));
            var failed = awaitTerminalGroup(worker, initial.groupId(), timeout);
            assertThat(failed.status()).isEqualTo("PARTIAL");
            assertThat(failed.items()).extracting(SyncGroupOrchestrator.GroupItemView::status)
                    .containsExactly("SUCCESS", "FAILED", "SKIPPED");
            assertThat(failed.items().get(1).errorCode()).isEqualTo("PARENT_MISSING");
            assertThat(failed.items().get(1).runId()).isNotNull();
            assertThat(failed.items().get(2).errorCode()).isEqualTo("PARENT_FAILED");
            assertThat(failed.items().get(2).runId()).isNull();
            assertThatThrownBy(() -> SyncConcurrencyProtocolIT.read(jdbc, source, Set.copyOf(scope)))
                    .isInstanceOf(ReadUnavailable.class)
                    .extracting("errorCode").isEqualTo("SYNC_DATA_INCONSISTENT");

            var refresh = worker.dispatch(new SyncGroupOrchestrator.DispatchCommand(source,
                    SyncResourceRegistry.Scope.CUSTOM, List.of("units"), "Refresh units", null, null, null));
            assertThat(awaitTerminalGroup(worker, refresh.groupId(), timeout).status()).isEqualTo("SUCCESS");
            var retry = worker.retryGroup(new SyncGroupOrchestrator.RetryCommand(
                    source, failed.groupId(), "Retry after refresh", null, null, null));
            var recovered = awaitTerminalGroup(worker, retry.groupId(), timeout);
            assertThat(recovered.parentGroupId()).isEqualTo(failed.groupId());
            assertThat(recovered.items()).extracting(SyncGroupOrchestrator.GroupItemView::resource)
                    .containsExactly("staff", "class-advisors");
            assertThat(recovered.status()).isEqualTo("SUCCESS");
            assertThat(SyncConcurrencyProtocolIT.read(jdbc, source, Set.copyOf(scope)).sourceEpoch()).isEqualTo(epoch);
            assertThat(jdbc.queryForObject("""
                    SELECT don_vi_nguon_id FROM dbo.can_bo
                    WHERE he_thong_nguon_id=? AND ma_dinh_danh_ben_ngoai=N'4002'
                    """, Long.class, source)).isEqualTo(localId(jdbc, "don_vi", source, "1002"));
        } finally {
            server.stop(0);
        }
    }

    // ---- Helpers ----

    private static void assertOfficerKeyExchangeAcrossPages(
            DurableSyncStore store, JdbcTemplate jdbc, long source, UUID epoch, long second, long third,
            ObjectNode officer, ObjectNode replacement) throws Exception {
        var target = new JdbcFoundationTarget("class-officers");
        ObjectNode first = JSON.createObjectNode().put("mode", "incremental")
                .put("source_epoch", epoch.toString()).put("export_id", UUID.randomUUID().toString())
                .put("from_version", "16").put("to_version", "17")
                .put("as_of", "2026-11-12T00:00:00Z").put("next_cursor", "p2");
        first.putArray("items").add(upsertItem(5102L, 17L, officer));
        var last = first.deepCopy().putNull("next_cursor");
        last.putArray("items").add(upsertItem(5103L, 17L, replacement));
        var invalid = last.deepCopy();
        invalid.putArray("items").add(upsertItem(5103L, 17L, officer));
        var beforeSecond = readSyncTimestamp(jdbc, "phan_cong_lop", second);
        var beforeThird = readSyncTimestamp(jdbc, "phan_cong_lop", third);
        try (var lease = store.acquire(source, target.resource())) {
            var run = store.beginRun(lease, first);
            assertThat(store.page(lease, run, 1, null, first, target).complete()).isFalse();
            assertThat(store.state(lease).dirty()).isTrue();
            assertThat(readSyncTimestamp(jdbc, "phan_cong_lop", second)).isEqualTo(beforeSecond);
            assertThatThrownBy(() -> store.page(lease, run, 2, "p2", invalid, target))
                    .isInstanceOfSatisfying(SQLException.class, ex -> {
                        assertThat(ex.getCause()).isInstanceOf(com.microsoft.sqlserver.jdbc.SQLServerException.class);
                        assertThat(ex.getErrorCode()).isIn(2601, 2627);
                        assertThat(SyncErrors.classify(ex).code()).isEqualTo("NORMALIZATION_FAILED");
                    });
            assertThat(readSyncTimestamp(jdbc, "phan_cong_lop", second)).isEqualTo(beforeSecond);
            assertThat(readSyncTimestamp(jdbc, "phan_cong_lop", third)).isEqualTo(beforeThird);
            assertThat(store.checkpoint(lease).version()).isEqualTo(16L);
            assertThat(store.page(lease, run, 2, "p2", last, target).complete()).isTrue();
            assertThat(store.state(lease).dirty()).isFalse();
            assertThat(store.checkpoint(lease).version()).isEqualTo(17L);
        }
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
        try (PreparedStatement ps = c.prepareStatement("""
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

    private static void cleanupSyntheticSemesterCode(JdbcTemplate jdbc, String semesterCode) {
        jdbc.update(
                "DELETE FROM dbo.hoc_phi_sinh_vien_ky WHERE hoc_ky_id IN (SELECT id FROM dbo.hoc_ky WHERE ma = ?)",
                semesterCode);
        jdbc.update("DELETE FROM dbo.hoc_ky WHERE ma = ?", semesterCode);
    }
}
