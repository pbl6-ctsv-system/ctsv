package pbl6.ctsv.drl.roster;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.reference.DrlReferenceData.EvaluationClass;
import pbl6.ctsv.drl.web.DrlProblemAdvice;
import pbl6.ctsv.drl.web.DrlProblemAdvice.FieldIssue;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StaffReferenceSource.FacultyPosition;
import pbl6.ctsv.foundation.api.StaffReferenceSource.Staff;

/** Checks assignment eligibility against one verified source snapshot. */
public final class DrlAssignmentValidator {
    public record ClassPeople(long evaluationClassId, long facultyId, Long leaderStudentId, Long advisorStaffId) {}
    public record FacultyPerson(long facultyId, Long representativeStaffId) {}

    private final DrlReferenceData references;
    private final StaffReferenceSource staff;

    DrlAssignmentValidator(DrlReferenceData references, StaffReferenceSource staff) {
        this.references = references;
        this.staff = staff;
    }

    public void requireValid(VerifiedSourceContext source, long semesterId, boolean requireComplete,
                             List<ClassPeople> classes, List<FacultyPerson> faculties) {
        validate(source, semesterId, requireComplete, classes, faculties, false);
    }

    /** PUT errors refer to the request fields, without the batch's source-ID prefixes. */
    public void requireValidEdit(VerifiedSourceContext source, long semesterId,
                                 List<ClassPeople> classes, List<FacultyPerson> faculties) {
        validate(source, semesterId, false, classes, faculties, true);
    }

    private void validate(VerifiedSourceContext source, long semesterId, boolean requireComplete,
                          List<ClassPeople> classes, List<FacultyPerson> faculties, boolean edit) {
        var leaderIds = classes.stream().map(ClassPeople::leaderStudentId)
                .filter(java.util.Objects::nonNull).distinct().toList();
        Map<Long, EvaluationClass> leaders = leaderIds.isEmpty() ? Map.of()
                : references.findEvaluationClasses(source, semesterId, leaderIds).students();
        var serving = servingStaff(source, classes, faculties);
        var issues = new ArrayList<FieldIssue>();
        for (ClassPeople scope : classes) {
            String prefix = edit ? "" : "classAssignments." + scope.evaluationClassId() + ".";
            check(issues, prefix + "leaderStudentId", requireComplete, scope.leaderStudentId(),
                    id -> belongsToClass(leaders.get(id), scope.evaluationClassId()),
                    "Cần chọn lớp trưởng.", "Lớp trưởng phải thuộc lớp đánh giá của học kỳ.");
            check(issues, prefix + "advisorStaffId", requireComplete, scope.advisorStaffId(),
                    id -> employedAt(serving.get(id), scope.facultyId()),
                    "Cần chọn giáo viên chủ nhiệm.", "Giáo viên chủ nhiệm phải đang công tác tại Khoa quản lý.");
        }
        for (FacultyPerson scope : faculties) {
            String prefix = edit ? "" : "facultyAssignments." + scope.facultyId() + ".";
            check(issues, prefix + "representativeStaffId",
                    requireComplete, scope.representativeStaffId(),
                    id -> representsFaculty(serving.get(id), scope.facultyId()),
                    "Cần chọn đại diện Khoa.", "Đại diện phải là Trưởng hoặc Phó trưởng đang công tác tại Khoa.");
        }
        if (!issues.isEmpty()) {
            throw DrlProblemAdvice.invalidRosterAssignments(issues);
        }
    }

    private Map<Long, Staff> servingStaff(VerifiedSourceContext source, List<ClassPeople> classes,
                                         List<FacultyPerson> faculties) {
        Set<Long> unitIds = new HashSet<>();
        for (ClassPeople scope : classes) {
            if (scope.advisorStaffId() != null) {
                unitIds.add(scope.facultyId());
            }
        }
        for (FacultyPerson scope : faculties) {
            if (scope.representativeStaffId() != null) {
                unitIds.add(scope.facultyId());
            }
        }
        if (unitIds.isEmpty()) {
            return Map.of();
        }
        return staff.findServingStaff(source, unitIds, EnumSet.allOf(FacultyPosition.class)).stream()
                .collect(Collectors.toUnmodifiableMap(Staff::id, Function.identity()));
    }

    public static boolean belongsToClass(EvaluationClass student, long classId) {
        return student != null && student.evaluationClass() != null && student.evaluationClass().id() == classId;
    }

    public static boolean employedAt(Staff staff, long facultyId) {
        return staff != null && staff.present() && Long.valueOf(facultyId).equals(staff.employingUnitId());
    }

    public static boolean representsFaculty(Staff staff, long facultyId) {
        return employedAt(staff, facultyId) && (staff.position() == FacultyPosition.TRUONG_KHOA
                || staff.position() == FacultyPosition.PHO_TRUONG_KHOA);
    }

    private static void check(List<FieldIssue> issues, String field, boolean required, Long id,
                              java.util.function.LongPredicate eligible, String missing, String invalid) {
        if (id == null) {
            if (required) {
                issues.add(new FieldIssue(field, true, missing));
            }
        } else if (!eligible.test(id)) {
            issues.add(new FieldIssue(field, false, invalid));
        }
    }
}
