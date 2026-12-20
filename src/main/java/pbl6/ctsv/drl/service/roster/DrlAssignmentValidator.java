package pbl6.ctsv.drl.service.roster;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongPredicate;
import java.util.stream.Collectors;
import pbl6.ctsv.drl.exception.DrlProblem.FieldIssue;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.reference.DrlReferenceData.AssignmentStaff;
import pbl6.ctsv.drl.reference.DrlReferenceData.EvaluationClass;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.StaffReferenceSource.FacultyPosition;
import pbl6.ctsv.foundation.api.StaffReferenceSource.Staff;

/** Checks assignment eligibility against one verified source snapshot. */
public final class DrlAssignmentValidator {
    public record ClassPeople(long evaluationClassId, Long leaderStudentId, Long advisorStaffId) {}
    public record FacultyPerson(long facultyId, Long representativeStaffId) {}

    private final DrlReferenceData references;

    public DrlAssignmentValidator(DrlReferenceData references) {
        this.references = references;
    }

    public void requireValid(VerifiedSourceContext source, long semesterId, boolean requireComplete,
                             List<ClassPeople> classes, List<FacultyPerson> faculties) {
        validate(source, semesterId, requireComplete, classes, faculties, false, null, null);
    }

    public void requireValid(VerifiedSourceContext source, long semesterId, boolean requireComplete,
                             List<ClassPeople> classes, List<FacultyPerson> faculties,
                             AssignmentStaff preloadedStaff, Map<Long, EvaluationClass> preloadedLeaders) {
        validate(source, semesterId, requireComplete, classes, faculties, false, preloadedStaff, preloadedLeaders);
    }

    /** PUT errors refer to the request fields, without the batch's source-ID prefixes. */
    public void requireValidEdit(VerifiedSourceContext source, long semesterId,
                                 List<ClassPeople> classes, List<FacultyPerson> faculties) {
        validate(source, semesterId, false, classes, faculties, true, null, null);
    }

    public void requireValidEdit(VerifiedSourceContext source, long semesterId,
                                 List<ClassPeople> classes, List<FacultyPerson> faculties,
                                 AssignmentStaff preloadedStaff, Map<Long, EvaluationClass> preloadedLeaders) {
        validate(source, semesterId, false, classes, faculties, true, preloadedStaff, preloadedLeaders);
    }

    private void validate(VerifiedSourceContext source, long semesterId, boolean requireComplete,
                          List<ClassPeople> classes, List<FacultyPerson> faculties, boolean edit,
                          AssignmentStaff preloadedStaff, Map<Long, EvaluationClass> preloadedLeaders) {
        var leaderIds = classes.stream().map(ClassPeople::leaderStudentId)
                .filter(Objects::nonNull).distinct().toList();
        Map<Long, EvaluationClass> leaders = resolveLeaders(source, semesterId, leaderIds, preloadedLeaders);
        var assignedClasses = classes.stream().filter(scope -> scope.advisorStaffId() != null)
                .map(ClassPeople::evaluationClassId).collect(Collectors.toSet());
        boolean noStaff = assignedClasses.isEmpty() && faculties.stream().noneMatch(f -> f.representativeStaffId() != null);
        AssignmentStaff serving;
        if (noStaff) {
            serving = AssignmentStaff.EMPTY;
        } else if (preloadedStaff != null) {
            serving = preloadedStaff;
        } else {
            serving = references.assignmentStaff(source, semesterId, assignedClasses);
        }
        var issues = new ArrayList<FieldIssue>();
        for (ClassPeople scope : classes) {
            String prefix = edit ? "" : "classAssignments." + scope.evaluationClassId() + ".";
            check(issues, prefix + "leaderStudentId", requireComplete, scope.leaderStudentId(),
                    id -> belongsToClass(leaders.get(id), scope.evaluationClassId()),
                    "Cần chọn lớp trưởng.", "Lớp trưởng phải thuộc lớp đánh giá của học kỳ.");
            check(issues, prefix + "advisorStaffId", requireComplete, scope.advisorStaffId(),
                    id -> serving.canAdvise(scope.evaluationClassId(), id),
                    "Cần chọn giáo viên chủ nhiệm.", "Chọn cán bộ đang công tác tại một Khoa hoặc GVCN nguồn của lớp trong học kỳ.");
        }
        for (FacultyPerson scope : faculties) {
            String prefix = edit ? "" : "facultyAssignments." + scope.facultyId() + ".";
            check(issues, prefix + "representativeStaffId",
                    requireComplete, scope.representativeStaffId(),
                    id -> representsFaculty(serving.facultyMembers().get(id), scope.facultyId()),
                    "Cần chọn đại diện Khoa.", "Đại diện phải là Trưởng hoặc Phó trưởng đang công tác tại Khoa.");
        }
        if (!issues.isEmpty()) {
            throw DrlProblem.invalidRosterAssignments(issues);
        }
    }

    private Map<Long, EvaluationClass> resolveLeaders(VerifiedSourceContext source, long semesterId,
                                                      List<Long> leaderIds,
                                                      Map<Long, EvaluationClass> preloadedLeaders) {
        if (leaderIds.isEmpty()) {
            return Map.of();
        }
        if (preloadedLeaders == null || preloadedLeaders.isEmpty()) {
            return references.findEvaluationClasses(source, semesterId, leaderIds).students();
        }
        var missing = leaderIds.stream().filter(id -> !preloadedLeaders.containsKey(id)).toList();
        if (missing.isEmpty()) {
            return preloadedLeaders;
        }
        var merged = new HashMap<Long, EvaluationClass>(preloadedLeaders);
        merged.putAll(references.findEvaluationClasses(source, semesterId, missing).students());
        return merged;
    }

    public static boolean belongsToClass(EvaluationClass student, long classId) {
        return student != null && student.evaluationClass() != null && student.evaluationClass().id() == classId;
    }

    private static boolean employedAt(Staff staff, long facultyId) {
        return staff != null && staff.present() && Long.valueOf(facultyId).equals(staff.employingUnitId());
    }

    public static boolean representsFaculty(Staff staff, long facultyId) {
        return employedAt(staff, facultyId) && (staff.position() == FacultyPosition.TRUONG_KHOA
                || staff.position() == FacultyPosition.PHO_TRUONG_KHOA);
    }

    private static void check(List<FieldIssue> issues, String field, boolean required, Long id,
                              LongPredicate eligible, String missing, String invalid) {
        if (id == null) {
            if (required) {
                issues.add(new FieldIssue(field, true, missing));
            }
        } else if (!eligible.test(id)) {
            issues.add(new FieldIssue(field, false, invalid));
        }
    }
}
