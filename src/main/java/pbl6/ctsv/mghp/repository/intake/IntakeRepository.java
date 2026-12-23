package pbl6.ctsv.mghp.repository.intake;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.sql.Date;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.entity.intake.IntakeApplication;
import pbl6.ctsv.mghp.entity.intake.IntakeDocument;
import pbl6.ctsv.mghp.entity.intake.IntakeEvidenceLink;
import pbl6.ctsv.mghp.entity.intake.IntakeNotification;
import pbl6.ctsv.mghp.entity.intake.IntakeRecipient;
import pbl6.ctsv.mghp.entity.intake.IntakeSubmission;
import pbl6.ctsv.mghp.entity.intake.IntakeSupplement;
import pbl6.ctsv.mghp.entity.intake.MghpRow;
import pbl6.ctsv.mghp.validator.intake.IntakeRules;

@Repository
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class IntakeRepository {

    @PersistenceContext
    private EntityManager em;

    private final JdbcTemplate jdbc;

    public IntakeRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public <T extends MghpRow> T save(T row) {
        em.persist(row);
        return row;
    }

    public void flush() {
        em.flush();
    }

    public boolean terminalReview(long application) {
        return !rows("""
                SELECT e.id FROM dbo.mghp_danh_gia_dieu_kien e
                WHERE e.ho_so_nguon_id=? AND e.trang_thai_xu_ly=N'confirmed'
                AND e.ngu_canh_minh_chung_id IS NULL AND e.la_ban_hien_hanh=1 AND e.ket_qua=N'khong_dat'
                """, application).isEmpty();
    }

    public <T> T find(Class<T> type, long id) {
        return em.find(type, id);
    }

    public void lockOperation(UUID operation) {
        int result = jdbc.queryForObject(
                """
                        DECLARE @result int;
                        EXEC @result=sys.sp_getapplock @Resource=?, @LockMode='Exclusive', @LockOwner='Transaction', @LockTimeout=5000;
                        SELECT @result
                        """,
                Integer.class, "ctsv.mghp.submit." + operation);
        if (result < 0)
            throw new IntakeProblem(503, "DEPENDENCY_UNAVAILABLE", "request");
    }

    public IntakeApplication root(long id) {
        var locks = jdbc.query("SELECT id FROM dbo.mghp_ho_so WITH(UPDLOCK,HOLDLOCK) WHERE id=?",
                (r, n) -> r.getLong(1), id);
        if (locks.isEmpty())
            throw IntakeProblem.missing();
        return em.find(IntakeApplication.class, id);
    }

    public IntakeApplication root(Long id, long round, long process, long policy) {
        if (id != null)
            return root(id.longValue());
        var ids = jdbc.query("""
                SELECT id FROM dbo.mghp_ho_so WITH(UPDLOCK,HOLDLOCK)
                WHERE dot_xet_id=? AND qua_trinh_hoc_id=? AND chinh_sach_id=?
                """, (r, n) -> r.getLong(1), round, process, policy);
        return ids.isEmpty() ? null : em.find(IntakeApplication.class, ids.getFirst());
    }

    public IntakeApplication applicationForStudent(long roundId, long studentId, long policyId) {
        var ids = jdbc.query("""
                SELECT id FROM dbo.mghp_ho_so WITH(UPDLOCK,HOLDLOCK,INDEX(ix_mghp_sis_application_identity))
                WHERE dot_xet_id=? AND sinh_vien_id=? AND chinh_sach_id=?
                """, (row, index) -> row.getLong(1), roundId, studentId, policyId);
        return ids.isEmpty() ? null : em.find(IntakeApplication.class, ids.getFirst());
    }

    public void change(IntakeApplication root, String next, OffsetDateTime now, String reason) {
        em.flush();
        if (jdbc.update("""
                UPDATE dbo.mghp_ho_so SET trang_thai=?,thoi_diem_cap_nhat=?,
                    ly_do_rut_ho_so=CASE WHEN ?='withdrawn' THEN ? ELSE ly_do_rut_ho_so END
                WHERE id=? AND phien_ban_ky_thuat=?
                """, next, now, next, reason, root.id, root.fence) != 1)
            throw new IntakeProblem(412, "VERSION_CONFLICT", "If-Match");
        em.refresh(root);
    }

    public List<IntakeSubmission> versions(long id) {
        return children(IntakeSubmission.class, "applicationId", id, "revision desc,id desc");
    }

    public IntakeSupplement supplement(long id) {
        if (rows("SELECT id FROM dbo.mghp_yeu_cau_bo_sung WITH(UPDLOCK,HOLDLOCK) WHERE id=?", id).isEmpty())
            throw IntakeProblem.missing();
        return em.find(IntakeSupplement.class, id);
    }

    public void changeSupplement(IntakeSupplement row, String state, OffsetDateTime deadline,
            OffsetDateTime respondedAt, OffsetDateTime closedAt) {
        em.flush();
        if (jdbc.update("""
                UPDATE dbo.mghp_yeu_cau_bo_sung SET trang_thai=?,han_xu_ly=?,thoi_diem_nhan_phan_hoi=?,thoi_diem_dong=?
                WHERE id=? AND phien_ban_ky_thuat=?
                """, state, deadline, respondedAt, closedAt, row.id, row.fence) != 1)
            throw new IntakeProblem(412, "VERSION_CONFLICT", "If-Match");
        em.refresh(row);
    }

    public IntakeSubmission replay(UUID operation) {
        return em.createQuery("from P06Submission where operationId=:operation", IntakeSubmission.class)
            .setParameter("operation", operation)
            .getResultList()
            .stream()
            .findFirst()
            .orElse(null);
    }

    public <T extends MghpRow> List<T> children(Class<T> type, String field, long id, String order) {
        return em.createQuery("from " + em.getMetamodel().entity(type).getName() + " where " + field + "=:id order by " + order, type)
            .setParameter("id", id)
            .getResultList();
    }

    public Long fileId(IntakeDocument document) {
        var links = children(IntakeEvidenceLink.class, "documentId", document.id, "id");
        if (links.size() != 1)
            throw new IllegalStateException("Invalid evidence link count");
        return links.getFirst().fileId;
    }

    public boolean confirmed(IntakeApplication root) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.mghp_danh_gia_dieu_kien WITH(UPDLOCK,HOLDLOCK)
                WHERE trang_thai_xu_ly='confirmed' AND (ho_so_nguon_id=? OR phien_ban_ho_so_nguon_id IN
                  (SELECT id FROM dbo.mghp_phien_ban_ho_so WHERE ho_so_id=?))
                """, Integer.class, root.id, root.id) > 0;
    }

    public Map<String, Object> row(String sql, Object... parameters) {
        var rows = rows(sql, parameters);
        if (rows.isEmpty())
            throw IntakeProblem.missing();
        return rows.getFirst();
    }

    public List<Map<String, Object>> rows(String sql, Object... parameters) {
        return jdbc.query(sql, (r, n) -> {
            var result = new LinkedHashMap<String, Object>();
            for (int i = 1; i <= r.getMetaData().getColumnCount(); i++) {
                Object value = r.getObject(i);
                if (value instanceof Date date)
                    value = date.toLocalDate();
                else if (value != null && "datetimeoffset".equalsIgnoreCase(r.getMetaData().getColumnTypeName(i))) {
                    value = r.getObject(i, OffsetDateTime.class);
                }
                result.put(r.getMetaData().getColumnLabel(i), value);
            }
            return result;
        }, parameters);
    }

    public Map<String, Object> student(long student) {
        return row(
                """
                        SELECT s.id,s.mssv studentCode,s.ho_ten fullName,s.so_cccd citizenId,s.ngay_sinh birthDate,
                            d.ten birthPlace,s.gioi_tinh gender,s.dan_toc_id ethnicityId,s.lop_hien_tai_id classId,
                            s.khoa_hoc_hien_tai_id cohortId,s.khoa_quan_ly_hien_tai_id managementUnitId,
                            CAST(NULL AS nvarchar(max)) permanentAddress,s.so_dien_thoai phoneNumber,s.thoi_diem_dong_bo observedAt
                        FROM dbo.sinh_vien s LEFT JOIN dbo.dia_phuong d ON d.id=s.noi_sinh_id WHERE s.id=? AND s.thoi_diem_xoa IS NULL
                        """,
                student);
    }

    public List<Map<String, Object>> processes(long student) {
        return rows(
                """
                        SELECT p.id,p.ma_qua_trinh_hoc code,p.chuong_trinh_dao_tao_id programId,p.khoa_hoc_id cohortId,p.hoc_ky_bat_dau_id startSemesterId,
                            p.trang_thai_doi_chieu verificationStatus,c.ten programName,k.ma cohortCode
                        FROM dbo.qua_trinh_theo_hoc p LEFT JOIN dbo.chuong_trinh_dao_tao c ON c.id=p.chuong_trinh_dao_tao_id
                            LEFT JOIN dbo.khoa_hoc k ON k.id=p.khoa_hoc_id WHERE p.sinh_vien_id=? ORDER BY p.id
                        """,
                student);
    }

    public String fileHash(long owner, long file, IntakeApplication root) {
        var stored = row("""
                SELECT f.nguoi_so_huu_id owner,f.trang_thai_luu_tru state,f.kieu_noi_dung mime,f.sha256 hash,
                    f.thoi_diem_xoa deleted,f.kich_thuoc_tep size,f.pham_vi_hien_thi fileScope,
                    (SELECT COUNT(*) FROM dbo.luot_tai_tep u WHERE u.tep_id=f.id AND u.loai_tep='evidence'
                       AND u.trang_thai='committed' AND u.nguoi_dung_id=f.nguoi_so_huu_id) evidence
                FROM dbo.tep_dinh_kem f WITH(UPDLOCK,HOLDLOCK) WHERE f.id=?
                """, file);
        if (!Objects.equals(stored.get("owner"), owner))
            throw IntakeProblem.missing();
        if (stored.get("fileScope") instanceof String scope && scope.startsWith("module:")
                && !IntakeRules.FILE_SCOPE.equals(scope))
            throw IntakeProblem.missing();
        if (!"available".equals(stored.get("state")) || !"application/pdf".equals(stored.get("mime"))
                || stored.get("deleted") != null || !(stored.get("size") instanceof Long size) || size < 1
                || size > 10_000_000 || !(stored.get("hash") instanceof String hash) || !hash.matches("[0-9a-f]{64}")
                || ((Number) stored.get("evidence")).intValue() != 1)
            throw IntakeProblem.conflict("SUBMISSION_NOT_ALLOWED");
        int other = jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.mghp_tep_minh_chung l
                JOIN dbo.mghp_giay_to_ho_so g ON g.id=l.giay_to_ho_so_id
                JOIN dbo.mghp_phien_ban_ho_so v ON v.id=g.phien_ban_ho_so_id
                WHERE l.tep_dinh_kem_id=? AND v.ho_so_id<>?
                """, Integer.class, file, root.id);
        if (other > 0)
            throw IntakeProblem.conflict("SUBMISSION_NOT_ALLOWED");
        return hash;
    }

    public List<Map<String, Object>> findDotXetForApplicationForm(long roundId) {
        return rows("""
                SELECT id FROM dbo.mghp_dot_xet WHERE id=? AND trang_thai IN ('open','closed','completed')
                """, roundId);
    }

    public Map<String, Object> findSinhVienForApplicationList(Long studentId) {
        return row("SELECT mssv studentCode,ho_ten fullName FROM dbo.sinh_vien WHERE id=?", studentId);
    }

    public Map<String, Object> findDotXetForApplicationDetail(Long roundId) {
        return row(
                "SELECT r.ten roundName,h.id semesterId,h.ma semesterCode,h.ten semesterName FROM dbo.mghp_dot_xet r JOIN dbo.hoc_ky h ON h.id=r.hoc_ky_id WHERE r.id=?",
                roundId);
    }

    public List<Map<String, Object>> findDanTocForApplicationPersistSubmission(Long ethnicityId, Long classId,
            Long cohortId, Long managementUnitId) {
        return rows("""
                SELECT e.ten ethnicity,l.ma classCode,k.ma cohortCode,d.ten unit
                FROM dbo.dan_toc e CROSS JOIN dbo.lop_sinh_hoat l CROSS JOIN dbo.khoa_hoc k CROSS JOIN dbo.don_vi d
                WHERE e.id=? AND l.id=? AND k.id=? AND d.id=?
                """, ethnicityId, classId, cohortId, managementUnitId);
    }

    public List<Map<String, Object>> findDanTocForApplicationPersistSubmission2(Long ethnicityId) {
        return rows("SELECT id FROM dbo.dan_toc WHERE id=?", ethnicityId);
    }

    public List<Map<String, Object>> findDonViForApplicationPersistSubmission(Long workplaceUnitId) {
        return rows("SELECT id FROM dbo.don_vi WHERE id=?", workplaceUnitId);
    }

    public List<Map<String, Object>> findHocKyForApplicationPersistSubmission(long semester) {
        return rows("SELECT id FROM dbo.hoc_ky WHERE id=?", semester);
    }

    public Map<String, Object> findSinhVienForApplicationWithdraw(Long studentId) {
        return row("SELECT nguoi_dung_id FROM dbo.sinh_vien WHERE id=?", studentId);
    }

    public Map<String, Object> findHoSoForApplicationConclude(long id) {
        return row("SELECT dot_xet_id FROM dbo.mghp_ho_so WHERE id=?", id);
    }

    public Map<String, Object> findSinhVienForApplicationConclude(Long studentId) {
        return row("SELECT nguoi_dung_id FROM dbo.sinh_vien WHERE id=?", studentId);
    }

    public List<Map<String, Object>> findDotXetForApplicationAvailableRound(long id) {
        return rows("SELECT id FROM dbo.mghp_dot_xet WHERE id=? AND trang_thai IN ('open','closed','completed')", id);
    }

    public List<Map<String, Object>> findDanhGiaDieuKienForDocumentReviewContext(long id, long idValue) {
        return rows(
                """
                        SELECT id,so_phien_ban_danh_gia revision,trang_thai_xu_ly status,ket_qua result,
                               hoc_ky_ap_dung_id semesterId,phien_ban_chinh_sach_id policyVersionId,
                               qua_trinh_hoc_id processId,ma_pham_vi scopeCode
                        FROM dbo.mghp_danh_gia_dieu_kien
                        WHERE ngu_canh_minh_chung_id IS NULL AND (ho_so_nguon_id=? OR phien_ban_ho_so_nguon_id IN (SELECT id FROM dbo.mghp_phien_ban_ho_so WHERE ho_so_id=?))
                        ORDER BY so_phien_ban_danh_gia DESC,id DESC
                        """,
                id, idValue);
    }

    public Map<String, Object> findGiayToHoSoForDocumentReviewCheck(long id) {
        return row(
                """
                        SELECT v.ho_so_id FROM dbo.mghp_giay_to_ho_so d JOIN dbo.mghp_phien_ban_ho_so v ON v.id=d.phien_ban_ho_so_id
                        WHERE d.id=?
                        """,
                id);
    }

    public Map<String, Object> findGiayToBatBuocForDocumentReviewNotApplicable(Long requirementId) {
        return row("SELECT tuoi_toi_da_giay_to_theo_ngay FROM dbo.mghp_giay_to_bat_buoc WHERE id=?", requirementId);
    }

    public List<Map<String, Object>> findNguoiNhanThongBaoForInboxRead(long actor, long id, OffsetDateTime now) {
        return rows(
                """
                        SELECT r.id FROM dbo.nguoi_nhan_thong_bao r WITH(UPDLOCK,HOLDLOCK) JOIN dbo.thong_bao n ON n.id=r.thong_bao_id
                        WHERE r.nguoi_dung_id=? AND n.id=? AND n.trang_thai='published' AND n.thoi_diem_cong_bo<=?
                        """,
                actor, id, now);
    }

    public Map<String, Object> findHoSoForOnlineChecklistSave(long id) {
        return row(
                "SELECT TOP(1) COALESCE(v.dot_tiep_nhan_id,h.dot_xet_id) roundId FROM dbo.mghp_ho_so h JOIN dbo.mghp_phien_ban_ho_so v ON v.ho_so_id=h.id WHERE h.id=? ORDER BY v.lan_sua_doi DESC,v.id DESC",
                id);
    }

    public List<Map<String, Object>> findNguCanhCapNhatMinhChungForReviewContinuationReceive(long rootId, Object value2,
            Object value3) {
        return rows(
                "SELECT TOP(1) id,so_vong sequence FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung WHERE ho_so_id=? AND hoc_ky_id=? AND ma_pham_vi=? ORDER BY so_vong DESC",
                rootId, value2, value3);
    }

    public List<Map<String, Object>> findCanCuDanhGiaForReviewContinuationReceive(Long evaluationId) {
        return rows(
                "SELECT DISTINCT d.giay_to_bat_buoc_id id FROM dbo.mghp_can_cu_danh_gia a JOIN dbo.mghp_giay_to_ho_so d ON d.id=a.giay_to_ho_so_id WHERE a.danh_gia_dieu_kien_id=?",
                evaluationId);
    }

    public Map<String, Object> findSinhVienForReviewContinuationNotify(Long studentId) {
        return row("SELECT nguoi_dung_id id FROM dbo.sinh_vien WHERE id=?", studentId);
    }

    public List<Map<String, Object>> findUngVienPhienBanQdForReviewContinuationHistory(long root) {
        return rows(
                """
                        SELECT DISTINCT q.dot_xet_id roundId,round.ten roundName,v.id versionId,v.lan_sua_doi revision,candidate.danh_gia_dieu_kien_id evaluationId,
                        candidate.trang_thai_lua_chon councilResult,candidate.ly_do reason,pub.thoi_diem_cong_bo publishedAt
                        FROM dbo.mghp_ung_vien_phien_ban_qd candidate JOIN dbo.mghp_danh_gia_dieu_kien e ON e.id=candidate.danh_gia_dieu_kien_id
                        JOIN dbo.mghp_phien_ban_qd v ON v.id=candidate.phien_ban_qd_id JOIN dbo.mghp_quyet_dinh q ON q.id=v.quyet_dinh_id
                        JOIN dbo.mghp_dot_xet round ON round.id=q.dot_xet_id LEFT JOIN dbo.mghp_cong_bo pub ON pub.phien_ban_qd_id=v.id
                        WHERE COALESCE(e.ho_so_nguon_id,(SELECT ho_so_id FROM dbo.mghp_phien_ban_ho_so WHERE id=e.phien_ban_cap_nhat_minh_chung_id))=? AND v.trang_thai=N'locked' AND NOT EXISTS(SELECT 1 FROM dbo.mghp_phien_ban_qd next WHERE next.quyet_dinh_id=v.quyet_dinh_id AND next.lan_sua_doi>v.lan_sua_doi)
                        ORDER BY v.id
                        """,
                root);
    }

    public List<Map<String, Object>> findLuotXetTiepForReviewContinuationHistory(long root) {
        return rows(
                "SELECT l.id,l.ngu_canh_dich_id contextId,l.dot_nguon_id sourceRoundId,s.ten sourceRoundName,l.dot_dich_id targetRoundId,t.ten targetRoundName,l.thoi_diem_tiep_nhan receivedAt FROM dbo.mghp_luot_xet_tiep l JOIN dbo.mghp_dot_xet s ON s.id=l.dot_nguon_id JOIN dbo.mghp_dot_xet t ON t.id=l.dot_dich_id WHERE l.ho_so_id=? ORDER BY l.id",
                root);
    }

    public Map<String, Object> findHoSoForSupplementCreate(long rootId) {
        return row("SELECT dot_xet_id FROM dbo.mghp_ho_so WHERE id=?", rootId);
    }

    public Map<String, Object> findSinhVienForSupplementCreate(Long studentId) {
        return row("SELECT nguoi_dung_id FROM dbo.sinh_vien WHERE id=?", studentId);
    }

    public List<Map<String, Object>> findYeuCauBoSungForSupplementRespond(long id, Long value2) {
        return rows("""
                SELECT s.ho_so_id,s.dot_tiep_nhan_id
                FROM dbo.mghp_yeu_cau_bo_sung s JOIN dbo.mghp_ho_so h ON h.id=s.ho_so_id
                WHERE s.id=? AND h.sinh_vien_id=?
                """, id, value2);
    }

    public Map<String, Object> findNoiDungBoSungForSupplementReview(long itemId) {
        return row("SELECT yeu_cau_bo_sung_id FROM dbo.mghp_noi_dung_bo_sung WHERE id=?", itemId);
    }

    public Map<String, Object> findYeuCauBoSungForSupplementLock(long id) {
        return row("SELECT ho_so_id FROM dbo.mghp_yeu_cau_bo_sung WHERE id=?", id);
    }

    public boolean existsDotXetForSupplementReceivingRound(long id) {
        return !rows("SELECT id FROM dbo.mghp_dot_xet WHERE id=?", id).isEmpty();
    }

    public boolean existsQuyenHuongForSupplementMatchesBenefit(long benefitId, Long studentId, Long processId,
            Long policyId, Long id) {
        return !rows(
                """
                        SELECT q.id FROM dbo.mghp_quyen_huong q JOIN dbo.mghp_phien_ban_ho_so v ON v.id=q.phien_ban_ho_so_nguon_id
                        WHERE q.id=? AND q.sinh_vien_id=? AND (q.qua_trinh_hoc_id=? OR (? IS NULL AND q.qua_trinh_hoc_id IS NULL)) AND q.chinh_sach_id=? AND v.ho_so_id=?
                        """,
                benefitId, studentId, processId, processId, policyId, id)
            .isEmpty();
    }

    public boolean existsGiayToHoSoForSupplementItem(Long documentId, Long id, Long requirementId) {
        return !rows(
                "SELECT id FROM dbo.mghp_giay_to_ho_so WHERE id=? AND phien_ban_ho_so_id=? AND giay_to_bat_buoc_id=?",
                documentId, id, requirementId)
            .isEmpty();
    }

    public boolean existsHocKyForSupplementItem(Long semesterId) {
        return !rows("SELECT id FROM dbo.hoc_ky WHERE id=?", semesterId).isEmpty();
    }

    public boolean existsDanhGiaDieuKienForSupplementItem(Long evaluationId, Long studentId, Long processId, Long id,
            Long idValue) {
        return !rows(
                """
                        SELECT e.id FROM dbo.mghp_danh_gia_dieu_kien e
                        WHERE e.id=? AND e.sinh_vien_id=? AND (e.qua_trinh_hoc_id=? OR (? IS NULL AND e.qua_trinh_hoc_id IS NULL))
                          AND (e.ho_so_nguon_id=? OR e.phien_ban_ho_so_nguon_id IN (SELECT id FROM dbo.mghp_phien_ban_ho_so WHERE ho_so_id=?))
                        """,
                evaluationId, studentId, processId, processId, id, idValue)
            .isEmpty();
    }

    private static final String PUBLISHED_INBOX = " from P06Notification n,P06Recipient r where n.id=r.notificationId and r.userId=:actor "
            + "and n.status='published' and n.publishedAt is not null and n.publishedAt<=:now and (:unread=false or r.readAt is null)";

    public record NotificationEntry(IntakeNotification notification, IntakeRecipient recipient) {
    }

    public List<NotificationEntry> findPublishedInbox(long actor, boolean unread, OffsetDateTime now, long offset,
            int size) {
        if (offset > Integer.MAX_VALUE)
            return List.of();
        return em.createQuery("select n,r" + PUBLISHED_INBOX + " order by n.createdAt desc,n.id desc", Object[].class)
            .setParameter("actor", actor)
            .setParameter("unread", unread)
            .setParameter("now", now)
            .setFirstResult((int) offset)
            .setMaxResults(size)
            .getResultList()
            .stream()
            .map(pair -> new NotificationEntry((IntakeNotification) pair[0], (IntakeRecipient) pair[1]))
            .toList();
    }

    public long countPublishedInbox(long actor, boolean unread, OffsetDateTime now) {
        return em.createQuery("select count(n)" + PUBLISHED_INBOX, Long.class)
            .setParameter("actor", actor)
            .setParameter("unread", unread)
            .setParameter("now", now)
            .getSingleResult();
    }

}
