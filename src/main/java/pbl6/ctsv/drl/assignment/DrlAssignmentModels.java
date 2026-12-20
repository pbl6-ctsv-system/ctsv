package pbl6.ctsv.drl.assignment;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;
import pbl6.ctsv.drl.round.DrlRoundReader.WireSchedule;
import pbl6.ctsv.drl.support.DrlWire.RoundStatus;

final class DrlAssignmentModels {
    private DrlAssignmentModels() {}

    record Scope(long facultyRoundId, long facultyId, Long representativeStaffId,
                 Long classRoundId, Long evaluationClassId, Long leaderStudentId, Long advisorStaffId,
                 long ballotCount, boolean hasCombinedStudents, boolean advisorConfirmed, Instant advisorConfirmedAt,
                 boolean submitted, boolean facultySigned, boolean facultySubmitted,
                 boolean hasDocuments, boolean hasSummary) {}

    record Round(long id, long semesterId, RoundStatus status) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    record Person(String id, String code, String name, List<String> allowedActions) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    record Position(Person assigned, String issue, String blockedBy, List<String> allowedActions) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    record Classroom(String roundId, RoundStatus status, String classRoundId, String facultyRoundId,
                     String evaluationClassId, String name, long ballotCount, boolean hasCombinedStudents,
                     boolean advisorConfirmed,
                     String advisorConfirmedAt, Position leader, Position advisor, List<String> allowedActions) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    record Faculty(String roundId, RoundStatus status, String facultyRoundId, String facultyId,
                   String name, Position representative, List<String> allowedActions) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    record Opening(String title, String semesterCode, String semesterName, String formCode, int formVersion,
                   WireSchedule schedule, boolean expired, boolean started) {}

    record Overview(String roundId, RoundStatus status, long ballotCount, List<Faculty> facultyScopes,
                    List<Classroom> classScopes, List<String> allowedActions,
                    @JsonInclude(JsonInclude.Include.NON_NULL) Opening opening) {}
}
