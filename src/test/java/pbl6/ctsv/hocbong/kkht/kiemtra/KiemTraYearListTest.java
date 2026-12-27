package pbl6.ctsv.hocbong.kkht.kiemtra;
import jakarta.persistence.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService;
import pbl6.ctsv.hocbong.kkht.hocky.dto.HocKyHeThongDtos;
import pbl6.ctsv.hocbong.kkht.kiemtra.entity.KiemTraKetQua;
import pbl6.ctsv.hocbong.kkht.kiemtra.repository.KiemTraRepository;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class KiemTraYearListTest {
 @BeforeEach void start(){TransactionSynchronizationManager.setActualTransactionActive(true);}
 @AfterEach void end(){TransactionSynchronizationManager.setActualTransactionActive(false);}
 @Test void yearAndStateFilterShareSelectionBeforePagingAndKeepNewestAcrossAllStates(){
  var em=mock(EntityManager.class);var ids=query(Long.class);var count=query(Long.class);var rows=query(Object[].class);var semesters=mock(HocKyHeThongService.class);
  when(em.createQuery(startsWith("select distinct"),eq(Long.class))).thenReturn(ids);when(ids.getResultList()).thenReturn(List.of(21L,22L));
  when(em.createQuery(startsWith("select count"),eq(Long.class))).thenReturn(count);when(count.getSingleResult()).thenReturn(21L);
  when(em.createQuery(startsWith("select v,"),eq(Object[].class))).thenReturn(rows);
  when(rows.getResultList()).thenReturn(Collections.singletonList(new Object[]{mock(KiemTraKetQua.class),8L,"Tên đợt không chứa năm",1,2,21L}));
  for(long id:List.of(21L,22L)){var dto=mock(HocKyHeThongDtos.HocKy.class);when(dto.academicYear()).thenReturn(id==21?"2025-2026":"2024-2025");when(semesters.doc(id)).thenReturn(dto);}
  var result=new KiemTraRepository(em,mock(JdbcTemplate.class),semesters).danhSachMoiNhat(new int[]{1,20},"submitted","2025-2026");
  assertEquals(21,result.totalElements());assertEquals("2025-2026",result.items().getFirst().nhan().academicYear());
  var capture=org.mockito.ArgumentCaptor.forClass(String.class);verify(em).createQuery(capture.capture(),eq(Object[].class));
  String sql=capture.getValue();assertTrue(sql.indexOf("not exists")<sql.indexOf("v.trangThai=:state"));assertTrue(sql.endsWith("order by v.id desc"));
  verify(rows).setParameter("semesters",List.of(21L));verify(count).setParameter("semesters",List.of(21L));verify(rows).setParameter("state","submitted");verify(count).setParameter("state","submitted");verify(rows).setFirstResult(20);verify(rows).setMaxResults(20);verify(semesters,times(1)).doc(21L);
 }
 @Test void yearWithoutMatchingSemestersReturnsEmptySelectionInsteadOfAllYears(){
  var em=mock(EntityManager.class);var ids=query(Long.class);var count=query(Long.class);var rows=query(Object[].class);
  when(em.createQuery(startsWith("select distinct"),eq(Long.class))).thenReturn(ids);when(ids.getResultList()).thenReturn(List.of());
  when(em.createQuery(startsWith("select count"),eq(Long.class))).thenReturn(count);when(count.getSingleResult()).thenReturn(0L);
  when(em.createQuery(startsWith("select v,"),eq(Object[].class))).thenReturn(rows);when(rows.getResultList()).thenReturn(List.of());
  var result=new KiemTraRepository(em,mock(JdbcTemplate.class),mock(HocKyHeThongService.class)).danhSachMoiNhat(new int[]{0,20},null,"2025-2026");
  assertEquals(0,result.totalElements());assertTrue(result.items().isEmpty());verify(em).createQuery(contains(" and 1=0 order by"),eq(Object[].class));verify(em).createQuery(contains(" and 1=0"),eq(Long.class));
 }
 @SuppressWarnings("unchecked") private static <T>TypedQuery<T> query(Class<T> type){return mock(TypedQuery.class,RETURNS_SELF);}
}
