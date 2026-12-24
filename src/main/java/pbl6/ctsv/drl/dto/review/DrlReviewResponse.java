package pbl6.ctsv.drl.dto.review;

import java.util.List;
import java.util.Map;
import pbl6.ctsv.drl.dto.DrlPaging;

public final class DrlReviewResponse {
    private DrlReviewResponse() {}

    public record ClassItem(String roundId, String classRoundId, String classCode, String className,
                            String facultySignedAt, String confirmedAt, String confirmerId,
                            List<String> allowedActions) {
    }

    public record Collection(List<ClassItem> items, DrlPaging page, List<String> allowedActions, Map<String, Object> meta) {
        public Collection(List<ClassItem> items, DrlPaging page, List<String> allowedActions) {
            this(items, page, allowedActions, Map.of("moduleCode", "DRL", "scope", "QUAN_LY"));
        }
    }

    public record Detail(String roundId, String classRoundId, String classCode, String className,
                         int signedCount, int expectedSignedCount, String facultySignedAt,
                         PdfEvidence minutes, PdfEvidence summary, String confirmedAt,
                         String confirmerId, List<String> allowedActions) {
    }

    public record PdfEvidence(String documentId, String fileId, String fileName, String contentType,
                              String sha256, String size, Integer pageCount, List<String> allowedActions) {
    }

    public record Confirmation(String classRoundId, String confirmedAt, String confirmerId,
                               boolean replayed) {
    }
}
