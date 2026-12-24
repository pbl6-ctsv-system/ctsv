package pbl6.ctsv.drl.dto.results;

import java.util.List;
import java.util.Map;
import pbl6.ctsv.drl.dto.DrlPaging;

public final class DrlResults {
    private DrlResults() {}

    public record Page<T>(List<T> items, DrlPaging page, List<String> allowedActions, Map<String, Object> meta) {}
    public record Semester(String semesterId, String semesterCode, String semesterName, List<String> allowedActions) {}
    public record Bucket(String label, long count, long denominator, String percentage, String roundingNote) {}
    public record SemesterResult(String roundId, String classRoundId, String classCode, String studentId,
                                 String studentCode, String studentName, String finalScore, String finalRating,
                                 boolean published, List<String> allowedActions) {}
    public record Result(String roundId, String classRoundId, String classCode, String ballotId, String studentId,
                         String studentCode, String studentName, String selfTotal, String classTotal,
                         String lockedClassTotal, String lockedClassScoreSource, String classRating, String officeTotal,
                         String finalScore, String finalRating, boolean published, List<String> allowedActions) {}
    public record Criterion(String criterionId, String content, String selfScore, String classScore) {}
    public record Detail(Result result, List<Criterion> scores, List<String> allowedActions) {}
    public record Progress(String roundId, String roundCode, String facultyRoundId, String facultyName,
                           String classRoundId, String classCode, String className, long studentCount,
                           long selfConfirmedCount, long classScoredCount, boolean locked, int signedCount,
                           boolean advisorConfirmed, String advisorConfirmedAt,
                           String submittedAt, String facultySignedAt, String confirmedAt, List<String> allowedActions) {}
}
