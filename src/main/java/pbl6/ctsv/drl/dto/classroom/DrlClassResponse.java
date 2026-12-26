package pbl6.ctsv.drl.dto.classroom;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.util.List;
import pbl6.ctsv.drl.dto.DrlPaging;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.dto.form.DrlFormResponse;

public final class DrlClassResponse {
    private DrlClassResponse() {}
    public record Meta(String moduleCode, String scope) {}
    public record Collection<T>(List<T> items, DrlPaging page, List<String> allowedActions, Meta meta) {}
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Handover(String dossierCreatedAt, String submittedAt, String facultySignedAt,
                           String advisorMinutes, String advisorSummary,
                           String leaderMinutes, String leaderSummary) {}
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record ClassItem(String classRoundId, String roundId, String semesterId, String classId, String facultyId,
                            String classCode, String className, String facultyName, String semesterName,
                            String roundCode, String roundName, RoundStatus roundStatus, String classLeaderName,
                            String advisorName, String selfStartAt, String commonSelfDeadline, String classStartAt,
                            String classDeadline, String classLockedAt, boolean advisorConfirmed,
                            String advisorConfirmedAt, long studentCount, long selfConfirmedCount,
                            Long classScoredCount, Long expiredUnconfirmedCount, Long completedCount, Long blockerCount,
                            boolean scoreVisible, boolean lockOverviewAvailable, String serverTime,
                            List<String> readRoles, String semesterCode, String publishedAt, Handover handover,
                            List<String> allowedActions) {}
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record BallotItem(String ballotId, String classRoundId, String studentId, String studentName,
                             String studentCode, boolean selfConfirmed, String selfConfirmedAt,
                             String effectiveSelfDeadline, boolean extendedDeadline, String selfTotal,
                             Boolean classScored, String classScoredAt, String classTotal, String lockedClassTotal,
                             String lockedClassScoreSource, String officeTotal, String finalScore,
                             String classRating, String finalRating, boolean published, List<String> blockingReasons, List<String> allowedActions) {}
    public record Score(String criterionId, String selfScore, String classScore) {}
    public record Detail(@JsonUnwrapped BallotItem ballot, ClassItem classContext, DrlFormResponse.Detail form,
                         List<Score> scores, String serverTime) {}
}
