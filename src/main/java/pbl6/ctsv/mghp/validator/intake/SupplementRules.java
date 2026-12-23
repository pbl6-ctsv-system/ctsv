package pbl6.ctsv.mghp.validator.intake;

import java.time.Instant;
import java.util.List;
import java.util.Set;

public final class SupplementRules {

    public static final Set<String> ACTIVE = Set.of("open", "responded", "expired");

    private static final Set<String> FINAL = Set.of("satisfied", "unsatisfied", "not_applicable");

    private SupplementRules() {
    }

    public static boolean acceptsResponse(String state, String round, Instant opens, Instant deadline,
            Instant received) {
        return "open".equals(state) && ("open".equals(round) || "closed".equals(round)) && opens != null
                && deadline != null && !received.isBefore(opens) && !received.isAfter(deadline);
    }

    public static boolean ready(String state, List<String> decisions) {
        return "responded".equals(state) && !decisions.isEmpty()
                && decisions.stream().allMatch(result -> result != null && FINAL.contains(result));
    }

}
