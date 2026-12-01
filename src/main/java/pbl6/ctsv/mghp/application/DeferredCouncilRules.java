package pbl6.ctsv.mghp.application;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import static pbl6.ctsv.mghp.application.IntakeRules.*;
/** Deferral is a council outcome, never permission to promote a lower M. */
final class DeferredCouncilRules {
 static Map<Long,String> parse(JsonNode value,List<DecisionRules.Source> sources){
  var winners=new HashSet<>(DecisionRules.winners(sources).stream().map(DecisionRules.Source::evaluation).toList());
  var result=new LinkedHashMap<Long,String>();
  for(var item:array(value,"deferredOutcomes",false)){
   shape(item,List.of("evaluationId","reason"));long evaluation=id(item.get("evaluationId"),"evaluationId");
   String reason=text(item.get("reason"),"reason",4000,true);
   if(!winners.contains(evaluation)||result.putIfAbsent(evaluation,reason)!=null)throw IntakeProblem.invalid("deferredOutcomes");
  }return Collections.unmodifiableMap(result);
 }
 static List<DecisionRules.Source> selected(List<DecisionRules.Source> sources,Map<Long,String> reasons){
  var result=DecisionRules.winners(sources).stream().filter(s->!reasons.containsKey(s.evaluation())).toList();
  if(result.isEmpty())throw IntakeProblem.conflict("COUNCIL_ALL_DEFERRED_UNSUPPORTED");return result;
 }
}
