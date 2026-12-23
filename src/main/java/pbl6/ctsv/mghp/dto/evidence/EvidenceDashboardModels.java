package pbl6.ctsv.mghp.dto.evidence;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

public final class EvidenceDashboardModels {

    private EvidenceDashboardModels() {
    }

    public record DutyFilter(String search, Long semesterId, Long typeId, String policyCode, LocalDate due,
            String state, int page, int size, LocalDate today, OffsetDateTime currentTime) {
    }

    public record RequestFilter(String search, Long semesterId, String state, int page, int size) {
    }

    public record Rows(Object total, List<Map<String, Object>> items, List<Map<String, Object>> counts) {
    }

}
