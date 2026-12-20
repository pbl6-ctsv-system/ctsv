package pbl6.ctsv.drl.roster;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Map;
import pbl6.ctsv.drl.support.DrlPaging;

import static pbl6.ctsv.drl.support.DrlWire.id;

public final class DrlRosterModels {
    private DrlRosterModels() {}

    public enum Mode { ALL_FILTERED, CLASSES_IN_FILTER, STUDENTS }
    public enum FilterKind { FACULTY, EVALUATION_CLASS, COHORT }
    public enum Role { LEADER, ADVISOR, REPRESENTATIVE }
    public enum AdvisorScope { MANAGING_FACULTY, ALL_FACULTIES }
    public enum ClassType { REGULAR, COMBINED }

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

    public record Filter(Long facultyId, Long evaluationClassId, Long cohortId, String curriculumType,
                         ClassType classType) {
        Filter without(FilterKind kind) {
            return new Filter(kind == FilterKind.FACULTY ? null : facultyId,
                    kind == FilterKind.EVALUATION_CLASS ? null : evaluationClassId,
                    kind == FilterKind.COHORT ? null : cohortId, curriculumType, classType);
        }
    }

    public record Selection(Mode mode, Filter filter, List<Long> evaluationClassIds, List<Long> studentIds) {
        public Selection {
            evaluationClassIds = normalizedIds(evaluationClassIds);
            studentIds = normalizedIds(studentIds);
        }

        private static List<Long> normalizedIds(List<Long> ids) {
            return ids == null ? List.of() : ids.stream().distinct().sorted().toList();
        }
    }

    public record ClassAssignment(Long leaderStudentId, Long advisorStaffId) {}
    public record FacultyAssignment(Long representativeStaffId) {}

    public record Command(Selection selection, Map<Long, ClassAssignment> classAssignments,
                          Map<Long, FacultyAssignment> facultyAssignments) {
        public Command {
            classAssignments = Map.copyOf(classAssignments);
            facultyAssignments = Map.copyOf(facultyAssignments);
        }
    }

    static <T> Collection<T> collection(long roundId, List<T> items, int page, int size, long total,
                                        List<String> actions, Map<String, Long> counts) {
        return new Collection<>(items, DrlPaging.of(page, size, total),
                actions, new Meta("DRL", "QUAN_LY", id(roundId), counts));
    }
}
