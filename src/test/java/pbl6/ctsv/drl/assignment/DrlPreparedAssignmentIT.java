package pbl6.ctsv.drl.assignment;

import java.util.UUID;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import pbl6.ctsv.drl.fixture.DrlManagementWebFixture;
import pbl6.ctsv.drl.fixture.DrlManagementWebFixture.OpenWindow;
import pbl6.ctsv.drl.fixture.DrlSqlTestSupport;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.signing.DrlSigningLedger;
import pbl6.ctsv.shared.documents.ManagedDocuments;
import pbl6.ctsv.shared.files.ManagedFiles;
import pbl6.ctsv.shared.files.PrivateFileStorage;
import pbl6.ctsv.foundation.api.StaffReferenceSource.Staff;
import pbl6.ctsv.foundation.api.StaffReferenceSource.FacultyPosition;
import pbl6.ctsv.foundation.api.StudentReferenceSource.StudentClassFacts;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ClassPage;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ClassSummary;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ManagingUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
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
    void openCommandBlocksOnlyItsRoleUntilTheFailureIsConfirmed() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true, OpenWindow.AFTER);
        var ids = scopeIds(fixture.round());
        long root = Long.parseLong(ids.classRound());
        long command = fixtures.execute(tx -> {
            jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", fixture.round());
            completedPrepared(root);
            return startCommand(root, 2, "gvcn", actor);
        });
        String base = ASSIGNMENTS.formatted(fixture.round());
        String path = base + "/lop/" + root;
        try {
            mvc.perform(as(actor, get(path))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.advisor.blockedBy").value("SIGNING_UNVERIFIED"))
                    .andExpect(jsonPath("$.leader.allowedActions", contains("reassign")));
            mvc.perform(as(actor, get(base + "/khoa/" + ids.facultyRound()))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.representative.allowedActions", contains("reassign")));
            mvc.perform(as(actor, put(path).header(HttpHeaders.IF_MATCH, assignmentTag(actor, path))
                            .contentType(MediaType.APPLICATION_JSON).content("""
                                    {"leaderStudentId":"%d","advisorStaffId":"%d","reason":"Thay giáo viên phụ trách"}
                                    """.formatted(fixture.leader(), fixture.classroom().representative()))))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("DRL_REASSIGNMENT_BLOCKED"))
                    .andExpect(jsonPath("$.errors[0].code").value("SIGNING_UNVERIFIED"));
        } finally {
            assertThat(DrlSqlTestSupport.closeSigningCheck(jdbc, actor, command)).isOne();
        }
        mvc.perform(as(actor, get(path))).andExpect(status().isOk())
                .andExpect(jsonPath("$.advisor.allowedActions", contains("reassign")));
    }

    private static long startCommand(long root, int kind, String role, long actor) {
        var target = jdbc.queryForObject("""
                SELECT k.PhienBanVanBanID,r.id,b.id FROM dbo.RLVanBanKy k
                JOIN dbo.yeu_cau_ky r ON r.phien_ban_van_ban_id=k.PhienBanVanBanID
                JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=r.id
                WHERE k.LopDotID=? AND k.LoaiVanBan=? AND b.vai_tro_nguoi_ky=?
                """, (rs, i) -> new long[]{rs.getLong(1), rs.getLong(2), rs.getLong(3)}, root, kind, role);
        return new DrlSigningLedger(jdbc).start(target[0], target[1], target[2], actor,
                UUID.randomUUID(), "a".repeat(64), "test@example.test", "Test");
    }

    @Test
    void oneRecognizedSignatureBlocksOnlyItsRoleAndSurvivesReplacingTheOtherRecipient() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true, OpenWindow.AFTER);
        var ids = scopeIds(fixture.round());
        long root = Long.parseLong(ids.classRound());
        long command = fixtures.execute(tx -> {
            jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", fixture.round());
            completedPrepared(root);
            long id = startCommand(root, 2, "lop_truong", actor);
            sign(id);
            return id;
        });
        String path = ASSIGNMENTS.formatted(fixture.round()) + "/lop/" + root;
        mvc.perform(as(actor, get(path))).andExpect(status().isOk())
                .andExpect(jsonPath("$.leader.blockedBy").value("SIGNED"))
                .andExpect(jsonPath("$.advisor.allowedActions", contains("reassign")));
        when(STAFF.staffIdentities(anySet())).thenReturn(identities(fixture.classroom(), actor));
        var original = originals(root);
        long replacement = fixture.classroom().representative();
        mvc.perform(as(actor, put(path).header(HttpHeaders.IF_MATCH, assignmentTag(actor, path))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"leaderStudentId":"%d","advisorStaffId":"%d","reason":"Thay giáo viên phụ trách"}
                                """.formatted(fixture.leader(), replacement))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.leader.blockedBy").value("SIGNED"));
        assertThat(jdbc.queryForList("""
                SELECT b.can_bo_id FROM dbo.RLVanBanKy k JOIN dbo.yeu_cau_ky r ON r.phien_ban_van_ban_id=k.PhienBanVanBanID
                JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=r.id WHERE k.LopDotID=? AND b.vai_tro_nguoi_ky='gvcn'
                """, Long.class, root)).containsExactly(replacement, replacement);
        assertThat(jdbc.queryForObject("""
                SELECT b.nguoi_dung_noi_bo_id FROM dbo.RLLenhKy l JOIN dbo.buoc_ky b ON b.id=l.BuocKyID
                JOIN dbo.bien_nhan_ky n ON n.id=l.BienNhanKyID
                WHERE l.ID=? AND l.TrangThai='SIGNED' AND b.trang_thai='signed' AND n.duoc_chon=1
                """, Long.class, command)).isEqualTo(actor);
        assertThat(originals(root)).isEqualTo(original);
        fixtures.executeWithoutResult(tx -> jdbc.update("""
                UPDATE dbo.bien_nhan_ky SET duoc_chon=0 WHERE id=(SELECT BienNhanKyID FROM dbo.RLLenhKy WHERE ID=?)
                """, command));
        mvc.perform(as(actor, get(path))).andExpect(status().isOk())
                .andExpect(jsonPath("$.leader.blockedBy").value("SIGNING_UNVERIFIED"))
                .andExpect(jsonPath("$.advisor.allowedActions", contains("reassign")));
    }

    private enum Defect {
        NO_FILE, HASH, OWNER, CERTIFICATE, EMAIL, DOCUMENT, MISSING_M4, FAILED_M4, MIME, PAGE_COUNT,
        REVOKED, INVALID, NO_PRIVATE_KEY, EXPIRED, UNTRACKED_CALL
    }

    @ParameterizedTest
    @EnumSource(Defect.class)
    void missingVerificationDoesNotProveASignature(Defect defect) throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true, OpenWindow.AFTER);
        long root = Long.parseLong(scopeIds(fixture.round()).classRound());
        fixtures.executeWithoutResult(tx -> {
            jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", fixture.round());
            completedPrepared(root);
            sign(startCommand(root, 1, "gvcn", actor), defect);
        });
        mvc.perform(as(actor, get(ASSIGNMENTS.formatted(fixture.round()) + "/lop/" + root)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.advisor.blockedBy").value("SIGNING_UNVERIFIED"))
                .andExpect(jsonPath("$.leader.allowedActions", contains("reassign")));
    }

    private static void sign(long command) {
        sign(command, null);
    }

    private static void sign(long command, Defect defect) {
        long provider = insert(jdbc, "INSERT dbo.he_thong_ngoai(ma) VALUES(CONVERT(nvarchar(36), NEWID()))");
        String document = UUID.randomUUID().toString();
        String signature = UUID.randomUUID().toString();
        long check = insert(jdbc, """
                INSERT dbo.lan_kiem_tra_chung_thu(buoc_ky_id,chung_thu_ca_id,nguoi_dung_ca_id,so_seri,ten_nguoi_so_huu,
                    trang_thai_ca,hop_le_theo_ca,khoa_rieng_san_sang_theo_ca,thoi_diem_kiem_tra,hieu_luc_tu,hieu_luc_den)
                SELECT BuocKyID,NEWID(),NEWID(),'serial','Test CA',?,?,?,BatDau,
                    DATEADD(day,-1,BatDau),DATEADD(day,?,BatDau) FROM dbo.RLLenhKy WHERE ID=?
                """, defect == Defect.REVOKED ? "revoked" : "active", defect != Defect.INVALID,
                defect != Defect.NO_PRIVATE_KEY, defect == Defect.EXPIRED ? 0 : 1, command);
        long call = insert(jdbc, """
                INSERT dbo.lan_goi_dich_vu_ky(yeu_cau_ky_id,buoc_ky_id,loai_thao_tac,ma_lien_ket_yeu_cau,
                    lan_kiem_tra_chung_thu_id,ma_http,van_ban_ca_luc_goi_id,chu_ky_ca_phan_hoi_id,
                    sha256_dau_vao_du_kien,sha256_pdf_phan_hoi,tep_dau_vao_id,co_the_da_thay_doi_ben_ngoai)
                SELECT r.id,l.BuocKyID,'SIGN',NEWID(),?,201,?,?,REPLICATE('a',64),REPLICATE('b',64),p.tep_goc_id,0
                FROM dbo.RLLenhKy l JOIN dbo.yeu_cau_ky r ON r.id=l.YeuCauKyID
                JOIN dbo.phien_ban_van_ban p ON p.id=r.phien_ban_van_ban_id WHERE l.ID=?
                """, check, document, signature, command);
        long receipt = insert(jdbc, """
                INSERT dbo.bien_nhan_ky(yeu_cau_ky_id,buoc_ky_id,lan_goi_id,he_thong_cung_cap_id,chu_ky_ben_ngoai_id,
                    duoc_chon,van_ban_ben_ngoai_id,nguoi_thao_tac_phia_ca_id,chung_thu_id,so_seri_chung_thu,
                    ten_nguoi_ky,email_nguoi_ky,sha256_van_ban,sha256_pdf_da_ky,trang_thai_chu_ky_phia_ca,thoi_diem_ky,ung_dung_nguon)
                SELECT l.YeuCauKyID,l.BuocKyID,?,?,?,1,?,
                    IIF(?=1,NEWID(),c.nguoi_dung_ca_id),IIF(?=1,NEWID(),c.chung_thu_ca_id),c.so_seri,
                    c.ten_nguoi_so_huu,IIF(?=1,'other@example.test',l.EmailNguoiKy),REPLICATE('a',64),?,
                    'valid',l.BatDau,'test' FROM dbo.RLLenhKy l JOIN dbo.lan_kiem_tra_chung_thu c ON c.id=? WHERE l.ID=?
                """, call, provider, signature, defect == Defect.DOCUMENT ? UUID.randomUUID().toString() : document,
                defect == Defect.OWNER, defect == Defect.CERTIFICATE, defect == Defect.EMAIL,
                (defect == Defect.HASH ? "c" : "b").repeat(64), check, command);
        long output = insert(jdbc, """
                INSERT dbo.tep_ket_qua_ky(yeu_cau_ky_id,bien_nhan_ky_id)
                SELECT YeuCauKyID,? FROM dbo.RLLenhKy WHERE ID=?
                """, receipt, command);
        if (defect != Defect.NO_FILE) {
            long file = pdf("b".repeat(64));
            long verification = insert(jdbc, """
                    INSERT dbo.lan_kiem_tra_tep(tep_dinh_kem_id,sha256_mong_doi,sha256_thuc_te,
                        kich_thuoc_thuc_te,so_trang_pdf,pdf_co_mat_khau,kieu_noi_dung_thuc_te,
                        trang_thai_toan_ven,trang_thai_cau_truc_pdf,trang_thai_kiem_tra_chu_ky)
                    VALUES(?,REPLICATE('b',64),REPLICATE('b',64),123,?,0,?,'verified','valid',?)
                    """, file, defect == Defect.PAGE_COUNT ? 0 : 1,
                    defect == Defect.MIME ? "text/plain" : "application/pdf",
                    defect == Defect.MISSING_M4 ? null : defect == Defect.FAILED_M4 ? "FAILED" : "SIMULATED");
            jdbc.update("""
                    UPDATE dbo.tep_ket_qua_ky SET trang_thai_toan_ven='verified',tep_dinh_kem_id=?,
                        lan_kiem_tra_tep_id=?,trang_thai_kiem_tra_chu_ky=? WHERE id=?
                    """, file, verification, defect == Defect.FAILED_M4 ? "FAILED" : "SIMULATED", output);
        }
        jdbc.update("""
                UPDATE dbo.RLLenhKy SET TrangThai='SIGNED', GiaiDoan='SAVE', KiemTraChungThuID=?, LanKyID=?,
                    BienNhanKyID=?, KetQuaTepID=?, ThuTuBanKy=1, SoLanTai=1, KetThuc=CapNhat,
                    HttpGoc=200, KetQuaGoc='SIGNED' WHERE ID=?
                """, check, call, receipt, output, command);
        jdbc.update("""
                UPDATE r SET trang_thai='signing',che_do_thuc_hien='STUB',he_thong_cung_cap_id=?,van_ban_ben_ngoai_id=?
                FROM dbo.yeu_cau_ky r JOIN dbo.RLLenhKy l ON l.YeuCauKyID=r.id WHERE l.ID=?
                """, provider, document, command);
        jdbc.update("""
                UPDATE b SET trang_thai='signed',nguoi_dung_noi_bo_id=l.NguoiDungID
                FROM dbo.buoc_ky b JOIN dbo.RLLenhKy l ON l.BuocKyID=b.id WHERE l.ID=?
                """, command);
        if (defect == Defect.UNTRACKED_CALL) {
            jdbc.update("""
                    INSERT dbo.lan_goi_dich_vu_ky(yeu_cau_ky_id,buoc_ky_id,loai_thao_tac,
                        ma_lien_ket_yeu_cau,co_the_da_thay_doi_ben_ngoai)
                    SELECT YeuCauKyID,BuocKyID,'SIGN',NEWID(),1 FROM dbo.RLLenhKy WHERE ID=?
                    """, command);
        }
    }

    @Test
    void staleRecipientAndUntrackedCallPreventChangingOnlyTheAffectedPositions() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true, OpenWindow.AFTER);
        var ids = scopeIds(fixture.round());
        long root = Long.parseLong(ids.classRound());
        fixtures.executeWithoutResult(tx -> {
            jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", fixture.round());
            completedPrepared(root);
            jdbc.update("""
                    UPDATE b SET nguoi_dung_noi_bo_id=? FROM dbo.buoc_ky b
                    JOIN dbo.yeu_cau_ky r ON r.id=b.yeu_cau_ky_id
                    JOIN dbo.RLVanBanKy k ON k.PhienBanVanBanID=r.phien_ban_van_ban_id
                    WHERE k.LopDotID=? AND k.LoaiVanBan=1 AND b.vai_tro_nguoi_ky='gvcn'
                    """, actor, root);
            jdbc.update("""
                    INSERT dbo.lan_goi_dich_vu_ky(yeu_cau_ky_id,buoc_ky_id,loai_thao_tac,ma_lien_ket_yeu_cau)
                    SELECT r.id,b.id,'SIGN',NEWID() FROM dbo.buoc_ky b
                    JOIN dbo.yeu_cau_ky r ON r.id=b.yeu_cau_ky_id
                    JOIN dbo.RLVanBanKy k ON k.PhienBanVanBanID=r.phien_ban_van_ban_id
                    WHERE k.LopDotID=? AND b.vai_tro_nguoi_ky='khoa'
                    """, root);
        });
        when(STAFF.staffIdentities(anySet())).thenReturn(identities(fixture.classroom(), actor));
        String base = ASSIGNMENTS.formatted(fixture.round());
        mvc.perform(as(actor, get(base + "/lop/" + root))).andExpect(status().isOk())
                .andExpect(jsonPath("$.leader.allowedActions", contains("reassign")))
                .andExpect(jsonPath("$.advisor.blockedBy").value("SIGNING_UNVERIFIED"));
        mvc.perform(as(actor, get(base + "/khoa/" + ids.facultyRound()))).andExpect(status().isOk())
                .andExpect(jsonPath("$.representative.blockedBy").value("SIGNING_UNVERIFIED"));
    }

    @Test
    void anUnattributedCallBlocksTheAffectedPdfOnly() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true, OpenWindow.AFTER);
        var ids = scopeIds(fixture.round());
        long root = Long.parseLong(ids.classRound());
        fixtures.executeWithoutResult(tx -> {
            jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", fixture.round());
            completedPrepared(root);
            assertThat(jdbc.update("""
                    INSERT dbo.lan_goi_dich_vu_ky(yeu_cau_ky_id,loai_thao_tac,ma_lien_ket_yeu_cau,co_the_da_thay_doi_ben_ngoai)
                    SELECT r.id,'SIGN',NEWID(),1 FROM dbo.yeu_cau_ky r
                    JOIN dbo.RLVanBanKy k ON k.PhienBanVanBanID=r.phien_ban_van_ban_id
                    WHERE k.LopDotID=? AND k.LoaiVanBan=1
                    """, root)).isOne();
        });
        String base = ASSIGNMENTS.formatted(fixture.round());
        mvc.perform(as(actor, get(base + "/lop/" + root))).andExpect(status().isOk())
                .andExpect(jsonPath("$.leader.blockedBy").value("SIGNING_UNVERIFIED"))
                .andExpect(jsonPath("$.advisor.blockedBy").value("SIGNING_UNVERIFIED"));
        mvc.perform(as(actor, get(base + "/khoa/" + ids.facultyRound()))).andExpect(status().isOk())
                .andExpect(jsonPath("$.representative.allowedActions", contains("reassign")));
    }

    @Test
    void waitingReplacementRejectsTheOldTagAfterSigningClaimsTheClass() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true, OpenWindow.AFTER);
        long root = Long.parseLong(scopeIds(fixture.round()).classRound());
        fixtures.executeWithoutResult(tx -> {
            jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", fixture.round());
            completedPrepared(root);
        });
        String path = ASSIGNMENTS.formatted(fixture.round()) + "/lop/" + root;
        String tag = assignmentTag(actor, path);
        String body = """
                {"leaderStudentId":"%d","advisorStaffId":"%d","reason":"Thay giáo viên phụ trách"}
                """.formatted(fixture.leader(), fixture.classroom().representative());
        try (var worker = Executors.newSingleThreadExecutor()) {
            var transactions = fixtures.getTransactionManager();
            var tx = transactions.getTransaction(new DefaultTransactionDefinition());
            Future<ResultActions> waiting;
            long command;
            try {
                var classes = new DrlClassRepository(jdbc);
                classes.lockClass(classes.find(root).orElseThrow(), true);
                command = startCommand(root, 1, "gvcn", actor);
                waiting = worker.submit(() -> mvc.perform(as(actor, put(path).header(HttpHeaders.IF_MATCH, tag)
                        .contentType(MediaType.APPLICATION_JSON).content(body))));
                DrlSqlTestSupport.awaitBlockedOnCurrentSession(jdbc, waiting);
                transactions.commit(tx);
            } finally {
                if (!tx.isCompleted()) {
                    transactions.rollback(tx);
                }
            }
            try {
                waiting.get(10, TimeUnit.SECONDS).andExpect(status().isPreconditionFailed())
                        .andExpect(jsonPath("$.errorCode").value("ETAG_MISMATCH"));
            } finally {
                assertThat(DrlSqlTestSupport.closeSigningCheck(jdbc, actor, command)).isOne();
            }
        }
        assertThat(jdbc.queryForObject("SELECT GVCNID FROM dbo.RLLopDot WHERE ID=?", Long.class, root))
                .isEqualTo(fixture.classroom().advisor());
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac
                WHERE hanh_dong='RL_THAY_NGUOI' AND loai_doi_tuong='RLLopDot' AND doi_tuong_id=?
                """, Integer.class, Long.toString(root))).isZero();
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
        assertThat(jdbc.queryForList("""
                SELECT b.can_bo_id FROM dbo.RLVanBanKy k JOIN dbo.yeu_cau_ky r ON r.phien_ban_van_ban_id=k.PhienBanVanBanID
                JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=r.id WHERE k.LopDotID=? AND b.vai_tro_nguoi_ky<>'gvcn'
                    AND b.nguoi_dung_noi_bo_id IS NULL ORDER BY b.vai_tro_nguoi_ky
                """, Long.class, root)).containsExactly(fixture.classroom().representative(), null, null);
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
        assertThat(jdbc.queryForList("""
                SELECT b.can_bo_id FROM dbo.RLVanBanKy k JOIN dbo.yeu_cau_ky r ON r.phien_ban_van_ban_id=k.PhienBanVanBanID
                JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=r.id WHERE k.LopDotID=? ORDER BY k.LoaiVanBan,b.thu_tu_ky
                """, Long.class, root)).containsExactly(fixture.classroom().advisor(), null,
                        fixture.classroom().representative(), fixture.classroom().advisor(), null);
        assertThat(originals(root)).isEqualTo(originals);
    }

    private static long prepareTwoClasses(DrlManagementWebFixture.Fixture fixture, DrlManagementWebFixture.ScopeIds ids) {
        return fixtures.execute(tx -> {
            jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", fixture.round());
            completedPrepared(Long.parseLong(ids.classRound()));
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
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2})
    void conflictingRequestBlocksOnlyRolesUsingThatDocument(int type) throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true, OpenWindow.AFTER);
        var ids = scopeIds(fixture.round());
        long other = prepareTwoClasses(fixture, ids);
        long sibling = jdbc.queryForObject("SELECT LopID FROM dbo.RLLopDot WHERE ID=?", Long.class, other);
        var unit = new ManagingUnit(fixture.classroom().faculty(), "K", "Khoa synthetic", "199");
        when(STUDENTS.findClasses(SNAPSHOT, null, 0, 100)).thenReturn(new ClassPage(List.of(
                new ClassSummary(fixture.classroom().id(), "A", "A", true, unit, "0"),
                new ClassSummary(sibling, "B", "B", true, unit, "0")), 0, 100, 2));
        fixtures.executeWithoutResult(tx -> assertThat(jdbc.update("""
                INSERT dbo.yeu_cau_ky(ma_yeu_cau,phien_ban_van_ban_id,trang_thai,phien_ban_adapter)
                SELECT NEWID(),PhienBanVanBanID,'prepared','fixture-conflict'
                FROM dbo.RLVanBanKy WHERE LopDotID=? AND LoaiVanBan=?
                """, other, type)).isOne());
        var overview = mvc.perform(as(actor, get(ASSIGNMENTS.formatted(fixture.round()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.classScopes[1].leader.blockedBy").value("SIGNING_UNVERIFIED"))
                .andExpect(jsonPath("$.classScopes[1].advisor.blockedBy").value("SIGNING_UNVERIFIED"))
                .andExpect(jsonPath("$.classScopes[0].leader.allowedActions", contains("reassign")));
        if (type == 1) {
            overview.andExpect(jsonPath("$.facultyScopes[0].representative.allowedActions", contains("reassign")));
        } else {
            overview.andExpect(jsonPath("$.facultyScopes[0].representative.blockedBy").value("SIGNING_UNVERIFIED"));
        }
    }

    @Test
    void replacingAFacultyRepresentativeUpdatesItsSlotAcrossEveryPreparedClass() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true, OpenWindow.AFTER);
        var ids = scopeIds(fixture.round());
        long root = Long.parseLong(ids.classRound());
        long secondRoot = prepareTwoClasses(fixture, ids);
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
        long command = fixtures.execute(tx -> startCommand(secondRoot, 2, "khoa", actor));
        try {
            mvc.perform(as(actor, get(path))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.representative.blockedBy").value("SIGNING_UNVERIFIED"));
            fixtures.executeWithoutResult(tx -> sign(command));
        } finally {
            DrlSqlTestSupport.closeSigningCheck(jdbc, actor, command);
        }
        mvc.perform(as(actor, get(path))).andExpect(status().isOk())
                .andExpect(jsonPath("$.representative.blockedBy").value("SIGNED"));
        mvc.perform(as(actor, get(ASSIGNMENTS.formatted(fixture.round()) + "/lop/" + root)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.leader.allowedActions", contains("reassign")));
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

    @Test
    void missingStaffIdsBlockOnlyTheAffectedPositionsEvenWithoutLogins() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true, OpenWindow.AFTER);
        var ids = scopeIds(fixture.round());
        long root = Long.parseLong(ids.classRound());
        fixtures.executeWithoutResult(tx -> {
            jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", fixture.round());
            completedPrepared(root);
            assertThat(jdbc.update("""
                    UPDATE b SET can_bo_id=NULL FROM dbo.buoc_ky b
                    JOIN dbo.yeu_cau_ky r ON r.id=b.yeu_cau_ky_id
                    JOIN dbo.RLVanBanKy k ON k.PhienBanVanBanID=r.phien_ban_van_ban_id
                    WHERE k.LopDotID=? AND k.LoaiVanBan=2 AND b.can_bo_id IS NOT NULL
                    """, root)).isEqualTo(2);
        });
        String base = ASSIGNMENTS.formatted(fixture.round());
        mvc.perform(as(actor, get(base + "/lop/" + root))).andExpect(status().isOk())
                .andExpect(jsonPath("$.leader.allowedActions", contains("reassign")))
                .andExpect(jsonPath("$.advisor.blockedBy").value("SIGNING_UNVERIFIED"));
        mvc.perform(as(actor, get(base + "/khoa/" + ids.facultyRound()))).andExpect(status().isOk())
                .andExpect(jsonPath("$.representative.blockedBy").value("SIGNING_UNVERIFIED"));
        mvc.perform(as(actor, get(base + "/lua-chon").param("role", "ADVISOR").param("classRoundId", ids.classRound())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("SIGNING_UNVERIFIED"));
    }

    @Test
    void lookupReadsOnlyTheSourcesNeededByTheSelectedRole() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true, OpenWindow.AFTER);
        var ids = scopeIds(fixture.round());
        fixtures.executeWithoutResult(tx -> {
            jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", fixture.round());
            completedPrepared(Long.parseLong(ids.classRound()));
        });
        String options = ASSIGNMENTS.formatted(fixture.round()) + "/lua-chon";
        clearInvocations(STAFF, STUDENTS);
        mvc.perform(as(actor, get(options).param("role", "LEADER").param("classRoundId", ids.classRound())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.meta.role").value("LEADER"));
        verifyNoInteractions(STAFF);
        verify(STUDENTS).findManagingUnitsForClasses(SNAPSHOT, List.of(fixture.classroom().id()));

        mvc.perform(as(actor, get(options).param("role", "ADVISOR").param("classRoundId", ids.classRound())
                        .param("advisorScope", "ALL_FACULTIES")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.meta.role").value("ADVISOR"));
        verify(STAFF).findServingStaffByUnitGroup(SNAPSHOT, "199");
        verify(STAFF).findAssignedHomeroomTeachers(eq(SNAPSHOT), eq(fixture.semester()), anySet());

        // The stored login no longer belongs to the assigned student or advisor.
        fixtures.executeWithoutResult(tx -> assertThat(jdbc.update("""
                UPDATE b SET nguoi_dung_noi_bo_id=? FROM dbo.buoc_ky b
                JOIN dbo.yeu_cau_ky r ON r.id=b.yeu_cau_ky_id
                JOIN dbo.RLVanBanKy k ON k.PhienBanVanBanID=r.phien_ban_van_ban_id
                WHERE k.LopDotID=? AND k.LoaiVanBan=1
                """, actor, Long.parseLong(ids.classRound()))).isEqualTo(2));
        for (String role : List.of("LEADER", "ADVISOR")) {
            mvc.perform(as(actor, get(options).param("role", role).param("classRoundId", ids.classRound())))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("DRL_REASSIGNMENT_BLOCKED"))
                    .andExpect(jsonPath("$.errors[0].code").value("SIGNING_UNVERIFIED"));
        }
    }

    private static void completedPrepared(long root) {
        prepared(root, "BIEN_BAN", 1, "gvcn", "lop_truong");
        prepared(root, "BANG_TONG_HOP", 2, "khoa", "gvcn", "lop_truong");
        pbl6.ctsv.drl.fixture.DrlDossierFixture.closeClass(jdbc, root);
        pbl6.ctsv.drl.fixture.DrlDossierFixture.complete(jdbc, root);
    }

    private static long pdf(String hash) {
        return insert(jdbc, """
                INSERT dbo.tep_dinh_kem (ten_tep,kieu_noi_dung,trang_thai_luu_tru,sha256,
                    kich_thuoc_tep,ten_cloud,ma_tai_nguyen,ma_cong_khai,loai_tai_nguyen,kieu_phan_phoi,pham_vi_hien_thi)
                VALUES (N'synthetic.pdf',N'application/pdf',N'available',?,123,N'test',?,?,'raw','authenticated','module:drl')
                """, hash, "asset-" + UUID.randomUUID(), "ctsv-module-drl-" + UUID.randomUUID() + ".pdf");
    }

    private static void prepared(long root, String type, int kind, String... roles) {
        long file = pdf("a".repeat(64));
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
                        so_trang,toa_do_x,toa_do_y,chieu_rong,chieu_cao,can_bo_id)
                    SELECT ?,?,?,'prepared',1,?,50,200,80,
                        CASE ? WHEN 'gvcn' THEN l.GVCNID WHEN 'khoa' THEN k.DaiDienKhoaID END
                    FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID WHERE l.ID=?
                    """, request, index + 1, roles[index], 20 + index * 220, roles[index], root);
        }
        jdbc.update("INSERT dbo.RLVanBanKy (LopDotID,LoaiVanBan,PhienBanVanBanID,LayoutVersion) VALUES (?,?,?,'drl-dossier-1')", root, kind, version);
    }
}
