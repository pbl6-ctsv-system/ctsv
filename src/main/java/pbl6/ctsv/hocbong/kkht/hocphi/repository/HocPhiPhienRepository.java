package pbl6.ctsv.hocbong.kkht.hocphi.repository;

import jakarta.persistence.EntityManager;
import java.util.*;
import pbl6.ctsv.hocbong.kkht.hocphi.entity.HocPhiSinhVienKy;

/** Current selection is explicit at preparation; historical readers use only exact foreign keys. */
public class HocPhiPhienRepository {
    private final EntityManager em;
    public HocPhiPhienRepository(EntityManager em){this.em=em;}
    public List<HocPhiSinhVienKy> hienTai(long semester,List<Long> students){
        var result=new ArrayList<HocPhiSinhVienKy>();
        for(int from=0;from<students.size();from+=500)result.addAll(em.createQuery("""
            from HocPhiSinhVienKy f where f.hocKyId=:semester and f.sinhVienId in :ids and
            exists(select b.id from LanDongBoHocBong b where b.id=f.lanDongBoId and b.trangThai='READY' and b.loai in ('DAU_VAO_DOT','HOC_PHI_HE_THONG','HOC_PHI_EXCEL')) and
            f.phien=(select max(p.phien) from HocPhiSinhVienKy p where p.hocKyId=f.hocKyId and p.sinhVienId=f.sinhVienId and
                exists(select b.id from LanDongBoHocBong b where b.id=p.lanDongBoId and b.trangThai='READY' and b.loai in ('DAU_VAO_DOT','HOC_PHI_HE_THONG','HOC_PHI_EXCEL')))
            order by f.sinhVienId
            """,HocPhiSinhVienKy.class).setParameter("semester",semester).setParameter("ids",students.subList(from,Math.min(from+500,students.size()))).getResultList());
        return result;
    }
    public void persist(HocPhiSinhVienKy fee){em.persist(fee);}
}
