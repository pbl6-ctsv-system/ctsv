package pbl6.ctsv.mghp.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.validator.decision.DecisionRules;
import pbl6.ctsv.mghp.validator.decision.DeferredCouncilRules;


import java.time.LocalDate;import java.util.*;
import static org.assertj.core.api.Assertions.*;
class DeferredCouncilRulesTest {
 DecisionRules.Source s(long student,long evaluation,String rate){return new DecisionRules.Source(student,student,1,"main",evaluation,evaluation,evaluation,new BigDecimal(rate),1,LocalDate.of(2026,9,1),LocalDate.of(2027,1,31));}
 @Test void deferredWinnerDoesNotPromoteLowerM()throws Exception{var sources=List.of(s(1,10,"1"),s(1,11,"0.5"),s(2,20,"1"));var n=new ObjectMapper().readTree("[{\"evaluationId\":\"10\",\"reason\":\"Chờ bổ sung căn cứ\"}]");var reasons=DeferredCouncilRules.parse(n,sources);assertThat(reasons).containsEntry(10L,"Chờ bổ sung căn cứ");assertThat(DeferredCouncilRules.selected(sources,reasons)).extracting(DecisionRules.Source::evaluation).containsExactly(20L);}
 @Test void reasonAndHighestWinnerAreMandatory()throws Exception{var sources=List.of(s(1,10,"1"),s(1,11,"0.5"),s(2,20,"1"));var j=new ObjectMapper();assertThatThrownBy(()->DeferredCouncilRules.parse(j.readTree("[{\"evaluationId\":\"10\",\"reason\":\" \"}]"),sources)).isInstanceOf(IntakeProblem.class);assertThatThrownBy(()->DeferredCouncilRules.parse(j.readTree("[{\"evaluationId\":\"11\",\"reason\":\"Wait\"}]"),sources)).isInstanceOf(IntakeProblem.class);}
 @Test void noAllDeferredAndNoDuplicates()throws Exception{var sources=List.of(s(1,10,"1"));var n=new ObjectMapper().readTree("[{\"evaluationId\":\"10\",\"reason\":\"Wait\"}]");assertThatThrownBy(()->DeferredCouncilRules.selected(sources,DeferredCouncilRules.parse(n,sources))).isInstanceOf(IntakeProblem.class);assertThatThrownBy(()->DeferredCouncilRules.parse(new ObjectMapper().readTree("[{\"evaluationId\":\"10\",\"reason\":\"Wait\"},{\"evaluationId\":\"10\",\"reason\":\"Wait\"}]"),sources)).isInstanceOf(IntakeProblem.class);}
}
