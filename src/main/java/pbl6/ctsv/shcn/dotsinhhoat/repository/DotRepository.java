package pbl6.ctsv.shcn.dotsinhhoat.repository;

import pbl6.ctsv.shcn.shared.roster.SemesterRosterSql;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.shcn.dotsinhhoat.dto.DotDtos.*;
import pbl6.ctsv.shcn.dotsinhhoat.entity.*;
import pbl6.ctsv.shcn.dotsinhhoat.exception.DotFailure;
import pbl6.ctsv.shcn.lichhop.entity.LichHopLop;

public class DotRepository {
    private final EntityManager em;
    private final JdbcTemplate jdbc;

    public DotRepository(EntityManager em, JdbcTemplate jdbc, ObjectMapper json) {
        this.em = em;
        this.jdbc = jdbc;
    }

    private static void tx() {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("SHCN repository needs transaction");
    }

    public DotSinhHoat find(long id, boolean lock) {
        tx();
        if (lock) {
            em.flush();
            var ids = jdbc.query("SELECT id FROM shcn.shcn_dot_sinh_hoat WITH(UPDLOCK,HOLDLOCK) WHERE id=?",
                    (r, n) -> r.getLong(1), id);
            if (ids.isEmpty())
                throw new DotFailure(404, "NOT_FOUND");
            em.clear();
        }
        var row = em.find(DotSinhHoat.class, id);
        if (row == null)
            throw new DotFailure(404, "NOT_FOUND");
        return row;
    }

    public Page<DotSinhHoat> list(Query q, Set<String> states) {
        tx();
        var where = new StringBuilder(" where (:q='' or locate(:q,d.tenDot)>0)");
        var params = new LinkedHashMap<String, Object>();
        params.put("q", q.q());
        if (states.isEmpty())
            return new Page<>(List.of(), q.page(), q.size(), 0);
        where.append(" and d.trangThai in (:states)");
        params.put("states", states);
        if (q.maKhoa() != null) {
            where.append(" and exists(select l.id from LichHopLop l where l.maDot=d.id and l.maKhoa=:khoa)");
            params.put("khoa", q.maKhoa());
        }
        if (q.maHocKy() != null) {
            where.append(" and d.maHocKy=:ky");
            params.put("ky", q.maHocKy());
        }
        if (q.trangThai() != null) {
            where.append(" and d.trangThai=:state");
            params.put("state", q.trangThai());
        }
        var count = em.createQuery("select count(d) from DotSinhHoat d" + where, Long.class);
        var rows = em.createQuery(
                "select d from DotSinhHoat d" + where + " order by d.id " + (q.descending() ? "desc" : "asc"),
                DotSinhHoat.class);
        params.forEach((k, v) -> {
            count.setParameter(k, v);
            rows.setParameter(k, v);
        });
        return new Page<>(rows.setFirstResult(q.offset()).setMaxResults(q.size()).getResultList(), q.page(),
                q.size(), count.getSingleResult());
    }

    /** Assignment range is locked before the semester gap, compatible with signing activation. */
    public long activeAssignment(String year) {
        tx();
        em.flush();
        var ids = jdbc.query(
                "SELECT id FROM shcn.shcn_danh_sach_phan_cong_tong_hop WITH(UPDLOCK,HOLDLOCK) WHERE nam_hoc=? AND trang_thai='CO_HIEU_LUC'",
                (r, n) -> r.getLong(1), year);
        if (ids.isEmpty())
            throw new DotFailure(409, "SHCN_CHUA_CO_PHAN_CONG_HIEU_LUC");
        if (ids.size() != 1)
            throw DotFailure.unavailable();
        return ids.getFirst();
    }

    public void requireNoOpenRound(String semester) {
        tx();
        if (!jdbc.query(
                "SELECT id FROM shcn.shcn_dot_sinh_hoat WITH(UPDLOCK,HOLDLOCK) WHERE ma_hoc_ky=? AND trang_thai IN('NHAP','BI_TRA_LAI','CHO_PHO_PHONG_DUYET_KY')",
                (r, n) -> r.getLong(1), semester).isEmpty())
            throw new DotFailure(409, "SHCN_DOT_DANG_MO_DA_TON_TAI");
    }

    public List<PhanCongLop> assignmentClasses(long assignment) {
        tx();
        return jdbc.query("""
            SELECT p.id,p.ma_lop,p.ma_giao_vien,n.ma_khoa
            FROM shcn.shcn_tong_hop_nguon_khoa n WITH(HOLDLOCK)
            JOIN shcn.shcn_phan_cong_gvcn_khoa p WITH(HOLDLOCK) ON p.ma_danh_sach_khoa=n.ma_danh_sach_khoa
            WHERE n.ma_danh_sach_tong_hop=? ORDER BY p.id
            """, (r, n) -> new PhanCongLop(r.getLong(1), r.getString(2), r.getString(3), r.getString(4)),
                assignment);
    }

    public DotSinhHoat create(CauHinh input, long assignment, String actor, OffsetDateTime now) {
        tx();
        var entity = DotSinhHoat.nhap(input, assignment, actor, now);
        em.persist(entity);
        em.flush();
        em.refresh(entity);
        return entity;
    }

    public long countInSemester(String semester) {
        tx();
        return em.createQuery("select count(d) from DotSinhHoat d where d.maHocKy=:semester", Long.class)
                .setParameter("semester", semester).getSingleResult();
    }

    public DotSinhHoat update(long id, byte[] token, CauHinh input, OffsetDateTime now) {
        tx();
        em.flush();
        int changed = jdbc.update(
                """
            UPDATE shcn.shcn_dot_sinh_hoat SET ten_dot=?,tiet_uu_tien_dau=?,tiet_uu_tien_cuoi=?,ngay_cap_nhat=?
            WHERE id=? AND phien_ban_ghi=? AND trang_thai IN('NHAP','BI_TRA_LAI')
            """,
                input.tenDot(), input.tietUuTienDau(), input.tietUuTienCuoi(), now, id, token);
        if (changed != 1)
            throw new DotFailure(409, "VERSION_CONFLICT");
        em.clear();
        return find(id, false);
    }

    private List<DoiTuongApDung> audienceRows(long id) {
        return em.createQuery("select a from DoiTuongApDung a where a.maDot=:id order by a.id",
                DoiTuongApDung.class).setParameter("id", id).getResultList();
    }

    public boolean audienceChanged(long dot, long source) {
        tx();
        return !Boolean.FALSE.equals(
                jdbc.queryForObject(SemesterRosterSql.ROUND_CHANGED, Boolean.class, source, dot, dot, dot));
    }

    public List<DoiTuong> audiences(long id) {
        tx();
        return audienceRows(id).stream().map(DoiTuongApDung::dto).toList();
    }

    public void requireNotScheduling(long id) {
        tx();
        if (Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT CASE WHEN EXISTS(SELECT 1 FROM shcn.shcn_lich_hop_lop WITH(UPDLOCK,HOLDLOCK) WHERE ma_dot=? AND trang_thai_xep_lich='DANG_XEP_LICH') THEN 1 ELSE 0 END",
                Boolean.class, id)))
            throw new DotFailure(409, "SHCN_DANG_XEP_LICH");
    }

    private static String key(String type, String code) {
        return type + ":" + code;
    }

    /** Upsert audience IDs before schedule reconciliation; remove unused parents after children. */
    public void synchronize(long id, List<DoiTuong> values, List<ChonLop> selected,
            Map<String, PhanCongLop> assignments, OffsetDateTime now) {
        tx();
        var old = audienceRows(id);
        var byKey = new LinkedHashMap<String, DoiTuongApDung>();
        old.forEach(a -> {
            var d = a.dto();
            byKey.put(key(d.loaiDoiTuong(), d.maDoiTuong()), a);
        });
        var wanted = new HashSet<String>();
        for (var v : values) {
            var k = key(v.loaiDoiTuong(), v.maDoiTuong());
            wanted.add(k);
            var row = byKey.get(k);
            if (row == null) {
                row = DoiTuongApDung.create(id, v, now);
                em.persist(row);
                byKey.put(k, row);
            } else if (!row.dto().equals(v))
                row.configure(v, now);
        }
        em.flush();
        var schedules = em.createQuery("select l from LichHopLop l where l.maDot=:id", LichHopLop.class)
                .setParameter("id", id).getResultList();
        var chosen = new LinkedHashMap<String, ChonLop>();
        selected.forEach(s -> chosen.put(s.maLop(), s));
        var existing = new HashSet<String>();
        for (var row : schedules) {
            var s = chosen.get(row.getMaLop());
            if (s == null)
                em.remove(row);
            else {
                existing.add(s.maLop());
                row.reconcile(byKey.get(key(s.loaiDoiTuong(), s.maDoiTuong())).id(), s.hinhThuc(), s.tuNgay(),
                        s.denNgay(), now);
            }
        }
        for (var s : selected)
            if (!existing.contains(s.maLop())) {
                var a = assignments.get(s.maLop());
                em.persist(new LichHopLop(id, a.id(), byKey.get(key(s.loaiDoiTuong(), s.maDoiTuong())).id(),
                        s.maLop(), a.maGiaoVien(), a.maKhoa(), s.hinhThuc(), now));
            }
        em.flush();
        for (var row : old) {
            var d = row.dto();
            if (!wanted.contains(key(d.loaiDoiTuong(), d.maDoiTuong())))
                em.remove(row);
        }
        em.flush();
        em.clear();
    }

    public ThongTinDot information(DotSinhHoat root) {
        tx();
        return jdbc.queryForObject(
                """
            SELECT p.nam_hoc,p.phien_ban,
              (SELECT COUNT_BIG(*) FROM shcn.shcn_lich_hop_lop WHERE ma_dot=d.id) total,
              (SELECT COUNT_BIG(*) FROM shcn.shcn_lich_hop_lop WHERE ma_dot=d.id AND trang_thai_xep_lich='DA_XEP_LICH') done,
              (SELECT COUNT_BIG(*) FROM shcn.shcn_lich_hop_lop WHERE ma_dot=d.id AND trang_thai_xep_lich='LOI_XEP_LICH') errors,
              CASE WHEN EXISTS(SELECT 1 FROM shcn.shcn_lich_hop_lop WHERE ma_dot=d.id AND trang_thai_xep_lich='DANG_XEP_LICH') THEN 1 ELSE 0 END running,
              CASE WHEN EXISTS(SELECT 1 FROM shcn.shcn_mau_bien_ban WHERE ma_dot=d.id AND trang_thai IN('NHAP','DA_KHOA')) THEN 1 ELSE 0 END template_ok
            FROM shcn.shcn_dot_sinh_hoat d JOIN shcn.shcn_danh_sach_phan_cong_tong_hop p ON p.id=d.ma_danh_sach_phan_cong_tong_hop WHERE d.id=?
            """,
                (r, n) -> new ThongTinDot(null, r.getString("nam_hoc"), r.getInt("phien_ban"),
                        r.getLong("total"), r.getLong("done"), r.getLong("errors"), r.getBoolean("running"),
                        r.getBoolean("template_ok")),
                root.getId());
    }

    /** Context belongs to this physical pooled connection; cleanup precedes returning it. */
    public void hardDeleteDraft(long id, byte[] token) {
        tx();
        em.flush();
        if (Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT CASE WHEN EXISTS(SELECT 1 FROM shcn.shcn_thong_bao_dot WITH(UPDLOCK,HOLDLOCK) WHERE ma_dot=? AND trang_thai<>'NHAP') THEN 1 ELSE 0 END",
                Boolean.class, id)))
            throw new DotFailure(409, "SHCN_KHONG_THE_XOA_DOT");
        try {
            jdbc.update(
                    "EXEC sys.sp_set_session_context @key=N'shcn_deleting_draft_round_id', @value=?, @read_only=0",
                    id);
            jdbc.update("DELETE FROM shcn.shcn_thong_bao_dot WHERE ma_dot=? AND trang_thai='NHAP'", id);
            jdbc.update("DELETE FROM shcn.shcn_lich_hop_lop WHERE ma_dot=?", id);
            jdbc.update(
                    "DELETE FROM shcn.shcn_muc_bien_ban WHERE ma_mau IN(SELECT id FROM shcn.shcn_mau_bien_ban WHERE ma_dot=?)",
                    id);
            jdbc.update("DELETE FROM shcn.shcn_mau_bien_ban WHERE ma_dot=?", id);
            jdbc.update("DELETE FROM shcn.shcn_doi_tuong_ap_dung WHERE ma_dot=?", id);
            if (jdbc.update(
                    "DELETE FROM shcn.shcn_dot_sinh_hoat WHERE id=? AND phien_ban_ghi=? AND trang_thai='NHAP'",
                    id, token) != 1)
                throw new DotFailure(412, "VERSION_CONFLICT");
        } finally {
            try {
                jdbc.update(
                        "EXEC sys.sp_set_session_context @key=N'shcn_deleting_draft_round_id', @value=NULL, @read_only=0");
            } catch (RuntimeException cleanup) {
                // Never return a connection with deletion privileges still attached to its session.
                try {
                    jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) c -> {
                        c.abort(Runnable::run);
                        return null;
                    });
                } catch (RuntimeException abort) {
                    cleanup.addSuppressed(abort);
                }
                throw cleanup;
            } finally {
                em.clear();
            }
        }
    }

    public void audit(long actor, String action, long id) {
        tx();
        jdbc.update(
                "INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,nguoi_dung_id,hanh_dong,loai_doi_tuong,doi_tuong_id,thoi_diem_tao) VALUES(?,N'user',?,?,N'shcn_dot_sinh_hoat',?,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))",
                UUID.randomUUID().toString(), actor, action, Long.toString(id));
    }
}
