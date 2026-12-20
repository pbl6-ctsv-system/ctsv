package pbl6.ctsv.drl.dto.roster;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import pbl6.ctsv.drl.dto.roster.DrlRosterFilter.ClassType;

/** Selection and history share a compact wire format, but read their membership independently. */
public record DrlRosterIndex(String roundId, List<Group> groups) {
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Group(String evaluationClassId, String evaluationClassName, String facultyId, String facultyName,
                        ClassType classType, String cohortId, String cohortCode, String curriculumType,
                        List<String> studentIds, List<String> ballotIds) {}
}
