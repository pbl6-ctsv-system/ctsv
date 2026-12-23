package pbl6.ctsv.mghp.repository.evaluation;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.entity.evaluation.EligibilityBenefit;
import pbl6.ctsv.mghp.entity.evaluation.EligibilityBenefitEvent;
import pbl6.ctsv.mghp.entity.evaluation.EligibilityEvaluation;
import pbl6.ctsv.mghp.entity.intake.MghpRow;
import pbl6.ctsv.mghp.repository.MghpJdbcRows;

@Repository
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class EvaluationRepository {

    @PersistenceContext
    EntityManager em;

    final JdbcTemplate jdbc;

    public EvaluationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public <T extends MghpRow> T save(T row) {
        em.persist(row);
        return row;
    }

    public void flush() {
        em.flush();
    }

    public int update(String sql, Object... args) {
        em.flush();
        return jdbc.update(sql, args);
    }

    public void refresh(Object row) {
        em.refresh(row);
    }

    public List<EligibilityBenefitEvent> events(long id) {
        return em
            .createQuery("from P08BenefitEvent where benefitId=:id order by revision desc,id desc",
                    EligibilityBenefitEvent.class)
            .setParameter("id", id)
            .getResultList();
    }

    public List<EligibilityBenefit> ownedBenefits(long student, int page, int size) {
        long offset = (long) page * size;
        if (offset > Integer.MAX_VALUE)
            return List.of();
        return em.createQuery("from P08Benefit where studentId=:student order by id desc", EligibilityBenefit.class)
            .setParameter("student", student)
            .setFirstResult((int) offset)
            .setMaxResults(size)
            .getResultList();
    }

    public long ownedBenefitCount(long student) {
        return em.createQuery("select count(b) from P08Benefit b where b.studentId=:student", Long.class)
            .setParameter("student", student)
            .getSingleResult();
    }

    public <T> List<T> children(Class<T> type, long id) {
        return em.createQuery("from " + em.getMetamodel().entity(type).getName() + " where evaluationId=:id order by id", type)
            .setParameter("id", id)
            .getResultList();
    }

    public EligibilityEvaluation evaluation(long id) {
        if (jdbc
            .queryForList("SELECT id FROM dbo.mghp_danh_gia_dieu_kien WITH(UPDLOCK,HOLDLOCK) WHERE id=?", Long.class,
                    id)
            .isEmpty())
            throw IntakeProblem.missing();
        return em.find(EligibilityEvaluation.class, id);
    }

    public EligibilityBenefit benefit(long id) {
        if (jdbc.queryForList("SELECT id FROM dbo.mghp_quyen_huong WITH(UPDLOCK,HOLDLOCK) WHERE id=?", Long.class, id)
            .isEmpty())
            throw IntakeProblem.missing();
        return em.find(EligibilityBenefit.class, id);
    }

    public List<EligibilityEvaluation> chain(EligibilityEvaluation e) {
        if (e.evidenceContextId != null)
            return em
                .createQuery("from P08Evaluation where evidenceContextId=:id order by revision",
                        EligibilityEvaluation.class)
                .setParameter("id", e.evidenceContextId)
                .getResultList();
        return em
            .createQuery("from P08Evaluation where evidenceContextId is null and "
                    + (e.applicationId != null ? "applicationId=:source" : "benefitId=:source")
                    + " and semesterId=:semester and policyVersionId=:policy and scopeCode=:scope order by revision",
                    EligibilityEvaluation.class)
            .setParameter("source", e.applicationId != null ? e.applicationId : e.benefitId)
            .setParameter("semester", e.semesterId)
            .setParameter("policy", e.policyVersionId)
            .setParameter("scope", e.scopeCode)
            .getResultList();
    }

    public List<EligibilityEvaluation> sourceChain(Long application, Long benefit, long semester, long policy) {
        return em
            .createQuery(
                    "from P08Evaluation where evidenceContextId is null and "
                            + (benefit == null ? "applicationId=:source" : "benefitId=:source")
                            + " and semesterId=:semester and policyVersionId=:policy order by revision desc,id desc",
                    EligibilityEvaluation.class)
            .setParameter("source", benefit == null ? application : benefit)
            .setParameter("semester", semester)
            .setParameter("policy", policy)
            .getResultList();
    }

    public void touch(EligibilityEvaluation e) {
        em.flush();
        em.refresh(e);
        if (jdbc.update(
                "UPDATE dbo.mghp_danh_gia_dieu_kien SET la_ban_hien_hanh=la_ban_hien_hanh WHERE id=? AND phien_ban_ky_thuat=?",
                e.id, e.fence) != 1)
            throw new IntakeProblem(412, "VERSION_CONFLICT", "If-Match");
        em.refresh(e);
    }

    public void audit(long user, String action, String type, long id, String reason) {
        em.flush();
        jdbc.update(
                """
                        INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,nguoi_dung_id,hanh_dong,loai_doi_tuong,doi_tuong_id,ly_do,thoi_diem_tao)
                        VALUES(NEWID(),N'user',?,?,?,?,?,SYSDATETIMEOFFSET())
                        """,
                user, action, type, Long.toString(id), reason);
    }

    public void replaceChildren(EligibilityEvaluation e) {
        em.flush();
        for (String table : List.of("mghp_can_cu_danh_gia", "mghp_ket_qua_tieu_chi", "mghp_khoang_du_dieu_kien"))
            jdbc.update("DELETE FROM dbo." + table + " WHERE danh_gia_dieu_kien_id=?", e.id);
    }

    public int updateQuyenHuongForEvaluationTouchParent(Long benefitId) {
        return update("UPDATE dbo.mghp_quyen_huong SET thoi_diem_cap_nhat=SYSDATETIMEOFFSET() WHERE id=?", benefitId);
    }

    public int updateDanhGiaDieuKienForEvaluationConfirm(Long id) {
        return update("UPDATE dbo.mghp_danh_gia_dieu_kien SET la_ban_hien_hanh=0 WHERE id=?", id);
    }

    public Map<String, Object> findChinhSachForBenefitMine(Long policyId) {
        return MghpJdbcRows.row(jdbc, "SELECT ma code,ten name FROM dbo.mghp_chinh_sach WHERE id=?", policyId);
    }

    public List<Map<String, Object>> findDanhGiaDieuKienForBenefitReviewContext(long id) {
        return MghpJdbcRows.rows(jdbc,
                "SELECT id,so_phien_ban_danh_gia revision,trang_thai_xu_ly status,ket_qua result,hoc_ky_ap_dung_id semesterId,phien_ban_chinh_sach_id policyVersionId FROM dbo.mghp_danh_gia_dieu_kien WHERE quyen_huong_nguon_id=? ORDER BY so_phien_ban_danh_gia DESC,id DESC",
                id);
    }

    public Map<String, Object> findHocKyForBenefitReview(long semester) {
        return MghpJdbcRows.row(jdbc,
                "SELECT ngay_bat_dau start,ngay_ket_thuc finish,trang_thai_xac_minh_moc state FROM dbo.hoc_ky WHERE id=?",
                semester);
    }

    public List<Map<String, Object>> findPolicyContentRevisionForBenefitReview() {
        return MghpJdbcRows.rows(jdbc,
                """
                        SELECT b.id,b.ma_quyen_huong code,b.qua_trinh_hoc_id processId,b.chinh_sach_id policyId,b.thoi_diem_ra_soat_tiep nextReviewOn,b.trang_thai status,
                         b.ly_do_can_ra_soat reason,b.sinh_vien_id studentId,s.mssv studentCode,s.ho_ten fullName,COALESCE((SELECT cr.code_snapshot FROM dbo.mghp_policy_content_revision cr WHERE cr.physical_id=b.phien_ban_chinh_sach_id),p.ma) policyCode,COALESCE((SELECT c.rule_code FROM dbo.mghp_policy_catalog_root c WHERE c.policy_id=b.chinh_sach_id),p.ma) ruleCode,
                         b.ngay_cong_nhan_tu start,b.ngay_cong_nhan_den finish,b.ngay_hieu_luc_thu_hoi revoked,
                         b.tinh_trang_xac_nhan_chu_ky cycle,b.che_do_cap_nhat_minh_chung mode,b.nhom_don_vi_cong_tac unitGroup,b.thoi_diem_cap_nhat observedAt,
                         CAST(CASE WHEN EXISTS(SELECT 1 FROM dbo.mghp_dong_qd l JOIN dbo.mghp_cong_bo cb ON cb.phien_ban_qd_id=l.phien_ban_qd_id WHERE l.id=b.dong_qd_cong_nhan_id) THEN 1 ELSE 0 END AS bit) publishedSource
                        FROM dbo.mghp_quyen_huong b JOIN dbo.sinh_vien s ON s.id=b.sinh_vien_id LEFT JOIN dbo.mghp_chinh_sach p ON p.id=b.chinh_sach_id
                        ORDER BY b.thoi_diem_ra_soat_tiep,b.id
                        """);
    }

    public List<Map<String, Object>> findYeuCauBoSungForBenefitReview(Object value1) {
        return MghpJdbcRows.rows(jdbc,
                "SELECT id FROM dbo.mghp_yeu_cau_bo_sung WHERE quyen_huong_id=? AND trang_thai IN ('open','responded','expired')",
                value1);
    }

    public List<Map<String, Object>> findPhienBanHoSoForBenefitReview(Object value1, long semester) {
        return MghpJdbcRows.rows(jdbc,
                "SELECT v.id FROM dbo.mghp_phien_ban_ho_so v JOIN dbo.mghp_hoc_ky_de_nghi k ON k.phien_ban_ho_so_id=v.id WHERE v.quyen_huong_cap_nhat_id=? AND k.hoc_ky_id=?",
                value1, semester);
    }

    public List<Map<String, Object>> findDanhGiaDieuKienForBenefitReview(Object value1, long semester) {
        return MghpJdbcRows.rows(jdbc,
                "SELECT thoi_diem_danh_gia assessedAt FROM dbo.mghp_danh_gia_dieu_kien WHERE quyen_huong_nguon_id=? AND hoc_ky_ap_dung_id=? AND la_ban_hien_hanh=1 AND trang_thai_xu_ly='confirmed' AND ket_qua IN ('dat','khong_dat')",
                value1, semester);
    }

    public List<Map<String, Object>> findBienDongQuyenHuongForBenefitReview(Object value1) {
        return MghpJdbcRows.rows(jdbc,
                "SELECT MAX(thoi_diem_ghi_nhan) observedAt FROM dbo.mghp_bien_dong_quyen_huong WHERE quyen_huong_id=? AND loai_su_kien='review_observation'",
                value1);
    }

    public List<Map<String, Object>> findDanhGiaDieuKienForBenefitReview2(Object value1, long semester) {
        return MghpJdbcRows.rows(jdbc,
                "SELECT id FROM dbo.mghp_danh_gia_dieu_kien WHERE quyen_huong_nguon_id=? AND hoc_ky_ap_dung_id=? AND la_ban_hien_hanh=1 AND trang_thai_xu_ly='confirmed' AND ket_qua='can_xac_minh'",
                value1, semester);
    }

    public Map<String, Object> findChinhSachForBenefitObserve(Long policyId) {
        return MghpJdbcRows.row(jdbc, "SELECT ma FROM dbo.mghp_chinh_sach WHERE id=?", policyId);
    }

    public List<Map<String, Object>> findHocKyDeNghiForEvaluationSource(Long id, Long semesterId,
            Long policyVersionId) {
        return MghpJdbcRows.rows(jdbc,
                "SELECT id FROM dbo.mghp_hoc_ky_de_nghi WHERE phien_ban_ho_so_id=? AND hoc_ky_id=? AND phien_ban_chinh_sach_id=?",
                id, semesterId, policyVersionId);
    }

    public List<Map<String, Object>> findHocKyDeNghiForEvaluationSource2(Long id, Long semesterId,
            Long policyVersionId) {
        return MghpJdbcRows.rows(jdbc,
                "SELECT id FROM dbo.mghp_hoc_ky_de_nghi WHERE phien_ban_ho_so_id=? AND hoc_ky_id=? AND phien_ban_chinh_sach_id=?",
                id, semesterId, policyVersionId);
    }

    public Map<String, Object> findQuaTrinhTheoHocForEvaluationSource(Long processId) {
        return MghpJdbcRows.row(jdbc, "SELECT sinh_vien_id student FROM dbo.qua_trinh_theo_hoc WHERE id=?", processId);
    }

    public Map<String, Object> findHocKyForEvaluationSource(Long semesterId) {
        return MghpJdbcRows.row(jdbc, "SELECT id FROM dbo.hoc_ky WHERE id=?", semesterId);
    }

    public List<Map<String, Object>> findLichSuTrangThaiSvForEvaluationSource(Long statusHistoryId, Long processId,
            Long semesterId) {
        return MghpJdbcRows.rows(jdbc,
                "SELECT id FROM dbo.lich_su_trang_thai_sv WHERE id=? AND qua_trinh_hoc_id=? AND hoc_ky_ap_dung_id=?",
                statusHistoryId, processId, semesterId);
    }

    public Map<String, Object> findDanhGiaDieuKienForEvaluationLocked(long id) {
        return MghpJdbcRows.row(jdbc,
                "SELECT ho_so_nguon_id app,quyen_huong_nguon_id benefit,ngu_canh_minh_chung_id evidenceContext FROM dbo.mghp_danh_gia_dieu_kien WHERE id=?",
                id);
    }

    public List<Map<String, Object>> findTieuChiChinhSachForEvaluationChildren(Long criterionId, Long policyVersionId) {
        return MghpJdbcRows.rows(jdbc,
                "SELECT id FROM dbo.mghp_tieu_chi_chinh_sach WHERE id=? AND phien_ban_chinh_sach_id=?", criterionId,
                policyVersionId);
    }

    public List<Map<String, Object>> findGiayToHoSoForEvaluationChildren(Long documentId, Long sub,
            Long policyVersionId) {
        return MghpJdbcRows.rows(jdbc,
                "SELECT d.id FROM dbo.mghp_giay_to_ho_so d JOIN dbo.mghp_nhom_yeu_cau_giay_to g ON g.id=(SELECT nhom_id FROM dbo.mghp_giay_to_bat_buoc WHERE id=d.giay_to_bat_buoc_id) WHERE d.id=? AND d.phien_ban_ho_so_id=? AND g.phien_ban_chinh_sach_id=?",
                documentId, sub, policyVersionId);
    }

    public Map<String, Object> findHocKyForEvaluationReady(Long semesterId) {
        return MghpJdbcRows.row(jdbc,
                "SELECT ngay_bat_dau start,ngay_ket_thuc finish,trang_thai_xac_minh_moc state FROM dbo.hoc_ky WHERE id=?",
                semesterId);
    }

    public Map<String, Object> findQuaTrinhTheoHocForEvaluationReady(Long processId) {
        return MghpJdbcRows.row(jdbc,
                "SELECT trang_thai_doi_chieu state,thoi_diem_bat_dau start,ngay_ket_thuc_thuc_te finish FROM dbo.qua_trinh_theo_hoc WHERE id=?",
                processId);
    }

    public List<Map<String, Object>> findHocKyDeNghiForEvaluationReady(Long updateSubmissionId, Long semesterId) {
        return MghpJdbcRows.rows(jdbc,
                "SELECT id FROM dbo.mghp_hoc_ky_de_nghi WHERE phien_ban_ho_so_id=? AND hoc_ky_id=?", updateSubmissionId,
                semesterId);
    }

    public List<Map<String, Object>> findHoSoForReviewSourceAccessReadIntake(long roundId, long roundIdValue) {
        return MghpJdbcRows.rows(jdbc,
                """
                        SELECT h.id,h.trang_thai status,CONVERT(varchar(18),h.phien_ban_ky_thuat,1) fence,v.id submissionId
                        FROM dbo.mghp_ho_so h OUTER APPLY(SELECT TOP(1) s.id FROM dbo.mghp_phien_ban_ho_so s
                         WHERE s.ho_so_id=h.id AND s.ngu_canh_minh_chung_id IS NULL AND COALESCE(s.dot_tiep_nhan_id,h.dot_xet_id)=? ORDER BY s.lan_sua_doi DESC,s.id DESC) v
                        WHERE h.dot_xet_id=? OR v.id IS NOT NULL ORDER BY h.id
                        """,
                roundId, roundIdValue);
    }

    public List<Map<String, Object>> findYeuCauBoSungForReviewSourceAccessReadIntake(long roundId) {
        return MghpJdbcRows.rows(jdbc, """
                SELECT y.id,y.ho_so_id root,y.trang_thai status,y.han_xu_ly deadline
                FROM dbo.mghp_yeu_cau_bo_sung y JOIN dbo.mghp_ho_so h ON h.id=y.ho_so_id
                WHERE y.ngu_canh_minh_chung_id IS NULL AND COALESCE(y.dot_tiep_nhan_id,h.dot_xet_id)=? ORDER BY y.id
                """, roundId);
    }

    public List<Map<String, Object>> findNoiDungBoSungForReviewSourceAccessReadIntake(Object value1) {
        return MghpJdbcRows.rows(jdbc,
                "SELECT id,ket_qua_xu_ly result FROM dbo.mghp_noi_dung_bo_sung WHERE yeu_cau_bo_sung_id=? ORDER BY id",
                value1);
    }

    public Map<String, Object> findDotXetForReviewSourceAccessRead(long roundId) {
        return MghpJdbcRows.row(jdbc,
                "SELECT thoi_diem_dong_xet closedAt,giao_thuc_nguon protocol FROM dbo.mghp_dot_xet WHERE id=?",
                roundId);
    }

    public Map<String, Object> findDotXetForReviewSourceAccessSeal(long roundId) {
        return MghpJdbcRows.row(jdbc, "SELECT thoi_diem_dong_xet closedAt FROM dbo.mghp_dot_xet WHERE id=?", roundId);
    }

    public List<Map<String, Object>> findHoSoForReviewSourceAccessReadLegacy(long roundId) {
        return MghpJdbcRows.rows(jdbc,
                "SELECT h.id,h.trang_thai state FROM dbo.mghp_ho_so h WHERE h.dot_xet_id=? AND NOT EXISTS(SELECT 1 FROM dbo.mghp_phien_ban_ho_so v WHERE v.ho_so_id=h.id) ORDER BY h.id",
                roundId);
    }

    public List<Map<String, Object>> findPhienBanHoSoForReviewSourceAccessReadLegacy(long roundId, long roundIdValue) {
        return MghpJdbcRows.rows(jdbc,
                """
                        SELECT v.id,h.id root FROM dbo.mghp_phien_ban_ho_so v JOIN dbo.mghp_ho_so h ON h.id=v.ho_so_id
                        WHERE v.ngu_canh_minh_chung_id IS NULL AND COALESCE(v.dot_tiep_nhan_id,h.dot_xet_id)=? AND NOT EXISTS(
                            SELECT 1 FROM dbo.mghp_phien_ban_ho_so n WHERE n.ho_so_id=v.ho_so_id AND n.ngu_canh_minh_chung_id IS NULL
                            AND COALESCE(n.quyen_huong_cap_nhat_id,0)=COALESCE(v.quyen_huong_cap_nhat_id,0)
                            AND COALESCE(n.dot_tiep_nhan_id,h.dot_xet_id)=? AND n.id>v.id)
                        ORDER BY h.id,v.id
                        """,
                roundId, roundIdValue);
    }

    public Map<String, Object> findQuaTrinhTheoHocForReviewSourceAccessReadLegacy(Long processId) {
        return MghpJdbcRows.row(jdbc,
                "SELECT id,trang_thai_doi_chieu,thoi_diem_bat_dau,ngay_ket_thuc_thuc_te FROM dbo.qua_trinh_theo_hoc WHERE id=?",
                processId);
    }

    public Map<String, Object> findHocKyForReviewSourceAccessReadLegacy(Long semesterId) {
        return MghpJdbcRows.row(jdbc,
                "SELECT id,ngay_bat_dau,ngay_ket_thuc,trang_thai_xac_minh_moc,can_cu_xac_minh_moc FROM dbo.hoc_ky WHERE id=?",
                semesterId);
    }

    public Map<String, Object> findPhienBanChinhSachForReviewSourceAccessReadLegacy(Long policyVersionId) {
        return MghpJdbcRows.row(jdbc,
                "SELECT id,CONVERT(varchar(18),phien_ban_ky_thuat,1) fence FROM dbo.mghp_phien_ban_chinh_sach WHERE id=?",
                policyVersionId);
    }

    public Map<String, Object> findQuyenHuongForReviewSourceAccessReadLegacy(Long benefitId) {
        return MghpJdbcRows.row(jdbc,
                "SELECT id,CONVERT(varchar(18),phien_ban_ky_thuat,1) fence FROM dbo.mghp_quyen_huong WHERE id=?",
                benefitId);
    }

    public Map<String, Object> findTepDinhKemForReviewSourceAccessReadLegacy(Long value1) {
        return MghpJdbcRows.row(jdbc,
                "SELECT id,sha256,trang_thai_luu_tru,thoi_diem_xoa FROM dbo.tep_dinh_kem WHERE id=?", value1);
    }

    public List<Map<String, Object>> findYeuCauBoSungForReviewSourceAccessReadLegacy(long roundId) {
        return MghpJdbcRows.rows(jdbc, """
                SELECT y.id,y.ho_so_id root,y.trang_thai status,y.han_xu_ly deadline
                FROM dbo.mghp_yeu_cau_bo_sung y JOIN dbo.mghp_ho_so h ON h.id=y.ho_so_id
                WHERE y.ngu_canh_minh_chung_id IS NULL AND COALESCE(y.dot_tiep_nhan_id,h.dot_xet_id)=? ORDER BY y.id
                """, roundId);
    }

    public List<Map<String, Object>> findNoiDungBoSungForReviewSourceAccessReadLegacy(Object value1) {
        return MghpJdbcRows.rows(jdbc,
                "SELECT id,ket_qua_xu_ly result FROM dbo.mghp_noi_dung_bo_sung WHERE yeu_cau_bo_sung_id=? ORDER BY id",
                value1);
    }

}
