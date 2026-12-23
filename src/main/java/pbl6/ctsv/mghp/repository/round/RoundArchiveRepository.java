package pbl6.ctsv.mghp.repository.round;

import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.mapper.intake.IntakeMapping;
import pbl6.ctsv.mghp.repository.intake.IntakeRepository;
import pbl6.ctsv.mghp.repository.publication.PublicationRepository;

@Repository
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class RoundArchiveRepository {

    public final IntakeRepository intakeRepository;

    public RoundArchiveRepository(IntakeRepository intakeRepository) {
        this.intakeRepository = intakeRepository;
    }

    public Map<String, Object> round(long id) {
        var row = intakeRepository.row(
                """
                        SELECT d.id,d.ma_dot_xet code,d.ten name,d.mo_ta description,d.trang_thai status,h.id semesterId,h.ma semesterCode,h.ten semesterName,h.nam_hoc_nguon academicYear,
                         d.thoi_diem_tao createdAt,d.nguoi_tao_id createdByUserId,d.thoi_diem_mo opensAt,d.han_nop submissionDeadline,d.han_ra_soat reviewDeadline,
                         d.bo_sung_du_kien_tu supplementPlannedStartAt,d.bo_sung_du_kien_den supplementPlannedEndAt,d.ra_soat_du_kien_tu reviewPlannedStartAt,d.ngay_hop_du_kien councilPlannedDate,
                         d.ky_du_kien_tu signingPlannedStartAt,d.ky_du_kien_den signingPlannedEndAt,d.cong_bo_du_kien_tu publicationPlannedStartAt,d.cong_bo_du_kien_den publicationPlannedEndAt,
                         d.thoi_diem_chot_online onlineClosedAt,d.nguoi_chot_online_id onlineClosedByUserId,d.thoi_diem_dong_xet reviewClosedAt,d.nguoi_dong_xet_id reviewClosedByUserId,
                         d.thoi_diem_hoan_tat completedAt,d.cong_bo_hoan_tat_id completionPublicationId
                        FROM dbo.mghp_dot_xet d JOIN dbo.hoc_ky h ON h.id=d.hoc_ky_id WHERE d.id=?
                        """,
                id);
        if (!"completed".equals(row.get("status")))
            throw IntakeProblem.conflict("ROUND_STATE_CONFLICT");
        return row;
    }

    public List<Map<String, Object>> cases(long round) {
        return cases(round, null);
    }

    public List<Map<String, Object>> cases(long round, Long application) {
        String sql = """
                WITH members AS (
                 SELECT h.id applicationId,h.dot_xet_id roundId FROM dbo.mghp_ho_so h
                 UNION SELECT s.ho_so_id,COALESCE(s.dot_tiep_nhan_id,h.dot_xet_id) FROM dbo.mghp_phien_ban_ho_so s JOIN dbo.mghp_ho_so h ON h.id=s.ho_so_id
                 UNION SELECT l.ho_so_id,l.dot_dich_id FROM dbo.mghp_luot_xet_tiep l
                 UNION SELECT e.ho_so_nguon_id,e.dot_xet_id FROM dbo.mghp_danh_gia_dieu_kien e WHERE e.ho_so_nguon_id IS NOT NULL AND e.dot_xet_id IS NOT NULL
                )
                SELECT h.id,h.ma_ho_so code,h.sinh_vien_id studentId,s.id sourceSubmissionId,e.id evaluationId,
                 s.mssv_khai_bao studentCode,s.ho_ten_khai_bao fullName,s.ma_lop_luc_nop classCode,COALESCE((SELECT cr.code_snapshot FROM dbo.mghp_policy_content_revision cr WHERE cr.physical_id=pv.id),p.ma) policyCode,pv.ten_tai_thoi_diem_chot policyName,pv.id policyVersionId,
                 CASE WHEN s.id=(SELECT TOP(1) x.id FROM dbo.mghp_phien_ban_ho_so x WHERE x.ho_so_id=h.id ORDER BY x.lan_sua_doi DESC,x.id DESC)
                  AND (d.thoi_diem_hoan_tat IS NULL OR h.thoi_diem_cap_nhat<=d.thoi_diem_hoan_tat) THEN h.trang_thai ELSE ev.trang_thai_moi END intake,
                 e.ket_qua result,e.ly_do_ket_luan reviewReason,rej.ly_do intakeReason,0 draft,d.thoi_diem_chot_online onlineClosedAt,d.thoi_diem_dong_xet closedAt,d.trang_thai roundStatus,c.selection,c.councilReason,c.published
                FROM members m JOIN dbo.mghp_ho_so h ON h.id=m.applicationId JOIN dbo.mghp_dot_xet d ON d.id=m.roundId
                OUTER APPLY(SELECT TOP(1) context.id,context.phien_ban_ho_so_nguon_id sourceId FROM dbo.mghp_luot_xet_tiep link JOIN dbo.mghp_ngu_canh_cap_nhat_minh_chung context ON context.id=link.ngu_canh_dich_id WHERE link.ho_so_id=h.id AND link.dot_dich_id=d.id ORDER BY link.id DESC) continuation
                OUTER APPLY(SELECT TOP(1) x.trang_thai_lua_chon selection,x.ly_do councilReason,COALESCE(e.phien_ban_cap_nhat_minh_chung_id,e.phien_ban_ho_so_nguon_id) sourceId,e.id evaluationId,
                  CASE WHEN pub.id IS NULL THEN 0 ELSE 1 END published
                 FROM dbo.mghp_ung_vien_phien_ban_qd x JOIN dbo.mghp_danh_gia_dieu_kien e ON e.id=x.danh_gia_dieu_kien_id
                 JOIN dbo.mghp_phien_ban_qd v ON v.id=x.phien_ban_qd_id JOIN dbo.mghp_quyet_dinh q ON q.id=v.quyet_dinh_id
                 LEFT JOIN dbo.mghp_cong_bo pub ON pub.phien_ban_qd_id=v.id AND pub.thoi_diem_cong_bo IS NOT NULL
                 WHERE (e.ho_so_nguon_id=h.id OR EXISTS(SELECT 1 FROM dbo.mghp_phien_ban_ho_so u WHERE u.id=e.phien_ban_cap_nhat_minh_chung_id AND u.ho_so_id=h.id)) AND q.dot_xet_id=d.id AND v.trang_thai=N'locked'
                 ORDER BY CASE WHEN pub.id IS NOT NULL THEN 0 ELSE 1 END,v.lan_sua_doi DESC,CASE WHEN x.trang_thai_lua_chon=N'fully_selected' THEN 0 ELSE 1 END,x.id) c
                OUTER APPLY(SELECT TOP(1) x.* FROM dbo.mghp_phien_ban_ho_so x WHERE x.ho_so_id=h.id
                 AND (x.id=COALESCE(c.sourceId,continuation.sourceId) OR c.sourceId IS NULL AND continuation.sourceId IS NULL AND COALESCE(x.dot_tiep_nhan_id,h.dot_xet_id)=d.id)
                 AND (d.thoi_diem_hoan_tat IS NULL OR x.thoi_diem_nop<=d.thoi_diem_hoan_tat) ORDER BY x.lan_sua_doi DESC,x.id DESC) s
                OUTER APPLY(SELECT TOP(1) x.* FROM dbo.mghp_danh_gia_dieu_kien x WHERE (x.ho_so_nguon_id=h.id OR x.ngu_canh_minh_chung_id=continuation.id)
                 AND (x.id=c.evaluationId OR c.evaluationId IS NULL AND x.dot_xet_id=d.id AND (x.ngu_canh_minh_chung_id=continuation.id OR continuation.id IS NULL AND x.phien_ban_ho_so_nguon_id=s.id) AND x.trang_thai_xu_ly=N'confirmed')
                 ORDER BY x.so_phien_ban_danh_gia DESC,x.id DESC) e
                OUTER APPLY(SELECT TOP(1) x.trang_thai_moi FROM dbo.mghp_nhat_ky_ho_so x WHERE x.ho_so_id=h.id AND (x.phien_ban_ho_so_id=s.id OR x.phien_ban_ho_so_id IS NULL AND x.thoi_diem_tao>=s.thoi_diem_nop AND NOT EXISTS(SELECT 1 FROM dbo.mghp_phien_ban_ho_so following WHERE following.ho_so_id=h.id AND following.lan_sua_doi>s.lan_sua_doi AND following.thoi_diem_nop<=x.thoi_diem_tao)) AND x.trang_thai_moi IS NOT NULL
                 AND (d.thoi_diem_hoan_tat IS NULL OR x.thoi_diem_tao<=d.thoi_diem_hoan_tat) ORDER BY x.thoi_diem_tao DESC,x.id DESC) ev
                OUTER APPLY(SELECT TOP(1) x.ly_do FROM dbo.mghp_nhat_ky_ho_so x WHERE x.ho_so_id=h.id AND (x.phien_ban_ho_so_id=s.id OR x.phien_ban_ho_so_id IS NULL AND x.thoi_diem_tao>=s.thoi_diem_nop AND NOT EXISTS(SELECT 1 FROM dbo.mghp_phien_ban_ho_so following WHERE following.ho_so_id=h.id AND following.lan_sua_doi>s.lan_sua_doi AND following.thoi_diem_nop<=x.thoi_diem_tao)) AND x.hanh_dong=N'reject_application'
                 AND (d.thoi_diem_hoan_tat IS NULL OR x.thoi_diem_tao<=d.thoi_diem_hoan_tat) ORDER BY x.id DESC) rej
                LEFT JOIN dbo.mghp_phien_ban_chinh_sach pv ON pv.id=COALESCE(e.phien_ban_chinh_sach_id,s.phien_ban_chinh_sach_ke_khai_id,h.phien_ban_chinh_sach_id)
                LEFT JOIN dbo.mghp_chinh_sach p ON p.id=pv.chinh_sach_id
                WHERE d.id=?
                """;
        return application == null ? intakeRepository.rows(sql + " ORDER BY h.id DESC", round)
                : intakeRepository.rows(sql + " AND h.id=? ORDER BY h.id DESC", round, application);
    }

    public List<Map<String, Object>> policies(long round) {
        return intakeRepository.rows(
                """
                        SELECT COALESCE((SELECT cr.code_snapshot FROM dbo.mghp_policy_content_revision cr WHERE cr.physical_id=v.id),p.ma) policyCode,v.id policyVersionId,COALESCE((SELECT c.business_number FROM dbo.mghp_policy_content_revision cr JOIN dbo.mghp_policy_version_config c ON c.id=cr.configuration_id WHERE cr.physical_id=v.id),v.phien_ban) version,v.ten_tai_thoi_diem_chot name,v.ty_le_giam rate,v.can_cu_phap_ly legalBasis
                        FROM dbo.mghp_chinh_sach_dot_xet x JOIN dbo.mghp_phien_ban_chinh_sach v ON v.id=x.phien_ban_chinh_sach_id
                        JOIN dbo.mghp_chinh_sach p ON p.id=v.chinh_sach_id WHERE x.dot_xet_id=? ORDER BY x.thu_tu_hien_thi,p.ma,v.id
                        """,
                round);
    }

    public List<Map<String, Object>> scheduleHistory(long round) {
        return intakeRepository.rows(
                """
                        SELECT id,lan_thay_doi revision,loai_thay_doi action,ly_do reason,nguoi_thao_tac_id actorUserId,thoi_diem_ghi_nhan recordedAt,
                         thoi_diem_mo opensAt,han_nop submissionDeadline,han_ra_soat reviewDeadline,bo_sung_du_kien_tu supplementPlannedStartAt,bo_sung_du_kien_den supplementPlannedEndAt,
                         ra_soat_du_kien_tu reviewPlannedStartAt,ngay_hop_du_kien councilPlannedDate,ky_du_kien_tu signingPlannedStartAt,ky_du_kien_den signingPlannedEndAt,
                         cong_bo_du_kien_tu publicationPlannedStartAt,cong_bo_du_kien_den publicationPlannedEndAt
                        FROM dbo.mghp_lich_su_lich_trinh WHERE dot_xet_id=? ORDER BY lan_thay_doi,id
                        """,
                round);
    }

    public List<Map<String, Object>> audits(long round) {
        return intakeRepository.rows(
                """
                        SELECT a.id,a.hanh_dong action,a.nguoi_dung_id actorUserId,a.ly_do reason,a.thoi_diem_tao actualAt,a.loai_doi_tuong sourceKind,a.doi_tuong_id sourceId
                        FROM dbo.nhat_ky_thao_tac a WHERE a.loai_doi_tuong=N'mghp_dot_xet' AND a.doi_tuong_id=CONVERT(varchar(20),?)
                         OR a.loai_doi_tuong=N'mghp_quyet_dinh' AND EXISTS(SELECT 1 FROM dbo.mghp_quyet_dinh q WHERE q.dot_xet_id=? AND a.doi_tuong_id=CONVERT(varchar(20),q.id))
                         OR a.loai_doi_tuong=N'mghp_phien_ban_qd' AND EXISTS(SELECT 1 FROM dbo.mghp_quyet_dinh q JOIN dbo.mghp_phien_ban_qd v ON v.quyet_dinh_id=q.id WHERE q.dot_xet_id=? AND a.doi_tuong_id=CONVERT(varchar(20),v.id))
                        ORDER BY a.thoi_diem_tao,a.id
                        """,
                round, round, round);
    }

    public List<Map<String, Object>> documentVersions(long round) {
        return intakeRepository.rows(
                """
                        SELECT l.id linkId,l.loai_van_ban documentType,l.trang_thai linkStatus,dv.id,dv.so_phien_ban version,dv.tieu_de_tai_thoi_diem_chot title,dv.thoi_diem_tao createdAt,dv.nguoi_tao_id actorUserId,
                         dv.tep_goc_id fileId,req.id requestId,req.trang_thai signingStatus,req.thoi_diem_hoan_tat completedAt,v.id decisionVersionId,v.lan_sua_doi decisionRevision
                        FROM dbo.mghp_lien_ket_phien_ban_van_ban l LEFT JOIN dbo.mghp_bien_ban bb ON bb.id=l.bien_ban_id
                        JOIN dbo.mghp_phien_ban_qd v ON v.id=COALESCE(l.phien_ban_qd_id,bb.phien_ban_qd_nguon_id)
                        JOIN dbo.mghp_quyet_dinh q ON q.id=v.quyet_dinh_id JOIN dbo.phien_ban_van_ban dv ON dv.id=l.phien_ban_van_ban_dung_chung_id
                        LEFT JOIN dbo.yeu_cau_ky req ON req.phien_ban_van_ban_id=dv.id AND req.phien_ban_adapter=N'ctsv-p11-v1'
                        WHERE q.dot_xet_id=? ORDER BY l.loai_van_ban,v.lan_sua_doi DESC,dv.so_phien_ban DESC,l.id DESC
                        """,
                round);
    }

    public List<Map<String, Object>> steps(long request) {
        return intakeRepository.rows(
                """
                        SELECT s.id,s.thu_tu_ky stepOrder,s.vai_tro_nguoi_ky role,s.ten_nguoi_ky signerName,s.trang_thai status,s.nguoi_dung_noi_bo_id actorUserId,
                         output.fileId,output.signedAt
                        FROM dbo.buoc_ky s OUTER APPLY(SELECT TOP(1) a.tep_dinh_kem_id fileId,n.thoi_diem_ky signedAt
                         FROM dbo.bien_nhan_ky n JOIN dbo.tep_ket_qua_ky a ON a.bien_nhan_ky_id=n.id AND a.yeu_cau_ky_id=s.yeu_cau_ky_id
                         WHERE n.buoc_ky_id=s.id AND n.duoc_chon=1 AND s.trang_thai=N'completed' AND a.trang_thai_toan_ven=N'verified' AND a.trang_thai_kiem_tra_chu_ky=N'cryptographic_verified' ORDER BY a.id DESC) output
                        WHERE s.yeu_cau_ky_id=? ORDER BY s.thu_tu_ky,s.id
                        """,
                request);
    }

    public Map<String, Object> file(long id) {
        return intakeRepository.rows(
                "SELECT id,ten_tep fileName,kich_thuoc_tep size,sha256,kieu_noi_dung contentType,trang_thai_luu_tru state FROM dbo.tep_dinh_kem WHERE id=? AND thoi_diem_xoa IS NULL",
                id)
            .stream()
            .map(IntakeMapping::wire)
            .findFirst()
            .orElse(null);
    }

    public List<Map<String, Object>> findGiayToBatBuocForRoundArchiveApplication(long value1) {
        return intakeRepository.rows("SELECT ten name FROM dbo.mghp_giay_to_bat_buoc WHERE id=?", value1);
    }

    public List<Map<String, Object>> findPhienBanQdForRoundArchiveDecisionViews(long round) {
        return intakeRepository.rows(
                "SELECT v.id FROM dbo.mghp_phien_ban_qd v JOIN dbo.mghp_quyet_dinh q ON q.id=v.quyet_dinh_id WHERE q.dot_xet_id=? ORDER BY v.lan_sua_doi DESC,v.id DESC",
                round);
    }

    public List<Map<String, Object>> findCongSvSuKienCapNhatForRoundArchiveEvents(long value1) {
        return intakeRepository.rows(
                "SELECT MAX(thoi_diem_xu_ly) actualAt FROM dbo.cong_sv_su_kien_cap_nhat WHERE cong_bo_id=? AND trang_thai=N'processed'",
                value1);
    }

    public List<Map<String, Object>> findPublishedResultsForArchiveApplication(long round, long application) {
        return intakeRepository.rows(PublicationRepository.RESULT_SQL
                + " WHERE q.dot_xet_id=? AND l.phien_ban_ho_so_nguon_id IN(SELECT id FROM dbo.mghp_phien_ban_ho_so WHERE ho_so_id=?) ORDER BY k.id",
                round, application);
    }

    public List<Map<String, Object>> findPublishedResultsForArchiveRound(long round) {
        return intakeRepository
            .rows(PublicationRepository.RESULT_SQL + " WHERE q.dot_xet_id=? ORDER BY p.thoi_diem_cong_bo,k.id", round);
    }

}
