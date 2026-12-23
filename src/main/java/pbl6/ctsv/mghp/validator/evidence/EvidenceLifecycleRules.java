package pbl6.ctsv.mghp.validator.evidence;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static pbl6.ctsv.mghp.HandlerException.IntakeProblem.*;

public final class EvidenceLifecycleRules {

    public static final Set<String> CHECK_KINDS = Set.of("form", "content", "validity", "subject", "hard_copy");

    public static final Set<String> FINAL_RESULTS = Set.of("satisfied", "unsatisfied", "not_applicable");

    public record Check(long id, long documentId, String kind, String result) {
    }

    private EvidenceLifecycleRules() {
    }

    public static boolean canRespond(String state, Instant deadline, Instant received) {
        return "open".equals(state) && deadline != null && !received.isAfter(deadline);
    }

    public static boolean canExtend(String state, Instant deadline, Instant now, boolean exceptional, boolean sealed) {
        return !sealed && Set.of("open", "expired").contains(state) && deadline != null
                && exceptional == now.isAfter(deadline);
    }

    public static String outcome(String state, Instant deadline, Instant now, List<String> results) {
        if (Set.of("open", "expired").contains(state) && deadline != null && now.isAfter(deadline))
            return "no_response";
        if (!"responded".equals(state) || results.isEmpty()
                || results.stream().anyMatch(r -> !FINAL_RESULTS.contains(Objects.toString(r, ""))))
            throw conflict("SUPPLEMENT_NOT_READY");
        return results.stream().anyMatch("unsatisfied"::equals) ? "partly_unsatisfied" : "all_satisfied";
    }

    public static boolean expiring(String expiryKind, LocalDate expiry, LocalDate today) {
        return "dated".equals(expiryKind) && expiry != null && !expiry.isBefore(today)
                && !expiry.isAfter(today.plusDays(30));
    }

    public static void dates(String kind, LocalDate expiry, LocalDate from, LocalDate until) {
        if (!Set.of("dated", "none", "unknown").contains(kind) || "dated".equals(kind) != (expiry != null))
            throw invalid("expiresOn");
        if (from != null && until != null && from.isAfter(until))
            throw invalid("proofUntil");
    }

    public static boolean covers(LocalDate from, LocalDate until, LocalDate termFrom, LocalDate termUntil) {
        return from != null && until != null && termFrom != null && termUntil != null && !from.isAfter(termFrom)
                && !until.isBefore(termUntil);
    }

    public static boolean checksReady(long document, boolean hardCopy, List<Check> checks) {
        if (checks.stream().anyMatch(c -> c.documentId() != document))
            return false;
        var found = new HashSet<String>();
        for (var c : checks)
            if (!found.add(c.kind()) || !"pass".equals(c.result()))
                return false;
        return found.containsAll(hardCopy ? CHECK_KINDS : Set.of("form", "content", "validity", "subject"));
    }

}
