package pbl6.ctsv.mghp.validator.decision;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;

public final class DecisionRules {

    public record Source(long student, Long process, long semester, String scope, long evaluation, long policyVersion,
            long period, BigDecimal rate, Integer priority, LocalDate from, LocalDate to) {
        public Source(long student, int process, long semester, String scope, long evaluation, long policyVersion,
                long period, BigDecimal rate, Integer priority, LocalDate from, LocalDate to) {
            this(student, Long.valueOf(process), semester, scope, evaluation, policyVersion, period, rate, priority, from, to);
        }
    }

    private record Group(long student, Long process, long semester, String scope) {
    }

    /** An excluded assessment remains in history but does not recognize its program for an award. */
    public static Long sourceGroupProgram(Long selected, Long observed, boolean eligible) {
        if (!eligible) return selected;
        if (observed == null) throw IntakeProblem.conflict("BENEFIT_PROGRAM_UNVERIFIED");
        if (selected != null && !selected.equals(observed)) throw IntakeProblem.conflict("BENEFIT_PROGRAM_CONFLICT");
        return observed;
    }

    public static List<Source> winners(List<Source> sources) {
        return winners(sources, false);
    }

    public static List<Source> winnersByStudent(List<Source> sources) {
        return winners(sources, true);
    }

    private static List<Source> winners(List<Source> sources, boolean studentIdentity) {
        var groups = new LinkedHashMap<Group, List<Source>>();
        for (var s : sources) {
            if (s.rate() == null || s.rate().signum() < 0 || s.rate().compareTo(BigDecimal.ONE) > 0 || s.from() == null
                    || s.to() == null || s.from().isAfter(s.to()))
                throw IntakeProblem.invalid("eligiblePeriods");
            groups.computeIfAbsent(new Group(s.student(), studentIdentity ? null : s.process(), s.semester(), s.scope()), k -> new ArrayList<>())
                .add(s);
        }
        var order = Comparator.comparing(Source::rate, Comparator.reverseOrder())
            .thenComparing(Source::priority, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparingLong(Source::policyVersion)
            .thenComparingLong(Source::evaluation);
        var result = new ArrayList<Source>();
        for (var group : groups.values()) {
            var winner = group.stream().min(order).orElseThrow();
            var periods = group.stream()
                .filter(s -> s.evaluation() == winner.evaluation())
                .sorted(Comparator.comparing(Source::from).thenComparing(Source::to).thenComparingLong(Source::period))
                .toList();
            Source previous = null;
            for (var p : periods) {
                if (p.rate().compareTo(winner.rate()) != 0 || p.policyVersion() != winner.policyVersion()
                        || previous != null && !p.from().isAfter(previous.to()))
                    throw IntakeProblem.conflict("INTERVAL_CONFLICT");
                result.add(p);
                previous = p;
            }
        }
        return List.copyOf(result);
    }

}
