package pbl6.ctsv.hocbong.access;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
class HocBongActionPolicyTest {
 @Test void lockedMembershipStillAllowsBalanceManagementButReadOnlyNeverDoes()throws Exception{
  String path="/api/ctsv/hoc-bong/quan-ly/kkht/nhom-ctdt/7";var group=new ObjectMapper().readTree("{\"id\":\"7\",\"deleted\":false,\"editable\":false}");
  assertThat(HocBongActionPolicy.actions(Set.of(QuyenHocBong.CONFIG),path,group,HocBongActionPolicy.State.NONE)).containsExactly("group.balance.manage");
  assertThat(HocBongActionPolicy.actions(Set.of(QuyenHocBong.READ),path,group,HocBongActionPolicy.State.NONE)).doesNotContain("group.balance.manage");
 }
 @Test void balanceUpdateActionFollowsPeriodLockAndNeverAdvertisesMembershipWrites()throws Exception{
  String path="/kkht/nhom-ctdt/7/so-du/5";var value=new ObjectMapper().readTree("{\"editable\":true}");
  assertThat(HocBongActionPolicy.actions(Set.of(QuyenHocBong.CONFIG),path,value,HocBongActionPolicy.State.NONE)).containsExactly("group.balance.update");
  assertThat(HocBongActionPolicy.actions(Set.of(QuyenHocBong.CONFIG),path,new ObjectMapper().readTree("{\"editable\":false}"),HocBongActionPolicy.State.NONE)).isEmpty();
 }
 final ObjectMapper json=new ObjectMapper();final String root="/api/ctsv/hoc-bong/quan-ly/kkht/dot-xet/7";
 @Test void readonlyCannotAdvertiseWritesEvenWhenDomainIsMutable()throws Exception{assertThat(HocBongActionPolicy.actions(Set.of(QuyenHocBong.READ),root+"/ngu-canh-chay-xet",json.readTree("{\"canStart\":true}"),new HocBongActionPolicy.State(true,true))).containsExactly("round.read");}
 @Test void runActionRequiresReadinessAndPermissionAndMutableRoot()throws Exception{
  var ready=json.readTree("{\"canStart\":true}");var p=Set.of(QuyenHocBong.MANAGE);
  assertThat(HocBongActionPolicy.actions(p,root+"/ngu-canh-chay-xet",ready,new HocBongActionPolicy.State(true,false))).contains("run.start");
  assertThat(HocBongActionPolicy.actions(p,root+"/ngu-canh-chay-xet",ready,HocBongActionPolicy.State.NONE)).doesNotContain("run.start");
  assertThat(HocBongActionPolicy.actions(p,root+"/ngu-canh-chay-xet",json.readTree("{\"canStart\":false}"),new HocBongActionPolicy.State(true,false))).doesNotContain("run.start");
 }
 @Test void historyNeverAdvertisesNewExportAndLockedRuleStillAllowsInheritance()throws Exception{
  assertThat(HocBongActionPolicy.actions(Set.of(QuyenHocBong.MANAGE),root+"/lan-xet/1",json.createObjectNode(),new HocBongActionPolicy.State(true,false))).doesNotContain("export.confirm","selection.confirm");
  assertThat(HocBongActionPolicy.actions(Set.of(QuyenHocBong.CONFIG),"/kkht/phien-quy-tac/1",json.readTree("{\"formatVersion\":2,\"editable\":false}"),HocBongActionPolicy.State.NONE)).containsExactly("rule.inherit");
 }
 @Test void councilActionsRequireDecisionPermissionAndCurrentWritableContext()throws Exception{
  String path=root+"/lan-xet/1/hoi-dong";var value=json.readTree("{\"canSave\":true}");
  assertThat(HocBongActionPolicy.actions(Set.of(QuyenHocBong.READ),path,value,HocBongActionPolicy.State.NONE)).containsExactly("round.read");
  assertThat(HocBongActionPolicy.actions(Set.of(QuyenHocBong.MANAGE),path,value,HocBongActionPolicy.State.NONE)).doesNotContain("council.preview","council.save");
  assertThat(HocBongActionPolicy.actions(Set.of(QuyenHocBong.DECISION),path,value,HocBongActionPolicy.State.NONE)).containsExactly("council.preview","council.save");
  assertThat(HocBongActionPolicy.actions(Set.of(QuyenHocBong.DECISION),path,json.readTree("{\"canSave\":false}"),HocBongActionPolicy.State.NONE)).isEmpty();
 }
 @Test void exactDraftCouncilRevisionAdvertisesDocumentCreationButNotConfirmation()throws Exception{
  var actions=HocBongActionPolicy.actions(Set.of(QuyenHocBong.DECISION),root+"/lan-xet/1/hoi-dong/phien/2",json.readTree("{\"state\":\"draft\",\"datasetHash\":\"hash\"}"),HocBongActionPolicy.State.NONE);
  assertThat(actions).containsExactly("council.document.create");
 }
 @Test void reviewActionsUseOwnPermissionAndSubmittedStateWithoutGlobalRoundRead()throws Exception{
  String path="/api/ctsv/hoc-bong/quan-ly/kkht/kiem-tra/1";
  assertThat(HocBongActionPolicy.actions(Set.of(QuyenHocBong.CONFIRM),path,json.readTree("{\"review\":{\"state\":\"submitted\"}}"),HocBongActionPolicy.State.NONE)).containsExactly("review.read","review.request-changes","review.confirm");
  assertThat(HocBongActionPolicy.actions(Set.of(QuyenHocBong.CONFIRM),path,json.readTree("{\"review\":{\"state\":\"confirmed\"}}"),HocBongActionPolicy.State.NONE)).containsExactly("review.read");
  assertThat(HocBongActionPolicy.actions(Set.of(QuyenHocBong.DECISION),root+"/lan-xet/1/hoi-dong/kiem-tra",json.readTree("{\"canSubmit\":true}"),HocBongActionPolicy.State.NONE)).containsExactly("review.read","review.submit");
  assertThat(HocBongActionPolicy.actions(Set.of(QuyenHocBong.READ),path,json.readTree("{\"review\":{\"state\":\"submitted\"}}"),HocBongActionPolicy.State.NONE)).doesNotContain("review.read","review.confirm","review.submit");
 }

}
