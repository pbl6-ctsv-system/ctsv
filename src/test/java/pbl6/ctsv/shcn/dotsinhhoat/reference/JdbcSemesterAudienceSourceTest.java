package pbl6.ctsv.shcn.dotsinhhoat.reference;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.mockito.ArgumentCaptor;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
import pbl6.ctsv.shcn.dotsinhhoat.exception.DotFailure;
class JdbcSemesterAudienceSourceTest {
 @Test void bothGroupsComeFromTheSameSemesterEligibilityBeforeTeacherCoverage(){
  var jdbc=mock(JdbcTemplate.class);
  new JdbcSemesterAudienceSource(jdbc).load(4,7);
  var queries=ArgumentCaptor.forClass(String.class);
  verify(jdbc).query(queries.capture(),any(RowMapper.class),eq(4L),eq(7L));
  String sql=queries.getValue();
  for(var key:List.of("h.he_thong_nguon_id=?","h.id=?","COUNT_BIG(*)=1","MAX(a.hp_dang_ky)>0",
          "s.khoa_hoc_hien_tai_id","N'HT1'","N'199'","dbo.phan_lop_ren_luyen","p.hoc_ky_id=h.id",
          "g.lop_ghep_nguon=N'1'","e.cohort_id","e.class_code","e.faculty_code","r.receiving_count=1","COUNT(DISTINCT p.lop_ren_luyen_id)","r.hoc_ky_id=a.hoc_ky_id"))
   assertTrue(sql.contains(key),key);
  for(var old:List.of("phan_cong_co_van_lop","thoi_hoc_nguon","ngung_hoc_nguon","dung_hoc_nguon","kl_dang_ky"))
   assertFalse(sql.contains(old),old);
 }
 @Test void labelsDoNotJoinTheEntireRosterAgain(){
  var jdbc=mock(JdbcTemplate.class);
  new JdbcSemesterAudienceSource(jdbc).load(4,7);
  var query=ArgumentCaptor.forClass(String.class);
  verify(jdbc).query(query.capture(),any(RowMapper.class),eq(4L),eq(7L));
  String labels=query.getValue().substring(query.getValue().indexOf("FROM eligible e"));
  assertFalse(labels.contains("JOIN dbo.sinh_vien"));
  assertFalse(labels.contains("JOIN dbo.lop_sinh_hoat"));
  assertTrue(labels.contains("k.id=e.cohort_id"));
 }
 @Test void unresolvedPeriodIsNotReportedAsAnEmptyValidSemester(){var jdbc=mock(JdbcTemplate.class);when(jdbc.queryForObject(anyString(),eq(Boolean.class),eq(4L),eq(7L))).thenReturn(true);var e=assertThrows(DotFailure.class,()->new JdbcSemesterAudienceSource(jdbc).load(4,7));assertEquals("SOURCE_MAPPING_INCOMPLETE",e.code());verify(jdbc).queryForObject(anyString(),eq(Boolean.class),eq(4L),eq(7L));verifyNoMoreInteractions(jdbc);}
}
