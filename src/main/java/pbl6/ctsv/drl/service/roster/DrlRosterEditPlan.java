package pbl6.ctsv.drl.service.roster;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import pbl6.ctsv.drl.dto.roster.DrlRosterRequest.Edit;
import pbl6.ctsv.drl.dto.roster.DrlRosterResponse.EditCheck;
import pbl6.ctsv.drl.dto.roster.DrlRosterResponse.RemovedScope;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.roster.DrlRosterReadRepository.ExistingScopes;
import pbl6.ctsv.drl.repository.roster.DrlRosterReadRepository;
import pbl6.ctsv.drl.repository.roster.DrlRosterWrites.Enrollment;
import pbl6.ctsv.drl.repository.roster.DrlRosterWrites.Removals;
import pbl6.ctsv.drl.repository.roster.DrlRosterWrites.RemovedBallot;
import pbl6.ctsv.drl.repository.roster.DrlRosterWrites.RemovedClass;
import pbl6.ctsv.drl.repository.roster.DrlRosterWrites.RemovedFaculty;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

import static pbl6.ctsv.drl.dto.DrlWire.id;
import static pbl6.ctsv.drl.service.roster.DrlRosterCommands.scopeChanged;
import static pbl6.ctsv.drl.service.roster.DrlSavedRosterReader.className;
import static pbl6.ctsv.drl.service.roster.DrlSavedRosterReader.unitName;

/** Resolve the exact effects of a delta without persisting a second copy of the roster. */
record DrlRosterEditPlan(int addedCount, int studentCount, int classCount, int facultyCount,
                         String changeToken, String reason, Removals removals) {
    static DrlRosterEditPlan prepare(DrlRosterReadRepository reads, ObjectMapper json, long roundId, Edit edit,
                                     List<Enrollment> additions, ExistingScopes existing) {
        var pending = new HashSet<>(edit.removeBallotIds());
        var removed = new ArrayList<RemovedBallot>(pending.size());
        var classes = new TreeSet<Long>();
        var faculties = new TreeSet<Long>();
        var emptiedClasses = new TreeSet<Long>();
        var emptiedFaculties = new TreeSet<Long>();
        // Read only attached identifiers and guards. A saved ballot no longer eligible at source
        // is still a member unless the editor explicitly chose its ballot ID for removal.
        int totalBefore = reads.forEachBallot(roundId, row -> {
            long classroom = row.evaluationClassId();
            long faculty = row.facultyId();
            if (pending.remove(row.ballotId())) {
                var stored = existing.classes().get(classroom);
                if (stored == null || stored.facultyId() != faculty
                        || Collections.binarySearch(edit.addStudentIds(), row.studentId()) >= 0) {
                    throw scopeChanged();
                }
                if (stored.locked() || row.locked()) {
                    throw DrlProblem.conflict("DRL_CLASS_RESULT_LOCKED",
                            "Không thể gỡ sinh viên vì phiếu hoặc lớp đã phát sinh nghiệp vụ.");
                }
                removed.add(new RemovedBallot(row.ballotId(), row.studentId(), classroom, faculty));
                emptiedClasses.add(classroom);
                emptiedFaculties.add(faculty);
            } else {
                classes.add(classroom);
                faculties.add(faculty);
            }
        });
        if (!pending.isEmpty()) {
            throw DrlProblem.conflict("DRL_ROSTER_SCOPE_CHANGED",
                    "Có sinh viên không còn trong danh sách đã lưu. Hãy kiểm tra lại.");
        }
        for (var student : additions) {
            classes.add(student.evaluationClassId());
            faculties.add(student.facultyId());
        }
        emptiedClasses.removeAll(classes);
        emptiedFaculties.removeAll(faculties);
        // An older faculty may still own empty classes. Include their assignments in the same confirmation.
        if (!emptiedFaculties.isEmpty()) {
            existing.classes().forEach((id, stored) -> {
                if (emptiedFaculties.contains(stored.facultyId())) {
                    if (stored.locked()) {
                        throw DrlProblem.conflict("DRL_CLASS_RESULT_LOCKED",
                                "Không thể gỡ Khoa vì có lớp đã phát sinh nghiệp vụ.");
                    }
                    emptiedClasses.add(id);
                }
            });
        }
        var lostClasses = new TreeMap<Long, RemovedClass>();
        var lostFaculties = new TreeMap<Long, RemovedFaculty>();
        if (!emptiedClasses.isEmpty()) {
            reads.forEachScope(roundId, (classRow, facultyRow) -> {
                if (emptiedClasses.contains(classRow.id())) {
                    lostClasses.put(classRow.id(), classRow);
                }
                if (emptiedFaculties.contains(facultyRow.id())) {
                    lostFaculties.put(facultyRow.id(), facultyRow);
                }
            });
        }
        if (!lostClasses.keySet().equals(emptiedClasses) || !lostFaculties.keySet().equals(emptiedFaculties)) {
            throw scopeChanged();
        }
        var removals = new Removals(removed, List.copyOf(lostClasses.values()), List.copyOf(lostFaculties.values()));
        var total = totalBefore - removed.size() + additions.size();
        return new DrlRosterEditPlan(additions.size(), total, classes.size(), faculties.size(),
                changeToken(json, roundId, additions, removals, total == 0), edit.reason(), removals);
    }

    EditCheck preview(StudentReferenceSource identities) {
        var classes = removals.classes().stream().map(RemovedClass::id).toList();
        var faculties = removals.faculties().stream().map(RemovedFaculty::id).toList();
        var classNames = identities.classIdentities(Set.copyOf(classes));
        var facultyNames = identities.unitIdentities(Set.copyOf(faculties));
        return new EditCheck(addedCount, removals.removed().size(), studentCount, classCount, facultyCount,
                classes.stream().map(key -> new RemovedScope(id(key), className(classNames.get(key)))).toList(),
                faculties.stream().map(key -> new RemovedScope(id(key), unitName(facultyNames.get(key)))).toList(),
                changeToken);
    }

    // Protect the actual changes, including lost assignments and clearing the round, not unrelated totals.
    private static String changeToken(ObjectMapper json, long roundId, List<Enrollment> additions,
                                      Removals removals, boolean emptiesRound) {
        var ordered = additions.stream().sorted(Comparator.comparingLong(Enrollment::studentId)).toList();
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(json.writeValueAsBytes(List.of(roundId, ordered, removals, emptiesRound)));
            return HexFormat.of().formatHex(digest);
        } catch (JsonProcessingException | NoSuchAlgorithmException failure) {
            throw new IllegalStateException("Could not identify roster edit", failure);
        }
    }
}
