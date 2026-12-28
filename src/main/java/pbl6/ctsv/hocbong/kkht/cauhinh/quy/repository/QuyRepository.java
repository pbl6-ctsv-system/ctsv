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
    public record Key(long term,long cohort,long group) {}
    public record Snapshot(NhomQuy root,PhienQuy version) {}
    /** Acquire the same transaction locks as khoa(), in deterministic order, with one round trip per batch. */
    public Map<Key,Snapshot> snapshots(Collection<Key> input,boolean versions){
        var keys=input.stream().distinct().sorted(Comparator.comparingLong(Key::term).thenComparingLong(Key::cohort).thenComparingLong(Key::group)).toList();
        var result=new HashMap<Key,Snapshot>();
        if(keys.isEmpty())return result;
        em.flush();em.clear();
        for(int offset=0;offset<keys.size();offset+=200){
            var batch=keys.subList(offset,Math.min(offset+200,keys.size()));
            String data=batch.stream().map(k->"["+k.term()+","+k.cohort()+","+k.group()+"]")
                .collect(java.util.stream.Collectors.joining(",","[","]"));
            Integer code=jdbc.queryForObject("""
                DECLARE @rc int=0,@resource nvarchar(255);
                DECLARE fundLocks CURSOR LOCAL FAST_FORWARD FOR
                  SELECT CONCAT(N'hocbong:configured-fund:',term,':',cohort,':',grp)
                  FROM OPENJSON(?) WITH(term bigint '$[0]',cohort bigint '$[1]',grp bigint '$[2]')
                  ORDER BY term,cohort,grp;
                OPEN fundLocks;
                FETCH NEXT FROM fundLocks INTO @resource;
                WHILE @@FETCH_STATUS=0
                BEGIN
                  EXEC @rc=sys.sp_getapplock @Resource=@resource,@LockMode='Shared',@LockOwner='Transaction',@LockTimeout=5000;
                  IF @rc<0 BREAK;
                  FETCH NEXT FROM fundLocks INTO @resource;
                END;
                CLOSE fundLocks;
                DEALLOCATE fundLocks;
                SELECT @rc
                """,Integer.class,data);
            if(code==null||code<0)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
            List<?> roots=em.createNativeQuery("""
                SELECT f.* FROM dbo.kkht_nhom_quy f WITH(UPDLOCK,HOLDLOCK)
                JOIN OPENJSON(?1) WITH(term bigint '$[0]',cohort bigint '$[1]',grp bigint '$[2]') k
                  ON f.hoc_ky_id=k.term AND f.khoa_hoc_id=k.cohort AND f.nhom_ctdt_id=k.grp
                ORDER BY k.term,k.cohort,k.grp
                """,NhomQuy.class).setParameter(1,data).getResultList();
            var byId=new HashMap<Long,PhienQuy>();
            var ids=roots.stream().map(NhomQuy.class::cast).map(NhomQuy::getPhienHienTaiId).filter(Objects::nonNull).toList();
            if(versions&&!ids.isEmpty())for(var row:em.createQuery("from PhienQuy where id in :ids",PhienQuy.class).setParameter("ids",ids).getResultList())byId.put(row.getId(),row);
            for(var item:roots){
                var root=(NhomQuy)item;var version=byId.get(root.getPhienHienTaiId());
                if(versions&&root.getPhienHienTaiId()!=null&&(version==null||!root.getId().equals(version.getNhomQuyId())))throw new HocBongFailure(404,"NOT_FOUND");
                result.put(new Key(root.getHocKyId(),root.getKhoaHocId(),root.getNhomCtdtId()),new Snapshot(root,version));
            }
        }
        return result;
    }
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
