package pbl6.ctsv.mghp.reports;

import java.util.List;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.mghp.HandlerException.ReportsProblem;
import pbl6.ctsv.mghp.dto.reports.ReportsFilter;
import static org.assertj.core.api.Assertions.*;


class ReportsFilterTest {
 @Test void yearValidationIsConsistentWithTheSharedRoundFilter(){
  assertThatThrownBy(()->new ReportsFilter("operations"," 2026-2027",null,null,List.of())).isInstanceOf(ReportsProblem.class);
  assertThatThrownBy(()->new ReportsFilter("operations","2026-2027 ",null,null,List.of())).isInstanceOf(ReportsProblem.class);
 }
 @Test void comparisonCannotBeUsedToBroadenLeadershipScope(){
  assertThatThrownBy(()->new ReportsFilter("results",null,null,null,List.of(1L,2L))).isInstanceOf(ReportsProblem.class);
  assertThatThrownBy(()->new ReportsFilter("operations",null,null,1L,List.of(1L,2L))).isInstanceOf(ReportsProblem.class);
 }
}
