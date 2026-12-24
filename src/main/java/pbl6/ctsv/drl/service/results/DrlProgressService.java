package pbl6.ctsv.drl.service.results;

import java.util.List;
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
        Long representative = scope(actor, round);
        return tx.execute(status -> {
            if (round != null && !store.roundVisible(round)) {
                throw DrlProblem.notFound();
            }
            var all = store.progress(new Filter(round, representative, faculty, root));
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
                        count, row.advisorConfirmed(), row.advisorConfirmedAt(), row.submittedAt(), row.signedAt(), row.confirmedAt(), List.of());
            }).toList();
            scope(actor, round);
            if (representative != null && !store.stillAssigned(representative,
                    all.stream().map(row -> row.facultyRound()).distinct().toList())) {
                throw DrlProblem.notFound();
            }
            return new Page<>(items, DrlPaging.of(page, size, all.size()), List.of(), Map.of(
                    "moduleCode", "DRL", "scope", round == null ? "DON_VI" : "QUAN_LY",
                    "studentCount", all.stream().mapToLong(row -> row.total()).sum(),
                    "selfConfirmedCount", all.stream().mapToLong(row -> row.confirmed()).sum(),
                    "classScoredCount", all.stream().mapToLong(row -> row.scored()).sum(),
                    "signedCount", signed.values().stream().mapToInt(Integer::intValue).sum(),
                    "confirmedClassCount", all.stream().filter(row -> row.confirmedAt() != null).count()));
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
