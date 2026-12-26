package pbl6.ctsv.drl.dto.adjustment;

import java.util.List;
import pbl6.ctsv.drl.dto.DrlPaging;

public final class DrlAdjustmentResponse {
    private DrlAdjustmentResponse() {}

    public record Meta(String moduleCode, String scope, String roundId) {}
    public record Collection<T>(List<T> items, DrlPaging page, List<String> allowedActions, Meta meta) {
        public Collection(List<T> items, DrlPaging page, long roundId) {
            this(items, page, List.of(), new Meta("DRL", "QUAN_LY", Long.toString(roundId)));
        }
    }

    public record LookupClass(String classRoundId, String classCode, String className,
                              String facultyRoundId, String facultyName) {}
    public record LookupMeta(String moduleCode, String scope, String roundId, String maxScore, boolean published,
                             int eligibleCount, long adjustedCount, List<LookupClass> classes) {}
    public record Lookup(List<Score> items, DrlPaging page, List<String> allowedActions, LookupMeta meta) {}

    public record Score(String ballotId, String classRoundId, String studentId, String studentCode, String studentName,
                        String classTotal, String lockedClassTotal, String lockedClassScoreSource, String classRating,
                        String officeTotal, String finalScore, String finalRating, boolean published,
                        List<String> allowedActions) {}

    public record Entry(String adjustmentId, String ballotId, int adjustmentNumber, String previousScore,
                        String finalScore, String previousRating, String finalRating, String reason,
                        String supportingFileId, String actorId, String adjustedAt, List<String> allowedActions) {}

    public record Receipt(Entry entry, boolean replayed) {}
    public record Upload(String supportingFileId, String fileName, String size, String sha256, String contentType) {}
    public record UploadReceipt(Upload file, boolean replayed) {}
}
