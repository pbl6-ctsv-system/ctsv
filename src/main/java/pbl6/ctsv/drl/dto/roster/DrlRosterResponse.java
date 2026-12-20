package pbl6.ctsv.drl.dto.roster;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Map;
import pbl6.ctsv.drl.dto.DrlPaging;
import pbl6.ctsv.drl.dto.roster.DrlRosterFilter.ClassType;

import static pbl6.ctsv.drl.dto.DrlWire.id;

public final class DrlRosterResponse {
    private DrlRosterResponse() {}

    public record Collection<T>(List<T> items, DrlPaging page, List<String> allowedActions, Meta meta) {}

    public record Meta(String moduleCode, String scope, String roundId,
                       @JsonInclude(JsonInclude.Include.NON_NULL) Map<String, Long> countsByReason) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Option(String id, String code, String name, List<String> allowedActions,
                         @JsonInclude(JsonInclude.Include.NON_NULL) Boolean sourceAssigned,
                         @JsonInclude(JsonInclude.Include.NON_NULL) String description) {
        public Option(String id, String code, String name, List<String> allowedActions, Boolean sourceAssigned) {
            this(id, code, name, allowedActions, sourceAssigned, null);
        }

        public Option(String id, String code, String name, List<String> allowedActions) {
            this(id, code, name, allowedActions, null, null);
        }
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record RemovedScope(String id, String name) {}

    public record EditCheck(int addedCount, int removedCount, int studentCount, int classCount, int facultyCount,
                            List<RemovedScope> removedClasses, List<RemovedScope> removedFaculties, String changeToken) {}

    public record Saved(String body, boolean replayed) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Candidate(String studentId, String studentCode, String studentName, String trainingClassId,
                            String trainingClassName, String evaluationClassId, String evaluationClassName,
                            String facultyId, String facultyName, String cohortId, String curriculumType,
                            String reason, List<String> allowedActions) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record FacultyScope(String facultyId, String name, String facultyRoundId, String representativeStaffId,
                               Option suggestedRepresentative) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record ClassScope(String evaluationClassId, String name, String facultyId, String classRoundId,
                             String leaderStudentId, String advisorStaffId, Option suggestedLeader, Option suggestedAdvisor) {}

    public record Check(long consideredCount, long eligibleCount, long skippedCount, Map<String, Long> skippedByReason,
                        List<FacultyScope> facultyScopes, List<ClassScope> classScopes) {}

    public record Summary(String roundId, List<String> allowedActions, Map<String, Long> countsByReason,
                          List<ClassTotals> classes) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record ClassTotals(String evaluationClassId, String evaluationClassName, String facultyId, String facultyName,
                              List<String> eligibleStudentIds, long alreadyCount) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Ballot(String ballotId, String studentId, String studentCode, String studentName,
                         String classRoundId, String evaluationClassId, String evaluationClassName,
                         String facultyId, String facultyName, String trainingClassName, ClassType classType,
                         String cohortCode, String curriculumType,
                         @JsonInclude(JsonInclude.Include.NON_NULL) Boolean confirmed, List<String> allowedActions) {}

    public static <T> Collection<T> collection(long roundId, List<T> items, int page, int size, long total,
                                        List<String> actions, Map<String, Long> counts) {
        return new Collection<>(items, DrlPaging.of(page, size, total),
                actions, new Meta("DRL", "QUAN_LY", id(roundId), counts));
    }
}
