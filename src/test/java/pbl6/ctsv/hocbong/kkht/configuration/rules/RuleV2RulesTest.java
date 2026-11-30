package pbl6.ctsv.hocbong.kkht.configuration.rules;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.assertj.core.api.Assertions.*;

/** HB04-040/042/043/045-048/054/055; pure approved wire semantics, no SQL claim. */
class RuleV2RulesTest {
    static ObjectNode body(){try(var in=RuleV2RulesTest.class.getResourceAsStream("/fixtures/hocbong/rules/bootstrap-v2.json")){return (ObjectNode)RuleFixtures.JSON.readTree(in);}catch(Exception e){throw new AssertionError(e);}}
    @Test void approvedBootstrapHasTypedConditionsAndDirectTuitionCalculation(){
        var c=RuleV2Rules.command(body());RuleV2Rules.bootstrap(c);
        assertThat(c.conditions()).extracting(RuleDtos.Condition::type).containsExactlyElementsOf(RuleV2Rules.TYPES);
        assertThat(RuleDtos.calculation().tuitionBasis()).isEqualTo("ACTUAL_PAID_TUITION");
        assertThat(RuleDtos.calculation().rounding()).isEqualTo(new RuleDtos.Rounding("FINAL_AMOUNT",0,"HALF_UP"));
        assertThat(RuleFixtures.JSON.valueToTree(c).has("tiePolicy")).isFalse();
    }
    @Test void conditionOrderIsCanonicalAndDecisionIsStripped(){
        var n=body();var a=n.putArray("conditions");a.addObject().put("type","PROGRAM_TYPE");a.addObject().put("type","GRADUATION_ELIGIBLE");
        n.put("decisionNumber","  CHANGED  ");var c=RuleV2Rules.command(n);
        assertThat(c.decisionNumber()).isEqualTo("CHANGED");assertThat(c.conditions()).extracting(RuleDtos.Condition::type).containsExactly("GRADUATION_ELIGIBLE","PROGRAM_TYPE");
        assertThatThrownBy(()->RuleV2Rules.bootstrap(c)).hasMessage("VALIDATION_ERROR");
    }
    @Test void removedConditionsStayRemovedAndChildCannotAddKnownTypeBack(){
        var n=body();n.putArray("conditions");var parent=RuleV2Rules.command(n);
        assertThat(parent.levels().A().academicAverageMin()).isEqualTo("9.00");RuleV2Rules.subset(parent,parent);
        assertThatThrownBy(()->RuleV2Rules.subset(RuleV2Rules.command(body()),parent)).hasMessage("RULE_INHERITANCE_INVALID");
    }
    @ParameterizedTest @ValueSource(strings={"priority","tuitionBasis","tiePolicy","lastSlot","formatVersion","id","usedAt","formula"})
    void rejectsLegacyOrForgedFields(String field){var n=body();n.put(field,"untrusted");assertThatThrownBy(()->RuleV2Rules.command(n)).hasMessage("VALIDATION_ERROR");}
    @ParameterizedTest @ValueSource(strings={"duplicate","unknown","flag-minimum","decimal-number","integer-string","threshold","levels","bad-date","parent-numeric"})
    void rejectsBadShapesAndSemanticThresholds(String fault){
        var n=body();switch(fault){
            case "duplicate"->n.withArray("conditions").add(n.withArray("conditions").get(0).deepCopy());
            case "unknown"->((ObjectNode)n.withArray("conditions").get(0)).put("type","SCRIPT");
            case "flag-minimum"->((ObjectNode)n.withArray("conditions").get(4)).put("minimum",0);
            case "decimal-number"->((ObjectNode)n.withArray("conditions").get(0)).put("minimum",7);
            case "integer-string"->((ObjectNode)n.withArray("conditions").get(1)).put("minimum","65");
            case "threshold"->((ObjectNode)n.withArray("conditions").get(0)).put("minimum","8.00");
            case "levels"->((ObjectNode)n.at("/levels/B")).put("academicAverageMin","9.00");
            case "bad-date"->n.put("effectiveTo","2093-12-31");
            case "parent-numeric"->n.put("parentVersionId",1);
        }
        assertThatThrownBy(()->RuleV2Rules.command(n)).hasMessage("VALIDATION_ERROR");
    }
    @Test void parentAndDecisionIdsKeepExactStringRules(){var n=body();n.put("parentVersionId","9007199254740993");assertThat(RuleV2Rules.command(n).parentVersionId()).isEqualTo(9007199254740993L);n.put("parentVersionId","01");assertThatThrownBy(()->RuleV2Rules.command(n)).hasMessage("VALIDATION_ERROR");}
}
