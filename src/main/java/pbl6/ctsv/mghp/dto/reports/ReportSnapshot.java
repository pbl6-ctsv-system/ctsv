package pbl6.ctsv.mghp.dto.reports;

import java.util.List;
import java.util.Map;
import pbl6.ctsv.mghp.mapper.reports.ReportsMetrics;

public record ReportSnapshot(String asOf, ReportsFilter filters, String hash, List<Map<String, Object>> rounds,
        List<ReportsMetrics.Case> cases) {
}
