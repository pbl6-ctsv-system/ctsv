package pbl6.ctsv.mghp.repository.intake;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.entity.intake.ReviewContinuation;

@Repository
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class ReviewContinuationRepository {

    @PersistenceContext
    EntityManager em;

    public final IntakeRepository intakeRepository;

    public ReviewContinuationRepository(IntakeRepository intakeRepository) {
        this.intakeRepository = intakeRepository;
    }

    public static final String FROM = """
            FROM dbo.mghp_ung_vien_phien_ban_qd candidate
            JOIN dbo.mghp_phien_ban_qd version ON version.id=candidate.phien_ban_qd_id
            JOIN dbo.mghp_quyet_dinh decision ON decision.id=version.quyet_dinh_id
            JOIN dbo.mghp_dot_xet origin ON origin.id=decision.dot_xet_id
            JOIN dbo.mghp_danh_gia_dieu_kien evaluation ON evaluation.id=candidate.danh_gia_dieu_kien_id
             JOIN dbo.mghp_phien_ban_ho_so submission ON submission.id=COALESCE(evaluation.phien_ban_cap_nhat_minh_chung_id,evaluation.phien_ban_ho_so_nguon_id)
            JOIN dbo.mghp_ho_so root ON root.id=submission.ho_so_id
            LEFT JOIN dbo.mghp_policy_content_revision revision ON revision.physical_id=evaluation.phien_ban_chinh_sach_id
            JOIN dbo.mghp_phien_ban_chinh_sach pv ON pv.id=evaluation.phien_ban_chinh_sach_id
            JOIN dbo.mghp_chinh_sach policy ON policy.id=pv.chinh_sach_id
            WHERE candidate.trang_thai_lua_chon=N'deferred' AND version.trang_thai=N'locked' AND origin.trang_thai=N'completed'
            AND candidate.hoc_ky_id=origin.hoc_ky_id
            AND root.trang_thai NOT IN(N'withdrawn',N'rejected')
            AND candidate.id=(SELECT MIN(c.id) FROM dbo.mghp_ung_vien_phien_ban_qd c WHERE c.phien_ban_qd_id=version.id AND c.danh_gia_dieu_kien_id=evaluation.id)
            AND NOT EXISTS(SELECT 1 FROM dbo.mghp_phien_ban_qd n WHERE n.quyet_dinh_id=decision.id AND n.lan_sua_doi>version.lan_sua_doi)
            AND EXISTS(SELECT 1 FROM dbo.mghp_cong_bo pub WHERE pub.phien_ban_qd_id=version.id AND pub.thoi_diem_cong_bo IS NOT NULL)
            AND NOT EXISTS(SELECT 1 FROM dbo.mghp_luot_xet_tiep used WHERE used.phien_ban_qd_nguon_id=version.id AND used.danh_gia_nguon_id=evaluation.id)
            AND NOT EXISTS(SELECT 1 FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung active WHERE active.ho_so_id=root.id AND active.trang_thai IN(N'planning',N'processing'))
            AND NOT EXISTS(SELECT 1 FROM dbo.mghp_yeu_cau_bo_sung active WHERE active.ho_so_id=root.id AND active.trang_thai IN(N'open',N'responded',N'expired'))
            AND NOT EXISTS(SELECT 1 FROM dbo.mghp_dong_qd awarded JOIN dbo.mghp_phien_ban_qd av ON av.id=awarded.phien_ban_qd_id
             WHERE awarded.sinh_vien_id=evaluation.sinh_vien_id AND awarded.hoc_ky_ap_dung_id=candidate.hoc_ky_id AND awarded.ma_pham_vi=candidate.ma_pham_vi
            AND (EXISTS(SELECT 1 FROM dbo.mghp_cong_bo p WHERE p.phien_ban_qd_id=av.id) OR av.trang_thai=N'locked'
            AND NOT EXISTS(SELECT 1 FROM dbo.mghp_phien_ban_qd newer WHERE newer.quyet_dinh_id=av.quyet_dinh_id AND newer.lan_sua_doi>av.lan_sua_doi)))
            """;

    public static final String COLUMNS = "candidate.id candidateId,root.id applicationId,root.ma_ho_so applicationCode,evaluation.id evaluationId,version.id versionId,evaluation.phien_ban_chinh_sach_id policyVersionId,COALESCE(revision.code_snapshot,policy.ma) policyCode,origin.id sourceRoundId,origin.ten sourceRoundName,candidate.hoc_ky_id semesterId,candidate.ma_pham_vi scopeCode,candidate.ly_do reason,submission.id submissionId,submission.mssv_khai_bao studentCode,submission.ho_ten_khai_bao fullName ";

    public List<Map<String, Object>> policies(long round) {
        return intakeRepository.rows(
                "SELECT COALESCE(rev.code_snapshot,p.ma) code,v.ten_tai_thoi_diem_chot name FROM dbo.mghp_chinh_sach_dot_xet d JOIN dbo.mghp_phien_ban_chinh_sach v ON v.id=d.phien_ban_chinh_sach_id JOIN dbo.mghp_chinh_sach p ON p.id=v.chinh_sach_id LEFT JOIN dbo.mghp_policy_content_revision rev ON rev.physical_id=v.id WHERE d.dot_xet_id=? ORDER BY d.thu_tu_hien_thi,v.id",
                round);
    }

    public Map<String, Object> round(long id) {
        return intakeRepository.row(
                "SELECT id,hoc_ky_id semesterId,trang_thai state,thoi_diem_mo opensAt,han_nop deadline,thoi_diem_chot_online onlineClosedAt,thoi_diem_dong_xet sealedAt,phien_ban fence FROM dbo.mghp_dot_xet WHERE id=?",
                id);
    }

    public String filter(long target, List<Object> args, String q, String policy) {
        args.add(target);
        String filter = " AND origin.hoc_ky_id=(SELECT hoc_ky_id FROM dbo.mghp_dot_xet WHERE id=?) AND origin.id<>? AND EXISTS(SELECT 1 FROM dbo.mghp_chinh_sach_dot_xet allowed WHERE allowed.dot_xet_id=? AND allowed.phien_ban_chinh_sach_id=pv.id)";
        args.add(target);
        args.add(target);
        if (q != null && !q.isBlank()) {
            String value = "%" + q.replace("~", "~~").replace("%", "~%").replace("_", "~_").replace("[", "~[") + "%";
            filter += " AND (submission.mssv_khai_bao LIKE ? ESCAPE N'~' OR submission.ho_ten_khai_bao LIKE ? ESCAPE N'~')";
            args.add(value);
            args.add(value);
        }
        if (policy != null && !policy.isBlank()) {
            filter += " AND COALESCE(revision.code_snapshot,policy.ma)=?";
            args.add(policy);
        }
        return filter;
    }

    public List<Map<String, Object>> eligible(long target, String q, String policy, int page, int size) {
        var args = new ArrayList<Object>();
        String filter = filter(target, args, q, policy);
        args.add((long) page * size);
        args.add(size);
        return intakeRepository.rows("SELECT " + COLUMNS + FROM + filter
                + " ORDER BY origin.id,candidate.id OFFSET ? ROWS FETCH NEXT ? ROWS ONLY", args.toArray());
    }

    public long count(long target, String q, String policy) {
        var args = new ArrayList<Object>();
        String filter = filter(target, args, q, policy);
        return ((Number) intakeRepository.row("SELECT COUNT_BIG(*) total " + FROM + filter, args.toArray())
            .get("total")).longValue();
    }

    public Map<String, Object> eligible(long target, long candidate) {
        var args = new ArrayList<Object>();
        String filter = filter(target, args, null, null);
        args.add(candidate);
        var rows = intakeRepository.rows("SELECT " + COLUMNS + FROM + filter + " AND candidate.id=?", args.toArray());
        if (rows.size() != 1)
            throw IntakeProblem.conflict("CONTINUATION_NOT_ELIGIBLE");
        return rows.getFirst();
    }

    public List<ReviewContinuation> operation(UUID op) {
        return em.createQuery("from DRContinuation where operationId=:op order by id", ReviewContinuation.class)
            .setParameter("op", op)
            .getResultList();
    }

    public void save(ReviewContinuation link) {
        em.persist(link);
        em.flush();
    }

    public void touchRound(long round) {
        em.flush();
        em.createNativeQuery("UPDATE dbo.mghp_dot_xet SET thoi_diem_cap_nhat=SYSDATETIMEOFFSET() WHERE id=:id")
            .setParameter("id", round)
            .executeUpdate();
    }

}
