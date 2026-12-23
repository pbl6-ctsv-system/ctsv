package pbl6.ctsv.drl.service.assignment;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import pbl6.ctsv.drl.dto.assignment.DrlAssignmentResponse.Person;
import pbl6.ctsv.drl.dto.roster.DrlRosterFilter.Role;
import pbl6.ctsv.drl.reference.DrlReferenceData.AssignmentStaff;
import pbl6.ctsv.drl.reference.DrlReferenceData.EvaluationClass;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.repository.assignment.DrlAssignmentRepository.Scope;
import pbl6.ctsv.drl.service.roster.DrlAssignmentValidator;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.StaffReferenceSource.Staff;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ManagingUnit;
import pbl6.ctsv.foundation.api.StudentReferenceSource.StudentIdentity;
import pbl6.ctsv.foundation.api.StudentReferenceSource.TrainingClass;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

/** Loads current eligibility separately from the identities attached to the round. */
final class DrlAssignmentSources {
    private static final int CLASS_PAGE_SIZE = 100;

    private enum ScopeKind { OVERVIEW, CLASS_ONLY, FACULTY_ONLY }

    record Choice(Person assigned, String issue) {}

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

        AssignmentStaff serving() {
            return current == null ? null : current.serving();
        }

        Map<Long, EvaluationClass> leaders() {
            return current == null ? Map.of() : current.leaders();
        }

        Long assignedUser(Scope scope, Role role) {
            if (role == Role.LEADER) {
                var leader = scope.leaderStudentId() == null ? null : leaders().get(scope.leaderStudentId());
                return leader == null ? null : leader.userId();
            }
            Long id = assignedStaff(scope, role);
            var member = id == null ? null : staff.get(id);
            return member == null ? null : member.userId();
        }

        Choice leader(Scope scope) {
            Long id = scope.leaderStudentId();
            Person assigned = student(id);
            if (current == null || scopeChanged(scope.evaluationClassId())) {
                return historicalOrChanged(assigned);
            }
            if (id == null) {
                return new Choice(null, "MISSING");
            }
            boolean valid = DrlAssignmentValidator.belongsToClass(current.leaders().get(id), scope.evaluationClassId());
            return new Choice(assigned, valid ? null : "INVALID");
        }

        Choice advisor(Scope scope) {
            Long id = scope.advisorStaffId();
            Person assigned = employee(id);
            if (current == null || scopeChanged(scope.evaluationClassId())) {
                return historicalOrChanged(assigned);
            }
            if (id == null) {
                return new Choice(null, "MISSING");
            }
            boolean valid = current.serving().canAdvise(scope.evaluationClassId(), id);
            return new Choice(assigned, valid ? null : "INVALID");
        }

        Choice representative(Scope scope) {
            Long id = scope.representativeStaffId();
            Person assigned = employee(id);
            if (current == null) {
                return new Choice(assigned, null);
            }
            if (id == null) {
                return new Choice(null, "MISSING");
            }
            boolean valid = DrlAssignmentValidator.representsFaculty(current.serving().facultyMembers().get(id), scope.facultyId());
            return new Choice(assigned, valid ? null : "INVALID");
        }

        private Choice historicalOrChanged(Person assigned) {
            return new Choice(assigned, current == null ? null : "SCOPE_CHANGED");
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

    private record Current(Set<Long> changedClasses, Map<Long, EvaluationClass> leaders, AssignmentStaff serving) {}

    private final DrlReferenceData references;
    private final StudentReferenceSource students;
    private final StaffReferenceSource staff;

    DrlAssignmentSources(DrlReferenceData references, StudentReferenceSource students, StaffReferenceSource staff) {
        this.references = references;
        this.students = students;
        this.staff = staff;
    }

    static Long assignedStaff(Scope scope, Role role) {
        return switch (role) {
            case LEADER -> null;
            case ADVISOR -> scope.advisorStaffId();
            case REPRESENTATIVE -> scope.representativeStaffId();
        };
    }

    /** The options endpoint only needs the current recipient's login before it searches for candidates. */
    Long assignedUser(VerifiedSourceContext source, long semesterId, Scope scope, Role role) {
        if (role == Role.LEADER) {
            Long id = scope.leaderStudentId();
            var leader = id == null ? null : references.findEvaluationClasses(source, semesterId, List.of(id)).students().get(id);
            return leader == null ? null : leader.userId();
        }
        Long id = assignedStaff(scope, role);
        var member = id == null ? null : staff.staffIdentities(Set.of(id)).get(id);
        return member == null ? null : member.userId();
    }

    Facts load(VerifiedSourceContext source, long semesterId, List<Scope> scopes) {
        return load(source, semesterId, scopes, ScopeKind.OVERVIEW, null);
    }

    Facts loadClass(VerifiedSourceContext source, long semesterId, Scope scope) {
        return loadClass(source, semesterId, scope, null);
    }

    Facts loadClass(VerifiedSourceContext source, long semesterId, Scope scope,
                    AssignmentStaff preloadedServing) {
        return load(source, semesterId, List.of(scope), ScopeKind.CLASS_ONLY, preloadedServing);
    }

    Facts loadFaculty(VerifiedSourceContext source, long semesterId, List<Scope> scopes) {
        return loadFaculty(source, semesterId, scopes, null);
    }

    Facts loadFaculty(VerifiedSourceContext source, long semesterId, List<Scope> scopes,
                      AssignmentStaff preloadedServing) {
        return load(source, semesterId, scopes, ScopeKind.FACULTY_ONLY, preloadedServing);
    }

    private Facts load(VerifiedSourceContext source, long semesterId, List<Scope> scopes,
                       ScopeKind kind, AssignmentStaff preloadedServing) {
        boolean includeClasses = kind != ScopeKind.FACULTY_ONLY;
        boolean includeFaculties = kind != ScopeKind.CLASS_ONLY;
        Set<Long> classIds = includeClasses ? scopes.stream().map(Scope::evaluationClassId)
                .filter(Objects::nonNull).collect(Collectors.toSet()) : Set.of();
        Set<Long> facultyIds = includeFaculties
                ? scopes.stream().map(Scope::facultyId).collect(Collectors.toSet()) : Set.of();
        Set<Long> leaderIds = includeClasses ? scopes.stream().map(Scope::leaderStudentId)
                .filter(Objects::nonNull).collect(Collectors.toSet()) : Set.of();
        Set<Long> staffIds = scopes.stream().flatMap(s -> switch (kind) {
                    case OVERVIEW -> Stream.of(s.advisorStaffId(), s.representativeStaffId());
                    case CLASS_ONLY -> Stream.of(s.advisorStaffId());
                    case FACULTY_ONLY -> Stream.of(s.representativeStaffId());
                })
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Current current = source == null ? null
                : current(source, semesterId, scopes, classIds, leaderIds, preloadedServing);
        return new Facts(classIds.isEmpty() ? Map.of() : students.classIdentities(classIds),
                facultyIds.isEmpty() ? Map.of() : students.unitIdentities(facultyIds),
                leaderIds.isEmpty() ? Map.of() : students.studentIdentities(leaderIds),
                staffIds.isEmpty() ? Map.of() : staff.staffIdentities(staffIds), current);
    }

    private Current current(VerifiedSourceContext source, long semesterId, List<Scope> scopes,
                            Set<Long> classIds, Set<Long> leaderIds, AssignmentStaff preloadedServing) {
        Set<Long> changed = new HashSet<>();
        if (!classIds.isEmpty()) {
            var units = currentUnits(source, classIds);
            for (Scope scope : scopes) {
                Long id = scope.evaluationClassId();
                if (id != null && !Long.valueOf(scope.facultyId()).equals(units.get(id))) {
                    changed.add(id);
                }
            }
        }
        Map<Long, EvaluationClass> leaders = leaderIds.isEmpty() ? Map.of()
                : references.findEvaluationClasses(source, semesterId, List.copyOf(leaderIds)).students();
        var serving = preloadedServing != null ? preloadedServing
                : references.assignmentStaff(source, semesterId, classIds);
        return new Current(Set.copyOf(changed), leaders, serving);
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
            if (batch.items().isEmpty() || (page + 1L) * CLASS_PAGE_SIZE >= batch.totalElements()) {
                break;
            }
        }
        return result;
    }
}
