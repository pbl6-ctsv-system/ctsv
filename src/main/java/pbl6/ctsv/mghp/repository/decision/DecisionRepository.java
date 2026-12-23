package pbl6.ctsv.mghp.repository.decision;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.entity.decision.DecisionMinutes;
import pbl6.ctsv.mghp.entity.decision.DecisionRoot;
import pbl6.ctsv.mghp.entity.decision.DecisionVersion;
import pbl6.ctsv.mghp.entity.intake.MghpRow;
import pbl6.ctsv.mghp.repository.MghpJdbcRows;

@Repository
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class DecisionRepository {

    @PersistenceContext
    EntityManager em;

    final JdbcTemplate jdbc;

    public DecisionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean conflictingAward(long process, long semester, String scope, long round) {
        return jdbc.queryForObject(
                """
                        SELECT COUNT_BIG(*) FROM dbo.mghp_dong_qd line JOIN dbo.mghp_phien_ban_qd version ON version.id=line.phien_ban_qd_id
                        JOIN dbo.mghp_quyet_dinh decision ON decision.id=version.quyet_dinh_id
                        WHERE line.qua_trinh_hoc_id=? AND line.hoc_ky_ap_dung_id=? AND line.ma_pham_vi=? AND decision.dot_xet_id<>?
                        AND (EXISTS(SELECT 1 FROM dbo.mghp_cong_bo pub WHERE pub.phien_ban_qd_id=version.id) OR version.trang_thai=N'locked'
                        AND NOT EXISTS(SELECT 1 FROM dbo.mghp_phien_ban_qd next_v WHERE next_v.quyet_dinh_id=version.quyet_dinh_id AND next_v.lan_sua_doi>version.lan_sua_doi))
                        """,
                Long.class, process, semester, scope, round) > 0;
    }

    public boolean conflictingStudentAward(long student, long semester, String scope, long round) {
        return jdbc.queryForObject("""
                SELECT COUNT_BIG(*) FROM dbo.mghp_dong_qd line JOIN dbo.mghp_phien_ban_qd version ON version.id=line.phien_ban_qd_id
                JOIN dbo.mghp_quyet_dinh decision ON decision.id=version.quyet_dinh_id
                WHERE line.sinh_vien_id=? AND line.hoc_ky_ap_dung_id=? AND line.ma_pham_vi=? AND decision.dot_xet_id<>?
                AND (EXISTS(SELECT 1 FROM dbo.mghp_cong_bo pub WHERE pub.phien_ban_qd_id=version.id) OR version.trang_thai=N'locked'
                AND NOT EXISTS(SELECT 1 FROM dbo.mghp_phien_ban_qd next_v WHERE next_v.quyet_dinh_id=version.quyet_dinh_id AND next_v.lan_sua_doi>version.lan_sua_doi))
                """, Long.class, student, semester, scope, round) > 0;
    }

    public boolean studentPublished(long student, long semester, String scope) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.mghp_dong_qd l JOIN dbo.mghp_cong_bo p ON p.phien_ban_qd_id=l.phien_ban_qd_id
                WHERE l.sinh_vien_id=? AND l.hoc_ky_ap_dung_id=? AND l.ma_pham_vi=?
                """, Integer.class, student, semester, scope) > 0;
    }

    public <T extends MghpRow> T save(T row) {
        em.persist(row);
        em.flush();
        if (row instanceof DecisionRoot || row instanceof DecisionVersion || row instanceof DecisionMinutes)
            em.refresh(row);
        return row;
    }

    public <T> T find(Class<T> type, long id) {
        var row = em.find(type, id);
        if (row == null)
            throw IntakeProblem.missing();
        return row;
    }

    public <T> List<T> children(Class<T> type, String field, long id) {
        return em.createQuery("from " + em.getMetamodel().entity(type).getName() + " where " + field + "=:id order by id", type)
            .setParameter("id", id)
            .getResultList();
    }

    public <T> List<T> pageChildren(Class<T> type, String field, long id, int page, int size) {
        long offset = (long) page * size;
        if (offset > Integer.MAX_VALUE)
            return List.of();
        return em.createQuery("from " + em.getMetamodel().entity(type).getName() + " where " + field + "=:id order by id", type)
            .setParameter("id", id)
            .setFirstResult((int) offset)
            .setMaxResults(size)
            .getResultList();
    }

    public long countChildren(Class<?> type, String field, long id) {
        return em
            .createQuery("select count(c) from " + em.getMetamodel().entity(type).getName() + " c where " + field + "=:id", Long.class)
            .setParameter("id", id)
            .getSingleResult();
    }

    public List<DecisionVersion> versions(long root) {
        return em.createQuery("from P10Version where rootId=:id order by revision desc", DecisionVersion.class)
            .setParameter("id", root)
            .getResultList();
    }

    public DecisionRoot byRound(long round) {
        return em.createQuery("from P10Root where roundId=:id", DecisionRoot.class)
            .setParameter("id", round)
            .getResultStream()
            .findFirst()
            .orElse(null);
    }

    public boolean codeExists(String code) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_quyet_dinh WHERE ma_qd=?", Integer.class, code) > 0;
    }

    public boolean unitExists(long id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM dbo.don_vi WHERE id=?", Integer.class, id) == 1;
    }

    public boolean minutesCodeExists(String code) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_bien_ban WHERE ma_bb=?", Integer.class, code) > 0;
    }

    public long countRoots(Long round) {
        var q = em.createQuery("select count(r) from P10Root r" + (round == null ? "" : " where roundId=:round"),
                Long.class);
        if (round != null)
            q.setParameter("round", round);
        return q.getSingleResult();
    }

    public DecisionRoot lockRoot(long id) {
        if (jdbc.queryForList("SELECT id FROM dbo.mghp_quyet_dinh WITH(UPDLOCK,HOLDLOCK) WHERE id=?", Long.class, id)
            .isEmpty())
            throw IntakeProblem.missing();
        return find(DecisionRoot.class, id);
    }

    public void touch(DecisionRoot root) {
        em.flush();
        if (jdbc.update("UPDATE dbo.mghp_quyet_dinh SET ma_qd=ma_qd WHERE id=? AND phien_ban_ky_thuat=?", root.id,
                root.fence) != 1)
            throw new IntakeProblem(412, "VERSION_CONFLICT", "If-Match");
        em.refresh(root);
    }

    public void refresh(Object v) {
        em.flush();
        em.refresh(v);
    }

    public void councilClosed(long round, long actor, OffsetDateTime now) {
        var fence = jdbc.queryForObject("SELECT phien_ban FROM dbo.mghp_dot_xet WHERE id=?", byte[].class, round);
        if (jdbc.update(
                "UPDATE dbo.mghp_dot_xet SET nguoi_chot_hoi_dong_id=?,thoi_diem_hoi_dong_chot=? WHERE id=? AND phien_ban=? AND thoi_diem_hoi_dong_chot IS NULL",
                actor, now, round, fence) != 1)
            throw IntakeProblem.conflict("DECISION_NOT_READY");
    }

    public void lockVersion(DecisionVersion v, long actor, OffsetDateTime now) {
        em.flush();
        if (jdbc.update(
                "UPDATE dbo.mghp_phien_ban_qd SET trang_thai=N'locked',nguoi_chot_id=?,thoi_diem_chot=? WHERE id=? AND phien_ban_ky_thuat=? AND thoi_diem_chot IS NULL",
                actor, now, v.id, v.fence) != 1)
            throw new IntakeProblem(412, "VERSION_CONFLICT", "If-Match");
        em.refresh(v);
    }

    public List<DecisionRoot> roots(Long round, int page, int size) {
        var q = em.createQuery("from P10Root" + (round == null ? "" : " where roundId=:round") + " order by id desc",
                DecisionRoot.class);
        if (round != null)
            q.setParameter("round", round);
        long offset = (long) page * size;
        if (offset > Integer.MAX_VALUE)
            return List.of();
        return q.setFirstResult((int) offset).setMaxResults(size).getResultList();
    }

    public boolean published(long process, long semester, String scope) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.mghp_dong_qd l JOIN dbo.mghp_cong_bo p ON p.phien_ban_qd_id=l.phien_ban_qd_id
                WHERE l.qua_trinh_hoc_id=? AND l.hoc_ky_ap_dung_id=? AND l.ma_pham_vi=?
                """, Integer.class, process, semester, scope) > 0;
    }

    public Map<String, Object> findDanhGiaDieuKienForDecisionCandidate(Long evaluationId) {
        return MghpJdbcRows.row(jdbc,
                "SELECT s.ho_so_id applicationId,s.mssv_khai_bao studentCode,s.ho_ten_khai_bao fullName,e.phien_ban_chinh_sach_id policyVersionId,p.ten_tai_thoi_diem_chot policyName,p.uu_tien_khi_cung_muc tiePriority FROM dbo.mghp_danh_gia_dieu_kien e JOIN dbo.mghp_phien_ban_chinh_sach p ON p.id=e.phien_ban_chinh_sach_id JOIN dbo.mghp_phien_ban_ho_so s ON s.id=COALESCE(e.phien_ban_cap_nhat_minh_chung_id,e.phien_ban_ho_so_nguon_id) WHERE e.id=?",
                evaluationId);
    }

    public List<Map<String, Object>> findLienKetPhienBanVanBanForDecisionDocuments(long version, long versionValue) {
        return MghpJdbcRows.rows(jdbc,
                """
                        SELECT l.id,l.loai_van_ban documentType,l.phien_ban_van_ban_dung_chung_id documentVersionId,l.trang_thai status
                        FROM dbo.mghp_lien_ket_phien_ban_van_ban l
                        WHERE l.phien_ban_qd_id=? OR l.bien_ban_id IN(SELECT id FROM dbo.mghp_bien_ban WHERE phien_ban_qd_nguon_id=?) ORDER BY l.id
                        """,
                version, versionValue);
    }

    public Map<String, Object> findLopSinhHoatForDecisionSnapshot(Long classId) {
        return MghpJdbcRows.row(jdbc, "SELECT ma FROM dbo.lop_sinh_hoat WHERE id=?", classId);
    }

    public Map<String, Object> findDotXetForDecisionMeeting(Long roundId) {
        return MghpJdbcRows.row(jdbc, "SELECT hoc_ky_id id FROM dbo.mghp_dot_xet WHERE id=?", roundId);
    }

    public Map<String, Object> findDotXetForDecisionSourceReady(long roundId) {
        return MghpJdbcRows.row(jdbc,
                "SELECT thoi_diem_dong_xet closedAt,sha256_nguon_dong_xet sourceHash,giao_thuc_nguon protocol FROM dbo.mghp_dot_xet WHERE id=?",
                roundId);
    }

    public List<Map<String, Object>> findDanhGiaDieuKienForDecisionSourceReady(long roundId, long roundIdValue) {
        return MghpJdbcRows.rows(jdbc,
                """
                        SELECT DISTINCT e.id FROM dbo.mghp_danh_gia_dieu_kien e
                        JOIN dbo.mghp_phien_ban_ho_so v ON v.id=COALESCE(e.phien_ban_cap_nhat_minh_chung_id,e.phien_ban_ho_so_nguon_id)
                        JOIN dbo.mghp_ho_so h ON h.id=v.ho_so_id
                        JOIN dbo.mghp_hoc_ky_de_nghi req ON req.phien_ban_ho_so_id=v.id AND req.hoc_ky_id=e.hoc_ky_ap_dung_id AND req.phien_ban_chinh_sach_id=e.phien_ban_chinh_sach_id
                        WHERE e.ngu_canh_minh_chung_id IS NULL AND e.dot_xet_id=? AND COALESCE(v.dot_tiep_nhan_id,h.dot_xet_id)=?
                        AND e.ket_qua=N'dat' AND e.trang_thai_xu_ly=N'confirmed' AND e.la_ban_hien_hanh=1
                        AND h.trang_thai NOT IN(N'withdrawn',N'rejected')
                        AND NOT EXISTS(SELECT 1 FROM dbo.mghp_phien_ban_ho_so n WHERE n.ho_so_id=v.ho_so_id AND n.ngu_canh_minh_chung_id IS NULL
                          AND COALESCE(n.dot_tiep_nhan_id,h.dot_xet_id)=COALESCE(v.dot_tiep_nhan_id,h.dot_xet_id)
                          AND COALESCE(n.quyen_huong_cap_nhat_id,0)=COALESCE(v.quyen_huong_cap_nhat_id,0) AND n.id>v.id)
                        ORDER BY e.id
                        """,
                roundId, roundIdValue);
    }

}
