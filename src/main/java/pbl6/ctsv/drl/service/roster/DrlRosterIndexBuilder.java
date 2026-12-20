package pbl6.ctsv.drl.service.roster;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import pbl6.ctsv.drl.dto.roster.DrlRosterFilter.ClassType;
import pbl6.ctsv.drl.dto.roster.DrlRosterIndex.Group;
import pbl6.ctsv.drl.dto.roster.DrlRosterIndex;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

import static pbl6.ctsv.drl.dto.DrlWire.id;
import static pbl6.ctsv.drl.service.roster.DrlSavedRosterReader.className;
import static pbl6.ctsv.drl.service.roster.DrlSavedRosterReader.unitName;

final class DrlRosterIndexBuilder {
    private record Key(long classId, long facultyId, ClassType classType, Long cohortId,
                       String cohortCode, String curriculumType) {}

    private static final class Members {
        private final List<String> students = new ArrayList<>();
        private final List<String> ballots = new ArrayList<>();
    }

    static ClassType classType(Boolean combined) {
        return combined == null ? null : combined ? ClassType.COMBINED : ClassType.REGULAR;
    }

    static String curriculum(String raw) {
        return "CN".equals(raw) || "KS".equals(raw) ? raw : StudentReferenceSource.CURRICULUM_UNSPECIFIED;
    }

    private final Map<Key, Members> groups = new LinkedHashMap<>();

    // Keep the two arrays in matching order; a new candidate has no ballot yet.
    void add(long studentId, Long ballotId, long classId, long facultyId, Boolean combined,
             Long cohortId, String cohortCode, String curriculumType) {
        var key = new Key(classId, facultyId, classType(combined), cohortId, cohortCode, curriculum(curriculumType));
        var members = groups.computeIfAbsent(key, ignored -> new Members());
        members.students.add(id(studentId));
        if (ballotId != null) {
            members.ballots.add(id(ballotId));
        }
    }

    DrlRosterIndex build(long roundId, StudentReferenceSource students) {
        var classes = students.classIdentities(groups.keySet().stream().map(Key::classId).collect(Collectors.toSet()));
        var faculties = students.unitIdentities(groups.keySet().stream().map(Key::facultyId).collect(Collectors.toSet()));
        var result = new ArrayList<Group>(groups.size());
        groups.forEach((key, ids) -> result.add(new Group(id(key.classId()), className(classes.get(key.classId())),
                id(key.facultyId()), unitName(faculties.get(key.facultyId())), key.classType(), id(key.cohortId()),
                key.cohortCode(), key.curriculumType(), List.copyOf(ids.students), List.copyOf(ids.ballots))));
        return new DrlRosterIndex(id(roundId), List.copyOf(result));
    }
}
