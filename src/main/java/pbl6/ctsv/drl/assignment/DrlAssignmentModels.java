package pbl6.ctsv.drl.assignment;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;
import pbl6.ctsv.drl.round.DrlRoundModels.RoundStatus;

final class DrlAssignmentModels {
    private DrlAssignmentModels() {}

    record Scope(long facultyRoundId, long facultyId, Long representativeStaffId,
                 Long classRoundId, Long evaluationClassId, Long leaderStudentId, Long advisorStaffId,
                 long ballotCount, boolean advisorConfirmed, Instant advisorConfirmedAt,
                 boolean submitted, boolean facultySigned, boolean hasDocuments, boolean hasSummary) {}

    record Round(long id, long semesterId, RoundStatus status) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    record Person(String id, String code, String name, List<String> allowedActions) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    record Position(Person assigned, Person suggested, String issue, String blockedBy, List<String> allowedActions) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    record Classroom(String roundId, RoundStatus status, String classRoundId, String facultyRoundId,
                     String evaluationClassId, String name, long ballotCount, boolean advisorConfirmed,
                     String advisorConfirmedAt, Position leader, Position advisor, List<String> allowedActions) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    record Faculty(String roundId, RoundStatus status, String facultyRoundId, String facultyId,
                   String name, Position representative, List<String> allowedActions) {}

    record Overview(String roundId, RoundStatus status, long ballotCount, List<Faculty> facultyScopes,
                    List<Classroom> classScopes, List<String> allowedActions) {}
}
