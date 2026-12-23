package pbl6.ctsv.mghp.repository.publication;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import pbl6.ctsv.mghp.entity.evaluation.EligibilityBenefit;
import pbl6.ctsv.mghp.entity.intake.MghpRow;
import pbl6.ctsv.mghp.entity.publication.Publication;
import pbl6.ctsv.mghp.entity.publication.PublicationResult;
import pbl6.ctsv.mghp.repository.intake.IntakeRepository;
import pbl6.ctsv.mghp.validator.publication.PublicationRules.DocumentProof;
import pbl6.ctsv.mghp.validator.publication.PublicationRules.StepProof;

import static pbl6.ctsv.mghp.validator.publication.PublicationRules.*;

@Repository
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class PublicationRepository {

    @PersistenceContext
    EntityManager em;

    public final IntakeRepository intake;

    final JdbcTemplate jdbc;

    public PublicationRepository(IntakeRepository intake, JdbcTemplate jdbc) {
        this.intake = intake;
        this.jdbc = jdbc;
    }

    public <T extends MghpRow> T save(T row) {
        em.persist(row);
        em.flush();
        return row;
    }

    public List<Map<String, Object>> rows(String sql, Object... args) {
        return intake.rows(sql, args);
    }

    public Map<String, Object> row(String sql, Object... args) {
        return intake.row(sql, args);
    }

    public List<EligibilityBenefit> benefits(long process, long policy, String scope) {
        return em
            .createQuery("from P08Benefit where processId=:p and policyId=:c and scopeCode=:s",
                    EligibilityBenefit.class)
            .setParameter("p", process)
            .setParameter("c", policy)
            .setParameter("s", scope)
            .getResultList();
    }

    public List<EligibilityBenefit> benefitsForStudent(long student, long policy, String scope) {
        return em.createQuery("from P08Benefit where studentId=:student and policyId=:policy and scopeCode=:scope",
                        EligibilityBenefit.class)
                .setParameter("student", student).setParameter("policy", policy).setParameter("scope", scope)
                .getResultList();
    }

    public boolean sameBenefitRoot(long benefit, long submission) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.mghp_quyen_huong b
                JOIN dbo.mghp_phien_ban_ho_so original ON original.id=b.phien_ban_ho_so_nguon_id
                JOIN dbo.mghp_phien_ban_ho_so supplied ON supplied.id=? AND supplied.ho_so_id=original.ho_so_id
                WHERE b.id=?
                """, Integer.class, submission, benefit) == 1;
    }

    public boolean hasCurrentStudentResult(long student, long semester, String scope) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.mghp_ket_qua_hoc_ky WITH(UPDLOCK,HOLDLOCK,INDEX(ix_mghp_sis_result_student))
                WHERE sinh_vien_id=? AND hoc_ky_id=? AND ma_pham_vi=? AND la_ban_hien_hanh=1
                """, Integer.class, student, semester, scope) > 0;
    }

    public int update(String sql, Object... args) {
        em.flush();
        return jdbc.update(sql, args);
    }

    public long insert(String table, Map<String, Object> values) {
        em.flush();
        var names = new ArrayList<>(values.keySet());
        return jdbc.queryForObject("INSERT dbo." + table + " (" + String.join(",", names) + ") VALUES ("
                + String.join(",", Collections.nCopies(names.size(), "?"))
                + ");SELECT CAST(SCOPE_IDENTITY() AS bigint)", Long.class, values.values().toArray());
    }

    public Publication publication(long version) {
        return em.createQuery("from P12Publication where versionId=:v", Publication.class)
            .setParameter("v", version)
            .getResultStream()
            .findFirst()
            .orElse(null);
    }

    public List<PublicationResult> results(long publication) {
        return em
            .createQuery("from P12Result where lineId in(select id from P10Line where versionId=:v) order by id",
                    PublicationResult.class)
            .setParameter("v", em.find(Publication.class, publication).versionId)
            .getResultList();
    }

    public List<DocumentProof> proofs(long version) {
        var documents = rows(
                """
                        SELECT v.id,v.sha256_tap_du_lieu dataset,l.loai_van_ban type,l.trang_thai linkState,q.trang_thai state,
                         f.sha256 originalHash,q.id requestId
                        FROM dbo.mghp_lien_ket_phien_ban_van_ban l
                        JOIN dbo.phien_ban_van_ban v ON v.id=l.phien_ban_van_ban_dung_chung_id
                        JOIN dbo.tep_dinh_kem f ON f.id=v.tep_goc_id
                        LEFT JOIN dbo.yeu_cau_ky q ON q.phien_ban_van_ban_id=v.id AND q.phien_ban_adapter=N'ctsv-p11-v1'
                        WHERE l.trang_thai=N'current' AND (l.phien_ban_qd_id=? OR l.bien_ban_id IN(SELECT id FROM dbo.mghp_bien_ban WHERE phien_ban_qd_nguon_id=?))
                        ORDER BY l.loai_van_ban,l.id
                        """,
                version, version);
        return documents.stream().map(d -> {
            var steps = rows(
                    """
                            SELECT s.thu_tu_ky n,s.vai_tro_nguoi_ky role,s.nguoi_dung_noi_bo_id actor,s.trang_thai state,
                             n.sha256_van_ban inputHash,n.sha256_pdf_da_ky outputHash,n.trang_thai_chu_ky_phia_ca receiptStatus,
                             a.tep_dinh_kem_id fileId,a.trang_thai_toan_ven integrity,a.trang_thai_kiem_tra_chu_ky crypto,
                             f.sha256 fileHash,f.trang_thai_luu_tru fileState,f.thoi_diem_xoa deleted,f.kieu_phan_phoi delivery,f.loai_tai_nguyen resource
                            FROM dbo.buoc_ky s LEFT JOIN dbo.bien_nhan_ky n ON n.buoc_ky_id=s.id AND n.duoc_chon=1
                            LEFT JOIN dbo.tep_ket_qua_ky a ON a.bien_nhan_ky_id=n.id AND a.yeu_cau_ky_id=s.yeu_cau_ky_id
                            LEFT JOIN dbo.tep_dinh_kem f ON f.id=a.tep_dinh_kem_id
                            WHERE s.yeu_cau_ky_id=? ORDER BY s.thu_tu_ky,s.id
                            """,
                    d.get("requestId"));
            var proofs = steps.stream()
                .map(s -> new StepProof(((Number) s.get("n")).intValue(), (String) s.get("role"),
                        s.get("actor") == null ? 0 : ((Number) s.get("actor")).longValue(),
                        s.get("fileId") == null ? 0 : ((Number) s.get("fileId")).longValue(),
                        (String) s.get("inputHash"), (String) s.get("outputHash"), (String) s.get("receiptStatus"),
                        "available".equals(s.get("fileState")) && s.get("deleted") == null
                                && "authenticated".equals(s.get("delivery")) && "raw".equals(s.get("resource"))
                                && Objects.equals(s.get("fileHash"), s.get("outputHash")),
                        "completed".equals(s.get("state")) && "verified".equals(s.get("integrity"))
                                && "cryptographic_verified".equals(s.get("crypto"))))
                .toList();
            boolean ack = !"quyet_dinh".equals(d.get("type")) || !steps.isEmpty() && !rows(
                    "SELECT id FROM dbo.ghi_nhan_xem_van_ban WHERE phien_ban_van_ban_id=? AND nguoi_nhan_xet_id=? AND loai_nhan_xet=N'pdf_input' AND ket_qua_nhan_xet=N'reviewed' AND ghi_chu=?",
                    d.get("id"), steps.getFirst().get("actor"), d.get("originalHash"))
                .isEmpty();
            return new DocumentProof(((Number) d.get("id")).longValue(), (String) d.get("type"),
                    (String) d.get("dataset"), "current".equals(d.get("linkState")), (String) d.get("state"),
                    (String) d.get("originalHash"), proofs, ack);
        }).toList();
    }

    public String blockReason(long version) {
        return (String) intake.row("SELECT ly_do_chan_cong_bo reason FROM dbo.mghp_phien_ban_qd WHERE id=?", version)
            .get("reason");
    }

    public String portalStatus(Publication pub) {
        var jobs = rows(
                "SELECT trang_thai state,sha256_du_lieu_gui hash,ket_qua_hoc_ky_nguon_id resultId FROM dbo.cong_sv_su_kien_cap_nhat WHERE cong_bo_id=? AND loai_doi_tuong=N'mghp_result'",
                pub.id);
        var results = results(pub.id);
        var expected = results.stream().map(k -> k.id).collect(Collectors.toSet());
        if (results.isEmpty() || jobs.size() != results.size()
                || !jobs.stream()
                    .map(j -> ((Number) j.get("resultId")).longValue())
                    .collect(Collectors.toSet())
                    .equals(expected))
            return "error";
        for (var job : jobs) {
            if (!Objects.equals(pub.hash, job.get("hash")) || "failed".equals(job.get("state")))
                return "error";
            if (!"processed".equals(job.get("state")))
                return "pending";
        }
        var projected = rows(
                "SELECT ket_qua_hoc_ky_id resultId,lan_sua_doi_ket_qua_huong revision FROM dbo.cong_sv_ket_qua_mghp WHERE cong_bo_id=? AND sha256_du_lieu_nguon=?",
                pub.id, pub.hash);
        return projected.size() == results.size() && results.stream()
            .allMatch(k -> projected.stream()
                .anyMatch(p -> Objects.equals(k.id, ((Number) p.get("resultId")).longValue())
                        && k.revision == ((Number) p.get("revision")).intValue())) ? "ready" : "error";
    }

    public List<Map<String, Object>> findCongSvThongTinSvForPortalSource(long student) {
        return rows(
                "SELECT id,mssv studentCode,ho_ten fullName,ma_lop classCode,ma_khoa unitCode,ma_chuong_trinh programCode,thoi_diem_dong_bo observedAt FROM dbo.cong_sv_thong_tin_sv WHERE sinh_vien_nguon_id=?",
                student);
    }

    public List<Map<String, Object>> findKetQuaHocKyForPortalResults(long student, String semester,
            String semesterValue, Object value4) {
        return rows(
                """
                        SELECT k.id FROM dbo.mghp_ket_qua_hoc_ky k JOIN dbo.mghp_dong_qd l ON l.id=k.dong_qd_id
                        JOIN dbo.mghp_cong_bo p ON p.phien_ban_qd_id=l.phien_ban_qd_id JOIN dbo.hoc_ky h ON h.id=k.hoc_ky_id
                        WHERE k.sinh_vien_id=? AND (? IS NULL OR h.ma=?) AND NOT EXISTS(
                         SELECT 1 FROM dbo.cong_sv_ket_qua_mghp c WHERE c.ket_qua_hoc_ky_id=k.id AND c.sinh_vien_id=? AND c.cong_bo_id=p.id AND c.sha256_du_lieu_nguon=p.sha256_tap_du_lieu AND c.lan_sua_doi_ket_qua_huong=k.lan_sua_doi)
                        """,
                student, semester, semesterValue, value4);
    }

    public List<Map<String, Object>> findCongSvKetQuaMghpForPortalResults(Object value1, long student, String semester,
            String semesterValue) {
        return rows(
                """
                        SELECT c.ma_ket_qua_huong benefitCode,c.lan_sua_doi_ket_qua_huong revision,c.ma_hoc_ky semesterCode,c.ten_hoc_ky semesterName,COALESCE(c.nam_hoc,h.nam_hoc_nguon) year,CONVERT(varchar(20),h.id) semesterId,CONVERT(varchar(20),rd.id) roundId,rd.ten roundName,
                         c.ma_qua_trinh_hoc processCode,c.chuong_trinh_dao_tao_id programId,c.ten_chuong_trinh_luc_chot programName,c.ma_pham_vi scopeCode,c.ma_chinh_sach policyCode,c.ten_chinh_sach policyName,c.ty_le_giam rate,c.loai_huong operation,
                         c.la_ban_hien_hanh currentFlag,c.ma_qd decisionCode,c.so_qd decisionNumber,c.ngay_qd decisionDate,c.thoi_diem_cong_bo publishedAt,c.ghi_chu_cong_khai publicNote,k.dong_qd_id lineId
                        FROM dbo.cong_sv_ket_qua_mghp c JOIN dbo.mghp_ket_qua_hoc_ky k ON k.id=c.ket_qua_hoc_ky_id
                        JOIN dbo.mghp_cong_bo p ON p.id=c.cong_bo_id AND p.sha256_tap_du_lieu=c.sha256_du_lieu_nguon
                        JOIN dbo.hoc_ky h ON h.id=k.hoc_ky_id JOIN dbo.mghp_phien_ban_qd qv ON qv.id=p.phien_ban_qd_id JOIN dbo.mghp_quyet_dinh root ON root.id=qv.quyet_dinh_id JOIN dbo.mghp_dot_xet rd ON rd.id=root.dot_xet_id
                        WHERE c.sinh_vien_id=? AND k.sinh_vien_id=? AND (? IS NULL OR c.ma_hoc_ky=?) ORDER BY c.thoi_diem_cong_bo DESC,c.id DESC
                        """,
                value1, student, semester, semesterValue);
    }

    public Map<String, Object> findDotXetForPublicationContext(Long roundId) {
        return row(
                "SELECT d.id,d.ma_dot_xet code,d.ten name,d.hoc_ky_id semesterId,d.trang_thai status,d.thoi_diem_hoan_tat completedAt,d.cong_bo_hoan_tat_id completionPublicationId,p.nguoi_cong_bo_id completedByUserId,d.cong_bo_du_kien_tu publicationPlannedStartAt,d.cong_bo_du_kien_den publicationPlannedEndAt FROM dbo.mghp_dot_xet d LEFT JOIN dbo.mghp_cong_bo p ON p.id=d.cong_bo_hoan_tat_id WHERE d.id=?",
                roundId);
    }

    public List<Map<String, Object>> findTepDinhKemForPublicationContext(Long file) {
        return rows(
                "SELECT id,ten_tep fileName,kich_thuoc_tep size,sha256,kieu_noi_dung contentType FROM dbo.tep_dinh_kem WHERE id=?",
                file);
    }

    public List<Map<String, Object>> findPhienBanQdForPublicationList(long semester, Long round, Long roundValue) {
        return rows(
                """
                        SELECT v.id FROM dbo.mghp_phien_ban_qd v JOIN dbo.mghp_quyet_dinh q ON q.id=v.quyet_dinh_id
                        JOIN dbo.mghp_dot_xet d ON d.id=q.dot_xet_id
                        WHERE d.hoc_ky_id=? AND (? IS NULL OR d.id=?) AND NOT EXISTS(SELECT 1 FROM dbo.mghp_phien_ban_qd newer WHERE newer.quyet_dinh_id=q.id AND newer.lan_sua_doi>v.lan_sua_doi)
                        ORDER BY q.id DESC
                        """,
                semester, round, roundValue);
    }

    public List<Map<String, Object>> findHocKyForPublicationValidateRound(long semester) {
        return rows("SELECT id FROM dbo.hoc_ky WHERE id=?", semester);
    }

    public List<Map<String, Object>> findDotXetForPublicationValidateRound(Long round, long semester) {
        return rows("SELECT id FROM dbo.mghp_dot_xet WHERE id=? AND hoc_ky_id=?", round, semester);
    }

    public List<Map<String, Object>> findKhoangHuongForPublicationPublicPeriods(long line) {
        return rows(
                "SELECT ngay_bat_dau dateFrom,ngay_ket_thuc dateTo,ty_le_giam rate FROM dbo.mghp_khoang_huong WHERE dong_qd_id=? ORDER BY ngay_bat_dau,id",
                line);
    }

    public List<Map<String, Object>> findCongBoForPublicationPublish(String code) {
        return rows("SELECT id FROM dbo.mghp_cong_bo WHERE ma_cong_bo=?", code);
    }

    public List<Map<String, Object>> findKetQuaHocKyForPublicationPublish(Long processId, Long semesterId,
            String scope) {
        return rows(
                "SELECT id FROM dbo.mghp_ket_qua_hoc_ky WITH(UPDLOCK,HOLDLOCK) WHERE qua_trinh_hoc_id=? AND hoc_ky_id=? AND ma_pham_vi=? AND la_ban_hien_hanh=1",
                processId, semesterId, scope);
    }

    public List<Map<String, Object>> findPhienBanHoSoForPublicationPublish(long version) {
        return rows(
                "SELECT DISTINCT COALESCE(e.ho_so_nguon_id,(SELECT ho_so_id FROM dbo.mghp_phien_ban_ho_so WHERE id=e.phien_ban_cap_nhat_minh_chung_id)) root FROM dbo.mghp_ung_vien_phien_ban_qd c JOIN dbo.mghp_danh_gia_dieu_kien e ON e.id=c.danh_gia_dieu_kien_id WHERE c.phien_ban_qd_id=? AND c.trang_thai_lua_chon=N'deferred' ",
                version);
    }

    public Map<String, Object> findSinhVienForPublicationNotify(long student) {
        return row("SELECT nguoi_dung_id id FROM dbo.sinh_vien WHERE id=?", student);
    }

    public List<Map<String, Object>> findSinhVienForPublicationWorkerTick() {
        return rows(
                """
                        SELECT TOP(100) s.id FROM dbo.sinh_vien s LEFT JOIN dbo.cong_sv_thong_tin_sv p ON p.sinh_vien_nguon_id=s.id
                        LEFT JOIN dbo.lop_sinh_hoat l ON l.id=s.lop_hien_tai_id LEFT JOIN dbo.don_vi d ON d.id=s.khoa_quan_ly_hien_tai_id
                        LEFT JOIN dbo.chuong_trinh_dao_tao c ON c.id=s.chuong_trinh_hien_tai_id
                        WHERE s.thoi_diem_xoa IS NULL AND (p.id IS NULL OR EXISTS(SELECT s.mssv,s.ho_ten,l.ma,d.ma,c.ma EXCEPT SELECT p.mssv,p.ho_ten,p.ma_lop,p.ma_khoa,p.ma_chuong_trinh)) ORDER BY s.id
                        """);
    }

    public List<Map<String, Object>> findCongSvSuKienCapNhatForPublicationWorkerTick(OffsetDateTime value1) {
        return rows(
                "SELECT TOP(25) id FROM dbo.cong_sv_su_kien_cap_nhat WHERE phien_ban_bo_chieu=N'ctsv-p12-v1' AND loai_doi_tuong=N'mghp_result' AND trang_thai IN(N'pending',N'failed') AND COALESCE(so_lan_thu,0)<5 AND (thoi_diem_thu_lai_tiep IS NULL OR thoi_diem_thu_lai_tiep<=?) ORDER BY id",
                value1);
    }

    public List<Map<String, Object>> findCongBoForPublicationWorkerTick() {
        return rows(
                "SELECT TOP(25) p.id FROM dbo.mghp_cong_bo p JOIN dbo.mghp_phien_ban_qd v ON v.id=p.phien_ban_qd_id JOIN dbo.mghp_quyet_dinh q ON q.id=v.quyet_dinh_id JOIN dbo.mghp_dot_xet d ON d.id=q.dot_xet_id WHERE d.trang_thai=N'closed' AND d.thoi_diem_dong_xet IS NOT NULL AND p.tep_bb_da_ky_id IS NOT NULL AND p.tep_qd_da_ky_id IS NOT NULL ORDER BY p.id");
    }

    public Map<String, Object> findCongSvSuKienCapNhatForPublicationWorkerProcess(long id) {
        return row("SELECT cong_bo_id publicationId FROM dbo.cong_sv_su_kien_cap_nhat WHERE id=?", id);
    }

    public List<Map<String, Object>> findChinhSachForPublicationWorkerLock() {
        return rows("SELECT TOP(1) id FROM dbo.mghp_chinh_sach");
    }

    public List<Map<String, Object>> findCongSvThongTinSvForPublicationWorkerProfile(long student) {
        return rows("SELECT id FROM dbo.cong_sv_thong_tin_sv WHERE sinh_vien_nguon_id=?", student);
    }

    public Map<String, Object> findSinhVienForPublicationWorkerProfile(long student) {
        return row(
                "SELECT s.mssv,s.ho_ten,l.ma classCode,d.ma unitCode,c.ma programCode FROM dbo.sinh_vien s LEFT JOIN dbo.lop_sinh_hoat l ON l.id=s.lop_hien_tai_id LEFT JOIN dbo.don_vi d ON d.id=s.khoa_quan_ly_hien_tai_id LEFT JOIN dbo.chuong_trinh_dao_tao c ON c.id=s.chuong_trinh_hien_tai_id WHERE s.id=?",
                student);
    }

    public Map<String, Object> findCongSvSuKienCapNhatForPublicationWorkerApply(long id) {
        return row(
                "SELECT * FROM dbo.cong_sv_su_kien_cap_nhat WITH(UPDLOCK,HOLDLOCK) WHERE id=? AND phien_ban_bo_chieu=N'ctsv-p12-v1'",
                id);
    }

    public List<Map<String, Object>> findPolicyContentRevisionForPublicationWorkerApply(Object value1) {
        return rows(
                """
                        SELECT k.*,p.id publicationId,p.sha256_tap_du_lieu datasetHash,p.thoi_diem_cong_bo publishedAt,p.ghi_chu_cong_khai publicNote,
                         h.ma semesterCode,h.ten semesterName,h.nam_hoc_nguon yearName,t.ma_qua_trinh_hoc processCode,
                         JSON_VALUE(e.du_lieu_dao_tao_nguon,'$.program.name') programName,
                         COALESCE((SELECT cr.code_snapshot FROM dbo.mghp_policy_content_revision cr WHERE cr.physical_id=pv.id),c.ma) policyCode,COALESCE((SELECT c.business_number FROM dbo.mghp_policy_content_revision cr JOIN dbo.mghp_policy_version_config c ON c.id=cr.configuration_id WHERE cr.physical_id=pv.id),pv.phien_ban) policyRevision,l.ten_chinh_sach_luc_chot policyName,
                         v.ma_qd_luc_chot decisionCode,v.lan_sua_doi decisionRevision,v.so_qd_luc_chot decisionNumber,v.ngay_qd_luc_chot decisionDate
                        FROM dbo.mghp_ket_qua_hoc_ky k JOIN dbo.mghp_dong_qd l ON l.id=k.dong_qd_id
                        JOIN dbo.mghp_phien_ban_qd v ON v.id=l.phien_ban_qd_id JOIN dbo.mghp_cong_bo p ON p.phien_ban_qd_id=v.id
                        JOIN dbo.hoc_ky h ON h.id=k.hoc_ky_id LEFT JOIN dbo.qua_trinh_theo_hoc t ON t.id=k.qua_trinh_hoc_id
                        LEFT JOIN dbo.mghp_danh_gia_dieu_kien e ON e.id=l.danh_gia_dieu_kien_id
                        LEFT JOIN dbo.mghp_phien_ban_chinh_sach pv ON pv.id=k.phien_ban_chinh_sach_id LEFT JOIN dbo.mghp_chinh_sach c ON c.id=pv.chinh_sach_id
                        WHERE k.id=?
                        """,
                value1);
    }

    public List<Map<String, Object>> findCongSvKetQuaMghpForPublicationWorkerApply(Object value1) {
        return rows(
                "SELECT lan_sua_doi_ket_qua_huong revision,sha256_du_lieu_nguon hash FROM dbo.cong_sv_ket_qua_mghp WHERE ket_qua_hoc_ky_id=?",
                value1);
    }

    public List<Map<String, Object>> findKetQuaHocKyForPublicationWorkerApply(Object value1, Object value2) {
        return rows("SELECT id FROM dbo.mghp_ket_qua_hoc_ky WHERE ma_ket_qua_huong=? AND lan_sua_doi>?", value1,
                value2);
    }

    public static final String RESULT_SQL = """
            SELECT k.id resultId,k.ma_ket_qua_huong benefitCode,k.lan_sua_doi revision,k.sinh_vien_id studentId,k.chuong_trinh_dao_tao_id programId,JSON_VALUE(e.du_lieu_dao_tao_nguon,'$.program.name') programName,k.ma_pham_vi scopeCode,k.ty_le_giam rate,k.loai_thao_tac operation,k.la_ban_hien_hanh currentFlag,k.dong_qd_id lineId,
             h.ma semesterCode,h.ten semesterName,h.nam_hoc_nguon yearName,t.ma_qua_trinh_hoc processCode,COALESCE((SELECT cr.code_snapshot FROM dbo.mghp_policy_content_revision cr WHERE cr.physical_id=pv.id),c.ma) policyCode,l.ten_chinh_sach_luc_chot policyName,l.mssv_luc_chot studentCode,l.ho_ten_luc_chot fullName,l.ma_lop_luc_chot classCode,
             v.ma_qd_luc_chot decisionCode,v.so_qd_luc_chot decisionNumber,v.ngay_qd_luc_chot decisionDate,p.thoi_diem_cong_bo publishedAt,p.ghi_chu_cong_khai publicNote,v.id decisionVersionId,q.dot_xet_id roundId,d.ten roundName
            FROM dbo.mghp_ket_qua_hoc_ky k JOIN dbo.mghp_dong_qd l ON l.id=k.dong_qd_id JOIN dbo.mghp_phien_ban_qd v ON v.id=l.phien_ban_qd_id
            JOIN dbo.mghp_cong_bo p ON p.phien_ban_qd_id=v.id JOIN dbo.mghp_quyet_dinh q ON q.id=v.quyet_dinh_id JOIN dbo.mghp_dot_xet d ON d.id=q.dot_xet_id
            JOIN dbo.hoc_ky h ON h.id=k.hoc_ky_id LEFT JOIN dbo.qua_trinh_theo_hoc t ON t.id=k.qua_trinh_hoc_id
            LEFT JOIN dbo.mghp_danh_gia_dieu_kien e ON e.id=l.danh_gia_dieu_kien_id
            LEFT JOIN dbo.mghp_phien_ban_chinh_sach pv ON pv.id=k.phien_ban_chinh_sach_id LEFT JOIN dbo.mghp_chinh_sach c ON c.id=pv.chinh_sach_id
            """;

    public List<Map<String, Object>> findPublishedResults(long semester, Long round) {
        return rows(RESULT_SQL
                + " WHERE k.la_ban_hien_hanh=1 AND k.hoc_ky_id=? AND (? IS NULL OR q.dot_xet_id=?) ORDER BY p.thoi_diem_cong_bo DESC,k.id DESC",
                semester, round, round);
    }

    public long insertRecordsForPublicationApply(Map<String, Object> value1) {
        return insert("cong_sv_su_kien_cap_nhat", value1);
    }

    public int updateCongSvSuKienCapNhatForPublicationWorkerProcess(OffsetDateTime value1, long id) {
        return update(
                "UPDATE dbo.cong_sv_su_kien_cap_nhat SET trang_thai=N'failed',so_lan_thu=COALESCE(so_lan_thu,0)+1,ma_loi=N'PORTAL_PROJECTION_FAILED',loi_gan_nhat=N'Không áp dụng được kết quả; giữ nguồn công bố để kiểm tra và thử lại.',thoi_diem_thu_lai_tiep=? WHERE id=? AND trang_thai<>N'processed'",
                value1, id);
    }

    public int updateCongSvThongTinSvForPublicationWorkerProfile(Object value1, Object value2, Object value3,
            Object value4, Object value5, OffsetDateTime value6, long id, Object value8, Object value9, Object value10,
            Object value11, Object value12) {
        return update(
                "UPDATE dbo.cong_sv_thong_tin_sv SET mssv=?,ho_ten=?,ma_lop=?,ma_khoa=?,ma_chuong_trinh=?,lan_sua_doi_danh_ba=COALESCE(lan_sua_doi_danh_ba,0)+1,thoi_diem_dong_bo=? WHERE id=? AND EXISTS(SELECT ?,?,?,?,? EXCEPT SELECT mssv,ho_ten,ma_lop,ma_khoa,ma_chuong_trinh)",
                value1, value2, value3, value4, value5, value6, id, value8, value9, value10, value11, value12);
    }

    public long insertRecordsForPublicationWorkerProfile(Map<String, Object> value1) {
        return insert("cong_sv_thong_tin_sv", value1);
    }

    public int updateCongSvKetQuaMghpForPublicationWorkerApply(long profile, Object value2, Object value3,
            Object value4) {
        if (value2 == null) return update(
                "UPDATE dbo.cong_sv_ket_qua_mghp SET la_ban_hien_hanh=0 WHERE sinh_vien_id=? AND ma_hoc_ky=? AND ma_pham_vi=? AND la_ban_hien_hanh=1",
                profile, value3, value4);
        return update(
                "UPDATE dbo.cong_sv_ket_qua_mghp SET la_ban_hien_hanh=0 WHERE sinh_vien_id=? AND ma_qua_trinh_hoc=? AND ma_hoc_ky=? AND ma_pham_vi=? AND la_ban_hien_hanh=1",
                profile, value2, value3, value4);
    }

    public long insertRecordsForPublicationWorkerApply(Map<String, Object> value1) {
        return insert("cong_sv_ket_qua_mghp", value1);
    }

    public int updateCongSvSuKienCapNhatForPublicationWorkerApply(OffsetDateTime value1, long id) {
        return update(
                "UPDATE dbo.cong_sv_su_kien_cap_nhat SET trang_thai=N'processed',so_lan_thu=COALESCE(so_lan_thu,0)+1,thoi_diem_xu_ly=?,thoi_diem_thu_lai_tiep=NULL,ma_loi=NULL,loi_gan_nhat=NULL WHERE id=?",
                value1, id);
    }

}
