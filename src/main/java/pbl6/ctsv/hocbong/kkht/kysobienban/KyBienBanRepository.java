package pbl6.ctsv.hocbong.kkht.kysobienban;

import jakarta.persistence.EntityManager;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.kiemtra.entity.KiemTraKetQua;
import static pbl6.ctsv.hocbong.kkht.kysobienban.KyBienBanEntities.*;

/** JPA for HB entities; SQL is limited to root fences and the worker queue projection. */
public class KyBienBanRepository {
    private final EntityManager em;
    private final JdbcTemplate jdbc;
    public KyBienBanRepository(EntityManager em,JdbcTemplate jdbc) { this.em=em;this.jdbc=jdbc; }
    private void tx() { if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Signing requires caller transaction"); }
    public record Source(KiemTraKetQua review,long run,String name,long file) {}
    private static final String FROM=" from KiemTraKetQua r,PhienKetQuaHoiDong h,DotXet d,PhienBanVanBanHocBong v where r.phienId=h.id and r.dotXetId=d.id and r.phienVanBanId=v.id and r.trangThai='confirmed'";
    private static final String SELECT="select r,h.lanXetId,d.name,v.tepId";
    public Source source(long review) {
        tx();return em.createQuery(SELECT+FROM+" and r.id=:id",Object[].class).setParameter("id",review).getResultStream()
            .map(KyBienBanRepository::source).findFirst().orElseThrow(()->new HocBongFailure(404,"NOT_FOUND"));
    }
    private static Source source(Object[] row) { return new Source((KiemTraKetQua)row[0],(Long)row[1],(String)row[2],(Long)row[3]); }
    private static final String VISIBLE=" and ((:cv=true and r.nguoiGuiId=:actor) or (:pp=true and r.nguoiKiemTraId=:actor) or (:pht=true and exists(select b.id from HbBuocKyBienBan b,HbKyBienBan q where q.review=r.id and b.request=q.id and b.order=2 and b.phase='completed' and exists(select p.id from HbBuocKyBienBan p where p.request=q.id and p.order=3 and (p.actor is null or p.actor=:actor)))))";
    public List<Source> list(KyBienBanAccess.Actor actor,int[] page) {
        tx();return em.createQuery(SELECT+FROM+VISIBLE+" order by r.id desc",Object[].class)
            .setParameter("cv",actor.cv()!=null).setParameter("pp",actor.pp()!=null).setParameter("pht",actor.pht()!=null).setParameter("actor",actor.user())
            .setFirstResult(Math.multiplyExact(page[0],page[1])).setMaxResults(page[1]).getResultStream().map(KyBienBanRepository::source).toList();
    }
    public long count(KyBienBanAccess.Actor actor) {
        tx();return em.createQuery("select count(r)"+FROM+VISIBLE,Long.class).setParameter("cv",actor.cv()!=null).setParameter("pp",actor.pp()!=null)
            .setParameter("pht",actor.pht()!=null).setParameter("actor",actor.user()).getSingleResult();
    }
    public void lock(long review) {
        tx();em.flush();jdbc.queryForList("SELECT id FROM dbo.hb_kiem_tra_ket_qua WITH(UPDLOCK,HOLDLOCK) WHERE id=?",Long.class,review);
        Integer result=jdbc.queryForObject("DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=?,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;SELECT @r",Integer.class,"hocbong:minutes-signing:review:"+review);
        if(result==null||result<0)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");em.clear();
    }
    /** One actor/key namespace spans prepare and sign, including different review roots. Lock before the root. */
    public void commandFence(long actor,UUID key) {
        tx();jdbc.queryForList("SELECT id FROM dbo.hb_ky_bien_ban WHERE nguoi_tao_id=? AND ma_lenh_tao=?",Long.class,actor,key);
        Integer result=jdbc.queryForObject("DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=?,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;SELECT @r",Integer.class,"hocbong:minutes-command:"+actor+":"+key);
        if(result==null||result<0)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
    }
    public Optional<Request> request(long review) { tx();return em.createQuery("from HbKyBienBan where review=:review",Request.class).setParameter("review",review).getResultStream().findFirst(); }
    public List<Step> steps(long request) { tx();return em.createQuery("from HbBuocKyBienBan where request=:request order by order",Step.class).setParameter("request",request).getResultList(); }
    public Optional<Request> prepared(long actor,UUID key) { tx();return em.createQuery("from HbKyBienBan where actor=:actor and key=:key",Request.class).setParameter("actor",actor).setParameter("key",key).getResultStream().findFirst(); }
    public Optional<Step> command(long actor,UUID key) { tx();return em.createQuery("from HbBuocKyBienBan where actor=:actor and key=:key",Step.class).setParameter("actor",actor).setParameter("key",key).getResultStream().findFirst(); }
    public long reviewOf(long request) { tx();return em.find(Request.class,request).review; }
    public void save(Object entity) { tx();em.persist(entity);em.flush(); }
    public void touch(Request q) { tx();q.updated=now();em.flush();em.refresh(q); }
    public OffsetDateTime now() { tx();return jdbc.queryForObject("SELECT TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')",(r,n)->r.getObject(1,OffsetDateTime.class)); }
    public List<Long> due() {
        return jdbc.queryForList("SELECT DISTINCT TOP(10) q.kiem_tra_id FROM dbo.hb_ky_bien_ban q JOIN dbo.hb_buoc_ky_bien_ban b ON b.yeu_cau_id=q.id WHERE b.trang_thai NOT IN('waiting','completed','unknown') AND b.ma_loi IS NULL AND (b.lease_den IS NULL OR b.lease_den<SYSDATETIMEOFFSET()) ORDER BY q.kiem_tra_id",Long.class);
    }
    public boolean bound(long file) {
        tx();return em.createQuery("select count(b) from HbBuocKyBienBan b where b.input=:file or b.output=:file",Long.class).setParameter("file",file).getSingleResult()>0;
    }
}
