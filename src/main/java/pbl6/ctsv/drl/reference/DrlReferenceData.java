package pbl6.ctsv.drl.reference;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StaffReferenceSource.FacultyPosition;
import pbl6.ctsv.foundation.api.StaffReferenceSource.Staff;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ClassReference;
import pbl6.ctsv.foundation.api.StudentReferenceSource.SemesterStatus;
import pbl6.ctsv.foundation.api.StudentReferenceSource.StudentClassFacts;

/** Foundation facts used by DRL in the caller's local transaction. */
@Service
@ConditionalOnProperty(name = "ctsv.foundation.enabled", havingValue = "true")
public final class DrlReferenceData {
    public static final String FACULTY_GROUP = "199";
    public static final Set<String> REQUIRED_RESOURCES = Set.of(
            "units", "ethnicities", "nationalities", "localities", "plans", "cohorts", "national-majors",
            "staff", "programs", "classes", "students", "class-advisors", "class-officers", "academic-results",
            "conduct-class-assignments");

    public enum EvaluationClassStatus { RESOLVED, NO_TRAINING_CLASS, NEEDS_VERIFICATION }

    public record StudentBatch(SemesterStatus semesterStatus, Map<Long, StudentReferenceSource.Student> students) {
        public StudentBatch {
            students = Map.copyOf(students);
        }
    }

    public record EvaluationClass(long studentId, String mssv, String fullName, Long userId,
                                  ClassReference trainingClass, ClassReference evaluationClass,
                                  EvaluationClassStatus status) {}

    public record EvaluationClassBatch(SemesterStatus semesterStatus, Map<Long, EvaluationClass> students) {
        public EvaluationClassBatch {
            students = Map.copyOf(students);
        }
    }

    public record ClassRoster(SemesterStatus semesterStatus, List<EvaluationClass> members,
                              List<EvaluationClass> studentsNeedingVerification) {
        public ClassRoster {
            members = List.copyOf(members);
            studentsNeedingVerification = List.copyOf(studentsNeedingVerification);
        }
    }

    private final StudentReferenceSource students;
    private final StaffReferenceSource staff;
    private final FoundationSyncReadPort gate;

    public DrlReferenceData(StudentReferenceSource students, StaffReferenceSource staff, FoundationSyncReadPort gate) {
        this.students = students;
        this.staff = staff;
        this.gate = gate;
    }

    /** Call first in the business transaction, before reading or writing any data. */
    public VerifiedSourceContext openSnapshot() {
        return gate.acquireVerifiedSnapshotGate(REQUIRED_RESOURCES);
    }

    public List<Staff> findFacultyRepresentatives(VerifiedSourceContext context, long facultyId) {
        return staff.findServingStaff(context, Set.of(facultyId),
                Set.of(FacultyPosition.TRUONG_KHOA, FacultyPosition.PHO_TRUONG_KHOA));
    }

    public List<Staff> findHomeroomReplacementCandidates(VerifiedSourceContext context, long evaluationClassId, String query) {
        return staff.findStaffByClassManagingUnit(context, evaluationClassId, query);
    }

    /** Resolve source assignments before any unit-specific lookup. The caller checks the class scope. */
    public Map<Long, Staff> findUniqueHomeroomTeachers(VerifiedSourceContext context, long semesterId,
                                                       Set<Long> classIds) {
        return staff.findAssignedHomeroomTeachers(context, semesterId, classIds).entrySet().stream()
                .filter(entry -> entry.getValue().size() == 1)
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> entry.getValue().getFirst()));
    }

    /** Only an unambiguous assignment to the student's resolved evaluation class can be suggested. */
    public Map<Long, Long> findSuggestedClassLeaders(VerifiedSourceContext context, long semesterId, Set<Long> classIds) {
        var assignments = students.findAssignedClassLeaders(context, semesterId, classIds);
        var unique = assignments.values().stream().filter(ids -> ids.size() == 1)
                .map(List::getFirst).distinct().toList();
        if (unique.isEmpty()) {
            return Map.of();
        }
        return students.findClassFacts(context, semesterId, unique).stream()
                .map(DrlReferenceData::resolveEvaluationClass)
                .filter(row -> row.evaluationClass() != null)
                .filter(row -> List.of(row.studentId()).equals(assignments.get(row.evaluationClass().id())))
                .collect(Collectors.toUnmodifiableMap(row -> row.evaluationClass().id(), EvaluationClass::studentId));
    }

    public StudentBatch findStudents(VerifiedSourceContext context, long semesterId, List<Long> studentIds) {
        StudentReferenceSource.validateStudentIds(studentIds);
        var status = students.semesterStatus(context, semesterId);
        return new StudentBatch(status,
                status == SemesterStatus.PRESENT ? students.findStudents(context, semesterId, studentIds) : Map.of());
    }

    /** Resolves each student's evaluation class using Foundation data for a delivered semester. */
    public EvaluationClassBatch findEvaluationClasses(VerifiedSourceContext context, long semesterId, List<Long> studentIds) {
        StudentReferenceSource.validateStudentIds(studentIds);
        var status = students.semesterStatus(context, semesterId);
        if (status != SemesterStatus.PRESENT) {
            return new EvaluationClassBatch(status, Map.of());
        }
        var results = students.findClassFacts(context, semesterId, studentIds).stream()
                .map(DrlReferenceData::resolveEvaluationClass)
                .collect(Collectors.toMap(EvaluationClass::studentId, Function.identity()));
        return new EvaluationClassBatch(status, results);
    }

    /** Returns the confirmed roster and any candidates whose assignments conflict in the semester. */
    public ClassRoster findClassRoster(VerifiedSourceContext context, long semesterId, long classId) {
        if (classId <= 0) {
            throw new IllegalArgumentException("Expected a positive CTSV class ID");
        }
        var status = students.semesterStatus(context, semesterId);
        if (status != SemesterStatus.PRESENT) {
            return new ClassRoster(status, List.of(), List.of());
        }
        var candidates = students.findClassRosterCandidates(context, semesterId, classId).stream()
                .map(DrlReferenceData::resolveEvaluationClass)
                .toList();
        var members = candidates.stream()
                .filter(student -> student.evaluationClass() != null && student.evaluationClass().id() == classId)
                .toList();
        var studentsNeedingVerification = candidates.stream()
                .filter(student -> student.status() == EvaluationClassStatus.NEEDS_VERIFICATION)
                .toList();
        return new ClassRoster(status, members, studentsNeedingVerification);
    }

    private static EvaluationClass resolveEvaluationClass(StudentClassFacts student) {
        var combinedClasses = student.effectiveCombinedClasses();
        var trainingClass = student.trainingClass();
        if (combinedClasses.size() > 1) {
            return new EvaluationClass(student.studentId(), student.mssv(), student.fullName(), student.userId(),
                    trainingClass, null, EvaluationClassStatus.NEEDS_VERIFICATION);
        }
        var resolved = combinedClasses.isEmpty() ? trainingClass : combinedClasses.getFirst();
        var status = resolved == null ? EvaluationClassStatus.NO_TRAINING_CLASS : EvaluationClassStatus.RESOLVED;
        return new EvaluationClass(student.studentId(), student.mssv(), student.fullName(), student.userId(),
                trainingClass, resolved, status);
    }
}
