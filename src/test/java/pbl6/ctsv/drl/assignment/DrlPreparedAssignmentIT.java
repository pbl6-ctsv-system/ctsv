package pbl6.ctsv.drl.assignment;

import java.util.UUID;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import pbl6.ctsv.drl.fixture.DrlManagementWebFixture;
import pbl6.ctsv.drl.fixture.DrlManagementWebFixture.OpenWindow;
import pbl6.ctsv.shared.documents.ManagedDocuments;
import pbl6.ctsv.shared.files.ManagedFiles;
import pbl6.ctsv.shared.files.PrivateFileStorage;
import pbl6.ctsv.foundation.api.StaffReferenceSource.Staff;
import pbl6.ctsv.foundation.api.StaffReferenceSource.FacultyPosition;
import pbl6.ctsv.foundation.api.StudentReferenceSource.StudentClassFacts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.drl.fixture.DrlDossierFixture.insert;
import static pbl6.ctsv.drl.fixture.DrlFormWebFixture.as;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.ASSIGNMENTS;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.STAFF;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.STUDENTS;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.SNAPSHOT;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.assignmentTag;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.assignmentFixture;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.fixtures;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.jdbc;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.manager;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.mvc;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.scopeIds;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.leaderFacts;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.staffFor;

/** SQL is real; Foundation is the existing management fixture stub; no storage network call. */
@Tag("drl-sql")
class DrlPreparedAssignmentIT {
    @BeforeAll
    static void start() throws Exception {
        DrlManagementWebFixture.start();
        var beans = DrlManagementWebFixture.web.getBeanFactory();
        if (!beans.containsBean("managedDocuments")) {
            var storage = new DefaultListableBeanFactory().getBeanProvider(PrivateFileStorage.class);
            beans.registerSingleton("managedDocuments", new ManagedDocuments(jdbc,
                    new ManagedFiles(jdbc, storage, fixtures.getTransactionManager())));
        }
    }

    @BeforeEach
    void reset() {
        DrlManagementWebFixture.resetSourceAndPermissions();
    }

    @Test
    void preparedOriginalsDoNotBlockAnyUnsignedAssignment() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true, OpenWindow.AFTER);
        var ids = scopeIds(fixture.round());
        long root = Long.parseLong(ids.classRound());
        fixtures.executeWithoutResult(tx -> {
            jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", fixture.round());
            completedPrepared(root);
        });
        String base = ASSIGNMENTS.formatted(fixture.round());
        mvc.perform(as(actor, get(base + "/lop/" + ids.classRound())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.leader.allowedActions", contains("reassign")))
                .andExpect(jsonPath("$.advisor.allowedActions", contains("reassign")));
        mvc.perform(as(actor, get(base + "/khoa/" + ids.facultyRound())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.representative.allowedActions", contains("reassign")));
    }

    @Test
    void replacingAnAdvisorUpdatesBothPreparedRecipientsAndKeepsOriginalsAndGeometry() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true, OpenWindow.AFTER);
        var ids = scopeIds(fixture.round());
        long root = Long.parseLong(ids.classRound());
        fixtures.executeWithoutResult(tx -> {
            jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", fixture.round());
            completedPrepared(root);
        });
        long newAdvisor = fixture.classroom().representative();
        var names = identities(fixture.classroom(), actor);
        when(STAFF.staffIdentities(anySet())).thenReturn(names);
        var originals = originals(root);
        String path = ASSIGNMENTS.formatted(fixture.round()) + "/lop/" + ids.classRound();
        mvc.perform(as(actor, put(path).header(HttpHeaders.IF_MATCH, assignmentTag(actor, path))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"leaderStudentId":"%d","advisorStaffId":"%d","reason":"Thay giáo viên phụ trách"}
                                """.formatted(fixture.leader(), newAdvisor))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.advisor.assigned.id").value(Long.toString(newAdvisor)));
        assertThat(jdbc.queryForList("""
                SELECT b.can_bo_id FROM dbo.RLVanBanKy k JOIN dbo.yeu_cau_ky r ON r.phien_ban_van_ban_id=k.PhienBanVanBanID
                JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=r.id WHERE k.LopDotID=? AND b.vai_tro_nguoi_ky='gvcn'
                """, Long.class, root)).containsExactly(newAdvisor, newAdvisor);
        assertThat(jdbc.queryForList("""
                SELECT b.nguoi_dung_noi_bo_id FROM dbo.RLVanBanKy k JOIN dbo.yeu_cau_ky r ON r.phien_ban_van_ban_id=k.PhienBanVanBanID
                JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=r.id WHERE k.LopDotID=? AND b.vai_tro_nguoi_ky='gvcn'
                """, Long.class, root)).containsExactly(actor, actor);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.RLVanBanKy k JOIN dbo.yeu_cau_ky r ON r.phien_ban_van_ban_id=k.PhienBanVanBanID
                JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=r.id WHERE k.LopDotID=? AND b.vai_tro_nguoi_ky<>'gvcn'
                    AND (b.can_bo_id IS NOT NULL OR b.nguoi_dung_noi_bo_id IS NOT NULL)
                """, Integer.class, root)).isZero();
        assertThat(originals(root)).isEqualTo(originals);
    }

    @Test
    void replacingALeaderUsesTheNewStudentsUserOnBothOriginals() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true, OpenWindow.AFTER);
        var ids = scopeIds(fixture.round());
        long root = Long.parseLong(ids.classRound());
        fixtures.executeWithoutResult(tx -> {
            jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", fixture.round());
            completedPrepared(root);
        });
        var before = leaderFacts(fixture.leader(), fixture.classroom());
        var newStudent = leaderFacts(fixture.first(), fixture.classroom());
        var replacement = new StudentClassFacts(newStudent.studentId(), newStudent.mssv(), newStudent.fullName(),
                actor, newStudent.trainingClass(), newStudent.effectiveCombinedClasses());
        when(STUDENTS.findClassFacts(eq(SNAPSHOT), eq(fixture.semester()), anyList())).thenAnswer(call -> {
            List<Long> requested = call.getArgument(2);
            return List.of(before, replacement).stream().filter(person -> requested.contains(person.studentId())).toList();
        });
        var originals = originals(root);
        String path = ASSIGNMENTS.formatted(fixture.round()) + "/lop/" + ids.classRound();
        mvc.perform(as(actor, put(path).header(HttpHeaders.IF_MATCH, assignmentTag(actor, path))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"leaderStudentId":"%d","advisorStaffId":"%d","reason":"Thay lớp trưởng phụ trách"}
                                """.formatted(fixture.first(), fixture.classroom().advisor()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.leader.assigned.id").value(Long.toString(fixture.first())));
        assertThat(jdbc.queryForList("""
                SELECT b.nguoi_dung_noi_bo_id FROM dbo.RLVanBanKy k JOIN dbo.yeu_cau_ky r ON r.phien_ban_van_ban_id=k.PhienBanVanBanID
                JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=r.id WHERE k.LopDotID=? AND b.vai_tro_nguoi_ky='lop_truong'
                """, Long.class, root)).containsExactly(actor, actor);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.RLVanBanKy k JOIN dbo.yeu_cau_ky r ON r.phien_ban_van_ban_id=k.PhienBanVanBanID
                JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=r.id WHERE k.LopDotID=? AND b.can_bo_id IS NOT NULL
                """, Integer.class, root)).isZero();
        assertThat(originals(root)).isEqualTo(originals);
    }

    @Test
    void replacingAFacultyRepresentativeUpdatesItsSlotAcrossEveryPreparedClass() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true, OpenWindow.AFTER);
        var ids = scopeIds(fixture.round());
        long root = Long.parseLong(ids.classRound());
        long secondRoot = fixtures.execute(tx -> {
            jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", fixture.round());
            completedPrepared(root);
            long classroom = insert(jdbc, "INSERT dbo.lop_sinh_hoat (ma,khoa_quan_ly_id) VALUES (?,?)",
                    "prepared-" + UUID.randomUUID(), fixture.classroom().faculty());
            long student = insert(jdbc, "INSERT dbo.sinh_vien (mssv,lop_hien_tai_id) VALUES (?,?)",
                    "prepared-" + UUID.randomUUID(), classroom);
            long another = insert(jdbc, "INSERT dbo.RLLopDot (KhoaDotID,LopID,LopTruongID,GVCNID) VALUES (?,?,?,?)",
                    Long.parseLong(ids.facultyRound()), classroom, student, fixture.classroom().advisor());
            jdbc.update("INSERT dbo.RLPhieu (LopDotID,SinhVienID,HocKyID,ThamDuHop,LopDaoTaoID) VALUES (?,?,?,0,?)",
                    another, student, fixture.semester(), classroom);
            completedPrepared(another);
            return another;
        });
        var replacement = new Staff(fixture.classroom().advisor(), "CB-P", "Đại diện Khoa mới", actor,
                fixture.classroom().faculty(), FacultyPosition.PHO_TRUONG_KHOA, true, "199");
        var old = staffFor(fixture.classroom()).getLast();
        when(STAFF.findServingStaffByUnitGroup(SNAPSHOT, "199")).thenReturn(List.of(replacement, old));
        when(STAFF.staffIdentities(anySet())).thenReturn(Map.of(replacement.id(), replacement, old.id(), old));
        var firstOriginals = originals(root);
        var secondOriginals = originals(secondRoot);
        String path = ASSIGNMENTS.formatted(fixture.round()) + "/khoa/" + ids.facultyRound();
        mvc.perform(as(actor, put(path).header(HttpHeaders.IF_MATCH, assignmentTag(actor, path))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"representativeStaffId":"%d","reason":"Thay đại diện Khoa phụ trách"}
                                """.formatted(replacement.id()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.representative.assigned.id").value(Long.toString(replacement.id())));
        assertThat(jdbc.queryForList("""
                SELECT b.can_bo_id FROM dbo.RLVanBanKy k JOIN dbo.yeu_cau_ky r ON r.phien_ban_van_ban_id=k.PhienBanVanBanID
                JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=r.id WHERE k.LopDotID IN (?,?) AND b.vai_tro_nguoi_ky='khoa'
                """, Long.class, root, secondRoot)).containsExactly(replacement.id(), replacement.id());
        assertThat(jdbc.queryForList("""
                SELECT b.nguoi_dung_noi_bo_id FROM dbo.RLVanBanKy k JOIN dbo.yeu_cau_ky r ON r.phien_ban_van_ban_id=k.PhienBanVanBanID
                JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=r.id WHERE k.LopDotID IN (?,?) AND b.vai_tro_nguoi_ky='khoa'
                """, Long.class, root, secondRoot)).containsExactly(actor, actor);
        assertThat(originals(root)).isEqualTo(firstOriginals);
        assertThat(originals(secondRoot)).isEqualTo(secondOriginals);
    }

    @Test
    void aSharedRefusalAfterTheAssignmentWriteRollsBackTheAssignmentAndAudit() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true, OpenWindow.AFTER);
        var ids = scopeIds(fixture.round());
        long root = Long.parseLong(ids.classRound());
        fixtures.executeWithoutResult(tx -> {
            jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", fixture.round());
            completedPrepared(root);
        });
        String path = ASSIGNMENTS.formatted(fixture.round()) + "/lop/" + ids.classRound();
        String tag = assignmentTag(actor, path);
        int before = jdbc.queryForObject("SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE nguoi_dung_id=?", Integer.class, actor);
        var original = originals(root);
        // Simulate a late state change below the business guard. Real SQL rollback,
        // not a claim about an independent-session race or an external CA call.
        when(STAFF.staffIdentities(anySet())).thenAnswer(call -> {
            jdbc.update("""
                    UPDATE r SET trang_thai='unknown' FROM dbo.yeu_cau_ky r
                    JOIN dbo.RLVanBanKy k ON k.PhienBanVanBanID=r.phien_ban_van_ban_id WHERE k.LopDotID=?
                    """, root);
            return identities(fixture.classroom(), actor);
        });
        mvc.perform(as(actor, put(path).header(HttpHeaders.IF_MATCH, tag)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"leaderStudentId":"%d","advisorStaffId":"%d","reason":"Thay giáo viên phụ trách"}
                                """.formatted(fixture.leader(), fixture.classroom().representative()))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DRL_REASSIGNMENT_BLOCKED"));
        assertThat(jdbc.queryForObject("SELECT GVCNID FROM dbo.RLLopDot WHERE ID=?", Long.class, root))
                .isEqualTo(fixture.classroom().advisor());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE nguoi_dung_id=?", Integer.class, actor))
                .isEqualTo(before);
        assertThat(jdbc.queryForList("""
                SELECT r.trang_thai FROM dbo.yeu_cau_ky r JOIN dbo.RLVanBanKy k
                    ON k.PhienBanVanBanID=r.phien_ban_van_ban_id WHERE k.LopDotID=?
                """, String.class, root)).containsExactly("prepared", "prepared");
        assertThat(originals(root)).isEqualTo(original);
    }

    @Test
    void anUnknownRequestKeepsTheExistingFailClosedAssignmentGuard() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true, OpenWindow.AFTER);
        var ids = scopeIds(fixture.round());
        long root = Long.parseLong(ids.classRound());
        fixtures.executeWithoutResult(tx -> {
            jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", fixture.round());
            completedPrepared(root);
            jdbc.update("""
                    UPDATE r SET trang_thai='unknown' FROM dbo.yeu_cau_ky r
                    JOIN dbo.RLVanBanKy k ON k.PhienBanVanBanID=r.phien_ban_van_ban_id WHERE k.LopDotID=?
                    """, root);
        });
        String base = ASSIGNMENTS.formatted(fixture.round());
        mvc.perform(as(actor, get(base + "/lop/" + ids.classRound()))).andExpect(status().isOk())
                .andExpect(jsonPath("$.leader.blockedBy").value("SIGNING_UNVERIFIED"))
                .andExpect(jsonPath("$.advisor.allowedActions").isEmpty());
        mvc.perform(as(actor, get(base + "/khoa/" + ids.facultyRound()))).andExpect(status().isOk())
                .andExpect(jsonPath("$.representative.blockedBy").value("SIGNING_UNVERIFIED"));
    }

    private static Map<Long, Staff> identities(DrlManagementWebFixture.Classroom classroom, long newUser) {
        // Keep the current advisor's displayed identity identical to the preview;
        // otherwise a simulated late refusal would correctly fail If-Match first.
        return Map.of(classroom.advisor(), new Staff(classroom.advisor(), "CB-A", "GVCN synthetic", null,
                        classroom.faculty(), FacultyPosition.NONE, true, "199"),
                classroom.representative(), new Staff(classroom.representative(), "CB-K", "GVCN mới", newUser,
                        classroom.faculty(), FacultyPosition.TRUONG_KHOA, true, "199"));
    }

    private static List<Map<String, Object>> originals(long root) {
        return jdbc.queryForList("""
                SELECT k.ID,k.PhienBanVanBanID,k.LayoutVersion,p.tep_goc_id,p.sha256_tap_du_lieu,t.sha256,
                    b.id AS slot_id,b.thu_tu_ky,b.vai_tro_nguoi_ky,b.so_trang,b.toa_do_x,b.toa_do_y,b.chieu_rong,b.chieu_cao
                FROM dbo.RLVanBanKy k JOIN dbo.phien_ban_van_ban p ON p.id=k.PhienBanVanBanID
                JOIN dbo.tep_dinh_kem t ON t.id=p.tep_goc_id JOIN dbo.yeu_cau_ky r ON r.phien_ban_van_ban_id=p.id
                JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=r.id WHERE k.LopDotID=? ORDER BY k.ID,b.id
                """, root);
    }

    private static void completedPrepared(long root) {
        prepared(root, "BIEN_BAN", 1, "gvcn", "lop_truong");
        prepared(root, "BANG_TONG_HOP", 2, "khoa", "gvcn", "lop_truong");
        pbl6.ctsv.drl.fixture.DrlDossierFixture.closeClass(jdbc, root);
        pbl6.ctsv.drl.fixture.DrlDossierFixture.complete(jdbc, root);
    }

    private static void prepared(long root, String type, int kind, String... roles) {
        long file = insert(jdbc, """
                INSERT dbo.tep_dinh_kem (ten_tep,kieu_noi_dung,trang_thai_luu_tru,sha256,
                    kich_thuoc_tep,ten_cloud,ma_tai_nguyen,ma_cong_khai,loai_tai_nguyen,kieu_phan_phoi,pham_vi_hien_thi)
                VALUES (N'synthetic.pdf',N'application/pdf',N'available',?,123,N'test',?,?,'raw','authenticated','module:drl')
                """, "a".repeat(64), "asset-" + UUID.randomUUID(), "ctsv-module-drl-" + UUID.randomUUID() + ".pdf");
        long document = insert(jdbc, "INSERT dbo.van_ban (ma_van_ban,ma_phan_he,loai_van_ban) VALUES (NEWID(),'DRL',?)", type);
        long version = insert(jdbc, """
                INSERT dbo.phien_ban_van_ban (van_ban_id,so_phien_ban,tep_goc_id,sha256_tap_du_lieu,thoi_diem_chot)
                VALUES (?,1,?,?,SYSUTCDATETIME())
                """, document, file, "a".repeat(64));
        long request = insert(jdbc, """
                INSERT dbo.yeu_cau_ky (ma_yeu_cau,phien_ban_van_ban_id,trang_thai,phien_ban_adapter)
                VALUES (NEWID(),?,'prepared','ctsv-drl-b5h-v1')
                """, version);
        for (int index = 0; index < roles.length; index++) {
            jdbc.update("""
                    INSERT dbo.buoc_ky (yeu_cau_ky_id,thu_tu_ky,vai_tro_nguoi_ky,trang_thai,
                        so_trang,toa_do_x,toa_do_y,chieu_rong,chieu_cao)
                    VALUES (?,?,?,'prepared',1,?,50,200,80)
                    """, request, index + 1, roles[index], 20 + index * 220);
        }
        jdbc.update("INSERT dbo.RLVanBanKy (LopDotID,LoaiVanBan,PhienBanVanBanID,LayoutVersion) VALUES (?,?,?,'drl-dossier-1')", root, kind, version);
    }
}
