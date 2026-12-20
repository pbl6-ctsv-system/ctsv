package pbl6.ctsv.drl.roster;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import pbl6.ctsv.drl.roster.DrlRosterModels.ClassType;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

import static pbl6.ctsv.drl.roster.DrlSavedRosterReader.className;
import static pbl6.ctsv.drl.roster.DrlSavedRosterReader.unitName;
import static pbl6.ctsv.drl.support.DrlWire.id;

/** Selection and history share a compact wire format, but read their membership independently. */
public record DrlRosterIndex(String roundId, List<Group> groups) {
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Group(String evaluationClassId, String evaluationClassName, String facultyId, String facultyName,
                        ClassType classType, String cohortId, String cohortCode, String curriculumType,
                        List<String> studentIds, List<String> ballotIds) {}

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

    static final class Builder {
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
}
