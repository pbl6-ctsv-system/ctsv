package pbl6.ctsv.hocbong.kkht.snapshot.repository;

import jakarta.persistence.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.snapshot.entity.*;

/** JPA storage; JDBC is restricted to rowversion CAS on the already fenced round. */
public class SnapshotHocVuRepository {
    private final EntityManager em;private final JdbcTemplate jdbc;
    public SnapshotHocVuRepository(EntityManager em,JdbcTemplate jdbc){this.em=em;this.jdbc=jdbc;}
    public Optional<LanDongBoHocBong> receipt(long actor,UUID key){return em.createQuery("from LanDongBoHocBong where nguoiTaoId=:actor and requestId=:key",LanDongBoHocBong.class).setParameter("actor",actor).setParameter("key",key).getResultList().stream().findFirst();}
    public LanDongBoHocBong header(long round,long batch){
        var b=em.find(LanDongBoHocBong.class,batch);
        if(b==null||b.getDotXetId()!=round||!"READY".equals(b.getTrangThai())||!"HOC_VU".equals(b.getLoai()))throw new HocBongFailure(404,"NOT_FOUND");return b;
    }
    public Map<Long,HoSoKy> hoSo(long semester,List<Long> students){
        var result=new HashMap<Long,HoSoKy>();
        for(int start=0;start<students.size();start+=500){
            em.createQuery("from HoSoKy where hocKyId=:semester and sinhVienId in :ids",HoSoKy.class)
                .setParameter("semester",semester).setParameter("ids",students.subList(start,Math.min(start+500,students.size())))
                .setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList().forEach(h->result.put(h.getSinhVienId(),h));
        }return result;
    }
    public void persist(Object row){em.persist(row);}
    public void flush(){em.flush();}
    public void clear(){em.flush();em.clear();}
    public LanDongBoHocBong batch(long id){return em.find(LanDongBoHocBong.class,id);}
    public void touch(long round,byte[] version){
        em.flush();int changed=jdbc.update("UPDATE dbo.kkht_dot_xet SET bo_du_lieu_hien_tai_id=NULL,phien_ban_dau_vao=phien_ban_dau_vao WHERE id=? AND phien_ban_ky_thuat=?",round,version);
        if(changed!=1)throw new HocBongFailure(412,"VERSION_CONFLICT");em.clear();
    }
    public List<SnapshotSinhVien> sinhVien(long batch,Boolean notAssessed,int page,int size){
        return em.createQuery("from SnapshotSinhVien where lanDongBoId=:batch"+filter(notAssessed)+" order by sinhVienId",SnapshotSinhVien.class)
            .setParameter("batch",batch).setFirstResult(page*size).setMaxResults(size).getResultList();
    }
    public long countSinhVien(long batch,Boolean notAssessed){return em.createQuery("select count(s) from SnapshotSinhVien s where lanDongBoId=:batch"+filter(notAssessed),Long.class).setParameter("batch",batch).getSingleResult();}
    private static String filter(Boolean value){return value==null?"":value?" and diemTbHb is null":" and diemTbHb is not null";}
    public SnapshotSinhVien sinhVien(long batch,long student){return em.createQuery("from SnapshotSinhVien where lanDongBoId=:batch and sinhVienId=:sv",SnapshotSinhVien.class).setParameter("batch",batch).setParameter("sv",student).getResultList().stream().findFirst().orElseThrow(()->new HocBongFailure(404,"NOT_FOUND"));}
    public List<SnapshotHocPhan> hocPhan(long snapshot,int page,int size){return em.createQuery("from SnapshotHocPhan where snapshotId=:snapshot order by diemNguonId",SnapshotHocPhan.class).setParameter("snapshot",snapshot).setFirstResult(page*size).setMaxResults(size).getResultList();}
    public long countHocPhan(long snapshot){return em.createQuery("select count(h) from SnapshotHocPhan h where snapshotId=:snapshot",Long.class).setParameter("snapshot",snapshot).getSingleResult();}
}
