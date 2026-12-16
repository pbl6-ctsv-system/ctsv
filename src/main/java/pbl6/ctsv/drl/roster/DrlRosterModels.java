package pbl6.ctsv.drl.roster;

import java.util.List;
import java.util.Map;

public final class DrlRosterModels {
    private DrlRosterModels() {}

    public enum Mode { ALL_FILTERED, CLASSES_IN_FILTER, STUDENTS }
    public enum FilterKind { FACULTY, EVALUATION_CLASS, COHORT }
    public enum Role { LEADER, ADVISOR, REPRESENTATIVE }

    public record Filter(Long facultyId, Long evaluationClassId, Long cohortId, String curriculumType) {}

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
}
