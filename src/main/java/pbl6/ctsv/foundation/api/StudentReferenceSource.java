package pbl6.ctsv.foundation.api;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;

/** Read-only Foundation projections using CTSV IDs and the caller's local transaction. */
public interface StudentReferenceSource {
    String CURRICULUM_UNSPECIFIED = "UNSPECIFIED";

    record Cohort(long id, String code, String admissionYear, boolean present) {}

    record CohortPage(List<Cohort> items, int page, int size, long totalElements) {
        public CohortPage {
            items = List.copyOf(items);
        }
    }

    record TrainingClass(long id, String code, String name) {}

    /** Unit linked by the class's managing-unit FK. */
    record ManagingUnit(long id, String code, String name, String groupCode) {
        public ManagingUnit(long id, String code, String name) {
            this(id, code, name, null);
        }
    }

    record ClassReference(long id, String code, String name, ManagingUnit managingUnit) {}

    /** The original class may be missing. Combined classes are distinct by CTSV class ID. */
    record StudentClassFacts(long studentId, String mssv, String fullName, Long userId,
                             ClassReference trainingClass, List<ClassReference> effectiveCombinedClasses) {
        public StudentClassFacts {
            effectiveCombinedClasses = List.copyOf(effectiveCombinedClasses);
        }
    }

    record ClassSummary(long id, String code, String name, boolean present,
                        ManagingUnit managingUnit, String sourceCombinedClassFlag) {
        /** Null means the source has not provided the flag. */
        public Boolean combinedClass() {
            return sourceCombinedClassFlag == null ? null : "1".equals(sourceCombinedClassFlag);
        }
    }

    record ClassPage(List<ClassSummary> items, int page, int size, long totalElements) {
        public ClassPage {
            items = List.copyOf(items);
        }
    }

    record Program(long id, String code, String name, String curriculumType) {}

    enum AcademicLoadStatus { MISSING, NULL, ZERO, POSITIVE, NEGATIVE, MULTIPLE }

    /** A present row can have a null load. Multiple current rows require verification. */
    record AcademicLoad(AcademicLoadStatus status, BigDecimal registeredCourseLoad) {}

    /** Nullable relationships describe the student's current source profile. */
    record Student(long id, String mssv, String fullName, Long userId, boolean present,
                   TrainingClass trainingClass, Cohort cohort, Program program, AcademicLoad academicLoad) {}

    enum ClassStatus { RESOLVED, NO_TRAINING_CLASS, MULTIPLE_COMBINED }

    enum SemesterStatus { PRESENT, ABSENT_FROM_SOURCE, NOT_FOUND }

    /** Original training mode, evaluation unit group, placement type and eligibility gate. */
    record ClassCriteria(String trainingMode, String managingUnitGroup, Boolean combined, boolean eligibleOnly) {
        public ClassCriteria(String trainingMode, String managingUnitGroup, Boolean combined) {
            this(trainingMode, managingUnitGroup, combined, false);
        }
    }

    /** Null class/student scope means unrestricted. An explicit empty scope selects nothing. */
    record CandidateFilter(long semesterId, Long cohortId, String curriculumType, Long facultyId,
                           Set<Long> classIds, Set<Long> studentIds,
                           Set<Long> markedStudentIds, Set<Long> excludedStudentIds, ClassCriteria criteria) {
        public CandidateFilter(long semesterId, Long cohortId, String curriculumType, Long facultyId,
                               Set<Long> classIds, Set<Long> studentIds,
                               Set<Long> markedStudentIds, Set<Long> excludedStudentIds) {
            this(semesterId, cohortId, curriculumType, facultyId, classIds, studentIds,
                    markedStudentIds, excludedStudentIds, new ClassCriteria(null, null, null));
        }

        public CandidateFilter {
            if (criteria == null) {
                throw new IllegalArgumentException("Expected class criteria");
            }
            if (semesterId <= 0 || (cohortId != null && cohortId <= 0) || (facultyId != null && facultyId <= 0)) {
                throw new IllegalArgumentException("Expected positive CTSV IDs");
            }
            if (curriculumType != null && !Set.of("CN", "KS", CURRICULUM_UNSPECIFIED).contains(curriculumType)) {
                throw new IllegalArgumentException("Unknown curriculum type");
            }
            classIds = classIds == null ? null : checkedIds(classIds);
            studentIds = studentIds == null ? null : checkedIds(studentIds);
            markedStudentIds = checkedIds(markedStudentIds);
            excludedStudentIds = checkedIds(excludedStudentIds);
        }

        private static Set<Long> checkedIds(Set<Long> ids) {
            if (ids == null || ids.stream().anyMatch(id -> id == null || id <= 0)) {
                throw new IllegalArgumentException("Expected positive CTSV IDs");
            }
            return Set.copyOf(ids);
        }
    }

    record Classification(AcademicLoadStatus academic, ClassStatus placement, boolean missingTrainingClass,
                          boolean missingFaculty, boolean marked) {}

    record Selection(long studentId, Long evaluationClassId, Long facultyId, Classification classification) {}

    record Candidate(Selection selection, String mssv, String fullName, Long trainingClassId, Long cohortId,
                     String curriculumType, BigDecimal registeredCourseLoad) {}

    record CandidatePage(List<Candidate> items, int page, int size, long totalElements,
                         Map<Classification, Long> counts) {
        public CandidatePage {
            items = List.copyOf(items);
            counts = Map.copyOf(counts);
        }
    }

    CandidatePage preview(VerifiedSourceContext context, CandidateFilter filter, int page, int size);

    List<Selection> select(VerifiedSourceContext context, CandidateFilter filter);

    AcademicSemesterSource.Page findSemesters(VerifiedSourceContext context, String query, int page, int size);

    SemesterStatus semesterStatus(VerifiedSourceContext context, long semesterId);

    /** The current training-class FK is display data only. Keep the attached class and unit separate. */
    record StudentIdentity(long id, String mssv, String fullName, Long trainingClassId) {}

    record SemesterIdentity(long id, String code, String name) {}

    Map<Long, StudentIdentity> studentIdentities(Set<Long> studentIds);

    Map<Long, TrainingClass> classIdentities(Set<Long> classIds);

    Map<Long, ManagingUnit> unitIdentities(Set<Long> unitIds);

    default Map<Long, SemesterIdentity> semesterIdentities(Set<Long> semesterIds) {
        return Map.of();
    }

    /** Searches by a literal code fragment, with zero-based pages and sizes from 1 to 100. */
    CohortPage findCohorts(VerifiedSourceContext context, String query, int page, int size);

    /** Searches class code or name literally, with zero-based pages and sizes from 1 to 100. */
    ClassPage findClasses(VerifiedSourceContext context, String query, int page, int size);

    /**
     * Lists distinct managing units for the caller's scoped CTSV class IDs, ordered by code then ID.
     * Classes with no managing-unit link, and IDs without a class, contribute no unit.
     */
    List<ManagingUnit> findManagingUnitsForClasses(VerifiedSourceContext context, List<Long> classIds);

    /**
     * Caller supplies an existing, source-present semester. The semester scopes only the academic load.
     * Students missing from Foundation are omitted. Duplicate IDs return one entry.
     */
    Map<Long, Student> findStudents(VerifiedSourceContext context, long semesterId, List<Long> studentIds);

    /** Reads class facts for known students in a delivered semester. Missing student IDs are omitted. */
    List<StudentClassFacts> findClassFacts(VerifiedSourceContext context, long semesterId, List<Long> studentIds);

    /**
     * Reads facts for students with the given training class or an effective assignment to it.
     * Each candidate includes all their effective combined classes in the semester.
     */
    List<StudentClassFacts> findClassRosterCandidates(VerifiedSourceContext context, long semesterId, long classId);

    /** All distinct LT student IDs per class, including conflicts. No access rights are implied. */
    Map<Long, List<Long>> findAssignedClassLeaders(VerifiedSourceContext context, long semesterId, Set<Long> classIds);

    static void validateStudentIds(List<Long> studentIds) {
        if (studentIds == null) {
            throw new IllegalArgumentException("Expected CTSV student IDs");
        }
        if (studentIds.stream().anyMatch(id -> id == null || id <= 0)) {
            throw new IllegalArgumentException("Student IDs must be positive");
        }
    }
}
