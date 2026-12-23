package pbl6.ctsv.mghp.repository.round;

import java.util.ArrayList;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import pbl6.ctsv.mghp.dto.round.RoundFilterModels.Item;
import pbl6.ctsv.mghp.dto.round.RoundFilterModels.Page;

import static pbl6.ctsv.mghp.dto.round.RoundFilterModels.*;

@Repository
@ConditionalOnProperty(name = "ctsv.mghp.configuration.enabled", havingValue = "true")
public class RoundFilterRepository {

    private final JdbcTemplate jdbc;

    public RoundFilterRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Page findVisibleRounds(long user, boolean management, String scope, boolean publishedReportsOnly,
            boolean allSigningDocuments, int page, int size) {
        var args = new ArrayList<Object>();
        String where = " WHERE 1=1";
        if ("reports".equals(scope)) {
            if (publishedReportsOnly) {
                where += " AND r.trang_thai=N'completed' AND EXISTS(SELECT 1 FROM dbo.mghp_quyet_dinh q JOIN dbo.mghp_phien_ban_qd v ON v.quyet_dinh_id=q.id JOIN dbo.mghp_cong_bo p ON p.phien_ban_qd_id=v.id WHERE q.dot_xet_id=r.id AND p.thoi_diem_cong_bo IS NOT NULL)";
            }
        }
        else if ("signing".equals(scope)) {

            where += " AND EXISTS(SELECT 1 FROM dbo.mghp_quyet_dinh root JOIN dbo.mghp_phien_ban_qd v ON v.quyet_dinh_id=root.id LEFT JOIN dbo.mghp_bien_ban bb ON bb.phien_ban_qd_nguon_id=v.id JOIN dbo.mghp_lien_ket_phien_ban_van_ban l ON l.phien_ban_qd_id=v.id OR l.bien_ban_id=bb.id JOIN dbo.yeu_cau_ky q ON q.phien_ban_van_ban_id=l.phien_ban_van_ban_dung_chung_id WHERE root.dot_xet_id=r.id AND q.phien_ban_adapter=N'ctsv-p11-v1'";
            if (!allSigningDocuments) {
                where += " AND EXISTS(SELECT 1 FROM dbo.buoc_ky st WHERE st.yeu_cau_ky_id=q.id AND st.nguoi_dung_noi_bo_id=?)";
                args.add(user);
            }
            where += ")";
        }
        else {
            if (!management)
                where += " AND r.trang_thai IN(N'open',N'closed',N'completed')";
        }
        String from = " FROM dbo.mghp_dot_xet r JOIN dbo.hoc_ky h ON h.id=r.hoc_ky_id";
        long total = jdbc.queryForObject("SELECT COUNT_BIG(*)" + from + where, Long.class, args.toArray());
        args.add((long) page * size);
        args.add(size);
        var items = jdbc.query(
                "SELECT r.id,r.ma_dot_xet,r.ten,r.trang_thai,h.id,h.ma,h.ten,NULLIF(LTRIM(RTRIM(h.nam_hoc_nguon)),N'')"
                        + from + where
                        + " ORDER BY h.ngay_bat_dau DESC,h.id DESC,r.id DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
                (row, n) -> new Item(row.getString(1), row.getString(2), row.getString(3), row.getString(4),
                        row.getString(5), row.getString(6), row.getString(7), row.getString(8)),
                args.toArray());
        return new Page(items, page, size, total, (long) page * size + items.size() < total);
    }

}
