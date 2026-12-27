package pbl6.ctsv.mghp.application;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.mghp.repository.intake.ApplicationWorkflow;
import static org.assertj.core.api.Assertions.*;


class ProcessingStageStatusTest {
 private Map<String,Object> facts(String intake,String roundStatus,boolean sealed,String result){
  var values=new HashMap<String,Object>();values.put("intake",intake);values.put("roundStatus",roundStatus);
  if(sealed)values.put("onlineClosedAt","2026-11-25T04:00:00Z");if(result!=null)values.put("result",result);return values;
 }
 private Object status(Map<String,Object> facts){return new ApplicationWorkflow(null).fields(facts).get("workflowStatus");}
 @Test void submittedStaysSubmittedWhileRoundStillReceives(){
  assertThat(status(facts("submitted","open",false,null))).isEqualTo("submitted");
 }
 @Test void closingReceptionMovesUnprocessedSubmittedToCommonProcessing(){
  assertThat(status(facts("submitted","closed",false,null))).isEqualTo("processing");
 }
 @Test void existingOnlineProcessingKeepsTheOnlineStageSeparately(){
  var read=new ApplicationWorkflow(null).fields(facts("processing","closed",false,null));
  assertThat(read).containsEntry("workflowStatus","processing").containsEntry("currentStage","online");
 }
 @Test void approvedOnlineDoesNotClaimFinalApproval(){
  assertThat(new ApplicationWorkflow(null).fields(facts("approved","closed",false,null)))
   .containsEntry("workflowStatus","processing").containsEntry("onlineStatus","approved").containsEntry("hardCopyStatus","not_transferred");
 }
 @Test void sealingOnlineChangesTheStageNotTheCommonStatus(){
  assertThat(new ApplicationWorkflow(null).fields(facts("approved","closed",true,null)))
   .containsEntry("workflowStatus","processing").containsEntry("currentStage","hard_copy").containsEntry("hardCopyStatus","pending");
  assertThat(new ApplicationWorkflow(null).fields(facts("approved","closed",true,"can_xac_minh")))
   .containsEntry("workflowStatus","processing").containsEntry("hardCopyStatus","in_progress");
 }
 @Test void paperVerdictsAndCouncilStillTakePriority(){
  assertThat(new ApplicationWorkflow(null).fields(facts("approved","closed",true,"dat")))
   .containsEntry("workflowStatus","approved").containsEntry("hardCopyStatus","approved");
  assertThat(new ApplicationWorkflow(null).fields(facts("approved","closed",true,"khong_dat")))
   .containsEntry("workflowStatus","rejected").containsEntry("onlineStatus","approved").containsEntry("rejectionStage","hard_copy");
  var closed=facts("approved","closed",true,"dat");closed.put("closedAt","2026-11-25T05:00:00Z");
  assertThat(new ApplicationWorkflow(null).fields(closed)).containsEntry("workflowStatus","approved").containsEntry("currentStage","council");
  closed.put("selection","fully_selected");
  assertThat(new ApplicationWorkflow(null).fields(closed)).containsEntry("workflowStatus","approved").containsEntry("councilResult","selected");
 }
 @Test void closingRoundDoesNotOverwriteSupplementWithdrawalOrRejection(){
  // Owner25/11: workflowStatus aliases the common status; stage details stay separate.
  for(String intake:new String[]{"supplementing","withdrawn","rejected"})
   assertThat(status(facts(intake,"closed",false,null))).as(intake).isEqualTo(intake);
  assertThat(new ApplicationWorkflow(null).fields(facts("supplement_responded","closed",false,null)))
   .containsEntry("workflowStatus","processing").containsEntry("onlineStatus","supplement_responded");
  assertThat(new ApplicationWorkflow(null).fields(facts("reopened","closed",false,null)))
   .containsEntry("workflowStatus","processing").containsEntry("onlineStatus","pending");
 }
}
