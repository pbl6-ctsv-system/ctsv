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
        return em.createQuery("from NhomPhamVi where phamViId=:id order by cohortId,majorId,nationalMajorId,programId",NhomPhamVi.class)
            .setParameter("id",id).getResultList();
    }
    public void persist(Object entity) { em.persist(entity); em.flush(); }
    private <T> T required(Class<T> type,long id) {
        T value=em.find(type,id);
        if(value==null) throw new HocBongFailure(404,"NOT_FOUND");
        return value;
    }
}
