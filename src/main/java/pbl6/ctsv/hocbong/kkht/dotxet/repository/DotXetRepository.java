package pbl6.ctsv.hocbong.kkht.dotxet.repository;

import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.dotxet.entity.DotXet;
import pbl6.ctsv.hocbong.kkht.hocky.entity.AnhXaHocKyNguon;
import pbl6.ctsv.hocbong.kkht.hocky.entity.HocKyHocBong;

import jakarta.persistence.EntityManager;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.Optional;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** JPA for HB persistence; SQL is limited to transaction fencing and rowversion CAS. */
public class DotXetRepository {
    private final EntityManager em;
    private final JdbcTemplate jdbc;

    public DotXetRepository(EntityManager em,JdbcTemplate jdbc) { this.em=em; this.jdbc=jdbc; }

    public void khoaGhi() {
        Integer result=jdbc.queryForObject("""
            DECLARE @result int,@unused bigint;
            IF @@TRANCOUNT=0 SELECT TOP(0) @unused=id FROM dbo.kkht_dot_xet;
            EXEC @result=sys.sp_getapplock @Resource=N'ctsv.hocbong.kkht.rounds',
                @LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;
            SELECT @result
            """,Integer.class);
        if(result==null || result<0) throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
    }

    public DotXet dotXet(long id) { return required(DotXet.class,id); }

    private <T> T required(Class<T> type,long id) {
        T value=em.find(type,id);
        if(value==null) throw new HocBongFailure(404,"NOT_FOUND");
        return value;
    }

    public byte[] khoaDotXet(long id) {
        em.flush();
        List<byte[]> rows=jdbc.query("SELECT phien_ban_ky_thuat FROM dbo.kkht_dot_xet WITH(UPDLOCK,HOLDLOCK) WHERE id=?",
            (row,index)->row.getBytes(1),id);
        if(rows.isEmpty()) throw new HocBongFailure(404,"NOT_FOUND");
        em.clear();
        return rows.getFirst();
    }
    public void persist(Object entity) { em.persist(entity); em.flush(); }

    public Optional<DotXet> timLenhTao(long actor,UUID request) {
        return em.createQuery("from DotXet where createdBy=:actor and maLenhTao=:request",DotXet.class)
            .setParameter("actor",actor).setParameter("request",request).getResultList().stream().findFirst();
    }
    public List<DotXet> cacDotTrongKy(long period) {
        // serializeWrites fences concurrent HB mutations; callers keep it through commit.
        return em.createQuery("from DotXet where hocKyId=:period order by number desc,id desc",DotXet.class)
            .setParameter("period",period).getResultList();
    }
    public List<DotXet> cacDotTrongKyFoundation(long period){
        return em.createQuery("""
            from DotXet r where r.hocKyFoundationId=:id or exists(
              select m.id from AnhXaHocKyNguon m where m.hocKyId=r.hocKyId
               and m.sourceSystem='CTSV' and m.sourceKind='ctsv_hoc_ky_id'
               and m.sourceSemesterCode=:code and m.sourceRoundCode is null)
            order by r.number desc,r.id desc
            """,DotXet.class).setParameter("id",period).setParameter("code",Long.toString(period)).getResultList();
    }
    public List<DotXet> cacDotHocKy(long period){return em.createQuery("from DotXet where hocKyFoundationId=:period order by number desc,id desc",DotXet.class).setParameter("period",period).getResultList();}
    /** Creation sequence is the persisted ID; order globally before applying the page window. */
    public TrangHocKy danhSachHocKy(Long period,int[] page) {
        String from="from DotXet r where r.hocKyFoundationId is not null"+(period==null?"":" and r.hocKyFoundationId=:period");
        var count=em.createQuery("select count(r) "+from,Long.class);
        var query=em.createQuery(from+" order by r.id desc",DotXet.class);
        if(period!=null){count.setParameter("period",period);query.setParameter("period",period);}
        var items=query.setFirstResult(Math.multiplyExact(page[0],page[1])).setMaxResults(page[1]).getResultList();
        return new TrangHocKy(items,count.getSingleResult());
    }
    public record TrangHocKy(List<DotXet> items,long totalElements){public TrangHocKy{items=List.copyOf(items);}}
    public boolean coDotFoundation(long period){return em.createQuery("select count(r) from DotXet r where r.hocKyFoundationId=:id",Long.class).setParameter("id",period).getSingleResult()>0;}
    public void lockPeriod(long period) {
        em.flush();
        var ids=jdbc.queryForList("SELECT id FROM dbo.hb_hoc_ky WITH(UPDLOCK,HOLDLOCK) WHERE id=?",Long.class,period);
        if(ids.isEmpty()) throw new HocBongFailure(404,"NOT_FOUND");
    }

    public void changeInputs(long id,byte[] version,long phamVi,long quyTac,boolean graduation,String type,int revision){
        em.flush();int changed=jdbc.update("""
            UPDATE dbo.kkht_dot_xet SET bo_du_lieu_hien_tai_id=NULL,pham_vi_hien_tai_id=?,quy_tac_id=?,ap_dung_dieu_kien_tot_nghiep=?,loc_loai_ctdt=?,phien_ban_dau_vao=?
            WHERE id=? AND phien_ban_ky_thuat=?
            """,phamVi,quyTac,graduation,type,revision,id,version);
        if(changed!=1)throw new HocBongFailure(412,"VERSION_CONFLICT");em.clear();
    }
    public KetQuaDanhSach list(Long hocKy,int[] page) {
        String from="from DotXet r, HocKyHocBong s, AnhXaHocKyNguon m where r.hocKyId=s.id and r.sourceMappingId=m.id";
        Map<String,Object> parameters=new HashMap<>();
        if(hocKy!=null) { from+=" and r.hocKyId=:hocKy"; parameters.put("hocKy",hocKy); }
        var count=em.createQuery("select count(r) "+from,Long.class);
        var query=em.createQuery("select r,s,m "+from+" order by s.academicYear desc,s.semesterOrder desc,r.number,r.id",Object[].class);
        parameters.forEach((key,value)-> { count.setParameter(key,value); query.setParameter(key,value); });
        List<DongDotXet> items=query.setFirstResult(page[0]*page[1]).setMaxResults(page[1]).getResultList().stream()
            .map(row->new DongDotXet((DotXet)row[0],(HocKyHocBong)row[1],(AnhXaHocKyNguon)row[2])).toList();
        return new KetQuaDanhSach(items,page[0],page[1],count.getSingleResult());
    }
    public boolean semesterUsed(long sourceId) {
        if(coDotFoundation(sourceId))return true;
        return em.createQuery("""
            select count(m) from AnhXaHocKyNguon m where m.sourceSystem='CTSV'
            and m.sourceKind='ctsv_hoc_ky_id' and m.sourceSemesterCode=:id and m.sourceRoundCode is null
            and exists (select r.id from DotXet r where r.sourceMappingId=m.id)
            """,Long.class).setParameter("id",Long.toString(sourceId)).getSingleResult()>0;
    }
    public record DongDotXet(DotXet dotXet,HocKyHocBong hocKy,AnhXaHocKyNguon anhXa){}
    public record KetQuaDanhSach(List<DongDotXet> items,int page,int size,long totalElements){public KetQuaDanhSach{items=List.copyOf(items);}}
}
