package pbl6.ctsv.mghp.validator.signing;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;

public final class SigningSupportRules {

    private SigningSupportRules() {
    }

    public static String publicStatus(String state) {
        return "failed".equals(state) || "unknown".equals(state) ? "needs_support" : state;
    }

    public static void body(JsonNode body, List<String> required, List<String> optional) {
        if (body == null || !body.isObject())
            throw IntakeProblem.invalid("body");
        for (String key : required)
            if (!body.has(key))
                throw IntakeProblem.invalid(key);
        body.fieldNames().forEachRemaining(key -> {
            if (!required.contains(key) && !optional.contains(key))
                throw IntakeProblem.invalid(key);
        });
    }

    public static String transition(String state, String action) {
        if ("start".equals(action) && ("waiting".equals(state) || "working".equals(state)))
            return "working";
        if ("finish".equals(action) && ("working".equals(state) || "resolved".equals(state)))
            return "resolved";
        throw IntakeProblem.conflict("SUPPORT_TRANSITION_UNAVAILABLE");
    }

}
