package pbl6.ctsv.mghp.mapper.reports;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import pbl6.ctsv.mghp.dto.reports.ApplicationExport.Data;
import pbl6.ctsv.mghp.dto.reports.ApplicationExport.Filter;
import pbl6.ctsv.mghp.dto.reports.ApplicationExport.Row;
import pbl6.ctsv.mghp.dto.reports.ReportSnapshot;

import static pbl6.ctsv.mghp.dto.reports.ApplicationExport.STATES;

public final class ApplicationExportMapper {

    private ApplicationExportMapper() {
    }

    public static Data from(ReportSnapshot snapshot, Filter filter, ObjectMapper json) {
        var rows = snapshot.cases()
            .stream()
            .filter(c -> filter.semesterIds().isEmpty() || filter.semesterIds().contains(Long.valueOf(c.semesterId())))
            .filter(c -> filter.roundIds().isEmpty() || filter.roundIds().contains(Long.valueOf(c.roundId())))
            .filter(c -> filter.policyCodes().isEmpty() || filter.policyCodes().contains(c.policyCode()))
            .filter(c -> filter.states().isEmpty() || filter.states().contains(c.exportState()))
            .sorted(Comparator.comparing((ReportsMetrics.Case c) -> Objects.toString(c.studentCode(), ""))
                .thenComparing(c -> Long.valueOf(c.semesterId()), Comparator.reverseOrder())
                .thenComparing(c -> Long.valueOf(c.roundId()))
                .thenComparing(c -> Long.valueOf(c.applicationId())))
            .map(c -> new Row(c.applicationId(), c.applicationCode(), c.studentId(), c.studentCode(), c.fullName(),
                    c.classCode(), c.semesterId(), c.semesterName(), c.academicYear(), c.roundId(), c.roundName(),
                    c.policyCode(), c.policyRate() == null ? null : c.policyRate().toPlainString(), c.exportState(),
                    STATES.getOrDefault(c.exportState(), STATES.get("unspecified")), c.published()))
            .toList();
        try {
            String hash = HexFormat.of()
                .formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(List.of(filter, rows))));
            return new Data(snapshot.asOf(), hash, filter, rows);
        }
        catch (Exception e) {
            throw new IllegalStateException("Cannot serialize application report", e);
        }
    }

    public static String state(Map<String, Object> fields, Map<String, Object> facts) {
        var choice = Objects.toString(fields.get("councilResult"), "");
        if (Set.of("selected", "not_selected", "deferred").contains(choice))
            return choice;
        String online = Objects.toString(fields.get("onlineStatus"), ""),
                paper = Objects.toString(fields.get("hardCopyStatus"), "");
        if (online.equals("rejected") || paper.equals("rejected"))
            return "rejected";
        if (online.equals("withdrawn"))
            return "withdrawn";
        if (Set.of("supplementing", "supplement_responded").contains(online))
            return online;
        if (paper.equals("approved"))
            return facts.get("closedAt") == null ? "approved_v2" : "awaiting_council";
        if (paper.equals("in_progress"))
            return "in_progress_v2";
        if (online.equals("approved"))
            return "approved_v1";
        String status = Objects.toString(fields.get("status"), "");
        if (status.equals("submitted"))
            return "submitted";
        return status.equals("processing") ? "processing" : "unspecified";
    }

}
