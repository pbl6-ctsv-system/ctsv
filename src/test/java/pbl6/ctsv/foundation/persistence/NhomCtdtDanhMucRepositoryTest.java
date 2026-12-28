package pbl6.ctsv.foundation.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.repository.NhomCtdtDanhMucRepository;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Query/mapping unit tests with JDBC doubles; no SQL Server connection. */
class NhomCtdtDanhMucRepositoryTest {
 final JdbcTemplate jdbc=mock(JdbcTemplate.class);
 final NhomCtdtDanhMucRepository repository=new NhomCtdtDanhMucRepository(jdbc,new ObjectMapper());
 String facultyName="Khoa chưa có ngành";

 @AfterEach void clearTransaction(){TransactionSynchronizationManager.setActualTransactionActive(false);}

 @SuppressWarnings("unchecked")
 void catalogue() {
  when(jdbc.query(anyString(),any(RowMapper.class),any(Object[].class))).thenAnswer(call->{
   assertThat((Object[])call.getRawArguments()[2]).isEmpty();
   String sql=call.getArgument(0);
   if(!sql.contains("FROM dbo.don_vi "))return List.of();
   assertThat(sql).contains("dang_hien_dien_nguon=1","WITH(HOLDLOCK)")
     .doesNotContain("JOIN","loai_don_vi","don_vi_cha_id","nganh_quoc_gia");
   var row=mock(ResultSet.class);when(row.getLong(1)).thenReturn(9L);
   when(row.getString(2)).thenReturn("F9");when(row.getString(3)).thenReturn(facultyName);
   RowMapper<?> mapper=call.getArgument(1);return List.of(mapper.mapRow(row,0));
  });
  TransactionSynchronizationManager.setActualTransactionActive(true);
 }

 @Test void facultiesRemainAvailableWithoutAnyMajorCohortOrProgramme(){
  catalogue();var data=repository.doc();
  assertThat(data.cohorts()).isEmpty();assertThat(data.majors()).isEmpty();assertThat(data.programmes()).isEmpty();
  assertThat(data.faculties()).singleElement().satisfies(f->{
   assertThat(f.id()).isEqualTo(9L);assertThat(f.code()).isEqualTo("F9");assertThat(f.name()).isEqualTo(facultyName);
  });
 }

 @Test void revisionIncludesIndependentFacultyMetadata(){
  catalogue();String before=repository.doc().revision();
  assertThat(repository.doc().revision()).isEqualTo(before);
  facultyName="Khoa đổi tên";assertThat(repository.doc().revision()).isNotEqualTo(before);
 }

 @Test void requiresCallerTransactionBeforeAnyQuery(){
  assertThatThrownBy(repository::doc).isInstanceOf(IllegalStateException.class);
  verifyNoInteractions(jdbc);
 }
}
