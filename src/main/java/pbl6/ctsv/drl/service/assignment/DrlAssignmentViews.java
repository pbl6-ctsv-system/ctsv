package pbl6.ctsv.drl.service.assignment;

import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;
import java.util.stream.Collectors;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.dto.DrlWire;
import pbl6.ctsv.drl.dto.assignment.DrlAssignmentResponse.Classroom;
import pbl6.ctsv.drl.dto.assignment.DrlAssignmentResponse.Faculty;
import pbl6.ctsv.drl.dto.assignment.DrlAssignmentResponse.Opening;
import pbl6.ctsv.drl.dto.assignment.DrlAssignmentResponse.Overview;
import pbl6.ctsv.drl.dto.assignment.DrlAssignmentResponse.Position;
import pbl6.ctsv.drl.dto.roster.DrlRosterFilter.Role;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.assignment.DrlAssignmentRepository.Round;
import pbl6.ctsv.drl.repository.assignment.DrlAssignmentRepository.Scope;
import pbl6.ctsv.drl.service.assignment.DrlAssignmentReader.Snapshot;
import pbl6.ctsv.drl.service.assignment.DrlAssignmentSources.Choice;
import pbl6.ctsv.drl.service.assignment.DrlAssignmentSources.Facts;
import pbl6.ctsv.drl.service.assignment.DrlAssignmentDocuments.Prepared;

final class DrlAssignmentViews {
    private DrlAssignmentViews() {}

    static Overview overview(Round round, List<Scope> scopes, Facts facts, Opening opening, Prepared prepared, boolean manage) {
        var grouped = scopes.stream().collect(Collectors.groupingBy(Scope::facultyRoundId,
                TreeMap::new, Collectors.toList()));
        var faculties = grouped.values().stream().map(rows -> faculty(round, rows, facts, prepared, manage)).toList();
        var classes = scopes.stream().filter(row -> row.classRoundId() != null)
                .sorted(Comparator.comparingLong(Scope::classRoundId))
                .map(row -> classroom(round, row, facts, prepared, manage)).toList();
        long ballots = classes.stream().mapToLong(Classroom::ballotCount).sum();
        boolean ready = manage && opening != null && !opening.expired() && ballots > 0
                && faculties.stream().allMatch(row -> complete(row.representative()))
                && classes.stream().allMatch(row -> complete(row.leader()) && complete(row.advisor()));
        return new Overview(Long.toString(round.id()), round.status(), ballots, faculties, classes,
                ready ? List.of("open") : List.of(), opening);
    }

    private static boolean complete(Position position) {
        return position.assigned() != null && position.issue() == null;
    }

    static Classroom classroom(Round round, Scope scope, Facts facts, Prepared prepared, boolean manage) {
        var rows = List.of(scope);
        var leader = position(round, facts.leader(scope), Role.LEADER, rows, prepared, facts, manage);
        var advisor = position(round, facts.advisor(scope), Role.ADVISOR, rows, prepared, facts, manage);
        return new Classroom(Long.toString(round.id()), round.status(), scope.classRoundId().toString(),
                Long.toString(scope.facultyRoundId()), scope.evaluationClassId().toString(),
                facts.className(scope.evaluationClassId()), scope.ballotCount(), scope.hasCombinedStudents(),
                scope.advisorConfirmed(),
                DrlWire.wire(scope.advisorConfirmedAt()), leader, advisor,
                leader.allowedActions().isEmpty() ? advisor.allowedActions() : leader.allowedActions());
    }

    static Faculty faculty(Round round, List<Scope> rows, Facts facts, Prepared prepared, boolean manage) {
        Scope scope = rows.getFirst();
        var representative = position(round, facts.representative(scope), Role.REPRESENTATIVE, rows, prepared, facts, manage);
        return new Faculty(Long.toString(round.id()), round.status(), Long.toString(scope.facultyRoundId()),
                Long.toString(scope.facultyId()), facts.facultyName(scope.facultyId()), representative,
                representative.allowedActions());
    }

    private static Position position(Round round, Choice choice, Role role, List<Scope> rows, Prepared prepared, Facts facts, boolean manage) {
        String block = blockedBy(round, role, rows, prepared, facts.assignedUser(rows.getFirst(), role));
        List<String> actions = List.of();
        if (manage && !"SCOPE_CHANGED".equals(choice.issue()) && block == null && round.status() != RoundStatus.PUBLISHED) {
            actions = List.of(round.status() == RoundStatus.DRAFT ? "update" : "reassign");
        }
        return new Position(choice.assigned(), choice.issue(), block, actions);
    }

    static void requireUnblocked(Snapshot snapshot, Role role, Long assignedUser) {
        String block = blockedBy(snapshot.round(), role, snapshot.rows(), snapshot.prepared(), assignedUser);
        if (block != null) {
            String field = switch (role) {
                case LEADER -> "leaderStudentId";
                case ADVISOR -> "advisorStaffId";
                case REPRESENTATIVE -> "representativeStaffId";
            };
            throw DrlProblem.reassignmentBlocked(field, block);
        }
    }

    private static String blockedBy(Round round, Role role, List<Scope> rows, Prepared prepared, Long assignedUser) {
        if (round.status() != RoundStatus.OPEN) {
            return null;
        }
        if (role == Role.REPRESENTATIVE) {
            if (rows.stream().anyMatch(row -> row.facultySigned() || row.facultySubmitted() || prepared.signed(row, role))) {
                return "SIGNED";
            }
            return rows.stream().anyMatch(row -> row.hasSummary()
                    && !prepared.editable(row, role, assignedUser)) ? "SIGNING_UNVERIFIED" : null;
        }
        Scope classroom = rows.getFirst();
        if (classroom.submitted() || (role == Role.ADVISOR && classroom.advisorConfirmed()) || prepared.signed(classroom, role)) {
            return "SIGNED";
        }
        return classroom.hasDocuments() && !prepared.editable(classroom, role, assignedUser)
                ? "SIGNING_UNVERIFIED" : null;
    }
}
