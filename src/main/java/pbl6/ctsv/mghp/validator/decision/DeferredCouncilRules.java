package pbl6.ctsv.mghp.validator.decision;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;

import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

public final class DeferredCouncilRules {

    public static Map<Long, String> parse(JsonNode value, List<DecisionRules.Source> sources) {
        var winners = new HashSet<>(
                DecisionRules.winners(sources).stream().map(DecisionRules.Source::evaluation).toList());
        var result = new LinkedHashMap<Long, String>();
        for (var item : array(value, "deferredOutcomes", false)) {
            shape(item, List.of("evaluationId", "reason"));
            long evaluation = id(item.get("evaluationId"), "evaluationId");
            String reason = text(item.get("reason"), "reason", 4000, true);
            if (!winners.contains(evaluation) || result.putIfAbsent(evaluation, reason) != null)
                throw IntakeProblem.invalid("deferredOutcomes");
        }
        return Collections.unmodifiableMap(result);
    }

    public static List<DecisionRules.Source> selected(List<DecisionRules.Source> sources, Map<Long, String> reasons) {
        var result = DecisionRules.winners(sources).stream().filter(s -> !reasons.containsKey(s.evaluation())).toList();
        if (result.isEmpty())
            throw IntakeProblem.conflict("COUNCIL_ALL_DEFERRED_UNSUPPORTED");
        return result;
    }

}
