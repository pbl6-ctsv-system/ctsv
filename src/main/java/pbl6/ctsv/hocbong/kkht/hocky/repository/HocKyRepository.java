package pbl6.ctsv.hocbong.kkht.hocky.repository;

import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.hocky.entity.AnhXaHocKyNguon;
import pbl6.ctsv.hocbong.kkht.hocky.entity.HocKyHocBong;
import pbl6.ctsv.hocbong.kkht.hocky.validation.MaHocKyValidator;
import java.util.*;
import jakarta.persistence.EntityManager;

/** Scholarship periods/source mappings only; caller owns transaction. */
public class HocKyRepository {
    private final EntityManager em;
    public HocKyRepository(EntityManager em){this.em=em;}
    public Map<Long,HocKyHocBong> cacHocKyTheoNguon(java.util.Collection<Long> ids) {
        if(ids.isEmpty()) return Map.of();
        var result=new HashMap<Long,HocKyHocBong>();
        var sourceIds=ids.stream().map(Object::toString).toList();
        em.createQuery("""
            select m.sourceSemesterCode,s from AnhXaHocKyNguon m,HocKyHocBong s
            where m.hocKyId=s.id and m.sourceSystem='CTSV' and m.sourceKind='ctsv_hoc_ky_id'
            and m.sourceRoundCode is null and m.sourceSemesterCode in :ids
            """,Object[].class).setParameter("ids",sourceIds).getResultList()
            .forEach(row->result.put(Long.parseLong((String)row[0]),(HocKyHocBong)row[1]));
        return result;
    }
    public Map<String,HocKyHocBong> cacHocKyTheoNienKy(java.util.Collection<MaHocKyValidator.Period> periods) {
        if(periods.isEmpty()) return Map.of();
        var years=periods.stream().map(MaHocKyValidator.Period::academicYear).distinct().toList();
        var orders=periods.stream().map(MaHocKyValidator.Period::semesterOrder).distinct().toList();
        var result=new HashMap<String,HocKyHocBong>();
        em.createQuery("from HocKyHocBong where academicYear in :years and semesterOrder in :orders",HocKyHocBong.class)
            .setParameter("years",years).setParameter("orders",orders).getResultList()
            .forEach(row->result.put(khoaNienKy(row.getAcademicYear(),row.getSemesterOrder()),row));
        return result;
    }
    public static String khoaNienKy(String year,int order) { return year+":"+order; }
    public Optional<HocKyHocBong> hocKyTheoNienKy(String year,int order) {
        return em.createQuery("from HocKyHocBong where academicYear=:year and semesterOrder=:number",HocKyHocBong.class)
            .setParameter("year",year).setParameter("number",order).getResultList().stream().findFirst();
    }
    public Optional<AnhXaHocKyNguon> anhXaTheoNguon(long sourceId) {
        return em.createQuery("""
            from AnhXaHocKyNguon where sourceSystem='CTSV' and sourceKind='ctsv_hoc_ky_id'
            and sourceSemesterCode=:id and sourceRoundCode is null
            """,AnhXaHocKyNguon.class).setParameter("id",Long.toString(sourceId)).getResultList().stream().findFirst();
    }
    public HocKyHocBong hocKy(long id) { return required(HocKyHocBong.class,id); }
    public AnhXaHocKyNguon anhXa(long id) { return required(AnhXaHocKyNguon.class,id); }
    /** Read all aliases for reconciliation; never choose an arbitrary first or latest match. */
    public java.util.List<AnhXaHocKyNguon> cacAnhXa(long hocKyHocBongId) {
        return em.createQuery("from AnhXaHocKyNguon where hocKyId=:id order by id", AnhXaHocKyNguon.class)
                .setParameter("id", hocKyHocBongId).getResultList();
    }
    private <T> T required(Class<T> type,long id) {
        T value=em.find(type,id);
        if(value==null) throw new HocBongFailure(404,"NOT_FOUND");
        return value;
    }
    public void persist(Object entity) { em.persist(entity); em.flush(); }
}
