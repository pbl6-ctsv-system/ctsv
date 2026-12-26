package pbl6.ctsv.drl.dto.results;

import java.util.List;
import java.util.Map;
import pbl6.ctsv.drl.dto.DrlPaging;

public final class DrlResults {
    private DrlResults() {}

    public record Page<T>(List<T> items, DrlPaging page, List<String> allowedActions, Map<String, Object> meta) {}
    public record Semester(String semesterId, String semesterCode, String semesterName, List<String> allowedActions) {}
    public record Bucket(String label, long count, long denominator, String percentage, String roundingNote) {}
    public record SemesterClass(String classRoundId, String classId, String classCode, String className,
                                String facultyId, String facultyName, String roundId, String roundCode, String roundName) {}
    public record Group(String facultyId, String classId, long total, List<Bucket> distribution) {}
    public record Statistics(String semesterId, long semesterTotal, String roundId, long scopeTotal, List<SemesterClass> catalog,
                             List<Bucket> distribution, List<Group> faculties,
                             List<Group> classes, List<String> allowedActions) {}
    public record SemesterResult(String roundId, String classRoundId, String classCode, String studentId,
                                 String studentCode, String studentName, String finalScore, String finalRating,
                                 boolean published, List<String> allowedActions) {}
    public record Result(String roundId, String classRoundId, String classCode, String ballotId, String studentId,
                         String studentCode, String studentName, String selfTotal, String classTotal,
                         String lockedClassTotal, String lockedClassScoreSource, String classRating, String officeTotal,
                         String finalScore, String finalRating, boolean published, List<String> allowedActions) {}
    public record Criterion(String criterionId, String content, String selfScore, String classScore) {}
    public record Detail(Result result, List<Criterion> scores, List<String> allowedActions) {}
    public record FacultyRound(String roundId, String roundCode, String title, String semesterId,
                               String semesterCode, String semesterName, String roundStatus, String publishedAt,
                               String facultyRoundId, String facultyName, long classCount, long studentCount, long pendingCount) {}
    public record Progress(String roundId, String roundCode, String facultyRoundId, String facultyName,
                           String classRoundId, String classCode, String className, long studentCount,
                           long selfConfirmedCount, long classScoredCount, boolean locked, int signedCount,
                           boolean advisorConfirmed, String advisorConfirmedAt,
                           String submittedAt, String facultySignedAt, String confirmedAt,
                           @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                           String roundStatus,
                           @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                           String minutesDocumentId,
                           @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                           String summaryDocumentId, List<String> allowedActions) {}
}
