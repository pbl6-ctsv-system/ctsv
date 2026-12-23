package pbl6.ctsv.mghp.repository.evidence;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.entity.evidence.EvidenceConfirmation;
import pbl6.ctsv.mghp.entity.evidence.EvidenceContentRevision;
import pbl6.ctsv.mghp.entity.evidence.EvidenceContext;
import pbl6.ctsv.mghp.entity.evidence.EvidenceDuty;
import pbl6.ctsv.mghp.entity.intake.IntakeSupplement;
import pbl6.ctsv.mghp.entity.intake.MghpRow;
import pbl6.ctsv.mghp.repository.intake.IntakeRepository;

@Repository
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class EvidenceLifecycleRepository {

    @PersistenceContext
    private EntityManager em;

    final JdbcTemplate jdbc;

    public final IntakeRepository intake;

    public EvidenceLifecycleRepository(JdbcTemplate jdbc, IntakeRepository intake) {
        this.jdbc = jdbc;
        this.intake = intake;
    }

    public IntakeRepository intake() {
        return intake;
    }

    public <T extends MghpRow> T save(T row) {
        em.persist(row);
        return row;
    }

    public <T> T find(Class<T> type, long id) {
        var value = em.find(type, id);
        if (value == null)
            throw IntakeProblem.missing();
        return value;
    }

    public void flush() {
        em.flush();
    }

    public void refresh(Object row) {
        em.flush();
        em.refresh(row);
    }

    public EvidenceContext lockContext(long id) {
        var ids = intake.rows("SELECT ho_so_id root FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung WHERE id=?", id);
        if (ids.isEmpty())
            throw IntakeProblem.missing();
        intake.root(((Number) ids.getFirst().get("root")).longValue());
        jdbc.queryForObject("SELECT id FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung WITH(UPDLOCK,HOLDLOCK) WHERE id=?",
                Long.class, id);
        return find(EvidenceContext.class, id);
    }

    public void touch(EvidenceContext c) {
        em.flush();
        if (jdbc.update(
                "UPDATE dbo.mghp_ngu_canh_cap_nhat_minh_chung SET trang_thai=trang_thai WHERE id=? AND phien_ban_ky_thuat=?",
                c.id, c.fence) != 1)
            throw new IntakeProblem(412, "VERSION_CONFLICT", "If-Match");
        em.refresh(c);
    }

    public void touch(IntakeSupplement s) {
        em.flush();
        if (jdbc.update("UPDATE dbo.mghp_yeu_cau_bo_sung SET trang_thai=trang_thai WHERE id=? AND phien_ban_ky_thuat=?",
                s.id, s.fence) != 1)
            throw new IntakeProblem(412, "VERSION_CONFLICT", "If-Match");
        em.refresh(s);
    }

    public List<EvidenceDuty> duties(long context) {
        return em.createQuery("from ELDuty where contextId=:id order by id", EvidenceDuty.class)
            .setParameter("id", context)
            .getResultList();
    }

    public List<IntakeSupplement> requests(long context) {
        return em
            .createQuery("from P06Supplement where evidenceContextId=:id order by number desc", IntakeSupplement.class)
            .setParameter("id", context)
            .getResultList();
    }

    public List<EvidenceContentRevision> revisions(long request) {
        return em
            .createQuery("from ELContentRevision where requestId=:id order by number", EvidenceContentRevision.class)
            .setParameter("id", request)
            .getResultList();
    }

    public boolean published(long root) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.mghp_danh_gia_dieu_kien e
                JOIN dbo.mghp_ket_qua_hoc_ky k ON k.danh_gia_dieu_kien_id=e.id
                JOIN dbo.mghp_dong_qd d ON d.id=k.dong_qd_id
                JOIN dbo.mghp_cong_bo p ON p.phien_ban_qd_id=d.phien_ban_qd_id
                WHERE e.ho_so_nguon_id=? OR e.quyen_huong_nguon_id IN(SELECT q.id FROM dbo.mghp_quyen_huong q
                  JOIN dbo.mghp_phien_ban_ho_so v ON v.id=q.phien_ban_ho_so_nguon_id WHERE v.ho_so_id=?)
                """, Integer.class, root, root) > 0;
    }

    public boolean sealed(EvidenceContext c) {
        return "sealed".equals(c.status) || jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.mghp_thanh_phan_nguon_chot WHERE ngu_canh_id=?
                """, Integer.class, c.id) > 0
                || c.roundId != null && jdbc.queryForObject(
                        "SELECT COUNT(*) FROM dbo.mghp_dot_xet WHERE id=? AND thoi_diem_dong_xet IS NOT NULL",
                        Integer.class, c.roundId) > 0;
    }

    public List<Map<String, Object>> requirementOptions(long policy) {
        return intake.rows(
                """
                        SELECT d.id,d.ma code,g.ma groupCode,d.ten name,d.chu_the_minh_chung subject,d.loai_minh_chung_id typeId,
                         d.quy_tac_minh_chung rules,d.can_doi_chieu_ban_giay hardCopy,d.can_ban_sao_chung_thuc certified,
                         p.che_do_cap_nhat_minh_chung legacyMode,g.phien_ban_chinh_sach_id policyVersionId
                        FROM dbo.mghp_giay_to_bat_buoc d JOIN dbo.mghp_nhom_yeu_cau_giay_to g ON g.id=d.nhom_id
                        JOIN dbo.mghp_phien_ban_chinh_sach p ON p.id=g.phien_ban_chinh_sach_id
                        WHERE g.phien_ban_chinh_sach_id=? ORDER BY d.thu_tu_hien_thi,d.id
                        """,
                policy);
    }

    public List<EvidenceConfirmation> confirmations(long root, long type, String subject) {
        return em
            .createQuery(
                    """
                            select v from ELConfirmation v,ELContext c where v.contextId=c.id and c.rootId=:root
                            and v.finalized=true and v.typeId=:type and v.subject=:subject and not exists(select n.id from ELConfirmation n where n.previousId=v.id)
                            order by v.id desc
                            """,
                    EvidenceConfirmation.class)
            .setParameter("root", root)
            .setParameter("type", type)
            .setParameter("subject", subject)
            .getResultList();
    }

    public boolean documentType(long document, long type) {
        return jdbc.queryForObject(
                """
                        SELECT COUNT(*) FROM dbo.mghp_giay_to_ho_so doc JOIN dbo.mghp_giay_to_bat_buoc req ON req.id=doc.giay_to_bat_buoc_id
                        JOIN dbo.mghp_nhom_yeu_cau_giay_to g ON g.id=req.nhom_id JOIN dbo.mghp_phien_ban_chinh_sach p ON p.id=g.phien_ban_chinh_sach_id
                        JOIN dbo.mghp_loai_minh_chung t ON t.id=? WHERE doc.id=? AND
                        (doc.loai_minh_chung_id=t.id OR req.loai_minh_chung_id=t.id OR t.ma=N'lineage:'+LOWER(CONVERT(varchar(64),HASHBYTES('SHA2_256',CONVERT(varbinary(max),CONCAT(N'policy:',p.chinh_sach_id,N':',DATALENGTH(g.ma)/2,N':',g.ma,N':',DATALENGTH(req.ma)/2,N':',req.ma))),2)))
                        """,
                Integer.class, type, document) > 0;
    }

    public boolean requirementType(long requirement, long type) {
        return jdbc.queryForObject(
                """
                        SELECT COUNT(*) FROM dbo.mghp_giay_to_bat_buoc req JOIN dbo.mghp_nhom_yeu_cau_giay_to g ON g.id=req.nhom_id
                        JOIN dbo.mghp_phien_ban_chinh_sach p ON p.id=g.phien_ban_chinh_sach_id JOIN dbo.mghp_loai_minh_chung t ON t.id=?
                        WHERE req.id=? AND (req.loai_minh_chung_id=t.id OR t.ma=N'lineage:'+LOWER(CONVERT(varchar(64),HASHBYTES('SHA2_256',CONVERT(varbinary(max),CONCAT(N'policy:',p.chinh_sach_id,N':',DATALENGTH(g.ma)/2,N':',g.ma,N':',DATALENGTH(req.ma)/2,N':',req.ma))),2)))
                        """,
                Integer.class, type, requirement) > 0;
    }

    public List<Map<String, Object>> findNguCanhCapNhatMinhChungForEvidenceContextSuperseded(Long id) {
        return intake.rows("SELECT id FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung WHERE ngu_canh_truoc_id=?", id);
    }

    public List<Map<String, Object>> findLuotXetTiepForEvidenceContextView(Long id) {
        return intake.rows(
                "SELECT l.id,l.dot_nguon_id sourceRoundId,s.ten sourceRoundName,l.dot_dich_id targetRoundId,t.ten targetRoundName FROM dbo.mghp_luot_xet_tiep l JOIN dbo.mghp_dot_xet s ON s.id=l.dot_nguon_id JOIN dbo.mghp_dot_xet t ON t.id=l.dot_dich_id WHERE l.ngu_canh_dich_id=?",
                id);
    }

    public Map<String, Object> findSinhVienForEvidenceContextView(Long studentId) {
        return intake.row("SELECT mssv code,ho_ten name FROM dbo.sinh_vien WHERE id=?", studentId);
    }

    public Map<String, Object> findHocKyForEvidenceContextView(Long semesterId) {
        return intake.row(
                "SELECT id,ten name,nam_hoc_nguon academicYear,ngay_bat_dau starts,ngay_ket_thuc ends FROM dbo.hoc_ky WHERE id=?",
                semesterId);
    }

    public List<Map<String, Object>> findYeuCauBoSungForEvidenceContextView(Long rootId) {
        return intake.rows("""
                SELECT y.id,y.ngu_canh_minh_chung_id contextId,y.han_xu_ly deadline,k.ten semesterName
                FROM dbo.mghp_yeu_cau_bo_sung y LEFT JOIN dbo.hoc_ky k ON k.id=y.hoc_ky_minh_chung_id
                WHERE y.ho_so_id=? AND y.trang_thai IN(N'open',N'responded',N'expired')
                """, rootId);
    }

    public List<Map<String, Object>> findDanhGiaDieuKienForEvidenceContextView(Long id) {
        return intake.rows(
                "SELECT id,so_phien_ban_danh_gia revision,trang_thai_xu_ly status,ket_qua result,la_ban_hien_hanh currentVersion FROM dbo.mghp_danh_gia_dieu_kien WHERE ngu_canh_minh_chung_id=? ORDER BY so_phien_ban_danh_gia DESC",
                id);
    }

    public List<Map<String, Object>> findNghiaVuMinhChungForEvidenceContextView(Long id) {
        return intake.rows(
                """
                        SELECT v.id confirmationId,v.giay_to_id documentId,d.id dutyId,p.ten name,link.tep_dinh_kem_id fileId,
                         v.chung_minh_tu proofFrom,v.chung_minh_den proofUntil
                        FROM dbo.mghp_nghia_vu_minh_chung d JOIN dbo.mghp_xac_nhan_minh_chung v ON v.id=d.xac_nhan_su_dung_id
                        JOIN dbo.mghp_giay_to_ho_so doc ON doc.id=v.giay_to_id JOIN dbo.mghp_giay_to_bat_buoc p ON p.id=d.giay_to_bat_buoc_id
                        JOIN dbo.mghp_tep_minh_chung link ON link.giay_to_ho_so_id=doc.id WHERE d.ngu_canh_id=? AND d.trang_thai=N'satisfied' AND v.da_hoan_tat=1
                        """,
                id);
    }

    public List<Map<String, Object>> findNhatKyHoSoForEvidenceContextHistory(long context) {
        return intake.rows(
                """
                        SELECT e.id,e.hanh_dong action,e.ly_do reason,e.thoi_diem_tao at,e.nguoi_thao_tac_id actorId,
                         COALESCE(NULLIF(LTRIM(RTRIM(u.ho_ten)),N''),NULLIF(LTRIM(RTRIM(u.dia_chi_email)),N''),N'Người dùng CTSV') actorName,e.yeu_cau_bo_sung_id requestId,
                         e.nghia_vu_minh_chung_id dutyId,e.phien_ban_noi_dung_id revisionId,e.han_cu oldDeadline,e.han_moi newDeadline
                        FROM dbo.mghp_nhat_ky_ho_so e LEFT JOIN dbo.nguoi_dung u ON u.id=e.nguoi_thao_tac_id WHERE e.ngu_canh_minh_chung_id=? ORDER BY e.id DESC
                        """,
                context);
    }

    public Map<String, Object> findHocKyForEvidenceContextCreate(long term) {
        return intake.row(
                "SELECT ngay_bat_dau starts,ngay_ket_thuc ends,trang_thai_xac_minh_moc verified FROM dbo.hoc_ky WHERE id=?",
                term);
    }

    public Map<String, Object> findDanhGiaDieuKienForEvidenceContextCreate(long rootId) {
        return intake.row(
                """
                        SELECT TOP(1) pub.id publicationId,COALESCE(e.phien_ban_cap_nhat_minh_chung_id,e.phien_ban_ho_so_nguon_id) submissionId
                        FROM dbo.mghp_danh_gia_dieu_kien e JOIN dbo.mghp_ket_qua_hoc_ky k ON k.danh_gia_dieu_kien_id=e.id
                        JOIN dbo.mghp_dong_qd line ON line.id=k.dong_qd_id JOIN dbo.mghp_cong_bo pub ON pub.phien_ban_qd_id=line.phien_ban_qd_id
                        JOIN dbo.mghp_phien_ban_ho_so sub ON sub.id=COALESCE(e.phien_ban_cap_nhat_minh_chung_id,e.phien_ban_ho_so_nguon_id)
                        WHERE sub.ho_so_id=? AND pub.thoi_diem_cong_bo IS NOT NULL ORDER BY pub.thoi_diem_cong_bo,pub.id,e.id
                        """,
                rootId);
    }

    public List<Map<String, Object>> findNguCanhCapNhatMinhChungForEvidenceContextCreate(long rootId, long term,
            String scope) {
        return intake.rows(
                "SELECT id,so_vong number,trang_thai state FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung WHERE ho_so_id=? AND hoc_ky_id=? AND ma_pham_vi=? ORDER BY so_vong DESC",
                rootId, term, scope);
    }

    public Map<String, Object> findDotXetForEvidenceContextValidateRound(long round) {
        return intake.row(
                "SELECT hoc_ky_id term,thoi_diem_dong_xet sealed,trang_thai state FROM dbo.mghp_dot_xet WHERE id=?",
                round);
    }

    public List<Map<String, Object>> findChinhSachDotXetForEvidenceContextValidateRound(long round,
            Long policyVersionId) {
        return intake.rows(
                "SELECT id FROM dbo.mghp_chinh_sach_dot_xet WHERE dot_xet_id=? AND phien_ban_chinh_sach_id=?", round,
                policyVersionId);
    }

    public List<Map<String, Object>> findLoaiMinhChungForEvidenceContextResolveType(String code) {
        return intake.rows("SELECT id FROM dbo.mghp_loai_minh_chung WHERE ma=?", code);
    }

    public List<Map<String, Object>> findGiayToHoSoForEvidenceContextRequirePeriodicSource(long document) {
        return intake.rows(
                """
                        WITH lineage AS (
                         SELECT id,giay_nguon_id,phien_ban_ho_so_id FROM dbo.mghp_giay_to_ho_so WHERE id=?
                         UNION ALL SELECT source.id,source.giay_nguon_id,source.phien_ban_ho_so_id FROM dbo.mghp_giay_to_ho_so source
                         JOIN lineage child ON child.giay_nguon_id=source.id
                        ) SELECT phien_ban_ho_so_id submission FROM lineage WHERE giay_nguon_id IS NULL OPTION(MAXRECURSION 100)
                        """,
                document);
    }

    public List<Map<String, Object>> findHocKyDeNghiForEvidenceContextRequirePeriodicSource(long submission,
            Long semesterId) {
        return intake.rows("SELECT id FROM dbo.mghp_hoc_ky_de_nghi WHERE phien_ban_ho_so_id=? AND hoc_ky_id=?",
                submission, semesterId);
    }

    public List<Map<String, Object>> findHocKyDeNghiForEvidenceContextRequirePeriodicSource2(Long semesterId,
            long submission) {
        return intake.rows("""
                SELECT p.id FROM dbo.mghp_hoc_ky_de_nghi p JOIN dbo.hoc_ky k ON k.id=p.hoc_ky_id
                JOIN dbo.hoc_ky target ON target.id=? WHERE p.phien_ban_ho_so_id=?
                AND k.nam_hoc_nguon IS NOT NULL AND k.nam_hoc_nguon=target.nam_hoc_nguon
                """, semesterId, submission);
    }

    public List<Map<String, Object>> findGiayToHoSoForEvidenceContextDuty(Long typeId, Long rootId,
            Long requirementId) {
        return intake.rows(
                """
                        SELECT doc.id,doc.phien_ban_ho_so_id submissionId,doc.ngay_cap issuedOn,doc.ngay_het_han expiresOn,doc.so_giay_to documentNumber,doc.don_vi_cap issuer,
                         fileRef.tep_dinh_kem_id fileId,version.lan_sua_doi revision,version.thoi_diem_nop submittedAt,requirement.ten name
                        FROM dbo.mghp_giay_to_ho_so doc JOIN dbo.mghp_phien_ban_ho_so version ON version.id=doc.phien_ban_ho_so_id
                        JOIN dbo.mghp_tep_minh_chung fileRef ON fileRef.giay_to_ho_so_id=doc.id
                        JOIN dbo.mghp_giay_to_bat_buoc requirement ON requirement.id=doc.giay_to_bat_buoc_id
                        JOIN dbo.mghp_nhom_yeu_cau_giay_to reqGroup ON reqGroup.id=requirement.nhom_id
                        JOIN dbo.mghp_phien_ban_chinh_sach reqPolicy ON reqPolicy.id=reqGroup.phien_ban_chinh_sach_id
                        JOIN dbo.mghp_loai_minh_chung stableType ON stableType.id=?
                        WHERE version.ho_so_id=? AND (doc.giay_to_bat_buoc_id=? OR doc.loai_minh_chung_id=stableType.id OR requirement.loai_minh_chung_id=stableType.id
                         OR stableType.ma=N'lineage:'+LOWER(CONVERT(varchar(64),HASHBYTES('SHA2_256',CONVERT(varbinary(max),CONCAT(N'policy:',reqPolicy.chinh_sach_id,N':',DATALENGTH(reqGroup.ma)/2,N':',reqGroup.ma,N':',DATALENGTH(requirement.ma)/2,N':',requirement.ma))),2))) ORDER BY doc.id DESC
                        """,
                typeId, rootId, requirementId);
    }

    public List<Map<String, Object>> findKetQuaKiemTraGiayToForEvidenceContextDuty(Object value1) {
        return intake.rows(
                "SELECT id,loai_kiem_tra kind,ket_qua result FROM dbo.mghp_ket_qua_kiem_tra_giay_to WHERE giay_to_ho_so_id=? ORDER BY id",
                value1);
    }

    public List<Map<String, Object>> findQuaTrinhTheoHocForEvidenceEvaluationAccessSource(Long processId) {
        return intake.rows("SELECT id FROM dbo.qua_trinh_theo_hoc WHERE id=? AND trang_thai_doi_chieu=N'verified'",
                processId);
    }

    public List<Map<String, Object>> findLichSuTrangThaiSvForEvidenceEvaluationAccessSource(Long statusHistoryId,
            Long processId, Long semesterId) {
        return intake.rows(
                "SELECT id FROM dbo.lich_su_trang_thai_sv WHERE id=? AND qua_trinh_hoc_id=? AND hoc_ky_ap_dung_id=?",
                statusHistoryId, processId, semesterId);
    }

    public List<Map<String, Object>> findNghiaVuMinhChungForEvidenceEvaluationAccessProof(Long evidenceContextId,
            long confirmation) {
        return intake.rows(
                "SELECT id FROM dbo.mghp_nghia_vu_minh_chung WHERE ngu_canh_id=? AND xac_nhan_su_dung_id=? AND trang_thai=N'satisfied'",
                evidenceContextId, confirmation);
    }

    public Map<String, Object> findHocKyForEvidenceEvaluationAccessReady(Long semesterId) {
        return intake.row(
                "SELECT ngay_bat_dau start,ngay_ket_thuc finish,trang_thai_xac_minh_moc state FROM dbo.hoc_ky WHERE id=?",
                semesterId);
    }

    public Map<String, Object> findQuaTrinhTheoHocForEvidenceEvaluationAccessReady(Long processId) {
        return intake.row(
                "SELECT trang_thai_doi_chieu state,thoi_diem_bat_dau start,ngay_ket_thuc_thuc_te finish FROM dbo.qua_trinh_theo_hoc WHERE id=?",
                processId);
    }

    public Map<String, Object> findHocKyForEvidenceExistingPaperConfirm(Long semesterId) {
        return intake.row("SELECT ngay_bat_dau starts,ngay_ket_thuc ends FROM dbo.hoc_ky WHERE id=?", semesterId);
    }

    public List<Map<String, Object>> findKetQuaKiemTraGiayToForEvidenceExistingPaperConfirm(Long id, String kind,
            Long idValue) {
        return intake.rows(
                "SELECT id FROM dbo.mghp_ket_qua_kiem_tra_giay_to WHERE giay_to_ho_so_id=? AND loai_kiem_tra=? AND id>?",
                id, kind, idValue);
    }

    public Map<String, Object> findSinhVienForEvidenceExistingPaperConfirm(Long studentId) {
        return intake.row("SELECT nguoi_dung_id owner FROM dbo.sinh_vien WHERE id=?", studentId);
    }

    public List<Map<String, Object>> findXacNhanMinhChungForEvidenceObligationReuse(Long id) {
        return intake.rows("SELECT id FROM dbo.mghp_xac_nhan_minh_chung WHERE thay_the_id=?", id);
    }

    public Map<String, Object> findHocKyForEvidenceObligationReuse(Long semesterId) {
        return intake.row(
                "SELECT ngay_bat_dau starts,ngay_ket_thuc ends,nam_hoc_nguon academicYear FROM dbo.hoc_ky WHERE id=?",
                semesterId);
    }

    public Map<String, Object> findHocKyForEvidenceObligationReuse2(Long semesterId) {
        return intake.row("SELECT nam_hoc_nguon academicYear FROM dbo.hoc_ky WHERE id=?", semesterId);
    }

    public List<Map<String, Object>> findCanCuXacNhanMinhChungForEvidenceObligationReuse(Long id) {
        return intake.rows(
                "SELECT b.kiem_tra_id id,b.loai_kiem_tra kind,k.ket_qua result FROM dbo.mghp_can_cu_xac_nhan_minh_chung b JOIN dbo.mghp_ket_qua_kiem_tra_giay_to k ON k.id=b.kiem_tra_id WHERE b.xac_nhan_id=?",
                id);
    }

    public Map<String, Object> findHocKyForEvidenceObligationScan(long term) {
        return intake.row("SELECT ngay_bat_dau starts,ngay_ket_thuc ends FROM dbo.hoc_ky WHERE id=?", term);
    }

    public List<Map<String, Object>> findHoSoForEvidenceObligationScan(int size, long after) {
        return intake.rows(
                """
                        SELECT TOP(?) h.id,h.phien_ban_chinh_sach_id policy FROM dbo.mghp_ho_so h
                        WHERE h.id>? AND EXISTS(SELECT 1 FROM dbo.mghp_danh_gia_dieu_kien e JOIN dbo.mghp_ket_qua_hoc_ky k ON k.danh_gia_dieu_kien_id=e.id
                        JOIN dbo.mghp_dong_qd d ON d.id=k.dong_qd_id JOIN dbo.mghp_cong_bo p ON p.phien_ban_qd_id=d.phien_ban_qd_id WHERE e.ho_so_nguon_id=h.id)
                        ORDER BY h.id
                        """,
                size, after);
    }

    public List<Map<String, Object>> findNguCanhCapNhatMinhChungForEvidenceObligationScan(long root, long term,
            long policy) {
        return intake.rows(
                "SELECT id,trang_thai state FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung WHERE ho_so_id=? AND hoc_ky_id=? AND phien_ban_chinh_sach_id=? ORDER BY so_vong DESC",
                root, term, policy);
    }

    public List<Map<String, Object>> findXacNhanMinhChungForEvidenceRequestItemBody(Long id) {
        return intake.rows(
                "SELECT id,ket_qua result,ly_do reason,loai_thoi_han expiryKind,ngay_het_han expiresOn,chung_minh_tu proofFrom,chung_minh_den proofUntil FROM dbo.mghp_xac_nhan_minh_chung WHERE muc_bo_sung_id=? ORDER BY id",
                id);
    }

    public List<Map<String, Object>> findKetQuaKiemTraGiayToForEvidenceRequestItemBody(Long responseDocumentId) {
        return intake.rows(
                "SELECT id,loai_kiem_tra kind,ket_qua result,ghi_chu note,thoi_diem_thao_tac checkedAt FROM dbo.mghp_ket_qua_kiem_tra_giay_to WHERE giay_to_ho_so_id=? ORDER BY id",
                responseDocumentId);
    }

    public List<Map<String, Object>> findMucPhienBanBoSungForEvidenceRequestView(Long id) {
        return intake.rows(
                "SELECT id,nghia_vu_id dutyId,quy_tac_ap_dung rules,ly_do reason FROM dbo.mghp_muc_phien_ban_bo_sung WHERE phien_ban_id=? ORDER BY id",
                id);
    }

    public Map<String, Object> findSinhVienForEvidenceRequestView(Long studentId) {
        return intake.row("SELECT mssv code,ho_ten name FROM dbo.sinh_vien WHERE id=?", studentId);
    }

    public Map<String, Object> findHocKyForEvidenceRequestView(Long evidenceSemesterId) {
        return intake.row(
                "SELECT id,ten name,nam_hoc_nguon academicYear,ngay_bat_dau starts,ngay_ket_thuc ends FROM dbo.hoc_ky WHERE id=?",
                evidenceSemesterId);
    }

    public List<Map<String, Object>> findYeuCauBoSungForEvidenceRequestCreate(String value1) {
        return intake.rows("SELECT id FROM dbo.mghp_yeu_cau_bo_sung WHERE ma_phat_hanh=?", value1);
    }

    public List<Map<String, Object>> findMucPhienBanBoSungForEvidenceRequestCreate(Long id) {
        return intake.rows("SELECT nghia_vu_id id FROM dbo.mghp_muc_phien_ban_bo_sung WHERE phien_ban_id=?", id);
    }

    public List<Map<String, Object>> findYeuCauBoSungForEvidenceRequestCreate2(Long id) {
        return intake.rows(
                "SELECT id FROM dbo.mghp_yeu_cau_bo_sung WHERE ho_so_id=? AND trang_thai IN(N'open',N'responded',N'expired')",
                id);
    }

    public Map<String, Object> findYeuCauBoSungForEvidenceRequestCreate3(Long id) {
        return intake.row("SELECT COALESCE(MAX(so_vong),0)+1 n FROM dbo.mghp_yeu_cau_bo_sung WHERE ho_so_id=?", id);
    }

    public Map<String, Object> findSinhVienForEvidenceRequestNotify(Long studentId) {
        return intake.row("SELECT nguoi_dung_id owner FROM dbo.sinh_vien WHERE id=?", studentId);
    }

    public List<Map<String, Object>> findYeuCauBoSungForEvidenceSourceManifestPrepare(long round) {
        return intake.rows(
                """
                        SELECT y.ho_so_id root FROM dbo.mghp_yeu_cau_bo_sung y JOIN dbo.mghp_ngu_canh_cap_nhat_minh_chung c ON c.id=y.ngu_canh_minh_chung_id
                        WHERE c.dot_xet_id=? AND y.trang_thai IN(N'open',N'responded',N'expired') ORDER BY y.id
                        """,
                round);
    }

    public List<Map<String, Object>> findNguCanhCapNhatMinhChungForEvidenceSourceManifestPrepare(long round) {
        return intake.rows(
                """
                        SELECT c.id,c.ho_so_id root FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung c WHERE c.dot_xet_id=?
                        AND NOT EXISTS(SELECT 1 FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung n WHERE n.ho_so_id=c.ho_so_id AND n.hoc_ky_id=c.hoc_ky_id
                         AND n.ma_pham_vi=c.ma_pham_vi AND n.dot_xet_id=c.dot_xet_id AND n.so_vong>c.so_vong) ORDER BY c.id
                        """,
                round);
    }

    public List<Map<String, Object>> findDanhGiaDieuKienForEvidenceSourceManifestPrepare(Object value1) {
        return intake.rows(
                "SELECT TOP(1) id FROM dbo.mghp_danh_gia_dieu_kien WHERE ngu_canh_minh_chung_id=? ORDER BY so_phien_ban_danh_gia DESC",
                value1);
    }

    public List<Map<String, Object>> findDanhGiaDieuKienForEvidenceSourceManifestPrepare2(long round) {
        return intake.rows(
                """
                        SELECT e.id FROM dbo.mghp_danh_gia_dieu_kien e LEFT JOIN dbo.mghp_ho_so h ON h.id=e.ho_so_nguon_id
                        WHERE e.dot_xet_id=? AND e.trang_thai_xu_ly=N'confirmed' AND e.la_ban_hien_hanh=1
                        AND (e.ngu_canh_minh_chung_id IS NULL OR NOT EXISTS(SELECT 1 FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung c
                         JOIN dbo.mghp_ngu_canh_cap_nhat_minh_chung n ON n.ho_so_id=c.ho_so_id AND n.hoc_ky_id=c.hoc_ky_id AND n.ma_pham_vi=c.ma_pham_vi
                         AND n.dot_xet_id=c.dot_xet_id AND n.so_vong>c.so_vong WHERE c.id=e.ngu_canh_minh_chung_id))
                        AND (h.id IS NULL OR h.trang_thai NOT IN(N'withdrawn',N'rejected')) ORDER BY e.id
                        """,
                round);
    }

    public Map<String, Object> findTepDinhKemForEvidenceSourceManifestMember(long file) {
        return intake.row(
                "SELECT id,sha256 hash,trang_thai_luu_tru state,kieu_noi_dung mime,thoi_diem_xoa deleted FROM dbo.tep_dinh_kem WHERE id=?",
                file);
    }

    public List<Map<String, Object>> findCanCuXacNhanMinhChungForEvidenceSourceManifestMember(Long id) {
        return intake.rows(
                "SELECT b.kiem_tra_id id,b.loai_kiem_tra kind,k.ket_qua result,k.ket_qua_kiem_tra_duoc_thay_the_id previousId FROM dbo.mghp_can_cu_xac_nhan_minh_chung b JOIN dbo.mghp_ket_qua_kiem_tra_giay_to k ON k.id=b.kiem_tra_id WHERE b.xac_nhan_id=? ORDER BY b.loai_kiem_tra",
                id);
    }

    public List<Map<String, Object>> findNguCanhCapNhatMinhChungForEvidenceSourceManifestPersist(long round) {
        return intake.rows("SELECT id FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung WHERE dot_xet_id=? ORDER BY id",
                round);
    }

    public Map<String, Object> findDotXetForEvidenceSourceManifestRead(long round) {
        return intake.row(
                "SELECT giao_thuc_nguon protocol,snapshot_nguon_dong_xet payload,sha256_nguon_dong_xet hash,thoi_diem_dong_xet closedAt FROM dbo.mghp_dot_xet WHERE id=?",
                round);
    }

    public List<Map<String, Object>> findNguonChotDotForEvidenceSourceManifestRead(long round) {
        return intake.rows(
                "SELECT id,du_lieu_nguon payload,sha256 hash FROM dbo.mghp_nguon_chot_dot WHERE dot_xet_id=? ORDER BY id",
                round);
    }

    public List<Map<String, Object>> findThanhPhanNguonChotForEvidenceSourceManifestRead(Object value1) {
        return intake.rows(
                "SELECT du_lieu_nguon payload,sha256 hash FROM dbo.mghp_thanh_phan_nguon_chot WHERE nguon_chot_id=? ORDER BY id",
                value1);
    }

    public List<Map<String, Object>> findKetQuaKiemTraGiayToForEvidenceVerificationConfirm(Long id, String kind,
            Long idValue) {
        return intake.rows(
                "SELECT id FROM dbo.mghp_ket_qua_kiem_tra_giay_to WHERE giay_to_ho_so_id=? AND loai_kiem_tra=? AND id>?",
                id, kind, idValue);
    }

    public Map<String, Object> findHocKyForEvidenceVerificationConfirm(Long semesterId) {
        return intake.row("SELECT ngay_bat_dau starts,ngay_ket_thuc ends FROM dbo.hoc_ky WHERE id=?", semesterId);
    }

}
