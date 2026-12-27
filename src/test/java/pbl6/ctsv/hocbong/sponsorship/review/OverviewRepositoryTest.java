package pbl6.ctsv.hocbong.sponsorship.review;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
/** SQL construction/callback contract only; this never opens a database connection. */
class OverviewRepositoryTest {
 @BeforeEach void start(){TransactionSynchronizationManager.setActualTransactionActive(true);}
 @AfterEach void end(){TransactionSynchronizationManager.setActualTransactionActive(false);}
 @Test void overviewCountsAllRowsAndScholarshipsUsingTheExistingStageClassifier(){
  var jdbc=new CallbackJdbc();var repo=new ReviewRepository(mock(EntityManager.class),jdbc,new ObjectMapper());
  var r=repo.overview(null,null);assertEquals(6L,r.stageCounts().get("ALL"));assertEquals(5L,r.stageCounts().get("CHUA_SO_DUYET"));assertEquals(1L,r.stageCounts().get("CAN_BO_SUNG"));assertEquals(2,r.scholarships().size());assertEquals(3L,r.scholarships().getFirst().stageCounts().get("ALL"));assertEquals(0,jdbc.args.length);assertTrue(jdbc.sql.contains("GROUP BY notice_id,stage"));assertTrue(jdbc.sql.contains("MAX(x.lan_nop)"));assertFalse(jdbc.sql.contains("OFFSET"));
 }
 @Test void yearAndScholarshipAreOptionalBoundParameters(){
  for(String year:new String[]{null,"2026-2027"})for(Long notice:new Long[]{null,1L}){
   var jdbc=new CallbackJdbc();var r=new ReviewRepository(mock(EntityManager.class),jdbc,new ObjectMapper()).overview(notice,year);
   var expected=new ArrayList<Object>();if(notice!=null)expected.add(notice);if(year!=null)expected.add(year);
   assertArrayEquals(expected.toArray(),jdbc.args);assertEquals(year,r.academicYear());assertEquals(notice==null?null:notice.toString(),r.noticeId());
   assertEquals(year!=null,jdbc.sql.contains("n.nam_hoc=?"));assertEquals(notice!=null,jdbc.sql.contains("a.thong_bao_tt_id=?"));
  }
 }
 static class CallbackJdbc extends JdbcTemplate {
  String sql;Object[] args;
  @Override public void query(String sql,RowCallbackHandler handler,Object...args){this.sql=sql;this.args=args;try{for(Object[] values:List.of(new Object[]{"1","CHUA_SO_DUYET",2L},new Object[]{"1","CAN_BO_SUNG",1L},new Object[]{"2","CHUA_SO_DUYET",3L})){var row=mock(ResultSet.class);when(row.getString(1)).thenReturn((String)values[0]);when(row.getString(2)).thenReturn((String)values[1]);when(row.getLong(3)).thenReturn((Long)values[2]);handler.processRow(row);}}catch(SQLException e){throw new AssertionError(e);}}
 }
}
