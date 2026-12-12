package pbl6.ctsv.hocbong.kkht.cauhinh.quy.repository;

import jakarta.persistence.EntityManager;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.entity.*;

/** JPA persistence/projections; native SQL is confined to the shared fund fence and row lock. */
public class QuyRepository {
    private final EntityManager em;private final JdbcTemplate jdbc;
    public QuyRepository(EntityManager em,JdbcTemplate jdbc){this.em=em;this.jdbc=jdbc;}
    public NhomQuy khoa(long semester,long cohort,long major,boolean write){
        em.flush();
        Integer result=jdbc.queryForObject("""
            DECLARE @result int;
            EXEC @result=sys.sp_getapplock @Resource=?,@LockMode=?,@LockOwner='Transaction',@LockTimeout=5000;
            SELECT @result
            """,Integer.class,"hocbong:configured-fund:"+semester+":"+cohort+":"+major,write?"Exclusive":"Shared");
        if(result==null||result<0)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
        var ids=jdbc.queryForList("SELECT id FROM dbo.kkht_nhom_quy WITH(UPDLOCK,HOLDLOCK) WHERE hoc_ky_id=? AND khoa_hoc_id=? AND nhom_ctdt_id=?",Long.class,semester,cohort,major);
        em.clear();return ids.isEmpty()?null:em.find(NhomQuy.class,ids.getFirst());
    }
    public PhienQuy phien(long root,long id){
        return em.createQuery("from PhienQuy where id=:id and nhomQuyId=:root",PhienQuy.class).setParameter("id",id).setParameter("root",root)
            .getResultStream().findFirst().orElseThrow(()->new HocBongFailure(404,"NOT_FOUND"));
    }
    public List<PhienQuy> lichSu(long root,int[] page){
        return em.createQuery("from PhienQuy where nhomQuyId=:root order by phienBan desc",PhienQuy.class).setParameter("root",root)
            .setFirstResult(page[0]*page[1]).setMaxResults(page[1]).getResultList();
    }
    public long dem(long root){return em.createQuery("select count(v) from PhienQuy v where v.nhomQuyId=:root",Long.class).setParameter("root",root).getSingleResult();}
    public void them(PhienQuy row){em.flush();em.persist(row);em.flush();em.clear();}
}
