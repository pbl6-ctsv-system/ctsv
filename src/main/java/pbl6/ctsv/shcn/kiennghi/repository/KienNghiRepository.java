package pbl6.ctsv.shcn.kiennghi.repository;

import jakarta.persistence.EntityManager;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.shcn.kiennghi.dto.KienNghiDtos.*;
import pbl6.ctsv.shcn.kiennghi.entity.KienNghi;
import pbl6.ctsv.shcn.kiennghi.exception.KienNghiFailure;

/** Owned Entity reads/inserts; SQL Server round locks, guarded bulk updates and append-only audit. */
public class KienNghiRepository {
    private final EntityManager em;
    private final JdbcTemplate jdbc;

    public KienNghiRepository(EntityManager em, JdbcTemplate jdbc) {
        this.em = em;
        this.jdbc = jdbc;
    }

    private static void tx() {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Recommendations require transaction");
    }

    // Use the same server-side boundary for the picker and direct requests by ID.
    private static final String PUBLISHED = """
            d.trang_thai='DA_PHAT_HANH' AND EXISTS (
                SELECT 1 FROM dbo.hoc_ky h WITH(HOLDLOCK)
                WHERE h.ma=d.ma_hoc_ky COLLATE Latin1_General_100_BIN2
                  AND h.he_thong_nguon_id=? AND h.dang_hien_dien_nguon=1)
            """;

    public List<PublishedRound> publishedRounds(long source) {
        tx();
        return jdbc.query(
                "SELECT d.id,d.ten_dot FROM shcn.shcn_dot_sinh_hoat d WHERE " + PUBLISHED
                        + " ORDER BY d.id DESC",
                (r, n) -> new PublishedRound(Long.toString(r.getLong(1)), r.getString(2)), source);
    }

    /** A single lock order for assign/merge/edit/split; no UPDATE of immutable published round. */
    public boolean round(long source, long dot, boolean write) {
        tx();
        String lock = write ? "UPDLOCK,HOLDLOCK" : "HOLDLOCK";
        return !jdbc.query(
                "SELECT d.id FROM shcn.shcn_dot_sinh_hoat d WITH(" + lock + ") WHERE d.id=? AND " + PUBLISHED,
                (r, n) -> r.getLong(1), dot, source).isEmpty();
    }

    private static final String RECEIVED = """
        FROM shcn.shcn_kien_nghi k
        LEFT JOIN shcn.shcn_bao_cao_khoa b ON b.ma_dot=k.ma_dot AND b.ma_khoa=k.ma_khoa
            AND b.trang_thai='HOAN_TAT_DA_GUI_CTSV' AND k.duoc_chon_gui_ctsv=1
        WHERE k.ma_dot=? AND (k.loai_ban_ghi='TONG_HOP' OR (k.loai_ban_ghi='GOC' AND b.id IS NOT NULL))
        """;

    private record Filter(String sql, List<Object> args) {
    }

    private Filter filter(long dot, Query q) {
        var sql = new StringBuilder(RECEIVED);
        var args = new ArrayList<Object>();
        args.add(dot);
        if (q.trangThaiPhanLoai() != null) {
            sql.append(" AND k.trang_thai_phan_loai=?");
            args.add(q.trangThaiPhanLoai());
        }
        if (q.loaiBanGhi() != null) {
            sql.append(" AND k.loai_ban_ghi=?");
            args.add(q.loaiBanGhi());
        }
        if (q.maDonVi() != null) {
            sql.append(
                    " AND EXISTS(SELECT 1 FROM OPENJSON(k.ds_ma_don_vi_lien_quan) j WHERE j.value COLLATE Latin1_General_100_BIN2=? COLLATE Latin1_General_100_BIN2)");
            args.add(q.maDonVi());
        }
        if (q.maKhoa() != null) {
            sql.append("""
                 AND (k.ma_khoa=? COLLATE Latin1_General_100_BIN2 OR EXISTS(
                   SELECT 1 FROM shcn.shcn_kien_nghi g
                   JOIN shcn.shcn_bao_cao_khoa r ON r.ma_dot=g.ma_dot AND r.ma_khoa=g.ma_khoa
                     AND r.trang_thai='HOAN_TAT_DA_GUI_CTSV' AND g.duoc_chon_gui_ctsv=1
                   WHERE g.ma_dot=k.ma_dot AND g.ma_kien_nghi_tong_hop=k.id AND g.loai_ban_ghi='GOC'
                     AND g.ma_khoa=? COLLATE Latin1_General_100_BIN2))
                """);
            args.add(q.maKhoa());
            args.add(q.maKhoa());
        }
        if (q.q() != null) {
            sql.append(" AND k.noi_dung LIKE ? ESCAPE '\\'");
            args.add("%"
                    + q.q().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_").replace("[", "\\[")
                    + "%");
        }
        return new Filter(sql.toString(), args);
    }

    public long count(long dot, Query query) {
        tx();
        var f = filter(dot, query);
        return Objects.requireNonNull(
                jdbc.queryForObject("SELECT COUNT_BIG(*) " + f.sql(), Long.class, f.args().toArray()));
    }

    @SuppressWarnings("unchecked")
    public List<KienNghi> list(long dot, Query query, boolean paged) {
        tx();
        var f = filter(dot, query);
        var sql = "SELECT k.* " + f.sql() + " ORDER BY k.id";
        var args = new ArrayList<>(f.args());
        if (paged) {
            sql += " OFFSET ? ROWS FETCH NEXT ? ROWS ONLY";
            args.add((long) query.page() * query.size());
            args.add(query.size());
        }
        var nativeQuery = em.createNativeQuery(sql, KienNghi.class);
        for (int i = 0; i < args.size(); i++)
            nativeQuery.setParameter(i + 1, args.get(i));
        return nativeQuery.getResultList();
    }

    public KienNghi find(long dot, long id) {
        tx();
        var rows = em.createNativeQuery("SELECT k.* " + RECEIVED + " AND k.id=?", KienNghi.class)
                .setParameter(1, dot).setParameter(2, id).getResultList();
        return rows.isEmpty() ? null : (KienNghi) rows.getFirst();
    }

    public List<Source> sources(long source, long dot) {
        tx();
        return jdbc
                .query("""
            SELECT k.id,k.ma_khoa,COALESCE(f.ten,k.ma_khoa),l.ma_lop,
                   COALESCE(JSON_VALUE(m.thong_tin_chot,'$.tenLop'),c.ten,l.ma_lop),k.loai_nguoi_de_xuat,k.noi_dung
            FROM shcn.shcn_kien_nghi k
            JOIN shcn.shcn_bao_cao_khoa b ON b.ma_dot=k.ma_dot AND b.ma_khoa=k.ma_khoa
              AND b.trang_thai='HOAN_TAT_DA_GUI_CTSV' AND k.duoc_chon_gui_ctsv=1
            JOIN shcn.shcn_bien_ban_lop m ON m.id=k.ma_bien_ban AND m.ma_dot=k.ma_dot AND m.ma_khoa=k.ma_khoa
            JOIN shcn.shcn_lich_hop_lop l ON l.id=m.ma_lich_hop AND l.ma_dot=k.ma_dot AND l.ma_khoa=k.ma_khoa
            LEFT JOIN dbo.don_vi f ON f.ma=k.ma_khoa COLLATE Latin1_General_100_BIN2 AND f.he_thong_nguon_id=?
            LEFT JOIN dbo.lop_sinh_hoat c ON c.ma=l.ma_lop COLLATE Latin1_General_100_BIN2 AND c.he_thong_nguon_id=?
            WHERE k.ma_dot=? AND k.loai_ban_ghi='GOC' ORDER BY k.id
            """,
                        (r, n) -> new Source(Long.toString(r.getLong(1)), r.getString(2), r.getString(3),
                                r.getString(4), r.getString(5), r.getString(6), r.getString(7)),
                        source, source, dot);
    }

    public Map<String, String> parents(long dot) {
        tx();
        var result = new HashMap<String, String>();
        jdbc.query(
                "SELECT k.id,k.ma_kien_nghi_tong_hop " + RECEIVED
                        + " AND k.loai_ban_ghi='GOC' AND k.ma_kien_nghi_tong_hop IS NOT NULL",
                (org.springframework.jdbc.core.RowCallbackHandler) r -> result.put(Long.toString(r.getLong(1)),
                        Long.toString(r.getLong(2))),
                dot);
        return result;
    }

    @SuppressWarnings("unchecked")
    public List<KienNghi> children(long dot, long summary) {
        tx();
        return em.createNativeQuery(
                "SELECT k.* " + RECEIVED
                        + " AND k.loai_ban_ghi='GOC' AND k.ma_kien_nghi_tong_hop=? ORDER BY k.id",
                KienNghi.class).setParameter(1, dot).setParameter(2, summary).getResultList();
    }

    public List<Receipt> receipts(long source, long dot) {
        tx();
        return jdbc.query(
                """
            SELECT l.ma_khoa,COALESCE(f.ten,l.ma_khoa),CASE WHEN b.id IS NULL THEN 'CHUA_GUI' ELSE b.trang_thai END,
                   b.ngay_gui_ctsv,
                   (SELECT COUNT_BIG(*) FROM shcn.shcn_kien_nghi k
                    JOIN shcn.shcn_bao_cao_khoa r ON r.ma_dot=k.ma_dot AND r.ma_khoa=k.ma_khoa
                      AND r.trang_thai='HOAN_TAT_DA_GUI_CTSV' AND k.duoc_chon_gui_ctsv=1
                    WHERE k.ma_dot=l.ma_dot AND k.ma_khoa=l.ma_khoa AND k.loai_ban_ghi='GOC') recommendation_count,
                   artifact.tep_dinh_kem_id
            FROM (SELECT DISTINCT ma_dot,ma_khoa FROM shcn.shcn_lich_hop_lop WHERE ma_dot=?) l
            LEFT JOIN dbo.don_vi f ON f.ma=l.ma_khoa COLLATE Latin1_General_100_BIN2 AND f.he_thong_nguon_id=?
            LEFT JOIN shcn.shcn_bao_cao_khoa b ON b.ma_dot=l.ma_dot AND b.ma_khoa=l.ma_khoa AND b.trang_thai='HOAN_TAT_DA_GUI_CTSV'
            OUTER APPLY (
              SELECT TOP(1) a.tep_dinh_kem_id
              FROM dbo.van_ban v JOIN dbo.phien_ban_van_ban p ON p.van_ban_id=v.id
              JOIN dbo.yeu_cau_ky q ON q.phien_ban_van_ban_id=p.id AND q.phien_ban_adapter=N'ctsv-shcn-bc-khoa-v1' AND q.trang_thai=N'completed'
              JOIN dbo.tep_ket_qua_ky a ON a.yeu_cau_ky_id=q.id AND a.loai_tep_ket_qua=N'final_signed_pdf'
                AND a.trang_thai_toan_ven=N'verified' AND a.trang_thai_kiem_tra_chu_ky=N'cryptographic_verified'
              WHERE CONVERT(varchar(36),v.ma_van_ban)=b.ma_ho_so_tai_lieu AND v.ma_phan_he=N'SHCN' AND v.loai_van_ban=N'SHCN_BAO_CAO_KHOA'
              ORDER BY p.so_phien_ban DESC,a.id DESC
            ) artifact
            ORDER BY l.ma_khoa COLLATE Latin1_General_100_BIN2
            """,
                (r, n) -> new Receipt(r.getString(1), r.getString(2), r.getString(3),
                        r.getObject(4, OffsetDateTime.class), r.getLong(5),
                        r.getObject(6) == null ? null : Long.toString(r.getLong(6))),
                dot, source);
    }

    public long createSummary(long dot, String content, String units, long actor, OffsetDateTime now) {
        tx();
        var row = KienNghi.summary(dot, content, units, Long.toString(actor), now);
        em.persist(row);
        em.flush();
        return row.getId();
    }

    private void change(String sql, Object... args) {
        tx();
        em.flush();
        if (jdbc.update(sql, args) != 1)
            throw KienNghiFailure.conflict();
        em.clear();
    }

    public void assign(long dot, long id, String units, long actor, OffsetDateTime now) {
        change("UPDATE shcn.shcn_kien_nghi SET ds_ma_don_vi_lien_quan=?,trang_thai_phan_loai=?,ma_nguoi_cap_nhat=?,ngay_cap_nhat=? WHERE ma_dot=? AND id=? AND trang_thai_phan_loai<>'DA_GOP'",
                units, units == null ? "CHUA_PHAN_LOAI" : "DA_GAN_DON_VI", Long.toString(actor), now, dot, id);
    }

    public void mergeOriginal(long dot, long id, long summary, long actor, OffsetDateTime now) {
        change("UPDATE shcn.shcn_kien_nghi SET ma_kien_nghi_tong_hop=?,ds_ma_don_vi_lien_quan=NULL,trang_thai_phan_loai='DA_GOP',ma_nguoi_cap_nhat=?,ngay_cap_nhat=? WHERE ma_dot=? AND id=? AND loai_ban_ghi='GOC' AND ma_kien_nghi_tong_hop IS NULL AND trang_thai_phan_loai<>'DA_GOP'",
                summary, Long.toString(actor), now, dot, id);
    }

    public void restoreOriginal(long dot, long id, long summary, long actor, OffsetDateTime now) {
        change("UPDATE shcn.shcn_kien_nghi SET ma_kien_nghi_tong_hop=NULL,ds_ma_don_vi_lien_quan=NULL,trang_thai_phan_loai='CHUA_PHAN_LOAI',ma_nguoi_cap_nhat=?,ngay_cap_nhat=? WHERE ma_dot=? AND id=? AND loai_ban_ghi='GOC' AND ma_kien_nghi_tong_hop=?",
                Long.toString(actor), now, dot, id, summary);
    }

    public void editSummary(long dot, long id, String content, long actor, OffsetDateTime now) {
        change("UPDATE shcn.shcn_kien_nghi SET noi_dung=?,ma_nguoi_cap_nhat=?,ngay_cap_nhat=? WHERE ma_dot=? AND id=? AND loai_ban_ghi='TONG_HOP'",
                content, Long.toString(actor), now, dot, id);
    }

    public void deleteSummary(long dot, long id) {
        change("DELETE FROM shcn.shcn_kien_nghi WHERE ma_dot=? AND id=? AND loai_ban_ghi='TONG_HOP'", dot, id);
    }

    public void audit(long actor, long id, String action) {
        tx();
        jdbc.update(
                """
            INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,nguoi_dung_id,hanh_dong,loai_doi_tuong,doi_tuong_id,thoi_diem_tao)
            VALUES(?,N'user',?,?,N'shcn_kien_nghi',?,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))
            """,
                UUID.randomUUID().toString(), actor, action, Long.toString(id));
    }
}
