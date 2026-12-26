package pbl6.ctsv.hocbong.sponsorship.review;
import com.fasterxml.jackson.databind.*;import org.junit.jupiter.api.Test;import static org.assertj.core.api.Assertions.*;
class ReviewRulesTest {
 final ObjectMapper json=new ObjectMapper();
 JsonNode body(String s)throws Exception{return json.readTree(s);}
 @Test void completePinsPositiveIntegerAndRejectsUnknownProperties()throws Exception{
  assertThat(ReviewRules.complete(body("{\"submissionNumber\":2,\"note\":\" Đủ \"}")).note()).isEqualTo("Đủ");
  for(String s:new String[]{"{\"submissionNumber\":0}","{\"submissionNumber\":1.2}","{\"submissionNumber\":\"1\"}","{\"submissionNumber\":1,\"actorId\":\"8\"}"})assertThatThrownBy(()->ReviewRules.complete(body(s))).hasMessage("VALIDATION_ERROR");
 }
 @Test void appointmentNormalizesTimezoneAndRequiresLocation()throws Exception{
  assertThat(ReviewRules.schedule(body("{\"submissionNumber\":1,\"scheduledAt\":\"2027-01-01T08:00:00+07:00\",\"location\":\" Phòng CTSV \"}")).scheduledAt().toString()).isEqualTo("2027-01-01T01:00Z");
  assertThatThrownBy(()->ReviewRules.schedule(body("{\"submissionNumber\":1,\"scheduledAt\":\"2027-01-01\",\"location\":\"A\"}"))).hasMessage("VALIDATION_ERROR");
 }
 @Test void mismatchAndNonAcceptedOutcomesRequireReason()throws Exception{
  assertThatThrownBy(()->ReviewRules.compare(body("{\"submissionNumber\":1,\"matchesOriginal\":false}"))).hasMessage("VALIDATION_ERROR");
  assertThat(ReviewRules.compare(body("{\"submissionNumber\":1,\"matchesOriginal\":true}")).matchesOriginal()).isTrue();
  for(String o:new String[]{"KHONG_TRUNG_TUYEN","CHO_HOI_DONG"})assertThatThrownBy(()->ReviewRules.propose(body("{\"submissionNumber\":1,\"comparisonId\":\"99\",\"outcome\":\""+o+"\"}"))).hasMessage("VALIDATION_ERROR");
  assertThat(ReviewRules.propose(body("{\"submissionNumber\":1,\"comparisonId\":\"99\",\"outcome\":\"TRUNG_TUYEN\"}")).comparisonId()).isEqualTo(99);
 }
 @Test void legacyCandidateWithoutLedgerFieldsRemainsUnassessed()throws Exception{
  var candidate=json.readValue("{\"id\":\"1\",\"version\":1,\"comparisonId\":\"2\",\"outcome\":\"TRUNG_TUYEN\",\"amount\":\"7000000\",\"receivedYearTotal\":null,\"threshold\":\"5000000\",\"waitingCouncil\":false,\"ledgerStatus\":\"NOT_ASSESSED\",\"note\":null,\"createdBy\":\"3\",\"createdAt\":\"2026-12-25T00:00:00Z\",\"basis\":{\"submissionNumber\":1}}",ReviewDtos.Candidate.class);
  assertThat(candidate.receivedYearTotal()).isNull();assertThat(candidate.ledgerStatus()).isEqualTo("NOT_ASSESSED");assertThat(candidate.ledgerBasis()).isNull();assertThat(candidate.ledgerScope()).isNull();assertThat(candidate.waitingCouncil()).isFalse();
 }
}
