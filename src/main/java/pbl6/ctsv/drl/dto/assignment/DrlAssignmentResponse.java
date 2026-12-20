package pbl6.ctsv.drl.dto.assignment;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import pbl6.ctsv.drl.dto.DrlPaging;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.dto.roster.DrlRosterResponse.Option;
import pbl6.ctsv.drl.dto.round.DrlRoundResponse.WireSchedule;

public final class DrlAssignmentResponse {
    private DrlAssignmentResponse() {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record OptionsMeta(String moduleCode, String scope, String roundId, String role,
                              String classRoundId, String facultyRoundId) {}

    public record Options(List<Option> items, DrlPaging page, List<String> allowedActions,
                          OptionsMeta meta) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Person(String id, String code, String name, List<String> allowedActions) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Position(Person assigned, String issue, String blockedBy, List<String> allowedActions) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Classroom(String roundId, RoundStatus status, String classRoundId, String facultyRoundId,
                            String evaluationClassId, String name, long ballotCount, boolean hasCombinedStudents,
                            boolean advisorConfirmed,
                            String advisorConfirmedAt, Position leader, Position advisor, List<String> allowedActions) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Faculty(String roundId, RoundStatus status, String facultyRoundId, String facultyId,
                          String name, Position representative, List<String> allowedActions) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Opening(String title, String semesterCode, String semesterName, String formCode, int formVersion,
                          WireSchedule schedule, boolean expired, boolean started) {}

    public record Overview(String roundId, RoundStatus status, long ballotCount, List<Faculty> facultyScopes,
                           List<Classroom> classScopes, List<String> allowedActions,
                           @JsonInclude(JsonInclude.Include.NON_NULL) Opening opening) {}
}
