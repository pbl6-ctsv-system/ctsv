package pbl6.ctsv.foundation.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.foundation.repository.ScholarshipScopeRepository;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Legacy internal-major catalogue is retired after owner cleanup. Active hash/presence/
 * start/nullable/empty behaviour remains in ScholarshipScopeV2SourceTest and ScholarshipProgrammeSourceTest. */
class ScholarshipScopeSourceTest {
 @ParameterizedTest @ValueSource(longs={-1,0,21})
 void retiredCatalogueFailsBeforeAnySemesterOrStudentQuery(long period){
  var jdbc=mock(JdbcTemplate.class);var semesters=mock(AcademicSemesterSource.class);
  var provider=new ScholarshipScopeRepository(jdbc,semesters,new ObjectMapper());
  assertThatThrownBy(()->provider.catalog(period)).isInstanceOfSatisfying(FoundationAccess.Failure.class,e->{assertThat(e.status()).isEqualTo(503);assertThat(e.code()).isEqualTo("SCOPE_SOURCE_UNAVAILABLE");});
  verifyNoInteractions(jdbc,semesters);
 }
}
