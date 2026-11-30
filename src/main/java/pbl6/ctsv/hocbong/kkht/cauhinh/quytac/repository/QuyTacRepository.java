package pbl6.ctsv.hocbong.kkht.cauhinh.quytac.repository;

import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.entity.PhienQuyTac;

import jakarta.persistence.EntityManager;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;

public class QuyTacRepository {
    private final EntityManager em;
    private final JdbcTemplate jdbc;
    public QuyTacRepository(EntityManager em,JdbcTemplate jdbc) { this.em=em;this.jdbc=jdbc; }
    public void khoaGhi() {
        em.flush();
        Integer result=jdbc.queryForObject("""
                DECLARE @result int,@unused bigint;
                IF @@TRANCOUNT=0 SELECT TOP(0) @unused=id FROM dbo.kkht_phien_ban_quy_tac;
                EXEC @result=sys.sp_getapplock @Resource=N'ctsv.hocbong.rule-versions',
                    @LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;
                SELECT @result
                """,Integer.class);
        if(result==null||result<0)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
    }
    public int soTiepTheo() {
        int latest=jdbc.queryForObject("SELECT COALESCE(MAX(phien_ban),0) FROM dbo.kkht_phien_ban_quy_tac WITH(UPDLOCK,HOLDLOCK)",Integer.class);
        if(latest==Integer.MAX_VALUE)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
        return latest+1;
    }
    public PhienQuyTac get(long id) {
        var value=em.find(PhienQuyTac.class,id);if(value==null)throw new HocBongFailure(404,"NOT_FOUND");return value;
    }
    public PhienQuyTac lock(long id) {
        em.flush();var ids=jdbc.query("SELECT id FROM dbo.kkht_phien_ban_quy_tac WITH(UPDLOCK,HOLDLOCK) WHERE id=?",(row,n)->row.getLong(1),id);
        if(ids.isEmpty())throw new HocBongFailure(404,"NOT_FOUND");em.clear();return get(id);
    }

    public List<PhienQuyTac> list(int format,int page,int size) {
        return em.createQuery("from PhienQuyTac where formatVersion=:format order by number desc",PhienQuyTac.class)
            .setParameter("format",(byte)format).setFirstResult(Math.multiplyExact(page,size)).setMaxResults(size).getResultList();
    }
    public long count(int format){return em.createQuery("select count(r) from PhienQuyTac r where formatVersion=:format",Long.class).setParameter("format",(byte)format).getSingleResult();}
    public boolean coPhienCon(long id){return em.createQuery("select count(r) from PhienQuyTac r where parentVersionId=:id",Long.class).setParameter("id",id).getSingleResult()>0;}
    public java.util.Set<Long> cacPhienCoCon(java.util.Collection<Long> ids){
        if(ids.isEmpty())return java.util.Set.of();
        return new java.util.HashSet<>(em.createQuery("select distinct r.parentVersionId from PhienQuyTac r where r.parentVersionId in :ids",Long.class)
            .setParameter("ids",ids).getResultList());
    }
    public void save(PhienQuyTac value){if(value.getId()==null)em.persist(value);em.flush();em.refresh(value);}

}
