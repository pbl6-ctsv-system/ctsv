package pbl6.ctsv.drl.assignment;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import pbl6.ctsv.drl.assignment.DrlAssignmentModels.Person;
import pbl6.ctsv.drl.assignment.DrlAssignmentModels.Scope;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.reference.DrlReferenceData.EvaluationClass;
import pbl6.ctsv.drl.roster.DrlAssignmentValidator;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StaffReferenceSource.FacultyPosition;
import pbl6.ctsv.foundation.api.StaffReferenceSource.Staff;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ManagingUnit;
import pbl6.ctsv.foundation.api.StudentReferenceSource.StudentIdentity;
import pbl6.ctsv.foundation.api.StudentReferenceSource.TrainingClass;

/** Loads current eligibility separately from the identities attached to the round. */
final class DrlAssignmentSources {
    private static final int CLASS_PAGE_SIZE = 100;

    record Choice(Person assigned, Person suggested, String issue) {}

    record Facts(Map<Long, TrainingClass> classes, Map<Long, ManagingUnit> faculties,
                 Map<Long, StudentIdentity> students, Map<Long, Staff> staff, Current current) {
        String className(long classId) {
            var item = classes.get(classId);
            return item == null ? null : item.name();
        }

        String facultyName(long facultyId) {
            var item = faculties.get(facultyId);
            return item == null ? null : item.name();
        }

        boolean scopeChanged(long classId) {
            return current != null && current.changedClasses().contains(classId);
        }

        Choice leader(Scope scope) {
            Long id = scope.leaderStudentId();
            Person assigned = student(id);
            if (current == null || scopeChanged(scope.evaluationClassId())) {
                return historicalOrChanged(assigned);
            }
            if (id == null) {
                return new Choice(null, student(current.suggestedLeaders().get(scope.evaluationClassId())), "MISSING");
            }
            boolean valid = DrlAssignmentValidator.belongsToClass(current.leaders().get(id), scope.evaluationClassId());
            return new Choice(assigned, null, valid ? null : "INVALID");
        }

        Choice advisor(Scope scope) {
            Long id = scope.advisorStaffId();
            Person assigned = employee(id);
            if (current == null || scopeChanged(scope.evaluationClassId())) {
                return historicalOrChanged(assigned);
            }
            if (id == null) {
                var teacher = current.suggestedAdvisors().get(scope.evaluationClassId());
                var serving = teacher == null ? null : current.serving().get(teacher.id());
                boolean eligible = DrlAssignmentValidator.employedAt(teacher, scope.facultyId())
                        && DrlAssignmentValidator.employedAt(serving, scope.facultyId());
                return new Choice(null, eligible ? person(serving.id(), serving) : null, "MISSING");
            }
            boolean valid = DrlAssignmentValidator.employedAt(current.serving().get(id), scope.facultyId());
            return new Choice(assigned, null, valid ? null : "INVALID");
        }

        Choice representative(Scope scope) {
            Long id = scope.representativeStaffId();
            Person assigned = employee(id);
            if (current == null) {
                return new Choice(assigned, null, null);
            }
            if (id == null) {
                var deans = current.deans().getOrDefault(scope.facultyId(), List.of());
                Staff dean = deans.size() == 1 ? deans.getFirst() : null;
                return new Choice(null, dean == null ? null : person(dean.id(), dean), "MISSING");
            }
            boolean valid = DrlAssignmentValidator.representsFaculty(current.serving().get(id), scope.facultyId());
            return new Choice(assigned, null, valid ? null : "INVALID");
        }

        private Choice historicalOrChanged(Person assigned) {
            return new Choice(assigned, null, current == null ? null : "SCOPE_CHANGED");
        }

        private Person student(Long id) {
            if (id == null) {
                return null;
            }
            var row = students.get(id);
            return new Person(id.toString(), row == null ? null : row.mssv(), row == null ? null : row.fullName(), List.of());
        }

        private Person employee(Long id) {
            return id == null ? null : person(id, staff.get(id));
        }

        private static Person person(long id, Staff row) {
            return new Person(Long.toString(id), row == null ? null : row.code(),
                    row == null ? null : row.fullName(), List.of());
        }
    }

    private record Current(Set<Long> changedClasses, Map<Long, EvaluationClass> leaders,
                           Map<Long, Staff> serving, Map<Long, Long> suggestedLeaders,
                           Map<Long, Staff> suggestedAdvisors, Map<Long, List<Staff>> deans) {}

    private final DrlReferenceData references;
    private final StudentReferenceSource students;
    private final StaffReferenceSource staff;

    DrlAssignmentSources(DrlReferenceData references, StudentReferenceSource students, StaffReferenceSource staff) {
        this.references = references;
        this.students = students;
        this.staff = staff;
    }

    Facts load(VerifiedSourceContext source, long semesterId, boolean draft, List<Scope> scopes) {
        var classIds = scopes.stream().map(Scope::evaluationClassId).filter(Objects::nonNull).collect(Collectors.toSet());
        var facultyIds = scopes.stream().map(Scope::facultyId).collect(Collectors.toSet());
        var leaderIds = scopes.stream().map(Scope::leaderStudentId).filter(Objects::nonNull)
                .collect(Collectors.toCollection(HashSet::new));
        var staffIds = scopes.stream().flatMap(s -> Stream.of(s.advisorStaffId(), s.representativeStaffId()))
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Current current = source == null ? null : current(source, semesterId, draft, scopes, classIds, facultyIds, leaderIds);
        if (current != null) {
            leaderIds.addAll(current.suggestedLeaders().values());
        }
        return new Facts(students.classIdentities(classIds), students.unitIdentities(facultyIds),
                students.studentIdentities(leaderIds), staff.staffIdentities(staffIds), current);
    }

    private Current current(VerifiedSourceContext source, long semesterId, boolean draft, List<Scope> scopes,
                            Set<Long> classIds, Set<Long> facultyIds, Set<Long> leaderIds) {
        var units = currentUnits(source, classIds);
        Set<Long> changed = new HashSet<>();
        for (Scope scope : scopes) {
            Long id = scope.evaluationClassId();
            if (id != null && !Long.valueOf(scope.facultyId()).equals(units.get(id))) {
                changed.add(id);
            }
        }
        Map<Long, EvaluationClass> leaders = leaderIds.isEmpty() ? Map.of()
                : references.findEvaluationClasses(source, semesterId, List.copyOf(leaderIds)).students();
        var serving = staff.findServingStaff(source, facultyIds, EnumSet.allOf(FacultyPosition.class)).stream()
                .collect(Collectors.toUnmodifiableMap(Staff::id, Function.identity(), (first, duplicate) -> first));
        if (!draft) {
            return new Current(Set.copyOf(changed), leaders, serving, Map.of(), Map.of(), Map.of());
        }
        var deans = serving.values().stream()
                .filter(s -> s.present() && s.position() == FacultyPosition.TRUONG_KHOA && s.employingUnitId() != null)
                .collect(Collectors.groupingBy(Staff::employingUnitId));
        var suggestedLeaders = references.findSuggestedClassLeaders(source, semesterId, classIds);
        var advisors = references.findUniqueHomeroomTeachers(source, semesterId, classIds);
        return new Current(Set.copyOf(changed), leaders, serving, suggestedLeaders, advisors, deans);
    }

    boolean matchesFaculty(VerifiedSourceContext source, Scope scope) {
        var units = currentUnits(source, Set.of(scope.evaluationClassId()));
        return Long.valueOf(scope.facultyId()).equals(units.get(scope.evaluationClassId()));
    }

    private static boolean isFaculty(ManagingUnit unit) {
        return unit != null && DrlReferenceData.FACULTY_GROUP.equals(unit.groupCode());
    }

    private Map<Long, Long> currentUnits(VerifiedSourceContext source, Set<Long> classIds) {
        if (classIds.size() == 1) {
            var units = students.findManagingUnitsForClasses(source, List.copyOf(classIds));
            return units.size() == 1 && isFaculty(units.getFirst())
                    ? Map.of(classIds.iterator().next(), units.getFirst().id()) : Map.of();
        }
        // The multi-class unit lookup returns distinct units, losing the class-to-unit association.
        Map<Long, Long> result = new HashMap<>();
        Set<Long> pending = new HashSet<>(classIds);
        for (int page = 0; !pending.isEmpty(); page++) {
            var batch = students.findClasses(source, null, page, CLASS_PAGE_SIZE);
            for (var item : batch.items()) {
                if (pending.remove(item.id()) && item.present() && isFaculty(item.managingUnit())) {
                    result.put(item.id(), item.managingUnit().id());
                }
            }
            if ((page + 1L) * CLASS_PAGE_SIZE >= batch.totalElements()) {
                break;
            }
        }
        return result;
    }
}
