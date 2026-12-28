package pbl6.ctsv.shcn.bienbanlop.repository;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.persistence.EntityManager;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.shcn.bienbanlop.dto.BienBanLopDtos.*;
import pbl6.ctsv.shcn.bienbanlop.entity.BienBanLop;
import pbl6.ctsv.shcn.bienbanlop.exception.BienBanLopFailure;
import pbl6.ctsv.shcn.kiennghi.entity.KienNghi;
import pbl6.ctsv.shcn.xemlich.dto.XemLichDtos.Mode;

/** JPA creates/reads owned entities; native SQL retains SQL Server locks, paging and CAS. */
public class BienBanLopRepository {
    private final EntityManager em;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public BienBanLopRepository(EntityManager em, JdbcTemplate jdbc, ObjectMapper json) {
        this.em = em;
        this.jdbc = jdbc;
        this.json = json;
    }

    private static void tx() {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Class minutes require a transaction");
    }

    public ObjectNode object(String value) {
        try {
            var n = json.readTree(value);
            if (n == null || !n.isObject())
                throw BienBanLopFailure.unavailable();
            return (ObjectNode) n;
        } catch (java.io.IOException e) {
            throw BienBanLopFailure.unavailable();
        }
    }

    public String encode(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (java.io.IOException e) {
            throw BienBanLopFailure.unavailable();
        }
    }

    public Context context(long source, long schedule, boolean lock) {
        tx();
        if (lock) {
            em.flush();
            var ids = jdbc.query("SELECT id FROM shcn.shcn_lich_hop_lop WITH(UPDLOCK,HOLDLOCK) WHERE id=?",
                    (r, n) -> r.getLong(1), schedule);
            if (ids.isEmpty())
                return null;
        }
        var result = jdbc.query(
                """
            SELECT l.id,l.ma_dot,d.trang_thai,d.ten_dot,d.ma_hoc_ky,h.ten ten_hoc_ky,h.nam_hoc_nguon,
                   l.ma_lop,c.ten ten_lop,k.ma khoa_hoc,l.ma_khoa,f.ten ten_khoa,p.ten ten_nganh,
                   l.ma_giao_vien,g.ho_ten ten_giao_vien,l.ngay_hop,l.tiet_dau,l.tiet_cuoi,l.hinh_thuc,l.ma_phong,
                   (SELECT COUNT(*) FROM shcn.shcn_dot_sinh_hoat d2 WITH(HOLDLOCK)
                    WHERE d2.ma_hoc_ky=d.ma_hoc_ky AND d2.id<=d.id) AS lan_sinh_hoat_mac_dinh
            FROM shcn.shcn_lich_hop_lop l WITH(HOLDLOCK)
            JOIN shcn.shcn_dot_sinh_hoat d WITH(HOLDLOCK) ON d.id=l.ma_dot
            JOIN dbo.hoc_ky h WITH(HOLDLOCK) ON h.ma=d.ma_hoc_ky COLLATE Latin1_General_100_BIN2 AND h.he_thong_nguon_id=? AND h.dang_hien_dien_nguon=1
            LEFT JOIN dbo.lop_sinh_hoat c WITH(HOLDLOCK) ON c.ma=l.ma_lop COLLATE Latin1_General_100_BIN2 AND c.he_thong_nguon_id=? AND c.dang_hien_dien_nguon=1
            LEFT JOIN dbo.khoa_hoc k WITH(HOLDLOCK) ON k.id=c.khoa_hoc_id AND k.he_thong_nguon_id=? AND k.dang_hien_dien_nguon=1
            LEFT JOIN dbo.don_vi f WITH(HOLDLOCK) ON f.ma=l.ma_khoa COLLATE Latin1_General_100_BIN2 AND f.he_thong_nguon_id=? AND f.dang_hien_dien_nguon=1
            LEFT JOIN dbo.chuong_trinh_dao_tao p WITH(HOLDLOCK) ON p.id=c.chuong_trinh_dao_tao_id AND p.he_thong_nguon_id=? AND p.dang_hien_dien_nguon=1
            LEFT JOIN dbo.can_bo g WITH(HOLDLOCK) ON g.ma_cb=l.ma_giao_vien COLLATE Latin1_General_100_BIN2 AND g.he_thong_nguon_id=? AND g.dang_hien_dien_nguon=1
            WHERE l.id=?
            """,
                (r, n) -> {
                    var facts = json.createObjectNode();
                    facts.put("lanSinhHoatMacDinh",
                            Long.toString(Math.max(1, r.getLong("lan_sinh_hoat_mac_dinh"))));
                    for (var entry : Map.ofEntries(Map.entry("tenDot", "ten_dot"),
                            Map.entry("maHocKy", "ma_hoc_ky"), Map.entry("tenHocKy", "ten_hoc_ky"),
                            Map.entry("namHoc", "nam_hoc_nguon"), Map.entry("maLop", "ma_lop"),
                            Map.entry("tenLop", "ten_lop"), Map.entry("khoaHoc", "khoa_hoc"),
                            Map.entry("maKhoa", "ma_khoa"), Map.entry("tenKhoa", "ten_khoa"),
                            Map.entry("tenNganh", "ten_nganh"), Map.entry("maGiaoVien", "ma_giao_vien"),
                            Map.entry("tenGiaoVien", "ten_giao_vien"), Map.entry("hinhThuc", "hinh_thuc"))
                            .entrySet())
                        facts.put(entry.getKey(), r.getString(entry.getValue()));
                    var date = r.getObject("ngay_hop", LocalDate.class);
                    facts.put("ngayHop", date == null ? null : date.toString());
                    facts.set("tietDau", json.valueToTree(r.getObject("tiet_dau", Integer.class)));
                    facts.set("tietCuoi", json.valueToTree(r.getObject("tiet_cuoi", Integer.class)));
                    boolean online = "ONLINE".equals(r.getString("hinh_thuc"));
                    facts.put("maPhong", online ? null : r.getString("ma_phong"));
                    facts.put("phongHienThi", online ? "Trực tuyến / Ms Teams" : r.getString("ma_phong"));
                    return new Context(r.getLong("id"), r.getLong("ma_dot"), r.getString("trang_thai"),
                            r.getString("ma_hoc_ky"), r.getString("ma_lop"), r.getString("ma_khoa"),
                            r.getString("ma_giao_vien"), facts);
                }, source, source, source, source, source, source, schedule);
        if (result.size() > 1)
            throw BienBanLopFailure.unavailable();
        return result.isEmpty() ? null : result.getFirst();
    }

    public BienBanLop find(long schedule, boolean lock) {
        tx();
        if (lock) {
            em.flush();
            jdbc.query("SELECT id FROM shcn.shcn_bien_ban_lop WITH(UPDLOCK,HOLDLOCK) WHERE ma_lich_hop=?",
                    (r, n) -> r.getLong(1), schedule);
            em.clear();
        }
        return em.createQuery("select b from BienBanLop b where b.maLichHop=:id", BienBanLop.class)
                .setParameter("id", schedule).getResultList().stream().findFirst().orElse(null);
    }

    public List<KienNghi> originals(long minutes) {
        tx();
        return em.createQuery(
                "select k from KienNghi k where k.maBienBan=:id and k.loaiBanGhi='GOC' order by k.id",
                KienNghi.class).setParameter("id", minutes).getResultList();
    }

    public long create(Context c, long template, Input input, ObjectNode content, ObjectNode snapshot,
            String president, OffsetDateTime now) {
        tx();
        var row = BienBanLop.draft(c.dotId(), c.maKhoa(), c.lichHopId(), template, president, input.tongSoSv(),
                input.soSvCoMat(), input.soSvVangMat(), encode(content), encode(snapshot), now);
        em.persist(row);
        em.flush();
        return row.getId();
    }

    public void update(long id, Input input, ObjectNode content, OffsetDateTime now) {
        tx();
        em.flush();
        int changed = jdbc.update(
                """
            UPDATE shcn.shcn_bien_ban_lop SET tong_so_sv=?,so_sv_co_mat=?,so_sv_vang_mat=?,noi_dung=?,ngay_cap_nhat=?
            WHERE id=? AND phien_ban_ghi=? AND trang_thai='DANG_SOAN'
            """,
                input.tongSoSv(), input.soSvCoMat(), input.soSvVangMat(), encode(content), now, id,
                input.version());
        if (changed != 1)
            throw new BienBanLopFailure(409, "VERSION_CONFLICT");
        em.clear();
    }

    public void syncOriginals(Context c, long minutes, Input input, String actor, OffsetDateTime now) {
        tx();
        var old = originals(minutes);
        var wanted = new HashSet<Long>();
        syncGroup(c, minutes, "SINH_VIEN", input.kienNghiSinhVien(), old, wanted, actor, now);
        syncGroup(c, minutes, "GVCN", input.kienNghiGvcn(), old, wanted, actor, now);
        for (var row : old)
            if (!wanted.contains(row.getId()))
                em.remove(row);
        em.flush();
        em.clear();
    }

    private void syncGroup(Context c, long minutes, String type, List<KienNghiInput> input, List<KienNghi> old,
            Set<Long> wanted, String actor, OffsetDateTime now) {
        for (var value : input) {
            if (value.id() == null)
                em.persist(
                        KienNghi.original(c.dotId(), minutes, c.maKhoa(), type, value.noiDung(), actor, now));
            else {
                if (!wanted.add(value.id()))
                    throw BienBanLopFailure.invalid("kienNghi.id");
                var row = old.stream()
                        .filter(k -> k.getId().equals(value.id()) && type.equals(k.getLoaiNguoiDeXuat()))
                        .findFirst().orElseThrow(() -> BienBanLopFailure.invalid("kienNghi.id"));
                if (!row.getNoiDung().equals(value.noiDung()))
                    row.reviseDraft(value.noiDung(), actor, now);
            }
        }
    }

    public void audit(long user, long minutes) {
        tx();
        jdbc.update(
                """
            INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,nguoi_dung_id,hanh_dong,loai_doi_tuong,doi_tuong_id,thoi_diem_tao)
            VALUES(?,N'user',?,N'SHCN_BIEN_BAN_LUU_NHAP',N'shcn_bien_ban_lop',?,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))
            """,
                UUID.randomUUID().toString(), user, Long.toString(minutes));
    }

    public DataPage page(long source, Scope scope, Query q) {
        tx();
        var args = new ArrayList<Object>();
        args.add(source);
        String from = """
            FROM shcn.shcn_lich_hop_lop l WITH(HOLDLOCK)
            JOIN shcn.shcn_dot_sinh_hoat d WITH(HOLDLOCK) ON d.id=l.ma_dot AND d.trang_thai='DA_PHAT_HANH'
            JOIN dbo.hoc_ky h WITH(HOLDLOCK) ON h.ma=d.ma_hoc_ky COLLATE Latin1_General_100_BIN2 AND h.he_thong_nguon_id=? AND h.dang_hien_dien_nguon=1
            JOIN shcn.shcn_mau_bien_ban m WITH(HOLDLOCK) ON m.ma_dot=d.id AND m.trang_thai='DA_KHOA'
            LEFT JOIN shcn.shcn_bien_ban_lop b WITH(HOLDLOCK) ON b.ma_lich_hop=l.id AND b.ma_dot=d.id
            WHERE 1=1
            """;
        String active = "EXISTS(SELECT 1 FROM OPENJSON(?) x WHERE x.[value]=l.ma_lop COLLATE Latin1_General_100_BIN2)";
        if (q.cheDo() != Mode.TAT_CA) {
            if (scope.teacher() == null)
                return new DataPage(List.of(), 0);
            from += " AND l.ma_giao_vien" + (q.cheDo() == Mode.HO_SO_BAN_GIAO ? "<>" : "=")
                    + "? COLLATE Latin1_General_100_BIN2 AND "
                    + (q.cheDo() == Mode.LICH_SU_DA_PHU_TRACH ? "NOT " : "") + active;
            args.add(scope.teacher());
            args.add(encode(scope.activeClasses()));
        } else if (!scope.school()) {
            from += " AND (EXISTS(SELECT 1 FROM OPENJSON(?) f WHERE f.[value]=l.ma_khoa COLLATE Latin1_General_100_BIN2) OR l.ma_giao_vien=? COLLATE Latin1_General_100_BIN2 OR "
                    + active
                    + " OR EXISTS(SELECT 1 FROM OPENJSON(?) WITH(semester varchar(32),classroom varchar(32)) p WHERE p.semester=d.ma_hoc_ky COLLATE Latin1_General_100_BIN2 AND p.classroom=l.ma_lop COLLATE Latin1_General_100_BIN2))";
            args.add(encode(scope.faculties()));
            args.add(scope.teacher());
            args.add(encode(scope.activeClasses()));
            args.add(encode(scope.presidents().entrySet().stream().filter(e -> e.getValue().laLopTruong())
                    .map(e -> Map.of("semester", e.getKey(), "classroom", e.getValue().maLop())).toList()));
        }
        if (q.dotId() != null) {
            from += " AND d.id=?";
            args.add(q.dotId());
        }
        if (q.maKhoa() != null) {
            from += " AND l.ma_khoa=? COLLATE Latin1_General_100_BIN2";
            args.add(q.maKhoa());
        }
        if (q.trangThai() != null) {
            if ("CHUA_LAP".equals(q.trangThai()))
                from += " AND b.id IS NULL";
            else {
                from += " AND b.trang_thai=?";
                args.add(q.trangThai());
            }
        }
        Long count = jdbc.queryForObject("SELECT COUNT_BIG(*) " + from, Long.class, args.toArray());
        if (count == null)
            throw BienBanLopFailure.unavailable();
        if (q.offset() >= count)
            return new DataPage(List.of(), count);
        args.add(q.offset());
        args.add(q.size());
        return new DataPage(jdbc.query(
                "SELECT l.id " + from
                        + " ORDER BY d.id DESC,l.ngay_hop,l.id OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
                (r, n) -> r.getLong(1), args.toArray()), count);
    }
}
