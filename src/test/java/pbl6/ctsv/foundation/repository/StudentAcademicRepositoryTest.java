package pbl6.ctsv.foundation.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.*;import java.util.*;import java.sql.*;import java.math.BigDecimal;
import org.junit.jupiter.api.*;import org.springframework.jdbc.core.*;import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.StudentAcademicSource.*;
import static org.assertj.core.api.Assertions.*;import static org.mockito.Mockito.*;import static org.mockito.ArgumentMatchers.*;

class StudentAcademicRepositoryTest {
 final JdbcTemplate jdbc=mock(JdbcTemplate.class);final ObjectMapper json=new ObjectMapper();final StudentAcademicRepository source=new StudentAcademicRepository(jdbc,json);
 final AtDate request=new AtDate(7,501,LocalDate.of(2026,12,25));String sql;Object[] arguments;
 @BeforeEach void tx()throws Exception{
  TransactionSynchronizationManager.setActualTransactionActive(true);
  when(jdbc.query(anyString(),org.mockito.ArgumentMatchers.<RowMapper<Scores>>any(),org.mockito.ArgumentMatchers.any(Object[].class))).thenAnswer(i->{
   sql=i.getArgument(0);arguments=(Object[])i.getRawArguments()[2];var r=mock(ResultSet.class);when(r.getLong("reference")).thenReturn(7L);when(r.getDate("referenceDate")).thenReturn(java.sql.Date.valueOf(request.date()));when(r.getObject("semester_id",Long.class)).thenReturn(12L);when(r.getString("semester_name")).thenReturn("Kỳ 1");when(r.getBigDecimal("average")).thenReturn(new BigDecimal("8.25"));when(r.getBigDecimal("conduct")).thenReturn(new BigDecimal("90"));when(r.getString("status")).thenReturn("AVAILABLE");return List.of(i.<RowMapper<Scores>>getArgument(1).mapRow(r,0));
  });
 }
 @AfterEach void clear(){TransactionSynchronizationManager.clear();}
 @Test void bindsSubmissionDateAndUsesStudyGpaNotScholarshipGpa()throws Exception{
  var rows=source.read(List.of(request));assertThat(rows.getFirst().average()).isEqualByComparingTo("8.25");
  assertThat(sql).contains("diem_tb_hoc_tap_he_10","diem_ren_luyen_nguon","BETWEEN ngay_bat_dau AND ngay_ket_thuc","k.total>1","h.total>1").doesNotContain("diem_tb_hoc_bong","INSERT","UPDATE");
  var body=json.readTree((String)arguments[0]);assertThat(body.get(0).path("studentId").asLong()).isEqualTo(501);assertThat(body.get(0).path("date").asText()).isEqualTo("2026-12-25");assertThat(arguments).hasSize(1);
 }
 @Test void sortsNullLastBeforeOffsetWithStableTieBreak(){
  source.pageByScore(List.of(request),Metric.CONDUCT,Direction.DESC,2,20);assertThat(sql).contains("CASE WHEN conduct IS NULL THEN 1 ELSE 0 END,conduct DESC,reference DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY");assertThat(arguments).endsWith(40,20);
 }
 @Test void requiresCallerTransactionAndValidUniqueKeys(){
  assertThatThrownBy(()->source.read(List.of(request,request))).isInstanceOf(IllegalArgumentException.class);verifyNoInteractions(jdbc);
  TransactionSynchronizationManager.setActualTransactionActive(false);assertThatThrownBy(()->source.read(List.of(request))).isInstanceOf(IllegalStateException.class);
 }
 @Test void emptyAuthorizedScopeDoesNotQuery(){assertThat(source.read(List.of())).isEmpty();verifyNoInteractions(jdbc);}
}
