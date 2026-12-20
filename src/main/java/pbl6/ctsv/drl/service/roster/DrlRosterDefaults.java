package pbl6.ctsv.drl.service.roster;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import pbl6.ctsv.drl.reference.DrlReferenceData.AssignmentStaff;
import pbl6.ctsv.drl.reference.DrlReferenceData.EvaluationClass;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.repository.roster.DrlRosterWrites.NewClass;
import pbl6.ctsv.drl.repository.roster.DrlRosterWrites.NewFaculty;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.StaffReferenceSource.Staff;

/** Source suggestions are auto-saved for new draft scopes and only proposed to the manager for open rounds. */
final class DrlRosterDefaults {
    private DrlRosterDefaults() {}

    record Filled(List<NewFaculty> faculties, List<NewClass> classes, AssignmentStaff serving,
                  Map<Long, EvaluationClass> leaders) {}

    /** Pre-fills unambiguous source defaults for newly created DRAFT scopes without overriding explicit inputs. */
    static Filled resolve(DrlReferenceData references, VerifiedSourceContext source, long semesterId,
                          List<NewFaculty> faculties, List<NewClass> classes) {
        if (faculties.isEmpty() && classes.isEmpty()) {
            return new Filled(faculties, classes, null, null);
        }
        boolean needRep = faculties.stream().anyMatch(f -> f.representativeStaffId() == null);
        Set<Long> missingAdvisorClasses = classes.stream()
                .filter(c -> c.advisorStaffId() == null)
                .map(NewClass::evaluationClassId)
                .collect(Collectors.toSet());
        Set<Long> missingLeaderClasses = classes.stream()
                .filter(c -> c.leaderStudentId() == null)
                .map(NewClass::evaluationClassId)
                .collect(Collectors.toSet());
        if (!needRep && missingAdvisorClasses.isEmpty() && missingLeaderClasses.isEmpty()) {
            return new Filled(faculties, classes, null, null);
        }
        AssignmentStaff loadedStaff = null;
        if (needRep || !missingAdvisorClasses.isEmpty()) {
            Set<Long> allClassIds = classes.stream()
                    .map(NewClass::evaluationClassId)
                    .collect(Collectors.toSet());
            loadedStaff = references.assignmentStaff(source, semesterId, allClassIds);
        }
        AssignmentStaff serving = loadedStaff != null ? loadedStaff : AssignmentStaff.EMPTY;
        Map<Long, EvaluationClass> suggestedLeaders = missingLeaderClasses.isEmpty()
                ? Map.of()
                : references.findSuggestedClassLeaderDetails(source, semesterId, missingLeaderClasses);
        var filledFaculties = faculties.stream().map(faculty -> {
            if (faculty.representativeStaffId() != null) {
                return faculty;
            }
            Staff dean = serving.uniqueDean(faculty.facultyId());
            return new NewFaculty(faculty.facultyId(), dean == null ? null : dean.id());
        }).toList();
        var filledClasses = classes.stream().map(classroom -> {
            Long leaderId = classroom.leaderStudentId();
            if (leaderId == null) {
                var suggested = suggestedLeaders.get(classroom.evaluationClassId());
                leaderId = suggested == null ? null : suggested.studentId();
            }
            Long advisorId = classroom.advisorStaffId();
            if (advisorId == null) {
                var teacher = serving.uniqueAdvisor(classroom.evaluationClassId());
                advisorId = teacher == null ? null : teacher.id();
            }
            return new NewClass(classroom.evaluationClassId(), classroom.facultyId(), leaderId, advisorId);
        }).toList();
        Map<Long, EvaluationClass> preloadedLeaders = suggestedLeaders.isEmpty()
                ? null
                : suggestedLeaders.values().stream()
                        .collect(Collectors.toUnmodifiableMap(EvaluationClass::studentId, Function.identity()));
        return new Filled(filledFaculties, filledClasses, loadedStaff, preloadedLeaders);
    }
}
