package pbl6.ctsv.hocbong.kkht.phamvi.repository;

import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.phamvi.entity.NhomPhamVi;
import pbl6.ctsv.hocbong.kkht.phamvi.entity.PhienPhamViDotXet;
import java.util.*;
import jakarta.persistence.EntityManager;
public class PhamViRepository {
    private final EntityManager em;
    public PhamViRepository(EntityManager em){this.em=em;}
    public PhienPhamViDotXet phamVi(long id) { return required(PhienPhamViDotXet.class,id); }
    public List<NhomPhamVi> cacNhomPhamVi(long id) {
        // V92 configured rows had NULL in both retired major/program columns.
        // Preserve their effective read order: it participates in JSON, ETag and run-context hashes.
        return em.createQuery("from NhomPhamVi where phamViId=:id order by cohortId,nationalMajorId,case when nationalMajorId is null then groupId else 0 end",NhomPhamVi.class)
            .setParameter("id",id).getResultList();
    }
    public void persist(Object entity) { em.persist(entity); em.flush(); }
    private <T> T required(Class<T> type,long id) {
        T value=em.find(type,id);
        if(value==null) throw new HocBongFailure(404,"NOT_FOUND");
        return value;
    }
}
