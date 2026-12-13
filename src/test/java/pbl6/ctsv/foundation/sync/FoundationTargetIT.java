package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static pbl6.ctsv.foundation.sync.SyncTargetTestSupport.applyFull;
import static pbl6.ctsv.foundation.sync.SyncTargetTestSupport.emptyData;
import static pbl6.ctsv.foundation.sync.SyncTargetTestSupport.localId;
import static pbl6.ctsv.foundation.sync.SyncTargetTestSupport.upsertItem;

/** Literal synthetic input; production target, SQL constraints and durable transactions are real. */
class FoundationTargetIT {
    private static JdbcTemplate jdbc;

    @BeforeAll
    static void prepare() throws Exception {
        P02Database.migrate();
        DurableStoreIT.ds = P02Database.source();
        jdbc = new JdbcTemplate(DurableStoreIT.ds);
    }

    private static void apply(long source, String resource, long version, JsonNode... changes) throws Exception {
        applyFull(DurableStoreIT.store(), source, resource, DurableStoreIT.EPOCH, version, changes);
    }

    private static String value(String sql, long id) {
        return jdbc.queryForObject(sql, String.class, id);
    }

    @Test
    void replayKeepsLocalKeyAndHashAndDeleteDoesNotRemoveHistory() throws Exception {
        long source = DurableStoreIT.source();
        var d = emptyData("ethnicities").put("code", "P02-ĐT").put("name", "");
        apply(source, "ethnicities", 1, upsertItem(90001, null, d));
        long id = localId(jdbc, "dan_toc", source, "90001");
        String hash = value("SELECT sha256_ban_ghi_nguon FROM dbo.dan_toc WHERE id=?", id);
        apply(source, "ethnicities", 2, upsertItem(90001, null, d));
        assertThat(localId(jdbc, "dan_toc", source, "90001")).isEqualTo(id).isNotEqualTo(90001);
        assertThat(value("SELECT sha256_ban_ghi_nguon FROM dbo.dan_toc WHERE id=?", id)).isEqualTo(hash);
        assertThat(value("SELECT ten FROM dbo.dan_toc WHERE id=?", id)).isEmpty();
        try (var c = P02Database.open()) {
            new JdbcFoundationTarget("ethnicities").markAbsent(c, source, 90001);
        }
        assertThat(value("SELECT dang_hien_dien_nguon FROM dbo.dan_toc WHERE id=?", id)).isEqualTo("0");
        assertThat(value("SELECT COUNT(*) FROM dbo.dan_toc WHERE id=?", id)).isEqualTo("1");
    }

    @Test
    void missingParentRollsBackEntirePageEvenAfterSuccessfulMapping() throws Exception {
        long source = DurableStoreIT.source();
        var parent = emptyData("national-majors").put("code", "NQG").put("name", "Giả lập");
        apply(source, "national-majors", 1, upsertItem(80001, null, parent));
        long parentId = localId(jdbc, "nganh_quoc_gia", source, "80001");
        apply(source, "plans", 1);
        var good = emptyData("programs").put("code", "NTQ").put("national_major_source_id", "80001");
        apply(source, "programs", 2, upsertItem(80002, null, good));
        long programId = localId(jdbc, "chuong_trinh_dao_tao", source, "80002");
        assertThat(value("SELECT nganh_quoc_gia_id FROM dbo.chuong_trinh_dao_tao WHERE id=?", programId))
                .isEqualTo(Long.toString(parentId));
        var bad = good.deepCopy().put("code", "MISSING").put("national_major_source_id", "89999");
        assertThatThrownBy(() -> apply(source, "programs", 3,
                upsertItem(80003, null, good.deepCopy().put("code", "FIRST")), upsertItem(80004, null, bad)))
                .hasMessageContaining("FK_MAPPING_REQUIRED");
        assertThat(value("""
                SELECT COUNT(*) FROM dbo.chuong_trinh_dao_tao
                WHERE he_thong_nguon_id=? AND ma_dinh_danh_ben_ngoai IN (N'80003', N'80004')
                """, source)).isEqualTo("0");
    }

    @Test
    void previouslyMappedParentRemainsLinkableAfterItDisappearsFromFullExport() throws Exception {
        long source = DurableStoreIT.source();
        var parent = emptyData("national-majors").put("code", "OLD-MAJOR");
        apply(source, "national-majors", 1, upsertItem(88001, null, parent));
        long parentId = localId(jdbc, "nganh_quoc_gia", source, "88001");
        apply(source, "national-majors", 2);
        apply(source, "plans", 2);
        var program = emptyData("programs").put("code", "NEW-PROGRAM").put("national_major_source_id", "88001");

        apply(source, "programs", 3, upsertItem(88002, null, program));

        long programId = localId(jdbc, "chuong_trinh_dao_tao", source, "88002");
        assertThat(value("SELECT nganh_quoc_gia_id FROM dbo.chuong_trinh_dao_tao WHERE id=?", programId))
                .isEqualTo(Long.toString(parentId));
        assertThat(value("SELECT dang_hien_dien_nguon FROM dbo.nganh_quoc_gia WHERE id=?", parentId))
                .isEqualTo("0");
    }

    @Test
    void studentSyncNeverRewritesVerifiedProcessOrLocalContactFields() throws Exception {
        long source = DurableStoreIT.source();
        for (String p : List.of("units", "ethnicities", "nationalities", "localities", "plans", "national-majors")) {
            apply(source, p, 1);
        }
        var a = emptyData("programs").put("code", "PROG-A-"+source);
        var b = emptyData("programs").put("code", "PROG-B-"+source);
        apply(source, "programs", 1, upsertItem(77001, null, a));
        apply(source, "cohorts", 1, upsertItem(77003, null, emptyData("cohorts").put("code", "COHORT-"+source)));
        apply(source, "classes", 1);
        long originalProgram = localId(jdbc, "chuong_trinh_dao_tao", source, "77001");
        var d = emptyData("students").put("student_code", "SV-" + UUID.randomUUID()).put("full_name", "SV giả lập")
                .put("program_source_id", "77001").put("cohort_source_id", "77003");
        apply(source, "students", 1, upsertItem(70001, null, d));
        long id = localId(jdbc, "sinh_vien", source, "70001");
        jdbc.update("UPDATE dbo.sinh_vien SET ten_ngan_hang=N'LOCAL BANK' WHERE id=?", id);
        jdbc.update("""
                INSERT dbo.qua_trinh_theo_hoc(sinh_vien_id, chuong_trinh_dao_tao_id, ma_qua_trinh_hoc,
                    trang_thai_doi_chieu, can_cu_xac_minh) VALUES (?, ?, ?, N'verified', N'RETAINED')
                """, id, originalProgram, "QT-" + source);
        apply(source, "programs", 2, upsertItem(77001, null, a), upsertItem(77002, null, b));
        apply(source, "students", 2, upsertItem(70001, null, d.deepCopy()
                .put("education_system_code", "NEW RAW").put("program_source_id", "77002")));
        assertThat(value("SELECT ten_ngan_hang FROM dbo.sinh_vien WHERE id=?", id)).isEqualTo("LOCAL BANK");
        assertThat(value("SELECT can_cu_xac_minh FROM dbo.qua_trinh_theo_hoc WHERE sinh_vien_id=?", id)).isEqualTo("RETAINED");
        assertThat(value("SELECT ma_qua_trinh_hoc FROM dbo.qua_trinh_theo_hoc WHERE sinh_vien_id=?", id)).isEqualTo("QT-"+source);
        assertThat(value("SELECT trang_thai_hoc_tap_nguon FROM dbo.sinh_vien WHERE id=?", id)).isNull();
        long currentProgram = localId(jdbc, "chuong_trinh_dao_tao", source, "77002");
        assertThat(value("SELECT chuong_trinh_hien_tai_id FROM dbo.sinh_vien WHERE id=?", id))
                .isEqualTo(Long.toString(currentProgram));
        assertThat(value("SELECT chuong_trinh_dao_tao_id FROM dbo.qua_trinh_theo_hoc WHERE sinh_vien_id=?", id))
                .isEqualTo(Long.toString(originalProgram));
    }

    @Test
    void decimalExactnessNullAndUnresolvedReferenceRemainDistinct() throws Exception {
        long source = DurableStoreIT.source();
        for (String p : List.of("units", "ethnicities", "nationalities", "localities", "plans", "cohorts",
                "national-majors", "programs", "classes", "students", "rooms")) {
            apply(source, p, 1);
        }
        var d = emptyData("academic-results")
                .put("credit_ratio", "123456789012345678.1234567890").put("study_average_10", "0.0000000000");
        apply(source, "academic-results", 1, upsertItem(60001, null, d));
        long id = localId(jdbc, "du_lieu_hoc_vu_dong_bo", source, "60001");
        assertThat(value("SELECT CONVERT(varchar(64), tc_ty_le) FROM dbo.du_lieu_hoc_vu_dong_bo WHERE id=?", id))
                .isEqualTo("123456789012345678.1234567890");
        assertThat(value("SELECT hp_dang_ky FROM dbo.du_lieu_hoc_vu_dong_bo WHERE id=?", id)).isNull();
        var ref = emptyData("room-usage").put("room_code_reference", "NO-SUCH-ROOM");
        apply(source, "room-usage", 1, upsertItem(60002, null, ref));
        long usage = localId(jdbc, "lich_su_dung_phong", source, "60002");
        assertThat(value("SELECT ma_phong_tham_chieu FROM dbo.lich_su_dung_phong WHERE id=?", usage))
                .isEqualTo("NO-SUCH-ROOM");
        assertThat(value("SELECT trang_thai_chuan_hoa FROM dbo.lich_su_dung_phong WHERE id=?", usage))
                .isNotEqualTo("normalized");
    }

    @Test
    void varcharCannotSilentlyReplaceUnsupportedCharacters() throws Exception {
        long source = DurableStoreIT.source();
        var d = emptyData("rooms").put("room_code", "😀");
        assertThatThrownBy(() -> apply(source, "rooms", 1, upsertItem(50001, null, d))).isInstanceOf(IllegalArgumentException.class);
        assertThat(value("SELECT COUNT(*) FROM dbo.phong_hoc WHERE he_thong_nguon_id=?", source)).isEqualTo("0");
    }

    @Test
    void twoCourseRolesResolveDistinctLocalParentsAndDoNotCopyOneRoleIntoTheOther() throws Exception {
        long source = DurableStoreIT.source();
        apply(source, "courses", 1,
                upsertItem(88001, null, emptyData("courses").put("course_code", "A")),
                upsertItem(88002, null, emptyData("courses").put("course_code", "B")));
        var item = emptyData("curriculum-items")
                .put("course_source_id", "88001").put("replaced_course_source_id", "88002");
        apply(source, "curriculum-items", 1, upsertItem(88003, null, item));
        long child = localId(jdbc, "khung_chuong_trinh", source, "88003");
        long course = localId(jdbc, "hoc_phan", source, "88001");
        long replaced = localId(jdbc, "hoc_phan", source, "88002");
        assertThat(course).isNotEqualTo(replaced);
        assertThat(value("SELECT hoc_phan_id FROM dbo.khung_chuong_trinh WHERE id=?", child))
                .isEqualTo(Long.toString(course));
        assertThat(value("SELECT hoc_phan_duoc_thay_the_id FROM dbo.khung_chuong_trinh WHERE id=?", child))
                .isEqualTo(Long.toString(replaced));
    }
}
