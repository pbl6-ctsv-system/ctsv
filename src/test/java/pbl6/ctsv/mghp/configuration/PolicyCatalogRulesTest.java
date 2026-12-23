package pbl6.ctsv.mghp.configuration;

import java.util.List;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.mghp.HandlerException.ConfigFailure;
import pbl6.ctsv.mghp.validator.policy.PolicyCatalogRules;
import static org.assertj.core.api.Assertions.*;


class PolicyCatalogRulesTest {
 @Test void completedOnlyAndUnusedAreEditableButOneUnfinishedRoundBlocks(){
  assertThat(PolicyCatalogRules.editable(List.of())).isTrue();
  assertThat(PolicyCatalogRules.editable(List.of("completed","completed"))).isTrue();
  for(String state:List.of("draft","open","closed"))assertThat(PolicyCatalogRules.editable(List.of("completed",state))).isFalse();
 }
 @Test void rootCodeIsNormalizedForValidationWithoutInventingBusinessRuleFromItsText(){
  assertThat(PolicyCatalogRules.rootCode(" M03 ")).isEqualTo("M03");
  assertThatThrownBy(()->PolicyCatalogRules.rootCode(" ")).isInstanceOf(ConfigFailure.class);
  assertThatThrownBy(()->PolicyCatalogRules.rootCode("X".repeat(129))).isInstanceOf(ConfigFailure.class);
 }
}
