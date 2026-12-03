package pbl6.ctsv.hocbong.kkht.xet.repository;
import jakarta.persistence.EntityManager;
import java.util.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.xet.entity.LuaChonXuat;
public final class LuaChonXuatRepository {
 private final EntityManager em;public LuaChonXuatRepository(EntityManager em){this.em=em;}
 public Optional<LuaChonXuat> receipt(long actor,UUID key){return em.createQuery("from LuaChonXuat where nguoiTaoId=:actor and requestId=:key",LuaChonXuat.class).setParameter("actor",actor).setParameter("key",key).getResultStream().findFirst();}
 public LuaChonXuat doc(long round,long run,long id){var r=em.find(LuaChonXuat.class,id);if(r==null||r.getDotXetId()!=round||r.getLanXetId()!=run)throw new HocBongFailure(404,"NOT_FOUND");return r;}
 public List<LuaChonXuat> danhSach(long run,int[] page){return em.createQuery("from LuaChonXuat where lanXetId=:run order by phienBan desc",LuaChonXuat.class).setParameter("run",run).setFirstResult(Math.multiplyExact(page[0],page[1])).setMaxResults(page[1]).getResultList();}
 public long dem(long run){return em.createQuery("select count(v) from LuaChonXuat v where lanXetId=:run",Long.class).setParameter("run",run).getSingleResult();}
 public int soTiep(long run){int last=em.createQuery("select coalesce(max(v.phienBan),0) from LuaChonXuat v where lanXetId=:run",Integer.class).setParameter("run",run).getSingleResult();if(last==Integer.MAX_VALUE)throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");return last+1;}
 public void them(LuaChonXuat r){em.persist(r);em.flush();}
}
