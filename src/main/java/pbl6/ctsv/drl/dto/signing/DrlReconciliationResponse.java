package pbl6.ctsv.drl.dto.signing;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Map;
import pbl6.ctsv.drl.dto.DrlPaging;

public final class DrlReconciliationResponse {
    private DrlReconciliationResponse() {}

    public record QueueRow(String attemptId, String phase, String state, String startedAt, String updatedAt,
                           boolean anomaly, List<String> allowedActions) {}
    public record Queue(List<QueueRow> items, DrlPaging page, List<String> allowedActions, Map<String, Object> meta) {}
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record AttemptDetail(String attemptId, String phase, String state, String startedAt, String updatedAt,
                                boolean anomaly, List<String> allowedActions, String fence, String evidenceRef,
                                String recoveryStatus) {}
    public record DecisionResult(String attemptId, String action, String state, String decidedAt) {}
    public record View(AttemptDetail detail, String etag) {}
    public record Outcome(DecisionResult result, int status, boolean replayed) {}
}
