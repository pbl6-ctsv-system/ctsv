package pbl6.ctsv.hocbong.kkht.hoidong;

import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.hocbong.kkht.hoidong.entity.PhienKetQuaHoiDong;
import pbl6.ctsv.hocbong.kkht.hoidong.repository.HoiDongRepository;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class CouncilPageQueryTest {
 private final Capture jdbc=new Capture();
 private final HoiDongRepository repo=new HoiDongRepository(null,jdbc,ids->Map.of(9L,"K23"));
 private final PhienKetQuaHoiDong header=mock(PhienKetQuaHoiDong.class);

 @BeforeEach void start(){
  when(header.getId()).thenReturn(17L);
  when(header.getLanXetId()).thenReturn(23L);
  when(header.getGeneration()).thenReturn(3L);
  when(header.getResultHash()).thenReturn("validated");
  when(header.getSoSinhVien()).thenReturn(21);
  TransactionSynchronizationManager.setActualTransactionActive(true);
 }
 @AfterEach void finish(){TransactionSynchronizationManager.setActualTransactionActive(false);}

 @Test void publishedPositionsAvoidJsonExpansion(){
  jdbc.stored=true;
  repo.trang(header,new int[]{0,20},"CAP",5L,null);
  assertThat(jdbc.sql).contains("k.thu_hang display_order","ORDER BY k.khoa_hoc_id,k.nhom_ctdt_id,k.thu_hang OFFSET")
    .doesNotContain("OPENJSON");
 }
 @Test void legacyPageKeepsOriginalRank(){
  var page=repo.trang(header,new int[]{0,20},"CAP",5L,"test");
  assertThat(jdbc.sql).contains("OPENJSON(lx.ket_qua_cong_bo_json,'$.groups')",
    "OPENJSON(grp.value,'$.eligibleResultIds')","CONVERT(int,seq.[key])+1 display_order",
    "ORDER BY CONVERT(int,grp.[key]),CONVERT(int,seq.[key])","COUNT_BIG(*) OVER()",
    "k.generation=lx.published_generation","lx.published_generation=lx.generation");
  assertThat(jdbc.args).containsExactly(17L,23L,3L,"validated","CAP",5L,"test",0,20);
  assertThat(jdbc.countQueries).isZero();
  assertThat(page.totalElements()).isOne();
  assertThat(page.items()).singleElement().satisfies(row->{
   assertThat(row.autoResult().displayOrder()).isEqualTo(12);
   assertThat(row.autoResult().className()).isEqualTo("K23");
   assertThat(row.autoResult().automaticAmount()).isNull();
  });
 }

 @Test void emptyPageKeepsTotalOnlyCountingAgainPastFirstPage(){
  jdbc.empty=true;
  assertThat(repo.trang(header,new int[]{0,20},"CAP",null,null).totalElements()).isZero();
  assertThat(jdbc.countQueries).isZero();
  var page=repo.trang(header,new int[]{2,20},"CAP",5L,null);
  assertThat(page.items()).isEmpty();
  assertThat(page.totalElements()).isEqualTo(21);
  assertThat(jdbc.countQueries).isOne();
  assertThat(jdbc.countArgs).containsExactly(17L,23L,3L,"validated","CAP",5L);
 }
 @Test void incompleteUnfilteredRevisionCannotLookLikeAnEmptyOrPartialList(){
  assertThatThrownBy(()->repo.trang(header,new int[]{0,20},null,null,null)).hasMessageContaining("RESULT_INTEGRITY_FAILED");
 }

 private static class Capture extends JdbcTemplate {
  String sql; Object[] args,countArgs; int countQueries; boolean empty,stored;
  @Override public <T> T queryForObject(String query,Class<T> type,Object...params){
   if(type==Boolean.class)return type.cast(stored);
   countQueries++;countArgs=params;return type.cast(21L);
  }
  @Override public <T> List<T> query(String query,RowMapper<T> mapper,Object...params){
   sql=query;args=params;
   if(empty)return List.of();
   try{
    var row=mock(ResultSet.class);
    when(row.getLong(2)).thenReturn(9L);
    when(row.getLong("row_count")).thenReturn(1L);
    when(row.getInt("display_order")).thenReturn(12);
    return List.of(mapper.mapRow(row,0));
   }catch(SQLException e){throw new AssertionError(e);}
  }
 }
}
