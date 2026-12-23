package pbl6.ctsv.mghp.reports;

import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.mghp.mapper.reports.ReportsMetrics;
import pbl6.ctsv.mghp.service.reports.ReportsService;
import static org.assertj.core.api.Assertions.*;


class ReportsMetricsTest {
 @Test void councilSelectionIsNotPublishedUntilCanonicalResultExists(){
  var rows=List.of(item("1","10","1","selected","M8"),item("2","10","1","not_selected","M9"));
  var value=new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(ReportsMetrics.totals(rows,0));
  assertThat(value.path("selectedStudentCount").asInt()).isEqualTo(1);
  assertThat(value.path("publishedStudentCount").asInt()).isZero();
  assertThat(value.path("selectedRate").decimalValue()).isEqualByComparingTo("100.0");
  assertThat(value.path("publishedRate").decimalValue()).isEqualByComparingTo("0.0");
 }
 @Test void publicationCountsDistinctStudentsAndDoesNotChangeSelectionAlias(){
  var c=item("1","10","1","selected","M8");
  var published=new ReportsMetrics.Case(c.applicationId(),c.applicationCode(),c.studentId(),c.studentCode(),c.fullName(),c.classCode(),c.roundId(),c.roundName(),c.semesterId(),c.semesterName(),c.academicYear(),c.policyCode(),c.facultyId(),c.facultyName(),c.stage(),null,false,true,null,null);
  var data=List.of(published,published,item("2","10","1","not_selected","M9"),item("3","11","1","selected","M2"));
  var totals=ReportsMetrics.totals(data,0);assertThat(totals.selectedStudentCount()).isEqualTo(2);assertThat(totals.publishedStudentCount()).isEqualTo(1);assertThat(totals.grantedStudentCount()).isEqualTo(2);assertThat(totals.publishedRate()).isEqualByComparingTo("50.0");
  assertThat(ReportsMetrics.publicationOutcomes(data)).containsEntry("10","granted").containsEntry("11","pending");
 }
 private ReportsMetrics.Case item(String app,String student,String round,String stage,String policy){
  return new ReportsMetrics.Case(app,app,student,"SV"+student,"Sinh viên "+student,"L1",round,"Đợt "+round,"1","HK1","2026-2027",policy,"1","Khoa lúc nộp",stage);
 }
 @Test void sameStudentTwoPoliciesIsGrantedOnceAndDenominatorIncludesRejected(){
  var data=List.of(item("1","10","1","selected","M8"),item("2","10","1","not_selected","M9"),item("3","11","1","rejected","M2"));
  var t=ReportsMetrics.totals(data,1);
  assertThat(t.applicationCount()).isEqualTo(3);assertThat(t.studentCount()).isEqualTo(2);
  assertThat(t.grantedStudentCount()).isEqualTo(1);assertThat(t.notGrantedStudentCount()).isEqualTo(1);assertThat(t.grantRate()).isEqualByComparingTo("50.0");
 }
 @Test void pendingBeatsNotSelectedUntilStudentHasGrantedResult(){
  var data=List.of(item("1","10","1","not_selected","M9"),item("2","10","1","hard_copy_pending","M8"));
  assertThat(ReportsMetrics.totals(data,0).pendingStudentCount()).isEqualTo(1);
  assertThat(ReportsMetrics.outcome(data.getFirst(),data)).isEqualTo("pending");
 }
 @Test void totalsAcrossRoundsDoNotSumStudentCounts(){
  var data=List.of(item("1","10","1","selected","M2"),item("1","10","2","selected","M2"));
  var t=ReportsMetrics.totals(data,2);assertThat(t.applicationCount()).isEqualTo(1);assertThat(t.studentCount()).isEqualTo(1);
 }
 @Test void emptyRateIsMissingRatherThanZeroOrHundred(){assertThat(ReportsMetrics.totals(List.of(),0).grantRate()).isNull();}
 @Test void operationalPendingNeverIncludesTerminalRejectionWithdrawalOrCouncilChoice(){
  var d=List.of(item("1","1","1","selected","M2"),item("2","2","1","rejected","M2"),item("3","3","1","withdrawn","M2"),item("4","4","1","supplement_responded","M2"));
  assertThat(ReportsMetrics.totals(d,0).pendingApplicationCount()).isEqualTo(1);
 }
 @Test void unspecifiedRemainsVisible(){assertThat(ReportsMetrics.totals(List.of(item("1","1","1","unspecified","M2")),0).pendingStudentCount()).isEqualTo(1);}
 @Test void breakdownStudentsMayOverlapButGrandTotalRemainsDistinct(){
  var d=List.of(item("1","10","1","selected","M8"),item("2","10","1","not_selected","M9"));
  assertThat(ReportsMetrics.breakdown(d,ReportsMetrics.Case::policyCode,x->x.policyCode())).hasSize(2);
  assertThat(ReportsMetrics.totals(d,0).studentCount()).isEqualTo(1);
 }
 @Test void datetimeOffsetIsSentAsIsoInstantForBrowser(){
  var time=java.time.OffsetDateTime.parse("2026-11-27T08:00:00+07:00");var row=ReportsService.wire(Map.of("publishedAt",time));
  assertThat(row.get("publishedAt")).isEqualTo("2026-11-27T01:00:00Z");
 }
 @Test void elapsedTimeRequiresActualDatesAndDoesNotInventMissingOnes(){
  assertThat(ReportsService.days(null,"2026-11-27T08:00:00Z",false)).isNull();
  assertThat(ReportsService.days("2026-11-27T08:00:00Z","2026-11-26T08:00:00Z",false)).isNull();
  assertThat(ReportsService.days("2026-11-26T08:00:00Z","2026-11-27T20:00:00Z",false)).isEqualByComparingTo("1.5");
 }
 @Test void supplementRateUsesAllApplicationsButPaperFailureRateOnlyComparedApplications(){
  var base=item("1","10","1","rejected","M2");var rejected=new ReportsMetrics.Case(base.applicationId(),base.applicationCode(),base.studentId(),base.studentCode(),base.fullName(),base.classCode(),base.roundId(),base.roundName(),base.semesterId(),base.semesterName(),base.academicYear(),base.policyCode(),base.facultyId(),base.facultyName(),base.stage(),"rejected",true);
  var op=ReportsMetrics.operations(List.of(rejected,item("2","11","1","online_pending","M2")));
  assertThat(op.supplementRate()).isEqualByComparingTo("50.0");assertThat(op.paperRejectionRate()).isEqualByComparingTo("100.0");assertThat(op.paperEvaluatedApplicationCount()).isEqualTo(1);
 }
}
