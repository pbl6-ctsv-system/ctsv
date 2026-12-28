package pbl6.ctsv.shcn.phancongkhoa.repository;

import jakarta.persistence.EntityManager;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.shcn.phancongkhoa.entity.DanhSachPhanCongKhoa;
import pbl6.ctsv.shcn.phancongkhoa.entity.PhanCongGvcnKhoa;

/** Internal persistence only. Caller must authorize RBAC/scope and validate reference codes first. */
@Repository
@ConditionalOnProperty(name = "ctsv.shcn.persistence.enabled", havingValue = "true")
public class PhanCongKhoaRepository {
    public record DongNhap(String maLop, String maGiaoVien, String ghiChu) {
    }

    public static final class XungDot extends RuntimeException {
        private final String code;

        public XungDot(String code) {
            super(code);
            this.code = code;
        }

        public String code() {
            return code;
        }
    }

    private final EntityManager em;
    private final JdbcTemplate jdbc;

    public PhanCongKhoaRepository(EntityManager em, JdbcTemplate jdbc) {
        this.em = em;
        this.jdbc = jdbc;
    }

    private void transaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("SHCN repository requires the caller's local transaction");
    }

    public DanhSachPhanCongKhoa taoDanhSach(DanhSachPhanCongKhoa row) {
        transaction();
        if (row.getId() != null || !"NHAP".equals(row.getTrangThai()))
            throw new IllegalArgumentException("New draft required");
        em.persist(row);
        em.flush();
        em.refresh(row);
        return row;
    }

    public Optional<DanhSachPhanCongKhoa> timDanhSach(long id) {
        transaction();
        return Optional.ofNullable(em.find(DanhSachPhanCongKhoa.class, id));
    }

    public List<DanhSachPhanCongKhoa> cacDanhSach(String khoa, String namHoc) {
        transaction();
        return em.createQuery(
                "from DanhSachPhanCongKhoa where maKhoa=:khoa and namHoc=:nam order by phienBan desc,id desc",
                DanhSachPhanCongKhoa.class).setParameter("khoa", khoa).setParameter("nam", namHoc)
                .getResultList();
    }

    public List<PhanCongGvcnKhoa> cacPhanCong(long danhSach) {
        transaction();
        return em.createQuery("from PhanCongGvcnKhoa where maDanhSachKhoa=:id", PhanCongGvcnKhoa.class)
                .setParameter("id", danhSach).getResultList().stream()
                .sorted(Comparator.comparing(PhanCongGvcnKhoa::getMaLop).thenComparing(PhanCongGvcnKhoa::getId))
                .toList();
    }

    public record TrangDanhSach(List<DanhSachPhanCongKhoa> items, long total) {
    }

    public TrangDanhSach trangDanhSach(String khoa, String namHoc, Integer version, int offset, int size) {
        transaction();
        String where = " where maKhoa=:khoa" + (namHoc == null ? "" : " and namHoc=:nam")
                + (version == null ? "" : " and phienBan=:version");
        var query = em
                .createQuery("from DanhSachPhanCongKhoa" + where + " order by phienBan desc,id desc",
                        DanhSachPhanCongKhoa.class)
                .setParameter("khoa", khoa).setFirstResult(offset).setMaxResults(size);
        var count = em.createQuery("select count(id) from DanhSachPhanCongKhoa" + where, Long.class)
                .setParameter("khoa", khoa);
        if (namHoc != null) {
            query.setParameter("nam", namHoc);
            count.setParameter("nam", namHoc);
        }
        if (version != null) {
            query.setParameter("version", version);
            count.setParameter("version", version);
        }
        return new TrangDanhSach(query.getResultList(), count.getSingleResult());
    }

    public Map<Long, Integer> demCacPhanCong(Collection<Long> ids) {
        transaction();
        if (ids.isEmpty())
            return Map.of();
        String marks = String.join(",", Collections.nCopies(ids.size(), "?"));
        var result = new HashMap<Long, Integer>();
        jdbc.query(
                "SELECT ma_danh_sach_khoa,COUNT_BIG(*) FROM shcn.shcn_phan_cong_gvcn_khoa WHERE ma_danh_sach_khoa IN ("
                        + marks + ") GROUP BY ma_danh_sach_khoa",
                rs -> {
                    result.put(rs.getLong(1), Math.toIntExact(rs.getLong(2)));
                }, ids.toArray());
        return result;
    }

    /** Hold the aggregate stable while composing header and all lines, including GET detail. */
    public Optional<DanhSachPhanCongKhoa> khoaDanhSach(long id) {
        transaction();
        em.flush();
        var ids = jdbc.query(
                "SELECT id FROM shcn.shcn_danh_sach_phan_cong_khoa WITH(UPDLOCK,HOLDLOCK) WHERE id=?",
                (r, n) -> r.getLong(1), id);
        if (ids.isEmpty())
            return Optional.empty();
        em.clear();
        return timDanhSach(id);
    }

    /** Shared lock suffices for an immutable submitted source and avoids cross-year U/U lock inversion. */
    public Optional<DanhSachPhanCongKhoa> nguonKeThua(long id) {
        transaction();
        em.flush();
        var ids = jdbc.query("SELECT id FROM shcn.shcn_danh_sach_phan_cong_khoa WITH(HOLDLOCK) WHERE id=?",
                (r, n) -> r.getLong(1), id);
        if (ids.isEmpty())
            return Optional.empty();
        em.clear();
        return timDanhSach(id);
    }

    /** Also locks the filtered-index gap when no aggregate draft exists. Always call before faculty locks. */
    public Optional<Long> khoaTongHopNhap(String namHoc) {
        transaction();
        em.flush();
        return jdbc.query("""
                SELECT id FROM shcn.shcn_danh_sach_phan_cong_tong_hop
                WITH(UPDLOCK,HOLDLOCK,INDEX(uq_shcn_pc_tong_hop_nhap))
                WHERE nam_hoc=? AND trang_thai='NHAP'
                """, (r, n) -> r.getLong(1), namHoc).stream().findFirst();
    }

    public void khoaChuoi(String khoa, String namHoc) {
        maxPhienBanDaKhoa(khoa, namHoc);
    }

    public void saoChepCacDong(long destination, List<PhanCongGvcnKhoa> source, OffsetDateTime now) {
        transaction();
        for (var row : source)
            em.persist(new PhanCongGvcnKhoa(destination, row.getMaLop(), row.getMaGiaoVien(), row.getGhiChu(),
                    now));
        em.flush();
        em.clear();
    }

    /** Range lock uses the existing unique faculty/year/version index and lasts until caller commit. */
    public int phienBanTiepTheo(String khoa, String namHoc) {
        long last = maxPhienBanDaKhoa(khoa, namHoc);
        if (coBanNhap(khoa, namHoc))
            throw new XungDot("SHCN_DA_CO_BAN_NHAP");
        if (last >= Integer.MAX_VALUE)
            throw new XungDot("SHCN_HET_MIEN_PHIEN_BAN");
        return Math.toIntExact(last + 1);
    }

    private long maxPhienBanDaKhoa(String khoa, String namHoc) {
        transaction();
        em.flush();
        Long last = jdbc.queryForObject("""
            SELECT COALESCE(MAX(CONVERT(bigint,phien_ban)),0)
            FROM shcn.shcn_danh_sach_phan_cong_khoa WITH(UPDLOCK,HOLDLOCK)
            WHERE ma_khoa=? AND nam_hoc=?
            """, Long.class, khoa, namHoc);
        return Objects.requireNonNull(last);
    }

    public int phienBanLonNhat(String khoa, String namHoc) {
        transaction();
        return Objects.requireNonNull(namHoc == null ? jdbc.queryForObject(
                "SELECT COALESCE(MAX(phien_ban),0) FROM shcn.shcn_danh_sach_phan_cong_khoa WHERE ma_khoa=?",
                Integer.class, khoa)
                : jdbc.queryForObject(
                        "SELECT COALESCE(MAX(phien_ban),0) FROM shcn.shcn_danh_sach_phan_cong_khoa WHERE ma_khoa=? AND nam_hoc=?",
                        Integer.class, khoa, namHoc));
    }

    public boolean coBanNhap(String khoa, String namHoc) {
        transaction();
        String sql = "SELECT COUNT(*) FROM shcn.shcn_danh_sach_phan_cong_khoa WHERE ma_khoa=? AND trang_thai='NHAP'";
        Integer count = namHoc == null ? jdbc.queryForObject(sql, Integer.class, khoa)
                : jdbc.queryForObject(sql + " AND nam_hoc=?", Integer.class, khoa, namHoc);
        return count != null && count > 0;
    }

    /** Hard-delete only a locked draft. Child triggers rotate its token, so read the post-delete token. */
    public void xoaNhap(long id, byte[] expected) {
        transaction();
        var root = khoaDanhSach(id).orElseThrow(() -> new XungDot("NOT_FOUND"));
        if (!Arrays.equals(expected, root.getPhienBanGhi()))
            throw new XungDot("VERSION_CONFLICT");
        if (!"NHAP".equals(root.getTrangThai()))
            throw new XungDot("SHCN_KHONG_CON_LA_NHAP");
        jdbc.update("DELETE FROM shcn.shcn_phan_cong_gvcn_khoa WHERE ma_danh_sach_khoa=?", id);
        byte[] afterChildren = jdbc.queryForObject(
                "SELECT phien_ban_ghi FROM shcn.shcn_danh_sach_phan_cong_khoa WHERE id=?", byte[].class, id);
        int changed = jdbc.update(
                "DELETE FROM shcn.shcn_danh_sach_phan_cong_khoa WHERE id=? AND phien_ban_ghi=? AND trang_thai='NHAP'",
                id, afterChildren);
        if (changed != 1)
            throw new XungDot("VERSION_CONFLICT");
        em.clear();
    }

    /** Full draft replacement: keep retained line IDs. Does not perform Foundation writes or activate a version. */
    public DanhSachPhanCongKhoa luuNhap(long id, byte[] expected, String lyDo, List<DongNhap> cacDong) {
        transaction();
        if (expected == null || expected.length != 8)
            throw new IllegalArgumentException("Eight-byte expectedVersion required");
        Objects.requireNonNull(cacDong, "Complete draft lines required");
        var selected = new LinkedHashMap<String, DongNhap>();
        for (var row : cacDong) {
            Objects.requireNonNull(row, "Null assignment line");
            if (row.maLop() == null || row.maGiaoVien() == null
                    || selected.putIfAbsent(row.maLop(), row) != null)
                throw new IllegalArgumentException("Each selected class requires one teacher and one line");
        }
        em.flush();
        var roots = jdbc.query(
                """
            SELECT phien_ban_ghi,trang_thai FROM shcn.shcn_danh_sach_phan_cong_khoa WITH(UPDLOCK,HOLDLOCK) WHERE id=?
            """,
                (rs, n) -> new Object[] { rs.getBytes(1), rs.getString(2) }, id);
        if (roots.isEmpty())
            throw new XungDot("NOT_FOUND");
        if (!Arrays.equals(expected, (byte[]) roots.getFirst()[0]))
            throw new XungDot("VERSION_CONFLICT");
        if (!"NHAP".equals(roots.getFirst()[1]))
            throw new XungDot("SHCN_KHONG_CON_LA_NHAP");
        int changed = jdbc.update("""
            UPDATE shcn.shcn_danh_sach_phan_cong_khoa SET ly_do_dieu_chinh=?,
              ngay_cap_nhat=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')
            WHERE id=? AND phien_ban_ghi=? AND trang_thai='NHAP'
            """, lyDo, id, expected);
        if (changed != 1)
            throw new XungDot("VERSION_CONFLICT");
        // Native CAS/child triggers change aggregate state. Never return a cached root/token.
        em.clear();
        var existing = new HashMap<String, PhanCongGvcnKhoa>();
        for (var row : cacPhanCong(id))
            existing.put(row.getMaLop(), row);
        for (var row : existing.values())
            if (!selected.containsKey(row.getMaLop()))
                em.remove(row);
        // Flush removals before inserts to honor SQL unique keys without recreating retained IDs.
        em.flush();
        var now = OffsetDateTime.now(ZoneOffset.UTC);
        for (var wanted : selected.values()) {
            var current = existing.get(wanted.maLop());
            if (current == null)
                em.persist(new PhanCongGvcnKhoa(id, wanted.maLop(), wanted.maGiaoVien(), wanted.ghiChu(), now));
            else
                current.capNhat(wanted.maGiaoVien(), wanted.ghiChu(), now);
        }
        em.flush();
        em.clear();
        return timDanhSach(id).orElseThrow(() -> new XungDot("NOT_FOUND"));
    }

    /** Caller holds aggregate draft (including absent range) -> faculty/year range -> current root. */
    public void chotGui(long id, byte[] expected, OffsetDateTime now, Long aggregate) {
        transaction();
        var root = khoaDanhSach(id).orElseThrow(() -> new XungDot("NOT_FOUND"));
        if (!Arrays.equals(expected, root.getPhienBanGhi()))
            throw new XungDot("VERSION_CONFLICT");
        if (!"NHAP".equals(root.getTrangThai()))
            throw new XungDot("SHCN_KHONG_CON_LA_NHAP");
        jdbc.update("""
                UPDATE shcn.shcn_danh_sach_phan_cong_khoa
                SET trang_thai='DA_THAY_THE',hieu_luc_den=?,ngay_cap_nhat=?
                WHERE ma_khoa=? AND nam_hoc=? AND trang_thai='DA_GUI_CHUYEN_VIEN'
                """, now, now, root.getMaKhoa(), root.getNamHoc());
        int changed = jdbc.update(
                """
                UPDATE shcn.shcn_danh_sach_phan_cong_khoa
                SET trang_thai='DA_GUI_CHUYEN_VIEN',ngay_gui_chuyen_vien=?,hieu_luc_tu=?,hieu_luc_den=NULL,ngay_cap_nhat=?
                WHERE id=? AND phien_ban_ghi=? AND trang_thai='NHAP'
                """,
                now, now, now, id, expected);
        if (changed != 1)
            throw new XungDot("VERSION_CONFLICT");
        if (aggregate != null) {
            Integer writable = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM shcn.shcn_danh_sach_phan_cong_tong_hop WHERE id=? AND nam_hoc=? AND trang_thai='NHAP'",
                    Integer.class, aggregate, root.getNamHoc());
            if (writable == null || writable != 1)
                throw new XungDot("VERSION_CONFLICT");
            int updated = jdbc.update(
                    "UPDATE shcn.shcn_tong_hop_nguon_khoa SET ma_danh_sach_khoa=? WHERE ma_danh_sach_tong_hop=? AND ma_khoa=?",
                    id, aggregate, root.getMaKhoa());
            if (updated == 0)
                jdbc.update(
                        "INSERT shcn.shcn_tong_hop_nguon_khoa(ma_danh_sach_tong_hop,ma_danh_sach_khoa,ma_khoa) VALUES(?,?,?)",
                        aggregate, id, root.getMaKhoa());
        }
        em.clear();
    }
}
