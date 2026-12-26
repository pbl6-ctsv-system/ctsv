package pbl6.ctsv.drl.service.results;

import java.util.List;
import pbl6.ctsv.drl.dto.results.DrlResults.FacultyRound;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.dto.DrlPaging;
import pbl6.ctsv.drl.dto.results.DrlResults.Page;
import pbl6.ctsv.drl.dto.results.DrlResults.Progress;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.results.DrlResultRepository;
import pbl6.ctsv.drl.repository.results.DrlResultRepository.Filter;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.shared.documents.ManagedDocuments;

import static pbl6.ctsv.drl.dto.DrlWire.id;

public final class DrlProgressService {
    private final DrlResultRepository store;
    private final DrlResultService results;
    private final StudentReferenceSource students;
    private final ManagedDocuments documents;
    private final TransactionTemplate tx;

    public DrlProgressService(DrlResultRepository store, DrlResultService results, StudentReferenceSource students,
            ManagedDocuments documents, PlatformTransactionManager manager) {
        this.store = store;
        this.results = results;
        this.students = students;
        this.documents = documents;
        this.tx = new TransactionTemplate(manager);
    }

    public Page<Progress> progress(UserIdentity actor, Long round, Long faculty, Long root, int page, int size) {
        return load(actor, round, round, faculty, root, page, size);
    }

    public Page<Progress> unitProgress(UserIdentity actor, long round, Long faculty, Long root, int page, int size) {
        return load(actor, null, round, faculty, root, page, size);
    }

    public Page<FacultyRound> rounds(UserIdentity actor) {
        long staff = results.requireUnit(actor);
        return tx.execute(status -> {
            var rows = store.facultyRounds(staff);
            var terms = students.semesterIdentities(rows.stream().map(r -> r.semester()).collect(Collectors.toSet()));
            var units = students.unitIdentities(rows.stream().map(r -> r.faculty()).collect(Collectors.toSet()));
            var items = rows.stream().map(r -> {
                var term = terms.get(r.semester());
                var unit = units.get(r.faculty());
                if (term == null || unit == null) throw DrlProblem.publicFailure(503, "DEPENDENCY_UNAVAILABLE");
                return new FacultyRound(id(r.round()), r.code(), r.title(), id(r.semester()), term.code(), term.name(),
                        r.published() ? "PUBLISHED" : "OPEN", r.publishedAt(), id(r.facultyRound()), unit.name(),
                        r.classes(), r.students(), r.pending());
            }).toList();
            results.requireUnit(actor);
            if (!store.stillAssigned(staff, rows.stream().map(r -> r.facultyRound()).toList())) throw DrlProblem.notFound();
            return new Page<>(items, DrlPaging.of(0, Math.max(1, items.size()), items.size()), List.of(),
                    Map.of("moduleCode","DRL","scope","DON_VI"));
        });
    }

    private Page<Progress> load(UserIdentity actor, Long round, Long filterRound, Long faculty, Long root, int page, int size) {
        Long representative = scope(actor, round);
        return tx.execute(status -> {
            if (round != null && !store.roundVisible(round)) {
                throw DrlProblem.notFound();
            }
            var all = store.progress(new Filter(filterRound, representative, faculty, root));
            var signed = signedSlots(all);
            var rows = all.stream().skip((long) page * size).limit(size).toList();
            var classes = students.classIdentities(rows.stream().map(row -> row.classId()).collect(Collectors.toSet()));
            var units = students.unitIdentities(rows.stream().map(row -> row.faculty()).collect(Collectors.toSet()));
            var items = rows.stream().map(row -> {
                var unit = units.get(row.faculty());
                var classroom = classes.get(row.classId());
                if (unit == null || classroom == null) {
                    throw DrlProblem.publicFailure(503, "DEPENDENCY_UNAVAILABLE");
                }
                int count = count(signed, row.minutes()) + count(signed, row.summary());
                return new Progress(id(row.round()), row.code(), id(row.facultyRound()), unit.name(), id(row.root()),
                        classroom.code(), classroom.name(), row.total(), row.confirmed(), row.scored(), row.locked(),
                        count, row.advisorConfirmed(), row.advisorConfirmedAt(), row.submittedAt(), row.signedAt(), row.confirmedAt(),
                        representative == null ? null : row.published() ? "PUBLISHED" : "OPEN",
                        representative == null || row.submittedAt() == null || row.minutesDocument() == null ? null : id(row.minutesDocument()),
                        representative == null || row.submittedAt() == null || row.summaryDocument() == null ? null : id(row.summaryDocument()), List.of());
            }).toList();
            scope(actor, round);
            if (representative != null && !store.stillAssigned(representative,
                    all.stream().map(row -> row.facultyRound()).distinct().toList())) {
                throw DrlProblem.notFound();
            }
            var meta = new java.util.HashMap<String,Object>(Map.of(
                    "moduleCode", "DRL", "scope", round == null ? "DON_VI" : "QUAN_LY",
                    "studentCount", all.stream().mapToLong(row -> row.total()).sum(),
                    "selfConfirmedCount", all.stream().mapToLong(row -> row.confirmed()).sum(),
                    "classScoredCount", all.stream().mapToLong(row -> row.scored()).sum(),
                    "lockedClassCount", all.stream().filter(DrlResultRepository.Progress::locked).count(),
                    "signedCount", signed.values().stream().mapToInt(Integer::intValue).sum(),
                    "confirmedClassCount", all.stream().filter(row -> row.confirmedAt() != null).count()));
            if (representative != null) {
                meta.put("submittedClassCount", all.stream().filter(r -> r.submittedAt() != null).count());
                meta.put("facultySignedClassCount", all.stream().filter(r -> r.signedAt() != null).count());
            }
            return new Page<>(items, DrlPaging.of(page, size, all.size()), List.of(), meta);
        });
    }

    private Long scope(UserIdentity actor, Long round) {
        if (round == null) {
            return results.requireUnit(actor);
        }
        results.requireRead(actor.userId());
        return null;
    }

    private static int count(Map<Long, Integer> counts, Long version) {
        return version == null ? 0 : counts.getOrDefault(version, 0);
    }

    private Map<Long, Integer> signedSlots(List<DrlResultRepository.Progress> rows) {
        var versions = rows.stream().flatMap(row -> Stream.of(row.minutes(), row.summary()))
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (versions.isEmpty()) {
            return Map.of();
        }
        if (documents == null) {
            throw DrlProblem.publicFailure(503, "DEPENDENCY_UNAVAILABLE");
        }
        return store.signedSlotCounts(versions);
    }
}
