package pbl6.ctsv.mghp.repository.reports;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import pbl6.ctsv.mghp.HandlerException.ReportsProblem;
import pbl6.ctsv.mghp.dto.reports.ReportsFilter;
import pbl6.ctsv.mghp.dto.round.RoundSearch;
import pbl6.ctsv.mghp.mapper.reports.ApplicationExportMapper;
import pbl6.ctsv.mghp.mapper.reports.ReportsMetrics;
import pbl6.ctsv.mghp.repository.intake.ApplicationWorkflow;
import pbl6.ctsv.mghp.repository.round.RoundSearchSql;

@Repository
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class ReportsRepository {

    private final JdbcTemplate jdbc;

    private final ApplicationWorkflow workflow;

    public ReportsRepository(JdbcTemplate jdbc, ApplicationWorkflow workflow) {
        this.jdbc = jdbc;
        this.workflow = workflow;
    }

    public static final String PUBLISHED = " EXISTS(SELECT 1 FROM dbo.mghp_quyet_dinh q JOIN dbo.mghp_phien_ban_qd v ON v.quyet_dinh_id=q.id JOIN dbo.mghp_cong_bo p ON p.phien_ban_qd_id=v.id WHERE q.dot_xet_id=d.id AND p.thoi_diem_cong_bo IS NOT NULL)";

    public String where(ReportsFilter f, List<Object> args) {
        return where(f, args, List.of());
    }

    private String where(ReportsFilter f, List<Object> args, List<Long> semesters) {
        String where = " WHERE 1=1" + filterSql(f, args)
                + (f.view().equals("results") ? " AND d.trang_thai=N'completed' AND" + PUBLISHED : "");
        if (!semesters.isEmpty()) {
            where += " AND d.hoc_ky_id IN(" + String.join(",", Collections.nCopies(semesters.size(), "?")) + ")";
            args.addAll(semesters);
        }
        return where;
    }

    public List<Map<String, Object>> rounds(ReportsFilter f) {
        return rounds(f, List.of());
    }

    public List<Map<String, Object>> rounds(ReportsFilter f, List<Long> semesters) {
        var args = new ArrayList<Object>();
        String where = where(f, args, semesters);
        List<Map<String, Object>> result = jdbc
            .query("""
                    SELECT d.id,d.ma_dot_xet code,d.ten name,d.trang_thai status,d.hoc_ky_id semesterId,h.ma semesterCode,h.ten semesterName,h.nam_hoc_nguon academicYear,h.ngay_bat_dau semesterStart,h.so_thu_tu semesterOrder,
                    d.thoi_diem_hoan_tat completedAt,p.publishedAt,
                    d.thoi_diem_mo opensAt,d.han_nop submissionDeadline,d.han_ra_soat reviewDeadline,d.bo_sung_du_kien_tu supplementStart,d.bo_sung_du_kien_den supplementEnd,
                    d.ra_soat_du_kien_tu reviewStart,d.ngay_hop_du_kien meetingDate,d.ky_du_kien_tu signingStart,d.ky_du_kien_den signingEnd,d.cong_bo_du_kien_tu publicationStart,d.cong_bo_du_kien_den publicationEnd,
                    d.thoi_diem_chot_online intakeSealedAt,d.thoi_diem_dong_xet reviewClosedAt,mt.meetingAt,sg.signingCompletedAt,ev.openedAt,ev.receivingClosedAt
                    FROM dbo.mghp_dot_xet d JOIN dbo.hoc_ky h ON h.id=d.hoc_ky_id
                    OUTER APPLY(SELECT MAX(p.thoi_diem_cong_bo) publishedAt FROM dbo.mghp_quyet_dinh q JOIN dbo.mghp_phien_ban_qd v ON v.quyet_dinh_id=q.id JOIN dbo.mghp_cong_bo p ON p.phien_ban_qd_id=v.id WHERE q.dot_xet_id=d.id) p
                    OUTER APPLY(SELECT TOP(1) b.thoi_diem_hop meetingAt FROM dbo.mghp_bien_ban b JOIN dbo.mghp_phien_ban_qd v ON v.id=b.phien_ban_qd_nguon_id WHERE b.dot_xet_id=d.id AND v.trang_thai=N'locked' ORDER BY v.lan_sua_doi DESC,b.id DESC) mt
                    OUTER APPLY(SELECT MAX(req.thoi_diem_hoan_tat) signingCompletedAt FROM dbo.mghp_quyet_dinh root JOIN dbo.mghp_phien_ban_qd v ON v.quyet_dinh_id=root.id JOIN dbo.mghp_lien_ket_phien_ban_van_ban l ON l.phien_ban_qd_id=v.id JOIN dbo.yeu_cau_ky req ON req.phien_ban_van_ban_id=l.phien_ban_van_ban_dung_chung_id WHERE root.dot_xet_id=d.id AND l.trang_thai=N'current' AND req.trang_thai=N'completed' AND NOT EXISTS(SELECT 1 FROM dbo.mghp_phien_ban_qd newer WHERE newer.quyet_dinh_id=v.quyet_dinh_id AND newer.lan_sua_doi>v.lan_sua_doi)) sg
                    OUTER APPLY(SELECT MIN(CASE WHEN a.hanh_dong=N'ROUND_OPEN' THEN a.thoi_diem_tao END) openedAt,MAX(CASE WHEN a.hanh_dong=N'ROUND_CLOSE' THEN a.thoi_diem_tao END) receivingClosedAt FROM dbo.nhat_ky_thao_tac a WHERE a.loai_doi_tuong=N'mghp_dot_xet' AND a.doi_tuong_id=CONVERT(varchar(20),d.id)) ev
                    """
                    + where + " ORDER BY h.ngay_bat_dau,h.id,d.id", (r, n) -> {
                        var row = new LinkedHashMap<String, Object>();
                        for (int i = 1; i <= r.getMetaData().getColumnCount(); i++) {
                            Object value = r.getObject(i);
                            if (value != null
                                    && "datetimeoffset".equalsIgnoreCase(r.getMetaData().getColumnTypeName(i)))
                                value = r.getObject(i, OffsetDateTime.class);
                            row.put(r.getMetaData().getColumnLabel(i), value);
                        }
                        return row;
                    }, args.toArray());
        if (f.roundId() != null && result.isEmpty()
                || !f.compareRoundIds().isEmpty() && result.size() != f.compareRoundIds().size())
            throw ReportsProblem.missing();
        if (f.semesterId() != null) {
            var validationArgs = new ArrayList<Object>();
            String constraint = RoundSearchSql.append(new RoundSearch(f.academicYear(), f.semesterId(), null), "d",
                    validationArgs);
            if (jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.mghp_dot_xet d WHERE 1=1" + constraint, Long.class,
                    validationArgs.toArray()) == 0)
                throw ReportsProblem.invalid("semesterId");
        }
        return result;
    }

    public List<ReportsMetrics.Case> cases(ReportsFilter f) {
        return cases(f, List.of());
    }

    public List<ReportsMetrics.Case> cases(ReportsFilter f, List<Long> semesters) {
        var args = new ArrayList<Object>();
        String where = where(f, args, semesters);
        return jdbc
            .query("""
                    WITH members AS (
                     SELECT s.ho_so_id,COALESCE(s.dot_tiep_nhan_id,h.dot_xet_id) roundId FROM dbo.mghp_phien_ban_ho_so s JOIN dbo.mghp_ho_so h ON h.id=s.ho_so_id
                     UNION SELECT e.ho_so_nguon_id,e.dot_xet_id FROM dbo.mghp_danh_gia_dieu_kien e WHERE e.ho_so_nguon_id IS NOT NULL AND e.dot_xet_id IS NOT NULL
                     UNION SELECT h.id,h.dot_xet_id FROM dbo.mghp_ho_so h
                    )
                    SELECT a.id applicationId,a.ma_ho_so applicationCode,a.sinh_vien_id studentId,
                     s.mssv_khai_bao studentCode,s.ho_ten_khai_bao fullName,s.ma_lop_luc_nop classCode,d.id roundId,d.ten roundName,h.id semesterId,h.ten semesterName,h.nam_hoc_nguon academicYear,
                     COALESCE((SELECT cr.code_snapshot FROM dbo.mghp_policy_content_revision cr WHERE cr.physical_id=pv.id),pol.ma) policyCode,pv.ty_le_giam policyRate,s.khoa_quan_ly_khai_bao_id facultyId,s.ten_khoa_luc_nop facultyName,
                     CASE WHEN s.id=(SELECT TOP(1) last.id FROM dbo.mghp_phien_ban_ho_so last WHERE last.ho_so_id=a.id ORDER BY last.lan_sua_doi DESC,last.id DESC) THEN a.trang_thai ELSE log.trang_thai_moi END intake,
                     e.ket_qua result,CASE WHEN EXISTS(SELECT 1 FROM dbo.mghp_danh_gia_dieu_kien pending WHERE pending.ho_so_nguon_id=a.id AND pending.dot_xet_id=d.id AND pending.phien_ban_ho_so_nguon_id=s.id AND pending.trang_thai_xu_ly=N'draft') THEN 1 ELSE 0 END draft,
                     d.thoi_diem_chot_online onlineClosedAt,d.thoi_diem_dong_xet closedAt,d.trang_thai roundStatus,c.selection,c.published,
                     CASE WHEN s.id=(SELECT TOP(1) last.id FROM dbo.mghp_phien_ban_ho_so last WHERE last.ho_so_id=a.id ORDER BY last.lan_sua_doi DESC,last.id DESC) THEN 1 ELSE 0 END currentSource,
                     CASE WHEN EXISTS(SELECT 1 FROM dbo.mghp_ket_qua_hoc_ky k
                       JOIN dbo.mghp_dong_qd line ON line.id=k.dong_qd_id
                       JOIN dbo.mghp_phien_ban_qd version ON version.id=line.phien_ban_qd_id
                       JOIN dbo.mghp_quyet_dinh decision ON decision.id=version.quyet_dinh_id
                       JOIN dbo.mghp_cong_bo publication ON publication.phien_ban_qd_id=version.id
                       WHERE k.danh_gia_dieu_kien_id=e.id AND decision.dot_xet_id=d.id AND k.sinh_vien_id=a.sinh_vien_id
                       AND k.la_ban_hien_hanh=1 AND k.trang_thai=N'published' AND k.loai_thao_tac IN(N'apply',N'adjust')
                       AND publication.thoi_diem_cong_bo IS NOT NULL) THEN 1 ELSE 0 END canonicalPublished,
                     CASE WHEN EXISTS(SELECT 1 FROM dbo.mghp_yeu_cau_bo_sung req JOIN dbo.mghp_phien_ban_ho_so base ON base.id=req.phien_ban_lam_co_so_id WHERE req.ho_so_id=a.id AND COALESCE(req.dot_tiep_nhan_id,base.dot_tiep_nhan_id,a.dot_xet_id)=d.id) THEN 1 ELSE 0 END hadSupplement
                    FROM members m JOIN dbo.mghp_ho_so a ON a.id=m.ho_so_id JOIN dbo.mghp_dot_xet d ON d.id=m.roundId JOIN dbo.hoc_ky h ON h.id=d.hoc_ky_id
                    OUTER APPLY(SELECT TOP(1) x.trang_thai_lua_chon selection,eval.phien_ban_ho_so_nguon_id sourceId,eval.id evaluationId,
                      CASE WHEN EXISTS(SELECT 1 FROM dbo.mghp_cong_bo p WHERE p.phien_ban_qd_id=v.id AND p.thoi_diem_cong_bo IS NOT NULL) THEN 1 ELSE 0 END published
                     FROM dbo.mghp_ung_vien_phien_ban_qd x JOIN dbo.mghp_danh_gia_dieu_kien eval ON eval.id=x.danh_gia_dieu_kien_id
                     JOIN dbo.mghp_phien_ban_qd v ON v.id=x.phien_ban_qd_id JOIN dbo.mghp_quyet_dinh q ON q.id=v.quyet_dinh_id
                     WHERE eval.ho_so_nguon_id=a.id AND q.dot_xet_id=d.id AND v.trang_thai=N'locked'
                     AND NOT EXISTS(SELECT 1 FROM dbo.mghp_phien_ban_qd newer WHERE newer.quyet_dinh_id=v.quyet_dinh_id AND newer.lan_sua_doi>v.lan_sua_doi)
                     ORDER BY v.id DESC,CASE WHEN x.trang_thai_lua_chon=N'fully_selected' THEN 0 ELSE 1 END,x.id) c
                    OUTER APPLY(SELECT TOP(1) x.* FROM dbo.mghp_phien_ban_ho_so x WHERE x.ho_so_id=a.id AND (x.id=c.sourceId OR c.sourceId IS NULL AND COALESCE(x.dot_tiep_nhan_id,a.dot_xet_id)=d.id) ORDER BY x.lan_sua_doi DESC,x.id DESC) s
                    OUTER APPLY(SELECT TOP(1) x.* FROM dbo.mghp_danh_gia_dieu_kien x WHERE x.ho_so_nguon_id=a.id AND (x.id=c.evaluationId OR c.evaluationId IS NULL AND x.phien_ban_ho_so_nguon_id=s.id AND x.dot_xet_id=d.id AND x.trang_thai_xu_ly=N'confirmed') ORDER BY x.so_phien_ban_danh_gia DESC,x.id DESC) e
                    OUTER APPLY(SELECT TOP(1) x.trang_thai_moi FROM dbo.mghp_nhat_ky_ho_so x WHERE x.ho_so_id=a.id AND x.phien_ban_ho_so_id=s.id AND x.trang_thai_moi IS NOT NULL ORDER BY x.id DESC) log
                    LEFT JOIN dbo.mghp_phien_ban_chinh_sach pv ON pv.id=COALESCE(e.phien_ban_chinh_sach_id,s.phien_ban_chinh_sach_ke_khai_id,a.phien_ban_chinh_sach_id)
                    LEFT JOIN dbo.mghp_chinh_sach pol ON pol.id=pv.chinh_sach_id
                    """
                    + where + " ORDER BY d.id,a.id", (r, n) -> {
                        var facts = new HashMap<String, Object>();
                        for (String key : List.of("intake", "result", "draft", "onlineClosedAt", "closedAt",
                                "roundStatus", "selection", "published"))
                            facts.put(key, r.getObject(key));
                        var fields = workflow.fields(facts);
                        String online = (String) fields.get("onlineStatus"),
                                paper = (String) fields.get("hardCopyStatus"),
                                choice = (String) fields.get("councilResult");
                        boolean showChoice = f.view().equals("operations") || r.getInt("published") == 1;
                        String stage = showChoice && choice != null ? choice
                                : online.equals("rejected") || paper.equals("rejected") ? "rejected"
                                        : online.equals("withdrawn") ? "withdrawn" : online.equals("supplementing")
                                                ? "supplementing"
                                                : online.equals("supplement_responded") ? "supplement_responded"
                                                        : paper.equals("approved") ? "council_pending"
                                                                : online.equals("approved") ? "hard_copy_pending"
                                                                        : online.equals("pending") ? "online_pending"
                                                                                : "unspecified";
                        String app = r.getString("applicationId"), round = r.getString("roundId"), url = null,
                                label = null;
                        if (f.view().equals("operations")) {
                            if ("completed".equals(r.getString("roundStatus"))) {
                                url = "/mghp/dot-xet?archiveRound=" + round
                                        + "&archiveTab=applications&archiveApplication=" + app;
                                label = "Xem hồ sơ lưu trữ";
                            }
                            else if (r.getInt("currentSource") == 1) {
                                boolean hard = Set.of("hard_copy", "council").contains(fields.get("currentStage"))
                                        || "rejected".equals(paper);
                                url = (hard ? "/mghp/danh-gia" : "/mghp/tiep-nhan-ho-so") + "?ho-so=" + app;
                                label = hard ? "Xem đối chiếu" : "Xem hồ sơ";
                            }
                        }
                        return new ReportsMetrics.Case(app, r.getString("applicationCode"), r.getString("studentId"),
                                r.getString("studentCode"), r.getString("fullName"), r.getString("classCode"), round,
                                r.getString("roundName"), r.getString("semesterId"), r.getString("semesterName"),
                                r.getString("academicYear"), r.getString("policyCode"), r.getString("facultyId"),
                                r.getString("facultyName"), stage, paper, r.getInt("hadSupplement") == 1,
                                r.getInt("canonicalPublished") == 1, url, label,
                                ApplicationExportMapper.state(fields, facts), r.getBigDecimal("policyRate"));
                    }, args.toArray());
    }

    private String filterSql(ReportsFilter filter, List<Object> args) {
        String sql = RoundSearchSql
            .append(new RoundSearch(filter.academicYear(), filter.semesterId(), filter.roundId()), "d", args);
        if (!filter.compareRoundIds().isEmpty()) {
            sql += " AND d.id IN(" + String.join(",", Collections.nCopies(filter.compareRoundIds().size(), "?")) + ")";
            args.addAll(filter.compareRoundIds());
        }
        return sql;
    }

}
