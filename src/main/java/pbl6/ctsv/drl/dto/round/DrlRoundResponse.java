package pbl6.ctsv.drl.dto.round;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.util.List;
import pbl6.ctsv.drl.dto.DrlPaging;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;

public final class DrlRoundResponse {
    private DrlRoundResponse() {}

    public record BulkDeadlineResult(String roundId, int selectedCount, int confirmedCount, int lockedCount,
                                     int unchangedCount, int eligibleCount, int updatedCount) {}

    public record Receipt(String roundId) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Meta(String moduleCode, String scope, String roundId, List<Integer> academicYears) {}
    public record Collection<T>(List<T> items, DrlPaging page, List<String> allowedActions, Meta meta) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record RoundItem(String roundId, String roundCode, String title, String semesterId,
                            String semesterCode, String semesterName, String formVersionId,
                            String formCode, int formVersion, String formTitle,
                            RoundStatus status, String publishedAt, List<String> allowedActions,
                            @JsonInclude(JsonInclude.Include.NON_NULL) WireSchedule schedule,
                            @JsonInclude(JsonInclude.Include.NON_NULL) Scope scope,
                            @JsonInclude(JsonInclude.Include.NON_NULL) Totals totals) {}

    public record Totals(long studentCount, int classCount, int facultyCount) {}

    public record Scope(long studentCount, int classCount, int facultyCount, int missingCount) {
        public static final Scope EMPTY = new Scope(0, 0, 0, 0);
    }

    public record WireSchedule(String selfStartAt, String commonSelfDeadline, String classStartAt,
                               String classDeadline) {}

    public record RoundDetail(@JsonUnwrapped RoundItem round,
                              @JsonInclude(JsonInclude.Include.NON_NULL) String scheduleTag) {}

    public record SemesterItem(String semesterId, String semesterCode, String semesterName, boolean occupied,
                               List<String> allowedActions) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record DeadlineDetail(String roundId, String classRoundId, String evaluationClassId,
                                 String evaluationClassName, String ballotId, String studentId,
                                 String studentCode, String studentName, boolean selfConfirmed,
                                 String classLockedAt, String commonSelfDeadline, String classDeadline,
                                 String extendedSelfDeadline, String effectiveSelfDeadline,
                                 List<String> allowedActions) {}
}
