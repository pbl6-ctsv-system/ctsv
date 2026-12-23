package pbl6.ctsv.mghp.dto.reports;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import pbl6.ctsv.mghp.HandlerException.ReportsProblem;
import pbl6.ctsv.mghp.dto.round.RoundSearch;

public record ReportsFilter(String view, String academicYear, Long semesterId, Long roundId,
        List<Long> compareRoundIds) {
    public ReportsFilter {
        if (!Set.of("operations", "results").contains(view))
            throw ReportsProblem.invalid("view");
        try {
            RoundSearch.year(academicYear);
        }
        catch (IllegalArgumentException ex) {
            throw ReportsProblem.invalid("academicYear");
        }
        compareRoundIds = List.copyOf(compareRoundIds);
        if (!compareRoundIds.isEmpty() && (compareRoundIds.size() < 2 || compareRoundIds.size() > 5
                || new HashSet<>(compareRoundIds).size() != compareRoundIds.size() || roundId != null
                || !view.equals("operations")))
            throw ReportsProblem.invalid("compareRoundIds");
    }

}
