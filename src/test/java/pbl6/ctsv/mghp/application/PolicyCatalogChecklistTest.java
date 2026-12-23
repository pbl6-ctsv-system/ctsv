package pbl6.ctsv.mghp.application;

import java.util.*;
import pbl6.ctsv.mghp.validator.intake.OnlineChecklistDefinition;


import org.junit.jupiter.api.Test;import static org.assertj.core.api.Assertions.*;
class PolicyCatalogChecklistTest {
 @Test void customPolicyUsesItsOwnTypedConditionsWithoutPassingThemAutomatically(){
  var content=Map.<String,Object>of("criteria",List.of(Map.of("code","A","name","SYNTHETIC first condition"),Map.of("code","B","name","SYNTHETIC second condition")));
  assertThat(OnlineChecklistDefinition.items("STANDARD",content)).extracting(OnlineChecklistDefinition.Item::key).containsExactly("POLICY.A","POLICY.B");
  assertThat(OnlineChecklistDefinition.normalize("STANDARD",content,List.of())).isEmpty();
  assertThat(OnlineChecklistDefinition.normalize("STANDARD",content,List.of("POLICY.B"))).containsExactly("POLICY.B");
  assertThatThrownBy(()->OnlineChecklistDefinition.normalize("STANDARD",content,List.of("M2.1"))).isInstanceOf(IllegalArgumentException.class);
 }
 @Test void existingStableProfilesKeepTheOwnerApprovedChecklist(){
  assertThat(OnlineChecklistDefinition.items("M3",Map.of())).extracting(OnlineChecklistDefinition.Item::key).containsExactly("M3.1","M3.2","M3.3");
  assertThatThrownBy(()->OnlineChecklistDefinition.items("STANDARD",Map.of("criteria",List.of()))).isInstanceOf(IllegalArgumentException.class);
 }
}
