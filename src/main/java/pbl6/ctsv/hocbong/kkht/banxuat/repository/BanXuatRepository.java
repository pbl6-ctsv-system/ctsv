package pbl6.ctsv.hocbong.kkht.banxuat.repository;

import jakarta.persistence.EntityManager;
import java.util.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.banxuat.entity.BanXuat;

public final class BanXuatRepository {
 private final EntityManager em;
 public BanXuatRepository(EntityManager em){this.em=em;}
 public Optional<BanXuat> receipt(long actor,UUID key){return em.createQuery("from BanXuat where nguoiTaoId=:actor and requestId=:key",BanXuat.class).setParameter("actor",actor).setParameter("key",key).getResultStream().findFirst();}
 public BanXuat doc(long run,long id){var r=em.find(BanXuat.class,id);if(r==null||r.getLanXetId()!=run)throw new HocBongFailure(404,"NOT_FOUND");return r;}
 public List<BanXuat> danhSach(long run,int[] page){return em.createQuery("from BanXuat where lanXetId=:run order by id desc",BanXuat.class).setParameter("run",run).setFirstResult(Math.multiplyExact(page[0],page[1])).setMaxResults(page[1]).getResultList();}
 public long dem(long run){return em.createQuery("select count(e) from BanXuat e where lanXetId=:run",Long.class).setParameter("run",run).getSingleResult();}
 public void them(BanXuat row){em.persist(row);em.flush();}
}
