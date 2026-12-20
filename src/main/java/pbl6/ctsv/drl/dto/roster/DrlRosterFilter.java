package pbl6.ctsv.drl.dto.roster;

public final class DrlRosterFilter {
    private DrlRosterFilter() {}

    public enum FilterKind { FACULTY, EVALUATION_CLASS, COHORT }
    public enum Role { LEADER, ADVISOR, REPRESENTATIVE }
    public enum AdvisorScope { MANAGING_FACULTY, ALL_FACULTIES }
    public enum ClassType { REGULAR, COMBINED }

    public record Filter(Long facultyId, Long evaluationClassId, Long cohortId, String curriculumType,
                         ClassType classType) {
        public Filter without(FilterKind kind) {
            return new Filter(kind == FilterKind.FACULTY ? null : facultyId,
                    kind == FilterKind.EVALUATION_CLASS ? null : evaluationClassId,
                    kind == FilterKind.COHORT ? null : cohortId, curriculumType, classType);
        }
    }
}
