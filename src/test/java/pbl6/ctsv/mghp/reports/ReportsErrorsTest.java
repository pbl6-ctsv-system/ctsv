package pbl6.ctsv.mghp.reports;

import java.sql.SQLException;
import org.junit.jupiter.api.Test;
import org.springframework.http.ProblemDetail;
import org.springframework.mock.web.MockHttpServletRequest;
import pbl6.ctsv.mghp.HandlerException.ReportsErrors;
import static org.assertj.core.api.Assertions.*;


class ReportsErrorsTest {
 @Test void sqlProgrammingErrorIsInternalAndNeverPretendsToBeTemporaryOutage(){
  var e=new org.springframework.jdbc.BadSqlGrammarException("read","SELECT private_column",new SQLException("private detail","S0002",208));
  var r=new ReportsErrors().error(e,new MockHttpServletRequest("GET","/api/ctsv/mghp/bao-cao/tong-quan"));
  assertThat(r.getStatusCode().value()).isEqualTo(500);assertThat(((ProblemDetail)r.getBody()).getProperties()).containsEntry("code","INTERNAL_ERROR");assertThat(r.getBody().toString()).doesNotContain("private_column","private detail");
 }
 @Test void realConnectionFailureIsRetryableDependencyFailure(){
  var e=new org.springframework.dao.DataAccessResourceFailureException("private database",new SQLException("connection lost","08001",0));
  var r=new ReportsErrors().error(e,new MockHttpServletRequest("GET","/api/ctsv/mghp/bao-cao/tong-quan"));
  assertThat(r.getStatusCode().value()).isEqualTo(503);assertThat(((ProblemDetail)r.getBody()).getProperties()).containsEntry("code","DEPENDENCY_UNAVAILABLE");
 }
}
