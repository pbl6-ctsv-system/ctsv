package pbl6.ctsv.drl.service.classroom;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import pbl6.ctsv.drl.dto.DrlWire;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.dto.classroom.DrlClassResponse.BallotItem;
import pbl6.ctsv.drl.dto.classroom.DrlClassResponse.ClassItem;
import pbl6.ctsv.drl.dto.form.DrlFormResponse;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository.Ballot;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository.Cell;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository.Classroom;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository.Totals;
import pbl6.ctsv.drl.repository.form.DrlFormRepository;
import pbl6.ctsv.drl.service.scoring.DrlScoring;
import pbl6.ctsv.drl.service.scoring.DrlScoring.CellInput;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

/** Builds authorized class projections; summaries never load criterion rows or private drafts. */
final class DrlClassView {
    private static final Pattern NORMALIZED_SCORE = Pattern.compile("[0-9]+[.][0-9]");

    record Model(Classroom classroom, List<Ballot> rows, Map<Long, List<Cell>> cells,
                 Map<Long, Totals> totals, DrlFormResponse.Detail form, Instant now, boolean visible,
                 boolean canManage, Map<Long, StudentReferenceSource.StudentIdentity> students,
                 StudentReferenceSource.TrainingClass trainingClass, StudentReferenceSource.ManagingUnit faculty,
                 StudentReferenceSource.SemesterIdentity semester, StaffReferenceSource.Staff advisor) {}

    private final DrlClassRepository store;
    private final DrlFormRepository forms;
    private final StudentReferenceSource students;
    private final StaffReferenceSource staff;

    DrlClassView(DrlClassRepository store, DrlFormRepository forms,
                 StudentReferenceSource students, StaffReferenceSource staff) {
        this.store = store;
        this.forms = forms;
        this.students = students;
        this.staff = staff;
    }

    Model load(Classroom row, boolean canManage) {
        return load(row, canManage, false);
    }

    Model loadDetails(Classroom row, boolean canManage) {
        return load(row, canManage, true);
    }

    private Model load(Classroom row, boolean canManage, boolean details) {
        Instant now = store.serverTime();
        List<Ballot> roster = store.ballots(row.classRoundId());
        var studentIds = roster.stream().map(Ballot::studentId).collect(Collectors.toCollection(HashSet::new));
        if (row.leaderId() != null) {
            studentIds.add(row.leaderId());
        }
        var identities = studentIds.isEmpty() ? Map.<Long, StudentReferenceSource.StudentIdentity>of()
                : safe(students.studentIdentities(studentIds));
        var classes = safe(students.classIdentities(Set.of(row.classId())));
        var faculties = safe(students.unitIdentities(Set.of(row.facultyId())));
        var semesters = safe(students.semesterIdentities(Set.of(row.semesterId())));
        var advisors = row.advisorId() == null ? Map.<Long, StaffReferenceSource.Staff>of()
                : safe(staff.staffIdentities(Set.of(row.advisorId())));
        boolean visible = !now.isBefore(row.classStartAt());
        DrlFormResponse.Detail form = visible && details ? forms.load(row.formVersionId()) : null;
        Map<Long, List<Cell>> cells = visible && details ? store.cells(row.classRoundId()).stream()
                .collect(Collectors.groupingBy(Cell::ballotId)) : Map.of();
        Map<Long, Totals> totals = Map.of();
        if (visible) {
            totals = details ? totals(roster, cells, form) : safe(store.totals(row.classRoundId()));
        }
        return new Model(row, roster, cells, totals, form, now, visible, canManage, identities,
                classes.get(row.classId()), faculties.get(row.facultyId()), semesters.get(row.semesterId()),
                row.advisorId() == null ? null : advisors.get(row.advisorId()));
    }

    ClassItem classItem(Model model) {
        Classroom row = model.classroom();
        long confirmed = model.rows().stream().filter(Ballot::selfConfirmed).count();
        Long scored = null;
        Long expired = null;
        Long completed = null;
        Long blocking = null;
        if (model.visible()) {
            scored = model.rows().stream().filter(Ballot::classScored).count();
            expired = model.rows().stream().filter(ballot -> !ballot.selfConfirmed()
                    && !model.now().isBefore(deadline(row, ballot))).count();
            completed = row.classLockedAt() == null ? 0L
                    : model.rows().stream().filter(ballot -> snapshot(ballot) != null).count();
            blocking = model.rows().stream().filter(ballot -> !blockers(model, ballot).isEmpty()).count();
        }
        boolean lockOverview = model.canManage() && model.visible() && row.status() == RoundStatus.OPEN
                && row.classLockedAt() == null;
        var leader = row.leaderId() == null ? null : model.students().get(row.leaderId());
        return new ClassItem(DrlWire.id(row.classRoundId()), DrlWire.id(row.roundId()),
                DrlWire.id(row.semesterId()), DrlWire.id(row.classId()), DrlWire.id(row.facultyId()),
                model.trainingClass() == null ? null : model.trainingClass().code(),
                model.trainingClass() == null ? null : model.trainingClass().name(),
                model.faculty() == null ? null : model.faculty().name(),
                model.semester() == null ? null : model.semester().name(), row.roundCode(), row.roundName(), row.status(),
                leader == null ? null : leader.fullName(), model.advisor() == null ? null : model.advisor().fullName(),
                DrlWire.wire(row.selfStartAt()), DrlWire.wire(row.selfDeadline()), DrlWire.wire(row.classStartAt()),
                DrlWire.wire(row.classDeadline()), DrlWire.wire(row.classLockedAt()), model.rows().size(), confirmed,
                scored, expired, completed, blocking, model.visible(), lockOverview, DrlWire.wire(model.now()),
                lockOverview && Long.valueOf(0).equals(blocking) ? List.of("lockClassScore") : List.of());
    }

    BallotItem ballotItem(Model model, Ballot ballot) {
        Classroom row = model.classroom();
        var student = model.students().get(ballot.studentId());
        Totals total = model.totals().get(ballot.ballotId());
        String locked = model.visible() ? snapshot(ballot) : null;
        String selfTotal = null;
        String classTotal = null;
        if (model.visible()) {
            if (ballot.selfConfirmed()) {
                selfTotal = total == null || total.selfTotal() == null ? "0.0" : total.selfTotal();
            } else if (row.classLockedAt() != null || !model.now().isBefore(deadline(row, ballot))) {
                selfTotal = "0.0";
            }
            classTotal = locked != null ? locked : savedTotal(model, ballot);
        }
        boolean writable = model.canManage() && model.visible() && row.status() == RoundStatus.OPEN
                && row.classLockedAt() == null && model.now().isBefore(row.classDeadline()) && ballot.selfConfirmed();
        return new BallotItem(DrlWire.id(ballot.ballotId()), DrlWire.id(ballot.classRoundId()),
                DrlWire.id(ballot.studentId()), student == null ? null : student.fullName(),
                student == null ? null : student.mssv(), ballot.selfConfirmed(), DrlWire.wire(ballot.selfConfirmedAt()),
                DrlWire.wire(deadline(row, ballot)), ballot.extendedDeadline() != null
                        && ballot.extendedDeadline().isAfter(row.selfDeadline()), selfTotal,
                model.visible() ? ballot.classScored() : null,
                model.visible() ? DrlWire.wire(ballot.classScoredAt()) : null,
                classTotal,
                locked, locked == null ? null : ballot.lockedSource(), blockers(model, ballot),
                writable ? List.of("update") : List.of());
    }

    List<String> blockers(Model model, Ballot ballot) {
        if (!model.visible() || model.classroom().classLockedAt() != null) {
            return List.of();
        }
        if (!ballot.selfConfirmed()) {
            return model.now().isBefore(deadline(model.classroom(), ballot))
                    ? List.of("SELF_DEADLINE_ACTIVE") : List.of();
        }
        if (!ballot.classScored()) {
            return List.of("CLASS_SCORE_MISSING");
        }
        return savedTotal(model, ballot) == null ? List.of("CLASS_SCORE_INVALID") : List.of();
    }

    String savedTotal(Model model, Ballot ballot) {
        Totals total = model.totals().get(ballot.ballotId());
        return ballot.classScored() && total != null ? total.classTotal() : null;
    }

    private static Map<Long, Totals> totals(List<Ballot> roster, Map<Long, List<Cell>> cells,
                                          DrlFormResponse.Detail form) {
        var result = new HashMap<Long, Totals>();
        var scoring = new DrlScoring(form);
        for (Ballot ballot : roster) {
            List<Cell> stored = cells.getOrDefault(ballot.ballotId(), List.of());
            String self = ballot.selfConfirmed() ? stored.stream().map(Cell::selfScore).filter(value -> value != null)
                    .map(BigDecimal::new).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(1).toPlainString() : null;
            String classroom = null;
            if (ballot.classScored() && !stored.isEmpty() && stored.stream().allMatch(cell -> normalized(cell.classScore()))) {
                try {
                    classroom = scoring.score(DrlScoring.Mode.CLASS_SAVE, stored.stream()
                            .map(cell -> new CellInput(cell.criterionId(), cell.classScore())).toList()).total();
                } catch (DrlScoring.Rejected ignored) {
                    // A corrupt or incomplete saved column blocks closure; it must never be filled with zeroes.
                }
            }
            result.put(ballot.ballotId(), new Totals(ballot.ballotId(), self, classroom));
        }
        return result;
    }

    private static boolean normalized(String value) {
        return value != null && NORMALIZED_SCORE.matcher(value).matches();
    }

    private static String snapshot(Ballot ballot) {
        if (!normalized(ballot.lockedTotal())) {
            return null;
        }
        return switch (ballot.lockedSource() == null ? "" : ballot.lockedSource()) {
            case "LT_CHAM" -> ballot.selfConfirmed() && ballot.classScored() ? ballot.lockedTotal() : null;
            case "KHONG_TU_DANH_GIA" -> !ballot.selfConfirmed() && "0.0".equals(ballot.lockedTotal())
                    ? ballot.lockedTotal() : null;
            default -> null;
        };
    }

    private static Instant deadline(Classroom row, Ballot ballot) {
        return ballot.extendedDeadline() != null && ballot.extendedDeadline().isAfter(row.selfDeadline())
                ? ballot.extendedDeadline() : row.selfDeadline();
    }

    private static <K, V> Map<K, V> safe(Map<K, V> values) {
        return values == null ? Map.of() : values;
    }
}
