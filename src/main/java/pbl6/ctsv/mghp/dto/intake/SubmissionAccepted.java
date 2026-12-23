package pbl6.ctsv.mghp.dto.intake;

import java.util.Map;

public record SubmissionAccepted(String applicationId, String submissionId, Map<String, Object> body, boolean replay) {
}
