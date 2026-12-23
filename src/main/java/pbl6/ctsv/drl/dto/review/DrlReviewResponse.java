package pbl6.ctsv.drl.dto.review;

import java.util.List;
import pbl6.ctsv.drl.dto.DrlPaging;

public final class DrlReviewResponse {
    private DrlReviewResponse() {}

    public record ClassItem(String roundId, String classRoundId, String classCode, String className,
                            String facultySignedAt, String confirmedAt, Long confirmerId,
                            List<String> allowedActions) {}

    public record Collection(List<ClassItem> items, DrlPaging page, List<String> allowedActions) {}

    public record Detail(String roundId, String classRoundId, String classCode, String className,
                         int signedCount, int expectedSignedCount, String facultySignedAt,
                         PdfEvidence minutes, PdfEvidence summary, String confirmedAt,
                         Long confirmerId, List<String> allowedActions) {}

    public record PdfEvidence(String documentId, String fileId, String sha256, long size,
                              Integer pageCount, List<String> allowedActions) {}

    public record Confirmation(String classRoundId, String confirmedAt, Long confirmerId,
                               boolean replayed) {}
}
