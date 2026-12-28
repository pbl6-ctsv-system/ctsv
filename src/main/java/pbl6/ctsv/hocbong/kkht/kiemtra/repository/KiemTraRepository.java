package pbl6.ctsv.hocbong.kkht.kiemtra.repository;

import jakarta.persistence.EntityManager;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.kiemtra.entity.KiemTraKetQua;

/** JPA inserts/reads, SQL only for fences, rowversion CAS and exact aggregate projections. */
public class KiemTraRepository {
    private final EntityManager em;
    private final JdbcTemplate jdbc;
    private final pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService semesters;
    public KiemTraRepository(EntityManager em, JdbcTemplate jdbc) { this(em,jdbc,null); }
    public KiemTraRepository(EntityManager em, JdbcTemplate jdbc,pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService semesters) { this.em = em; this.jdbc = jdbc;this.semesters=semesters; }

    private void tx() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) throw new IllegalStateException("Review requires caller transaction");
    }
    public void khoaLenh(long actor, UUID request) {
        tx();
        // Ensure the physical transaction exists before the transaction-owned application lock.
        jdbc.queryForList("SELECT id FROM dbo.hb_kiem_tra_ket_qua WHERE nguoi_gui_id=? AND ma_lenh_gui=?", Long.class, actor, request);
        Integer result = jdbc.queryForObject("DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=?,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;SELECT @r",
                Integer.class, "hocbong:review-request:" + actor + ":" + request);
        if (result == null || result < 0) throw new HocBongFailure(503, "DEPENDENCY_UNAVAILABLE");
    }
    public KiemTraKetQua doc(long id) {
        tx();
        return Optional.ofNullable(em.find(KiemTraKetQua.class, id)).orElseThrow(() -> new HocBongFailure(404, "NOT_FOUND"));
    }
    /** Confirmation belongs to one immutable Council revision, never just a round badge. */
    public boolean daXacNhan(long round,long revision) {
        tx();return em.createQuery("select count(v) from KiemTraKetQua v where v.dotXetId=:round and v.phienId=:revision and v.trangThai='confirmed'",Long.class)
                .setParameter("round",round).setParameter("revision",revision).getSingleResult()==1;
    }
    public KiemTraKetQua napLai(KiemTraKetQua row) { tx(); em.refresh(row); return row; }
    public OffsetDateTime bayGio() { tx(); return jdbc.queryForObject("SELECT TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')",(r,n) -> r.getObject(1,OffsetDateTime.class)); }
    public Optional<KiemTraKetQua> moiNhat(long round) {
        tx();
        return em.createQuery("from KiemTraKetQua where dotXetId=:round order by id desc", KiemTraKetQua.class)
                .setParameter("round", round).setMaxResults(1).getResultStream().findFirst();
    }
    public record Receipt(KiemTraKetQua review, String command, String hash) {}
    public Optional<Receipt> lenh(long actor, UUID key) {
        tx();
        return em.createQuery("from KiemTraKetQua where (nguoiGuiId=:actor and maLenhGui=:key) or (nguoiKiemTraId=:actor and maLenhKiemTra=:key)", KiemTraKetQua.class)
                .setParameter("actor", actor).setParameter("key", key).getResultStream().map(r ->
                        r.getNguoiGuiId() == actor && r.getMaLenhGui().equals(key) ? new Receipt(r, "submit", r.getBamLenhGui())
                                : new Receipt(r, r.getTrangThai(), r.getBamLenhKiemTra())).findFirst();
    }
    public void them(KiemTraKetQua row) { tx(); em.persist(row); em.flush(); em.clear(); }
    public KiemTraKetQua ketLuan(KiemTraKetQua row, String state, String reason, long actor, UUID key, String hash, OffsetDateTime now) {
        tx(); em.flush();
        int count = jdbc.update("""
            UPDATE dbo.hb_kiem_tra_ket_qua SET trang_thai=?,nguoi_kiem_tra_id=?,kiem_tra_luc=?,noi_dung_can_sua=?,ma_lenh_kiem_tra=?,bam_lenh_kiem_tra=?
            WHERE id=? AND phien_ban_ky_thuat=? AND trang_thai='submitted'
            """, state, actor, now, reason, key, hash, row.getId(), row.getPhienBan());
        em.clear();
        if (count != 1) throw new HocBongFailure(412, "VERSION_CONFLICT");
        return doc(row.getId());
    }
    public record Nhan(String tenDot, int soDot, int soLanXet,String academicYear) {
        public Nhan(String tenDot,int soDot,int soLanXet){this(tenDot,soDot,soLanXet,null);}
    }
    public record VongDoc(KiemTraKetQua review, long runId, Nhan nhan) {}
    private static final String REVIEW_FROM = " from KiemTraKetQua v,PhienKetQuaHoiDong h,DotXet d,LanXet l where v.phienId=h.id and d.id=v.dotXetId and l.id=h.lanXetId and l.dotXetId=d.id";
    // Newest is selected across ALL states before the outer state filter and paging.
    private static final String NEWEST = " and not exists (select n.id from KiemTraKetQua n,PhienKetQuaHoiDong nh where n.phienId=nh.id and n.dotXetId=v.dotXetId and nh.lanXetId=h.lanXetId and n.id>v.id)";
    private static final String PAIR = " and v.dotXetId=:round and h.lanXetId=:run";
    private List<VongDoc> trang(jakarta.persistence.TypedQuery<Object[]> q,int[] page) {
        return q.setFirstResult(Math.multiplyExact(page[0],page[1])).setMaxResults(page[1]).getResultStream()
                .map(r -> new VongDoc((KiemTraKetQua)r[0],(Long)r[1],new Nhan((String)r[2],(Integer)r[3],(Integer)r[4]))).toList();
    }
    public List<VongDoc> danhSachMoiNhat(int[] page,String state) {
        tx();var q=em.createQuery("select v,h.lanXetId,d.name,d.number,l.lanChay"+REVIEW_FROM+NEWEST
                +(state==null?"":" and v.trangThai=:state")+" order by v.id desc",Object[].class);
        if(state!=null)q.setParameter("state",state);return trang(q,page);
    }
    public long demMoiNhat(String state) {
        tx();var q=em.createQuery("select count(v)"+REVIEW_FROM+NEWEST+(state==null?"":" and v.trangThai=:state"),Long.class);
        if(state!=null)q.setParameter("state",state);return q.getSingleResult();
    }
    public record TrangMoiNhat(List<VongDoc> items,long totalElements) { public TrangMoiNhat {items=List.copyOf(items);} }
    /** Resolve Foundation years through its public reader; list/count share one selection before paging. */
    public TrangMoiNhat danhSachMoiNhat(int[] page,String state,String year) {
        tx();String from=REVIEW_FROM+NEWEST+(state==null?"":" and v.trangThai=:state");
        var years=new HashMap<Long,String>();List<Long> selected=null;
        if(year!=null) {
            if(semesters==null)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
            var ids=em.createQuery("select distinct d.hocKyFoundationId"+REVIEW_FROM+NEWEST+" and d.hocKyFoundationId is not null",Long.class).setMaxResults(1001).getResultList();
            if(ids.size()>1000)throw HocBongFailure.invalid("academicYear");
            years.putAll(semesters.academicYears(ids));
            selected=ids.stream().filter(id->Objects.equals(year,years.get(id))).toList();
            from+=selected.isEmpty()?" and 1=0":" and d.hocKyFoundationId in :semesters";
        }
        var query=em.createQuery("select v,h.lanXetId,d.name,d.number,l.lanChay,d.hocKyFoundationId"+from+" order by v.id desc",Object[].class);
        var count=em.createQuery("select count(v)"+from,Long.class);
        if(state!=null){query.setParameter("state",state);count.setParameter("state",state);}
        if(selected!=null&&!selected.isEmpty()){query.setParameter("semesters",selected);count.setParameter("semesters",selected);}
        var slice=query.setFirstResult(Math.multiplyExact(page[0],page[1])).setMaxResults(page[1]).getResultList();
        if(year==null&&semesters!=null&&!slice.isEmpty()){
            var ids=slice.stream().map(r->(Long)r[5]).filter(Objects::nonNull).distinct().toList();
            years.putAll(semesters.academicYears(ids));
        }
        var rows=slice.stream()
            .map(r->new VongDoc((KiemTraKetQua)r[0],(Long)r[1],new Nhan((String)r[2],(Integer)r[3],(Integer)r[4],years.get((Long)r[5])))).toList();
        return new TrangMoiNhat(rows,count.getSingleResult());
    }

    public List<VongDoc> lichSu(long round,long run,int[] page) {
        tx();return trang(em.createQuery("select v,h.lanXetId,d.name,d.number,l.lanChay"+REVIEW_FROM+PAIR+" order by v.id desc",Object[].class)
                .setParameter("round",round).setParameter("run",run),page);
    }
    public long demLichSu(long round,long run) {
        tx();return em.createQuery("select count(v)"+REVIEW_FROM+PAIR,Long.class).setParameter("round",round).setParameter("run",run).getSingleResult();
    }
    public long moiNhatTrongLanXet(long round,long run) {
        tx();return em.createQuery("select max(v.id)"+REVIEW_FROM+PAIR,Long.class).setParameter("round",round).setParameter("run",run).getSingleResult();
    }
    public List<VongDoc> danhSach(int[] page, String state) {
        tx();
        var q = em.createQuery("select v,h.lanXetId,d.name,d.number,l.lanChay from KiemTraKetQua v,PhienKetQuaHoiDong h,DotXet d,LanXet l where v.phienId=h.id and d.id=v.dotXetId and l.id=h.lanXetId and l.dotXetId=d.id" + (state == null ? "" : " and v.trangThai=:state") + " order by v.id desc", Object[].class);
        if (state != null) q.setParameter("state", state);
        return q.setFirstResult(Math.multiplyExact(page[0], page[1])).setMaxResults(page[1]).getResultStream().map(r -> new VongDoc((KiemTraKetQua)r[0],(Long)r[1],new Nhan((String)r[2],(Integer)r[3],(Integer)r[4]))).toList();
    }
    public Nhan nhan(long round,long run) {
        tx(); var row=em.createQuery("select d.name,d.number,l.lanChay from DotXet d,LanXet l where d.id=:round and l.id=:run and l.dotXetId=d.id",Object[].class)
                .setParameter("round",round).setParameter("run",run).getSingleResult();
        return new Nhan((String)row[0],(Integer)row[1],(Integer)row[2]);
    }
    public long dem(String state) {
        tx(); var q = em.createQuery("select count(r) from KiemTraKetQua r" + (state == null ? "" : " where trangThai=:state"), Long.class);
        if (state != null) q.setParameter("state", state);
        return q.getSingleResult();
    }
    public boolean coKetQua(long revision, long result) {
        tx(); return em.createQuery("select count(c) from KetQuaCuoiHoiDong c where phienId=:revision and ketQuaId=:result", Long.class)
                .setParameter("revision", revision).setParameter("result", result).getSingleResult() == 1;
    }
    public record TongHieuLuc(long soDong, long soCap, java.math.BigDecimal soTien) {}
    public TongHieuLuc hieuLuc(long revision) {
        tx();
        // Each amount fits decimal(38,0); the sum of valid amounts can exceed SQL decimal(38,0).
        // Stream only effective decisions, with constant memory and exact BigDecimal arithmetic.
        return jdbc.query("SELECT quyet_dinh,muc_hb_cuoi FROM dbo.hb_ket_qua_cuoi WHERE phien_id=? AND dang_hieu_luc=1",
                p -> {p.setLong(1,revision);p.setFetchSize(200);}, r -> {
                    long rows=0,granted=0;var total=java.math.BigDecimal.ZERO;
                    while(r.next()){rows++;if("CAP".equals(r.getString(1))){granted++;total=total.add(r.getBigDecimal(2));}}
                    return new TongHieuLuc(rows,granted,total);
                });
    }
    public int soPhienVanBan(long id) {
        tx(); return em.createQuery("select v.soPhienBan from PhienBanVanBanHocBong v where v.id=:id", Integer.class)
                .setParameter("id", id).getResultStream().findFirst().orElseThrow(() -> new HocBongFailure(404, "NOT_FOUND"));
    }
}
