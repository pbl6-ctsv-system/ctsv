package pbl6.ctsv.mghp.repository.evidence;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;
import pbl6.ctsv.mghp.dto.evidence.EvidenceDashboardModels.DutyFilter;
import pbl6.ctsv.mghp.dto.evidence.EvidenceDashboardModels.RequestFilter;
import pbl6.ctsv.mghp.dto.evidence.EvidenceDashboardModels.Rows;
import pbl6.ctsv.mghp.repository.intake.IntakeRepository;

@Repository
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class EvidenceDashboardRepository {

    private final IntakeRepository intake;

    public EvidenceDashboardRepository(IntakeRepository intake) {
        this.intake = intake;
    }

    private List<Map<String, Object>> rows(String sql, Object... parameters) {
        return intake.rows(sql, parameters);
    }

    private Map<String, Object> row(String sql, Object... parameters) {
        return intake.row(sql, parameters);
    }

    private static final String FROM = """
            FROM dbo.mghp_nghia_vu_minh_chung d
            JOIN dbo.mghp_ngu_canh_cap_nhat_minh_chung c ON c.id=d.ngu_canh_id
            JOIN dbo.mghp_ho_so h ON h.id=c.ho_so_id JOIN dbo.sinh_vien s ON s.id=h.sinh_vien_id
            JOIN dbo.hoc_ky k ON k.id=c.hoc_ky_id JOIN dbo.mghp_chinh_sach p ON p.id=h.chinh_sach_id
            JOIN dbo.mghp_loai_minh_chung t ON t.id=d.loai_minh_chung_id
            OUTER APPLY(SELECT TOP(1) y.id,y.trang_thai state,y.han_xu_ly deadline,y.ket_qua_ket_thuc outcome
             FROM dbo.mghp_yeu_cau_bo_sung y JOIN dbo.mghp_noi_dung_bo_sung x ON x.yeu_cau_bo_sung_id=y.id
             WHERE x.nghia_vu_id=d.id ORDER BY y.so_vong DESC) req
            OUTER APPLY(SELECT TOP(1) v.id,v.loai_thoi_han expiryKind,v.ngay_het_han expiresOn,v.ket_qua result
             FROM dbo.mghp_xac_nhan_minh_chung v JOIN dbo.mghp_ngu_canh_cap_nhat_minh_chung vc ON vc.id=v.ngu_canh_id
             WHERE vc.ho_so_id=c.ho_so_id AND v.loai_minh_chung_id=d.loai_minh_chung_id AND v.chu_the=d.chu_the
             AND NOT EXISTS(SELECT 1 FROM dbo.mghp_xac_nhan_minh_chung n WHERE n.thay_the_id=v.id)
             ORDER BY v.id DESC) proof
            """;

    public Rows findDutyPage(DutyFilter filter) {
        var args = new ArrayList<Object>();
        var where = new StringBuilder(" WHERE 1=1");
        if (filter.search() != null) {
            where.append(" AND (s.mssv LIKE ? ESCAPE '~' OR s.ho_ten LIKE ? ESCAPE '~')");
            String like = "%"
                    + filter.search().replace("~", "~~").replace("%", "~%").replace("_", "~_").replace("[", "~[") + "%";
            args.add(like);
            args.add(like);
        }
        if (filter.semesterId() != null) {
            where.append(" AND c.hoc_ky_id=?");
            args.add(filter.semesterId());
        }
        if (filter.typeId() != null) {
            where.append(" AND d.loai_minh_chung_id=?");
            args.add(filter.typeId());
        }
        if (filter.policyCode() != null) {
            where.append(" AND p.ma=?");
            args.add(filter.policyCode());
        }
        if (filter.due() != null) {
            where.append(" AND d.can_truoc_ngay<=?");
            args.add(filter.due());
        }
        String countsWhere = where.toString();
        var countArgs = new ArrayList<>(args);
        String state = filter.state();
        if (state != null) {
            if (Set.of("needed", "waiting", "verification", "satisfied", "unsatisfied").contains(state)) {
                where.append(" AND d.trang_thai=?");
                args.add(state);
            }
            else if (state.equals("overdue")) {
                where.append(" AND req.state IN(N'open',N'expired') AND req.deadline<?");
                args.add(filter.currentTime());
            }
            else if (state.equals("expiring")) {
                where.append(
                        " AND proof.result=N'satisfied' AND proof.expiryKind=N'dated' AND proof.expiresOn>=? AND proof.expiresOn<=?");
                args.add(filter.today());
                args.add(filter.today().plusDays(30));
            }
            else if (state.equals("paper_expired")) {
                where.append(" AND proof.result=N'satisfied' AND proof.expiryKind=N'dated' AND proof.expiresOn<?");
                args.add(filter.today());
            }
            else if (state.equals("missing_dates")) {
                where.append(" AND (proof.id IS NULL OR proof.expiryKind=N'unknown')");
            }
        }
        Object count = row("SELECT COUNT_BIG(*) total " + FROM + where, args.toArray()).get("total");
        var pageArgs = new ArrayList<>(args);
        pageArgs.add((long) filter.page() * filter.size());
        pageArgs.add(filter.size());
        var items = rows(
                """
                        SELECT d.id,c.id contextId,c.ho_so_id applicationId,h.ma_ho_so applicationCode,s.mssv studentCode,s.ho_ten studentName,
                         c.hoc_ky_id semesterId,k.ten semesterName,k.nam_hoc_nguon academicYear,p.ma policyCode,t.id typeId,t.ten typeName,
                         d.chu_the subjectKey,d.ly_do reason,d.trang_thai status,d.can_truoc_ngay neededBy,
                         req.id requestId,req.state requestStatus,req.deadline,req.outcome,
                         proof.expiryKind,proof.expiresOn,c.dot_xet_id roundId
                        """
                        + FROM + where
                        + " ORDER BY CASE WHEN d.can_truoc_ngay IS NULL THEN 1 ELSE 0 END,d.can_truoc_ngay,d.id OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
                pageArgs.toArray());
        var counts = rows(
                "SELECT d.trang_thai status,COUNT_BIG(*) total " + FROM + countsWhere + " GROUP BY d.trang_thai",
                countArgs.toArray());
        return new Rows(count, items, counts);
    }

    public Rows findRequestPage(RequestFilter filter) {
        var args = new ArrayList<Object>();
        String where = " WHERE y.ngu_canh_minh_chung_id IS NOT NULL";
        if (filter.search() != null) {
            where += " AND (s.mssv LIKE ? OR s.ho_ten LIKE ?)";
            args.add("%" + filter.search() + "%");
            args.add("%" + filter.search() + "%");
        }
        if (filter.semesterId() != null) {
            where += " AND y.hoc_ky_minh_chung_id=?";
            args.add(filter.semesterId());
        }
        if (filter.state() != null) {
            where += " AND y.trang_thai=?";
            args.add(filter.state());
        }
        String from = " FROM dbo.mghp_yeu_cau_bo_sung y JOIN dbo.mghp_ho_so h ON h.id=y.ho_so_id JOIN dbo.sinh_vien s ON s.id=h.sinh_vien_id JOIN dbo.hoc_ky k ON k.id=y.hoc_ky_minh_chung_id";
        Object total = row("SELECT COUNT_BIG(*) total" + from + where, args.toArray()).get("total");
        args.add((long) filter.page() * filter.size());
        args.add(filter.size());
        var items = rows(
                """
                        SELECT y.id,y.ngu_canh_minh_chung_id contextId,h.id applicationId,h.ma_ho_so applicationCode,s.mssv studentCode,s.ho_ten studentName,
                         k.ten semesterName,y.trang_thai status,y.han_xu_ly deadline,y.ket_qua_ket_thuc outcome,y.ly_do reason,
                         (SELECT COUNT(*) FROM dbo.mghp_noi_dung_bo_sung x WHERE x.yeu_cau_bo_sung_id=y.id) itemCount
                        """
                        + from + where
                        + " ORDER BY y.thoi_diem_yeu_cau DESC,y.id DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
                args.toArray());
        return new Rows(total, items, List.of());
    }

    public List<Map<String, Object>> findHoSoForEvidenceDashboardOptions(Long application, Long applicationValue,
            String like, String likeValue) {
        return rows(
                """
                        SELECT DISTINCT TOP(50) h.id,h.ma_ho_so code,s.mssv studentCode,s.ho_ten studentName,h.chinh_sach_id policyId,h.phien_ban_chinh_sach_id policyVersionId,p.ma policyCode
                        FROM dbo.mghp_ho_so h JOIN dbo.sinh_vien s ON s.id=h.sinh_vien_id JOIN dbo.mghp_chinh_sach p ON p.id=h.chinh_sach_id
                        JOIN dbo.mghp_danh_gia_dieu_kien e ON e.ho_so_nguon_id=h.id
                        JOIN dbo.mghp_ket_qua_hoc_ky k ON k.danh_gia_dieu_kien_id=e.id
                        JOIN dbo.mghp_dong_qd d ON d.id=k.dong_qd_id JOIN dbo.mghp_cong_bo pub ON pub.phien_ban_qd_id=d.phien_ban_qd_id
                        WHERE (? IS NULL OR h.id=?) AND (s.mssv LIKE ? ESCAPE '~' OR s.ho_ten LIKE ? ESCAPE '~') ORDER BY h.id DESC
                        """,
                application, applicationValue, like, likeValue);
    }

    public List<Map<String, Object>> findNguCanhCapNhatMinhChungForEvidenceDashboardOptions(Object value1) {
        return rows(
                """
                        SELECT c.id,c.hoc_ky_id semesterId,k.ten semesterName,c.phien_ban_chinh_sach_id policyVersionId,c.trang_thai status
                        FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung c JOIN dbo.hoc_ky k ON k.id=c.hoc_ky_id
                        WHERE c.ho_so_id=? AND c.trang_thai<>N'sealed' AND NOT EXISTS(SELECT 1 FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung n WHERE n.ngu_canh_truoc_id=c.id)
                        ORDER BY c.id DESC
                        """,
                value1);
    }

    public List<Map<String, Object>> findHocKyForEvidenceDashboardOptions() {
        return rows("""
                SELECT k.id,k.ma code,k.ten name,k.nam_hoc_nguon academicYear,k.ngay_bat_dau starts,k.ngay_ket_thuc ends
                FROM dbo.hoc_ky k
                WHERE EXISTS(SELECT 1 FROM dbo.mghp_dot_xet r WHERE r.hoc_ky_id=k.id)
                 OR EXISTS(SELECT 1 FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung c WHERE c.hoc_ky_id=k.id)
                 OR (k.he_thong_nguon_id IS NOT NULL AND k.ma_dinh_danh_ben_ngoai IS NOT NULL
                     AND k.dang_hien_dien_nguon=1 AND k.trang_thai_chuan_hoa=N'normalized')
                ORDER BY k.ngay_bat_dau DESC,k.id DESC
                """);
    }

    public List<Map<String, Object>> findLoaiMinhChungForEvidenceDashboardOptions() {
        return rows("SELECT id,ma code,ten name FROM dbo.mghp_loai_minh_chung ORDER BY ten,id");
    }

    public List<Map<String, Object>> findChinhSachForEvidenceDashboardOptions() {
        return rows(
                """
                        SELECT p.id,p.ma code,p.ten name FROM dbo.mghp_chinh_sach p
                        WHERE EXISTS(SELECT 1 FROM dbo.mghp_ho_so h WHERE h.chinh_sach_id=p.id)
                         OR EXISTS(SELECT 1 FROM dbo.mghp_phien_ban_chinh_sach v JOIN dbo.mghp_chinh_sach_dot_xet r ON r.phien_ban_chinh_sach_id=v.id WHERE v.chinh_sach_id=p.id)
                        ORDER BY p.ma,p.id
                        """);
    }

    public List<Map<String, Object>> findNoiDungBoSungForEvidenceDashboardOwn(long student, long value2, int size) {
        return rows(
                """
                        SELECT y.id,h.id applicationId,h.ma_ho_so applicationCode,k.ten semesterName,k.nam_hoc_nguon academicYear,
                         y.trang_thai status,y.ly_do reason,y.han_xu_ly deadline,y.thoi_diem_nhan_phan_hoi respondedAt,y.ket_qua_ket_thuc outcome,
                         (SELECT COUNT(*) FROM dbo.mghp_noi_dung_bo_sung x WHERE x.yeu_cau_bo_sung_id=y.id) itemCount
                        FROM dbo.mghp_yeu_cau_bo_sung y JOIN dbo.mghp_ho_so h ON h.id=y.ho_so_id
                        JOIN dbo.hoc_ky k ON k.id=y.hoc_ky_minh_chung_id JOIN dbo.mghp_ngu_canh_cap_nhat_minh_chung c ON c.id=y.ngu_canh_minh_chung_id AND c.ho_so_id=y.ho_so_id LEFT JOIN dbo.mghp_dot_xet r ON r.id=c.dot_xet_id WHERE y.ngu_canh_minh_chung_id IS NOT NULL AND h.sinh_vien_id=? AND (c.dot_xet_id IS NULL OR r.trang_thai IN ('open','closed','completed'))
                        ORDER BY y.thoi_diem_yeu_cau DESC,y.id DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY
                        """,
                student, value2, size);
    }

    public Map<String, Object> findYeuCauBoSungForEvidenceDashboardOwn(long student) {
        return row(
                "SELECT COUNT_BIG(*) total FROM dbo.mghp_yeu_cau_bo_sung y JOIN dbo.mghp_ho_so h ON h.id=y.ho_so_id JOIN dbo.mghp_ngu_canh_cap_nhat_minh_chung c ON c.id=y.ngu_canh_minh_chung_id AND c.ho_so_id=y.ho_so_id LEFT JOIN dbo.mghp_dot_xet r ON r.id=c.dot_xet_id WHERE y.ngu_canh_minh_chung_id IS NOT NULL AND h.sinh_vien_id=? AND (c.dot_xet_id IS NULL OR r.trang_thai IN ('open','closed','completed'))",
                student);
    }

}
