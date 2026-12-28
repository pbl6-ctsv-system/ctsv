package pbl6.ctsv.shcn.thongbaodot.reference;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.shcn.thongbaodot.dto.ThongBaoDotDtos.*;
import pbl6.ctsv.shcn.thongbaodot.exception.ThongBaoDotFailure;

/** Read-only projection: source pinned explicitly, never uses the deprecated staff flag. */
public final class JdbcThongBaoDotReference implements ThongBaoDotReferencePort {
    private final JdbcTemplate jdbc;
    private final String sourceCode;

    public JdbcThongBaoDotReference(JdbcTemplate jdbc, String sourceCode) {
        this.jdbc = jdbc;
        this.sourceCode = sourceCode;
    }

    private static void tx() {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("SHCN reference requires transaction");
    }

    @Override
    public long sourceId() {
        tx();
        if (sourceCode == null || sourceCode.isBlank())
            throw new ThongBaoDotFailure(503, "DEPENDENCY_UNAVAILABLE");
        var sources = jdbc.query(
                "SELECT id FROM dbo.he_thong_ngoai WITH(HOLDLOCK) WHERE ma=? AND dang_hoat_dong=1",
                (r, n) -> r.getLong(1), sourceCode);
        if (sources.size() != 1)
            throw new ThongBaoDotFailure(503, "DEPENDENCY_UNAVAILABLE");
        return sources.getFirst();
    }

    @Override
    public Schedule schedule(long dot) {
        long src = sourceId();
        var roots = jdbc.query(
                """
   SELECT d.ten_dot,d.ma_hoc_ky,k.ten,k.nam_hoc_nguon,d.tiet_uu_tien_dau,d.tiet_uu_tien_cuoi
   FROM shcn.shcn_dot_sinh_hoat d WITH(HOLDLOCK)
   JOIN dbo.hoc_ky k WITH(HOLDLOCK) ON k.ma=d.ma_hoc_ky AND k.he_thong_nguon_id=? AND k.dang_hien_dien_nguon=1 WHERE d.id=?
   """,
                (r, n) -> new Schedule(r.getString(1), r.getString(2), r.getString(3), r.getString(4),
                        r.getInt(5), r.getInt(6), List.of()),
                src, dot);
        if (roots.size() != 1)
            throw new ThongBaoDotFailure(503, "DEPENDENCY_UNAVAILABLE");
        var root = roots.getFirst();
        var rows = jdbc.query(
                """
   SELECT l.ma_khoa,f.ten,l.ma_lop,c.ten,l.ma_giao_vien,g.ho_ten,l.hinh_thuc,l.ngay_hop,l.tiet_dau,l.tiet_cuoi,l.ma_phong,l.trang_thai_xep_lich
   FROM shcn.shcn_lich_hop_lop l WITH(HOLDLOCK)
   LEFT JOIN dbo.don_vi f WITH(HOLDLOCK) ON f.ma=l.ma_khoa AND f.he_thong_nguon_id=? AND f.dang_hien_dien_nguon=1
   LEFT JOIN dbo.lop_sinh_hoat c WITH(HOLDLOCK) ON c.ma=l.ma_lop AND c.he_thong_nguon_id=? AND c.dang_hien_dien_nguon=1
   LEFT JOIN dbo.can_bo g WITH(HOLDLOCK) ON g.ma_cb=l.ma_giao_vien AND g.he_thong_nguon_id=?
   WHERE l.ma_dot=? ORDER BY l.ma_khoa,l.ma_lop,l.id
   """,
                (r, n) -> {
                    Integer first = r.getObject(9, Integer.class), last = r.getObject(10, Integer.class);
                    return new ScheduleRow(r.getString(1), r.getString(2), r.getString(3), r.getString(4),
                            r.getString(5), r.getString(6), r.getString(7),
                            r.getObject(8, java.time.LocalDate.class), first, last, r.getString(11),
                            r.getString(12), first != null && last != null
                                    && (first != root.tietUuTienDau() || last != root.tietUuTienCuoi()));
                }, src, src, src, dot);
        if (rows.stream().map(ScheduleRow::maLop).distinct().count() != rows.size())
            throw new ThongBaoDotFailure(503, "DEPENDENCY_UNAVAILABLE");
        return new Schedule(root.tenDot(), root.maHocKy(), root.tenHocKy(), root.namHoc(), root.tietUuTienDau(),
                root.tietUuTienCuoi(), rows);
    }
}
