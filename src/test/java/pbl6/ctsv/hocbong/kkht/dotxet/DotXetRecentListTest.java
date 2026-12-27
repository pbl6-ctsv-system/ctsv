package pbl6.ctsv.hocbong.kkht.dotxet;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.hocbong.kkht.dotxet.entity.DotXet;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.dotxet.service.DotXetNhomService;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Application and JPA query boundary only; no database connection. */
class DotXetRecentListTest {
    @Test void globalListKeepsRepositoryOrderAndEachRowsOwnSemester() {
        var repo=mock(DotXetRepository.class);var semesters=mock(HocKyHeThongService.class);
        var newest=row(9007199254740993L,22,1);var older=row(20,21,3);
        var paging=new int[]{1,10};when(repo.danhSachHocKy(null,paging)).thenReturn(new DotXetRepository.TrangHocKy(List.of(newest,older),12));
        var service=new DotXetNhomService(repo,null,null,semesters,null,null,List.of(),null,null,Clock.systemUTC());
        var result=service.danhSach(null,paging);
        assertEquals(List.of("9007199254740993","20"),result.items().stream().map(x->x.id()).toList());
        assertEquals(List.of("22","21"),result.items().stream().map(x->x.semesterId()).toList());
        assertEquals(12,result.totalElements());assertEquals(1,result.page());assertEquals(10,result.size());
        verifyNoInteractions(semesters);verify(repo).danhSachHocKy(null,paging);
    }
    @Test void selectedSemesterIsValidatedBeforeRepositoryRead() {
        var repo=mock(DotXetRepository.class);var semesters=mock(HocKyHeThongService.class);var paging=new int[]{0,10};
        when(repo.danhSachHocKy(21L,paging)).thenReturn(new DotXetRepository.TrangHocKy(List.of(),0));
        var service=new DotXetNhomService(repo,null,null,semesters,null,null,List.of(),null,null,Clock.systemUTC());
        assertTrue(service.danhSach(21L,paging).items().isEmpty());
        var order=inOrder(semesters,repo);order.verify(semesters).doc(21);order.verify(repo).danhSachHocKy(21L,paging);
    }
    @Test void globalAndFilteredQueriesOrderBeforePagingAndCountTheSameScope() {
        for(Long semester:new Long[]{null,21L}) {
            var em=mock(EntityManager.class);var rows=query(DotXet.class);var count=query(Long.class);
            when(em.createQuery(anyString(),eq(DotXet.class))).thenReturn(rows);
            when(em.createQuery(anyString(),eq(Long.class))).thenReturn(count);
            when(rows.getResultList()).thenReturn(List.of());when(count.getSingleResult()).thenReturn(23L);
            var result=new DotXetRepository(em,mock(JdbcTemplate.class)).danhSachHocKy(semester,new int[]{2,10});
            assertEquals(23,result.totalElements());
            String scope="from DotXet r where r.hocKyFoundationId is not null"+(semester==null?"":" and r.hocKyFoundationId=:period");
            verify(em).createQuery(scope+" order by r.id desc",DotXet.class);verify(em).createQuery("select count(r) "+scope,Long.class);
            verify(rows).setFirstResult(20);verify(rows).setMaxResults(10);
            if(semester!=null){verify(rows).setParameter("period",semester);verify(count).setParameter("period",semester);}
            else {verify(rows,never()).setParameter(anyString(),any());verify(count,never()).setParameter(anyString(),any());}
        }
    }
    @SuppressWarnings("unchecked") private static <T> TypedQuery<T> query(Class<T> type){return mock(TypedQuery.class,RETURNS_SELF);}
    private static DotXet row(long id,long semester,int number){var r=mock(DotXet.class);when(r.getId()).thenReturn(id);when(r.getHocKyFoundationId()).thenReturn(semester);when(r.getNumber()).thenReturn(number);when(r.getName()).thenReturn("Đợt "+number);when(r.getStatus()).thenReturn("draft");return r;}
}
