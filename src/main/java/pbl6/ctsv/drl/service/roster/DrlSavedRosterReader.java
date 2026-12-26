package pbl6.ctsv.drl.service.roster;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.dto.roster.DrlRosterFilter.Filter;
import pbl6.ctsv.drl.dto.roster.DrlRosterIndex;
import pbl6.ctsv.drl.dto.roster.DrlRosterResponse.Ballot;
import pbl6.ctsv.drl.dto.roster.DrlRosterResponse.Collection;
import pbl6.ctsv.drl.repository.roster.DrlRosterReadRepository.BallotRow;
import pbl6.ctsv.drl.repository.roster.DrlRosterReadRepository.PageRows;
import pbl6.ctsv.drl.repository.roster.DrlRosterReadRepository.RoundLock;
import pbl6.ctsv.drl.repository.roster.DrlRosterReadRepository;
import pbl6.ctsv.drl.service.roster.DrlRosterAccess.Round;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ManagingUnit;
import pbl6.ctsv.foundation.api.StudentReferenceSource.StudentIdentity;
import pbl6.ctsv.foundation.api.StudentReferenceSource.TrainingClass;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

import static pbl6.ctsv.drl.dto.DrlWire.fold;
import static pbl6.ctsv.drl.dto.DrlWire.id;
import static pbl6.ctsv.drl.dto.roster.DrlRosterResponse.collection;

/** Read Path 2 (historical/offline-safe) for ballots already saved inside a round. */
public final class DrlSavedRosterReader {
    private static final List<String> NO_ACTIONS = List.of();

    private final DrlRosterReadRepository repository;
    private final TransactionTemplate reads;
    private final DrlRosterAccess access;
    private final StudentReferenceSource students;

    public DrlSavedRosterReader(DrlRosterReadRepository repository, PlatformTransactionManager transactions,
                                DrlRosterAccess access, StudentReferenceSource students) {
        this.repository = repository;
        this.reads = new TransactionTemplate(transactions);
        this.access = access;
        this.students = students;
    }

    private <T> T withRound(long actor, long roundId, Function<Round, T> query) {
        access.requireSavedReader(actor);
        return reads.execute(transaction -> {
            var round = access.round(roundId, RoundLock.READ);
            access.requireSavedReader(actor);
            T result = query.apply(round);
            // Identity reads can wait on a source update. Recheck even for empty pages and indexes.
            access.requireSavedReader(actor);
            return result;
        });
    }

    public DrlRosterIndex summary(long actor, long roundId) {
        return withRound(actor, roundId, round -> {
            var index = new DrlRosterIndexBuilder();
            repository.readIndex(roundId, index::add);
            return index.build(roundId, students);
        });
    }

    public Collection<Ballot> list(long actor, long roundId, Filter filter, String keyword, boolean studentOnly,
                                   int page, int size) {
        return withRound(actor, roundId, round -> {
            String search = fold(keyword);
            long offset = (long) page * size;
            var result = repository.ballots(roundId, filter, offset, size, !search.isEmpty());
            var rows = result.rows();
            long total = result.total();
            if (rows.isEmpty()) {
                return collection(roundId, List.of(), page, size, total, NO_ACTIONS, null);
            }
            var identities = students.studentIdentities(rows.stream().map(BallotRow::studentId)
                    .collect(Collectors.toSet()));
            // Only legacy searches include the class name. The student lookup needs labels for one page.
            boolean searchClasses = !search.isEmpty() && !studentOnly;
            var classes = searchClasses ? classLabels(rows) : Map.<Long, TrainingClass>of();
            if (!search.isEmpty()) {
                var matches = keywordPage(rows, identities, classes, search, offset, size);
                rows = matches.rows();
                total = matches.total();
                if (rows.isEmpty()) {
                    return collection(roundId, List.of(), page, size, total, NO_ACTIONS, null);
                }
            }
            var labels = searchClasses ? classes : classLabels(rows);
            return collection(roundId, ballots(rows, identities, labels, round.state() == RoundStatus.OPEN), page, size, total,
                    NO_ACTIONS, null);
        });
    }

    private static PageRows keywordPage(List<BallotRow> rows, Map<Long, StudentIdentity> identities,
                                        Map<Long, TrainingClass> classes, String search, long offset, int size) {
        var matchingClasses = classes.values().stream().filter(item -> fold(item.name()).contains(search))
                .map(TrainingClass::id).collect(Collectors.toSet());
        var matches = new ArrayList<BallotRow>(size);
        long total = 0;
        for (var row : rows) {
            if (!matchingClasses.contains(row.classId()) && !matchesStudent(identities.get(row.studentId()), search)) {
                continue;
            }
            if (total >= offset && matches.size() < size) {
                matches.add(row);
            }
            total++;
        }
        return new PageRows(matches, total);
    }

    private Map<Long, TrainingClass> classLabels(List<BallotRow> rows) {
        var ids = new HashSet<Long>();
        for (var row : rows) {
            ids.add(row.classId());
            if (row.trainingClassId() != null) {
                ids.add(row.trainingClassId());
            }
        }
        return students.classIdentities(ids);
    }

    private List<Ballot> ballots(List<BallotRow> rows, Map<Long, StudentIdentity> identities,
                                 Map<Long, TrainingClass> classes, boolean open) {
        var faculties = students.unitIdentities(rows.stream().map(BallotRow::facultyId).collect(Collectors.toSet()));
        return rows.stream().map(row -> {
            var student = identities.get(row.studentId());
            return new Ballot(id(row.ballotId()), id(row.studentId()), student == null ? null : student.mssv(),
                    student == null ? null : student.fullName(), id(row.classRoundId()), id(row.classId()),
                    className(classes.get(row.classId())), id(row.facultyId()), unitName(faculties.get(row.facultyId())),
                    row.trainingClassId() == null ? null : className(classes.get(row.trainingClassId())),
                    DrlRosterIndexBuilder.classType(row.combined()), row.cohortCode(), DrlRosterIndexBuilder.curriculum(row.curriculumType()),
                    open ? row.confirmed() : null, NO_ACTIONS);
        }).toList();
    }

    static boolean matchesStudent(StudentIdentity student, String foldedNeedle) {
        return student != null && (fold(student.mssv()).contains(foldedNeedle)
                || fold(student.fullName()).contains(foldedNeedle));
    }

    static String className(TrainingClass value) {
        return value == null ? null : value.name();
    }

    static String unitName(ManagingUnit value) {
        return value == null ? null : value.name();
    }
}
