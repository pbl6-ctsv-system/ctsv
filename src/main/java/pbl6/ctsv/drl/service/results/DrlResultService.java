package pbl6.ctsv.drl.service.results;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.dto.DrlPaging;
import pbl6.ctsv.drl.dto.results.DrlResults.*;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository;
import pbl6.ctsv.drl.repository.form.DrlFormRepository;
import pbl6.ctsv.drl.repository.results.DrlResultRepository;
import pbl6.ctsv.drl.repository.results.DrlResultRepository.Row;
import pbl6.ctsv.drl.service.scoring.DrlScoring;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

import static pbl6.ctsv.drl.dto.DrlWire.id;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.KHOA;

public final class DrlResultService {
    private final DrlResultRepository store;
    private final DrlClassRepository classes;
    private final DrlDossierRepository dossiers;
    private final DrlFormRepository forms;
    private final FoundationAuthzPort authz;
    private final StudentReferenceSource students;
    private final TransactionTemplate tx;

    public DrlResultService(DrlResultRepository store, DrlClassRepository classes, DrlDossierRepository dossiers,
            DrlFormRepository forms, FoundationAuthzPort authz, StudentReferenceSource students,
            PlatformTransactionManager manager) {
        this.store = store;
        this.classes = classes;
        this.dossiers = dossiers;
        this.forms = forms;
        this.authz = authz;
        this.students = students;
        this.tx = new TransactionTemplate(manager);
    }

    private static void require(FoundationAuthzPort.AuthorizationDecision decision) {
        if (decision == null) {
            throw DrlProblem.publicFailure(403, "PERMISSION_DENIED");
        }
        if (!decision.allowed()) {
            throw DrlProblem.forbidden(decision);
        }
    }

    void requireRead(long actor) {
        require(authz.checkManagement(actor, DRL, "drl.round.read"));
    }

    private boolean reviewer(UserIdentity actor, Long round) {
        if (round == null) {
            requireUnit(actor);
            return false;
        }
        var review = authz.checkManagement(actor.userId(), DRL, "drl.record.review");
        var adjust = authz.checkManagement(actor.userId(), DRL, "drl.record.adjust");
        if ((review != null && review.allowed()) || (adjust != null && adjust.allowed())) {
            return true;
        }
        var approve = authz.checkManagement(actor.userId(), DRL, "drl.round.approve");
        if (approve == null || !approve.allowed()) {
            for (var decision : new FoundationAuthzPort.AuthorizationDecision[]{review, adjust, approve}) {
                if (decision != null && decision.reason() != FoundationAuthzPort.DenialReason.PERMISSION_DENIED) {
                    throw DrlProblem.forbidden(decision);
                }
            }
            require(approve);
        }
        return false;
    }

    long requireUnit(UserIdentity actor) {
        var decision = authz.checkDynamic(KHOA, DRL, "drl.unit.read");
        require(decision);
        if (actor.staffId() == null) {
            throw DrlProblem.publicFailure(403, "PERMISSION_DENIED");
        }
        return actor.staffId();
    }

    public Page<Semester> semesters(long actor, int page, int size) {
        return tx.execute(status -> readSemesters(actor, page, size));
    }

    private Page<Semester> readSemesters(long actor, int page, int size) {
        requireRead(actor);
        var all = store.semesters();
        var ids = all.stream().skip((long) page * size).limit(size).toList();
        var terms = students.semesterIdentities(java.util.Set.copyOf(ids));
        var items = ids.stream().map(key -> {
            var term = terms.get(key);
            if (term == null) {
                throw missingReference();
            }
            return new Semester(id(key), term.code(), term.name(), List.of());
        }).toList();
        requireRead(actor);
        return new Page<>(items, DrlPaging.of(page, size, all.size()), List.of(), meta("QUAN_LY"));
    }

    public Page<SemesterResult> semester(long actor, long semester, int page, int size) {
        return tx.execute(status -> readSemester(actor, semester, page, size));
    }

    private Page<SemesterResult> readSemester(long actor, long semester, int page, int size) {
        requireRead(actor);
        var rounds = store.publishedRounds(semester);
        var counts = store.distribution(rounds);
        long total = counts.stream().mapToLong(DrlResultRepository.Count::total).sum();
        var rows = results(store.published(rounds, page, size)).stream()
                .map(row -> new SemesterResult(row.roundId(), row.classRoundId(), row.classCode(), row.studentId(),
                        row.studentCode(), row.studentName(), row.finalScore(), row.finalRating(), row.published(), List.of()))
                .toList();
        requireRead(actor);
        return new Page<>(rows, DrlPaging.of(page, size, total), List.of(),
                Map.of("moduleCode", "DRL", "scope", "QUAN_LY", "semesterId", id(semester),
                        "distribution", distribution(counts, total)));
    }

    static List<Bucket> distribution(List<DrlResultRepository.Count> counts, long total) {
        var levels = new LinkedHashMap<String, Long>();
        for (String level : List.of("Kém", "Yếu", "Trung bình", "Khá", "Tốt", "Xuất sắc")) {
            levels.put(level, 0L);
        }
        for (var count : counts) {
            if (!levels.containsKey(count.label())) {
                throw DrlProblem.conflict("DRL_ROUND_RATING_SCALE_INVALID", "Xếp loại đã công bố không thuộc sáu mức quy định.");
            }
            levels.put(count.label(), count.total());
        }
        return levels.entrySet().stream().map(entry -> new Bucket(entry.getKey(), entry.getValue(), total,
                DrlScoring.percentage(entry.getValue(), total), DrlScoring.ROUNDING_NOTE)).toList();
    }

    public Page<Result> facultyResults(UserIdentity actor, long root, int page, int size) {
        requireUnit(actor);
        return tx.execute(status -> {
            lock(actor, null, root, null);
            var items = results(store.results(root, page, size));
            requireUnit(actor);
            return new Page<>(items, DrlPaging.of(page, size, store.count(root)), List.of(), meta("DON_VI"));
        });
    }

    public Detail detail(UserIdentity actor, Long round, long root, long ballot) {
        return tx.execute(status -> {
            var row = lock(actor, round, root, ballot);
            var result = results(List.of(store.require(root, ballot))).getFirst();
            var cells = classes.ballotCells(root, ballot).stream()
                    .collect(Collectors.toMap(DrlClassRepository.Cell::criterionId, cell -> cell));
            var scores = forms.load(row.formVersionId()).groups().stream().flatMap(group -> group.criteria().stream())
                    .filter(item -> "SCORING".equals(item.kind())).map(item -> {
                        var cell = cells.get(item.criterionId());
                        return new Criterion(item.criterionId(), item.content(), cell == null ? null : cell.selfScore(),
                                cell == null ? null : cell.classScore());
                    }).toList();
            requireHandover(actor, round, row);
            return new Detail(result, scores, List.of());
        });
    }

    private DrlClassRepository.Classroom lock(UserIdentity actor, Long round, long root, Long ballot) {
        reviewer(actor, round);
        var initial = classes.find(root).filter(row -> round == null || round == row.roundId())
                .orElseThrow(DrlProblem::notFound);
        classes.lockClass(initial, false);
        if (ballot != null) {
            classes.lockBallot(root, ballot, false);
        }
        var row = classes.find(root)
                .filter(value -> value.status() != pbl6.ctsv.drl.dto.DrlWire.RoundStatus.DRAFT)
                .orElseThrow(DrlProblem::notFound);
        requireHandover(actor, round, row);
        return row;
    }

    private void requireHandover(UserIdentity actor, Long round, DrlClassRepository.Classroom row) {
        var state = dossiers.state(row.classRoundId());
        if (round == null) {
            long staff = requireUnit(actor);
            if (!Objects.equals(staff, state.representativeId()) || state.submittedToFacultyAt() == null) {
                throw DrlProblem.notFound();
            }
        } else {
            boolean review = reviewer(actor, round);
            if (row.roundId() != round || state.facultySignedAt() == null || !review && state.ctsvConfirmedAt() == null) {
                throw DrlProblem.notFound();
            }
        }
    }

    private List<Result> results(List<Row> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        var people = students.studentIdentities(rows.stream().map(Row::student).collect(Collectors.toSet()));
        var names = students.classIdentities(rows.stream().map(Row::classId).collect(Collectors.toSet()));
        return rows.stream().map(row -> {
            var student = people.get(row.student());
            var classroom = names.get(row.classId());
            if (student == null || classroom == null) {
                throw missingReference();
            }
            return new Result(id(row.round()), id(row.root()), classroom.code(), id(row.ballot()), id(row.student()),
                    student.mssv(), student.fullName(), row.self(), row.classTotal(), row.locked(), row.source(),
                    row.classRating(), row.office(), row.score(), row.rating(), row.published(), List.of());
        }).toList();
    }

    private static DrlProblem missingReference() {
        return DrlProblem.publicFailure(503, "DEPENDENCY_UNAVAILABLE");
    }

    private static Map<String, Object> meta(String scope) {
        return Map.of("moduleCode", "DRL", "scope", scope);
    }
}
