package pbl6.ctsv.drl.dto.roster;

import java.util.List;
import java.util.Map;
import pbl6.ctsv.drl.dto.roster.DrlRosterFilter.Filter;

public final class DrlRosterRequest {
    private DrlRosterRequest() {}

    public enum Mode { ALL_FILTERED, CLASSES_IN_FILTER, STUDENTS }

    public record Selection(Mode mode, Filter filter, List<Long> evaluationClassIds, List<Long> studentIds) {
        public Selection {
            evaluationClassIds = normalizedIds(evaluationClassIds);
            studentIds = normalizedIds(studentIds);
        }

        private static List<Long> normalizedIds(List<Long> ids) {
            return ids == null ? List.of() : ids.stream().distinct().sorted().toList();
        }
    }

    public enum Operation { ADD_STUDENTS, EDIT_DRAFT }

    public record Edit(List<Long> addStudentIds, List<Long> removeBallotIds, String reason) {
        public Edit {
            addStudentIds = addStudentIds.stream().distinct().sorted().toList();
            removeBallotIds = removeBallotIds.stream().distinct().sorted().toList();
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
