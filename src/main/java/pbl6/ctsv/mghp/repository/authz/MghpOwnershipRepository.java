package pbl6.ctsv.mghp.repository.authz;

import javax.sql.DataSource;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import pbl6.ctsv.mghp.HandlerException.AuthorizationFailure;
import pbl6.ctsv.mghp.dto.authz.ResourceAccess;

@Repository
@ConditionalOnProperty(name = "ctsv.foundation.enabled", havingValue = "true")
public class MghpOwnershipRepository {

    private final JdbcTemplate jdbc;

    public MghpOwnershipRepository(DataSource source) {
        jdbc = new JdbcTemplate(source);
        jdbc.setQueryTimeout(2);
    }

    private ResourceAccess seek(String sql, Object... args) {
        var rows = jdbc.query(sql, (r, n) -> new ResourceAccess(r.getBoolean(1)), args);
        if (rows.size() != 1)
            throw new AuthorizationFailure(404, "RESOURCE_NOT_FOUND", "NONE");
        return rows.getFirst();
    }

    public ResourceAccess application(long root, long student) {
        return seek(
                "SELECT CAST(CASE WHEN d.trang_thai='completed' THEN 1 ELSE 0 END AS bit) FROM dbo.mghp_ho_so h JOIN dbo.mghp_dot_xet d ON d.id=h.dot_xet_id WHERE h.id=? AND h.sinh_vien_id=? AND d.trang_thai IN ('open','closed','completed')",
                root, student);
    }

    public ResourceAccess submission(long root, long version, long student) {
        return seek(
                "SELECT CAST(CASE WHEN d.trang_thai='completed' THEN 1 ELSE 0 END AS bit) FROM dbo.mghp_phien_ban_ho_so v JOIN dbo.mghp_ho_so h ON h.id=v.ho_so_id JOIN dbo.mghp_dot_xet d ON d.id=h.dot_xet_id WHERE h.id=? AND v.id=? AND h.sinh_vien_id=? AND d.trang_thai IN ('open','closed','completed')",
                root, version, student);
    }

    public ResourceAccess supplement(long request, long student) {
        return seek(
                "SELECT CAST(CASE WHEN d.trang_thai='completed' THEN 1 ELSE 0 END AS bit) FROM dbo.mghp_yeu_cau_bo_sung y JOIN dbo.mghp_ho_so h ON h.id=y.ho_so_id JOIN dbo.mghp_dot_xet d ON d.id=h.dot_xet_id WHERE y.id=? AND h.sinh_vien_id=? AND y.ngu_canh_minh_chung_id IS NULL AND d.trang_thai IN ('open','closed','completed')",
                request, student);
    }

    public ResourceAccess benefit(long benefit, long student) {
        return seek("SELECT CAST(0 AS bit) FROM dbo.mghp_quyen_huong WHERE id=? AND sinh_vien_id=?", benefit, student);
    }

    private static final String CONTEXT = " JOIN dbo.mghp_ho_so h ON h.id=c.ho_so_id LEFT JOIN dbo.mghp_dot_xet d ON d.id=c.dot_xet_id ";

    private static final String CONTEXT_SCOPE = " AND h.sinh_vien_id=? AND (c.dot_xet_id IS NULL OR d.trang_thai IN ('open','closed','completed'))";

    private static final String CONTEXT_READ_ONLY = "CAST(CASE WHEN c.trang_thai='sealed' OR d.trang_thai='completed' THEN 1 ELSE 0 END AS bit)";

    public ResourceAccess context(long context, long student) {
        return seek("SELECT " + CONTEXT_READ_ONLY + " FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung c" + CONTEXT
                + " WHERE c.id=?" + CONTEXT_SCOPE, context, student);
    }

    public ResourceAccess duty(long duty, long student) {
        return seek("SELECT " + CONTEXT_READ_ONLY
                + " FROM dbo.mghp_nghia_vu_minh_chung n JOIN dbo.mghp_ngu_canh_cap_nhat_minh_chung c ON c.id=n.ngu_canh_id"
                + CONTEXT + " WHERE n.id=?" + CONTEXT_SCOPE, duty, student);
    }

    public ResourceAccess evidenceRequest(long request, long student) {
        return seek("SELECT " + CONTEXT_READ_ONLY
                + " FROM dbo.mghp_yeu_cau_bo_sung y JOIN dbo.mghp_ngu_canh_cap_nhat_minh_chung c ON c.id=y.ngu_canh_minh_chung_id AND c.ho_so_id=y.ho_so_id"
                + CONTEXT + " WHERE y.id=?" + CONTEXT_SCOPE, request, student);
    }

    public ResourceAccess round(long round) {
        return seek(
                "SELECT CAST(CASE WHEN trang_thai='completed' THEN 1 ELSE 0 END AS bit) FROM dbo.mghp_dot_xet WHERE id=? AND trang_thai IN ('open','closed','completed')",
                round);
    }

    public ResourceAccess notification(long notification, long user) {
        return seek(
                "SELECT CAST(0 AS bit) FROM dbo.thong_bao n JOIN dbo.nguoi_nhan_thong_bao r ON r.thong_bao_id=n.id WHERE n.id=? AND r.nguoi_dung_id=? AND n.trang_thai='published' AND n.thoi_diem_cong_bo<=SYSDATETIMEOFFSET()",
                notification, user);
    }

}
