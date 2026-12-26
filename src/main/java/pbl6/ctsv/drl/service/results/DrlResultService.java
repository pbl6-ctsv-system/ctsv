package pbl6.ctsv.drl.service.results;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.dto.DrlPaging;
import pbl6.ctsv.drl.dto.DrlWire;
import pbl6.ctsv.drl.dto.results.DrlResults.*;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository;
import pbl6.ctsv.drl.repository.form.DrlFormRepository;
import pbl6.ctsv.drl.repository.results.DrlResultRepository;
import pbl6.ctsv.drl.repository.results.DrlResultRepository.GroupCount;
import pbl6.ctsv.drl.repository.results.DrlResultRepository.Row;
import pbl6.ctsv.drl.repository.results.DrlResultRepository.Scope;
import pbl6.ctsv.drl.repository.results.DrlResultRepository.Selection;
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

    private void requireReviewer(UserIdentity actor, Long round) {
        if (round == null) {
            requireUnit(actor);
            return;
        }
        var review = authz.checkManagement(actor.userId(), DRL, "drl.record.review");
        var adjust = authz.checkManagement(actor.userId(), DRL, "drl.record.adjust");
        if ((review != null && review.allowed()) || (adjust != null && adjust.allowed())) {
            return;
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
        var terms = students.semesterIdentities(Set.copyOf(all));
        if (!terms.keySet().containsAll(all)) throw missingReference();
        var ids = all.stream().sorted(java.util.Comparator.comparing((Long key) -> terms.get(key).code(),
                java.util.Comparator.nullsLast(java.util.Comparator.reverseOrder())))
                .skip((long) page * size).limit(size).toList();
        var items = ids.stream().map(key -> {
            var term = terms.get(key);
            return new Semester(id(key), term.code(), term.name(), List.of());
        }).toList();
        requireRead(actor);
        return new Page<>(items, DrlPaging.of(page, size, all.size()), List.of(), meta("QUAN_LY"));
    }

    public record Query(String keyword, Long faculty, Long classId, Long round, String rating) {
        boolean matches(Scope row) {
            return (faculty == null || faculty == row.faculty()) && (classId == null || classId == row.classId())
                    && (round == null || round == row.round());
        }
    }

    public Page<SemesterResult> semester(long actor, long semester, int page, int size) {
        return semester(actor, semester, page, size, new Query(null, null, null, null, null));
    }

    public Page<SemesterResult> semester(long actor, long semester, int page, int size, Query query) {
        return tx.execute(status -> readSemester(actor, semester, page, size, query));
    }

    private Page<SemesterResult> readSemester(long actor, long semester, int page, int size, Query query) {
        requireRead(actor);
        var rounds = store.publishedRounds(semester);
        var counts = store.distribution(rounds);
        long total = counts.stream().mapToLong(DrlResultRepository.Count::total).sum();
        var buckets = distribution(counts, total);
        var scopes = store.scopes(rounds);
        String keyword = DrlWire.fold(query.keyword()).strip();
        if (keyword.length() > 200 || query.rating() != null && buckets.stream().noneMatch(b -> b.label().equals(query.rating()))) {
            throw DrlProblem.invalidRequest("Từ khóa hoặc xếp loại không hợp lệ.");
        }
        Selection selection;
        if (!keyword.isEmpty()) {
            selection = search(rounds, keyword, page, size);
        } else if (query.faculty() != null || query.classId() != null || query.round() != null || query.rating() != null) {
            var roots = scopes.stream().filter(query::matches).map(Scope::root).toList();
            selection = store.filtered(roots, query.rating(), page, size);
        } else {
            selection = new Selection(store.published(rounds, page, size), total);
        }
        var rows = results(selection.rows()).stream()
                .map(row -> new SemesterResult(row.roundId(), row.classRoundId(), row.classCode(), row.studentId(),
                        row.studentCode(), row.studentName(), row.finalScore(), row.finalRating(), row.published(), List.of()))
                .toList();
        var classes = semesterClasses(scopes);
        requireRead(actor);
        return new Page<>(rows, DrlPaging.of(page, size, selection.total()), List.of(),
                Map.of("moduleCode", "DRL", "scope", "QUAN_LY", "semesterId", id(semester),
                        "distribution", buckets, "semesterTotal", total, "classes", classes));
    }

    private Selection search(List<Long> rounds, String keyword, int page, int size) {
        var ids = store.publishedStudents(rounds);
        var people = students.studentIdentities(Set.copyOf(ids));
        var matches = new ArrayList<Long>();
        var partial = new ArrayList<Long>();
        for (long key : ids) {
            var person = people.get(key);
            if (person == null) throw missingReference();
            String code = DrlWire.fold(person.mssv());
            if (code.equals(keyword)) matches.add(key);
            else if (code.contains(keyword) || DrlWire.fold(person.fullName()).contains(keyword)) partial.add(key);
        }
        matches.addAll(partial);
        var slice = matches.stream().skip((long) page * size).limit(size).toList();
        var scores = store.byStudent(rounds, slice).stream().collect(Collectors.toMap(Row::student, row -> row));
        if (!scores.keySet().containsAll(slice)) throw missingReference();
        return new Selection(slice.stream().map(scores::get).toList(), matches.size());
    }

    private List<SemesterClass> semesterClasses(List<Scope> scopes) {
        if (scopes.isEmpty()) return List.of();
        var classes = students.classIdentities(scopes.stream().map(Scope::classId).collect(Collectors.toSet()));
        var units = students.unitIdentities(scopes.stream().map(Scope::faculty).collect(Collectors.toSet()));
        return scopes.stream().map(row -> {
            var cls = classes.get(row.classId());
            var unit = units.get(row.faculty());
            if (cls == null || unit == null) throw missingReference();
            return new SemesterClass(id(row.root()), id(row.classId()), cls.code(), cls.name(),
                    id(row.faculty()), unit.name(), id(row.round()), row.code(), row.name());
        }).toList();
    }

    public Statistics statistics(long actor, long semester) {
        return statistics(actor, semester, null);
    }

    public Statistics statistics(long actor, long semester, Long round) {
        return tx.execute(status -> {
            requireRead(actor);
            var rounds = store.publishedRounds(semester);
            if (round != null && !rounds.contains(round)) throw DrlProblem.notFound();
            var rows = store.groups(round == null ? rounds : List.of(round));
            var all = group(null, null, rows);
            var faculties = rows.stream().collect(Collectors.groupingBy(GroupCount::faculty, LinkedHashMap::new,
                    Collectors.toList())).entrySet().stream().map(e -> group(e.getKey(), null, e.getValue())).toList();
            record Key(long faculty, long classId) {}
            var classes = rows.stream().collect(Collectors.groupingBy(row -> new Key(row.faculty(), row.classId()),
                    LinkedHashMap::new, Collectors.toList())).entrySet().stream()
                    .map(e -> group(e.getKey().faculty(), e.getKey().classId(), e.getValue())).toList();
            long total = round == null ? all.total() : store.distribution(rounds).stream()
                    .mapToLong(DrlResultRepository.Count::total).sum();
            var catalog = semesterClasses(store.scopes(rounds));
            requireRead(actor);
            return new Statistics(id(semester), total, id(round), all.total(), catalog,
                    all.distribution(), faculties, classes, List.of());
        });
    }

    private static Group group(Long faculty, Long classId, List<GroupCount> rows) {
        long total = rows.stream().mapToLong(GroupCount::total).sum();
        var counts = rows.stream().map(row -> new DrlResultRepository.Count(row.label(), row.total())).toList();
        return new Group(id(faculty), id(classId), total, distribution(counts, total));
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
            levels.merge(count.label(), count.total(), Long::sum);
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
        requireReviewer(actor, round);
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
            requireReviewer(actor, round);
            if (row.roundId() != round || state.facultySignedAt() == null) {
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
