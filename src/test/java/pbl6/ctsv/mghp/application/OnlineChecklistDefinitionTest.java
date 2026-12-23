package pbl6.ctsv.mghp.application;

import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.mghp.validator.intake.OnlineChecklistDefinition;
import static org.assertj.core.api.Assertions.*;


class OnlineChecklistDefinitionTest {
 @Test void ownerCatalogHasExactlyTheRequiredChecksForEachPolicy(){
  int total=0;int[] counts={2,2,3,3,3,4,4,4,3};
  for(int i=1;i<=9;i++){
   var items=OnlineChecklistDefinition.items("M"+i);assertThat(items).hasSize(counts[i-1]);
   assertThat(items.stream().map(OnlineChecklistDefinition.Item::key)).doesNotHaveDuplicates();total+=items.size();
  }assertThat(total).isEqualTo(28);
  assertThat(OnlineChecklistDefinition.items("M6").get(2).notes()).hasSize(3);
  assertThat(OnlineChecklistDefinition.items("M8").get(3).notes()).containsExactly("Con CBVC DUT: một lần đầu khóa.","Con CBVC trường thành viên khác: đầu mỗi học kỳ.");
 }
 @Test void normalizationRejectsForeignUnknownAndRepeatedKeys(){
  var keys=OnlineChecklistDefinition.items("M2").stream().map(OnlineChecklistDefinition.Item::key).toList();
  assertThat(OnlineChecklistDefinition.normalize("M2",List.of(keys.get(1),keys.get(0)))).containsExactlyElementsOf(keys);
  assertThatThrownBy(()->OnlineChecklistDefinition.normalize("M2",List.of(keys.getFirst(),keys.getFirst()))).isInstanceOf(IllegalArgumentException.class);
  assertThatThrownBy(()->OnlineChecklistDefinition.normalize("M2",List.of("M1.1"))).isInstanceOf(IllegalArgumentException.class);
  assertThatThrownBy(()->OnlineChecklistDefinition.items("M10")).isInstanceOf(IllegalArgumentException.class);
 }
 @Test void approvalNeedsEveryCheckWithoutTurningUncheckedIntoPass(){
  var all=OnlineChecklistDefinition.items("M2").stream().map(OnlineChecklistDefinition.Item::key).toList();
  assertThat(OnlineChecklistDefinition.complete("M2",List.of())).isFalse();
  assertThat(OnlineChecklistDefinition.complete("M2",all.subList(0,1))).isFalse();
  assertThat(OnlineChecklistDefinition.complete("M2",all)).isTrue();
 }
}
