package pbl6.ctsv.drl.service.round;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.authz.DrlAccess;
import pbl6.ctsv.drl.dto.DrlPaging;
import pbl6.ctsv.drl.dto.DrlView;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.dto.round.DrlRoundReadPermissions;
import pbl6.ctsv.drl.dto.round.DrlRoundResponse.Collection;
import pbl6.ctsv.drl.dto.round.DrlRoundResponse.DeadlineDetail;
import pbl6.ctsv.drl.dto.round.DrlRoundResponse.Meta;
import pbl6.ctsv.drl.dto.round.DrlRoundResponse.RoundDetail;
import pbl6.ctsv.drl.dto.round.DrlRoundResponse.RoundItem;
import pbl6.ctsv.drl.dto.round.DrlRoundResponse.Scope;
import pbl6.ctsv.drl.dto.round.DrlRoundResponse.Totals;
import pbl6.ctsv.drl.dto.round.DrlRoundResponse.SemesterItem;
import pbl6.ctsv.drl.dto.round.DrlRoundResponse.WireSchedule;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.round.DrlRoundRepository.DeadlineRow;
import pbl6.ctsv.drl.repository.round.DrlRoundRepository.RoundRow;
import pbl6.ctsv.drl.repository.round.DrlRoundRepository;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;
import pbl6.ctsv.foundation.api.StudentReferenceSource.SemesterIdentity;
import pbl6.ctsv.foundation.api.StudentReferenceSource.StudentIdentity;
import pbl6.ctsv.foundation.api.StudentReferenceSource.TrainingClass;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

import static pbl6.ctsv.drl.dto.DrlWire.id;
import static pbl6.ctsv.drl.dto.DrlWire.wire;

/** Read model for the school-wide round and personal-deadline screens. */
public final class DrlRoundReader {
    private static final List<String> NO_ACTIONS = List.of();
    private static final List<String> UPDATE = List.of("update");
    private static final List<String> CREATE = List.of("create");
    private final DrlRoundRepository repository;
    private final TransactionTemplate read;
    private final FoundationAuthzPort authz;
    private final FoundationSyncReadPort sync;
    private final StudentReferenceSource students;
    private final ObjectMapper mapper;

    public DrlRoundReader(DrlRoundRepository repository, PlatformTransactionManager transactions, FoundationAuthzPort authz,
                          FoundationSyncReadPort sync, StudentReferenceSource students, ObjectMapper mapper) {
        this.repository = repository;
        this.read = new TransactionTemplate(transactions);
        this.authz = authz;
        this.sync = sync;
        this.students = students;
        this.mapper = mapper;
    }

    public Collection<RoundItem> list(long actor, int page, int size, Long semesterId, RoundStatus status,
                                      Integer academicYear, Integer semesterHalf) {
        return read.execute(transaction -> {
            DrlRoundReadPermissions permissions = DrlRoundAccess.readPermissions(authz, actor);
            var ids = repository.visibleSemesterIds(permissions, semesterId);
            var calendar = calendar(ids, academicYear, semesterHalf);
            var result = repository.rounds(permissions, semesterId, calendar.selected(),
                    academicYear != null || semesterHalf != null, status, page, size);
            var rows = result.rows();
            var published = repository.publicationTimes(rows);
            var counts = permissions.full() ? repository.scopes(rows.stream().map(RoundRow::roundId).toList())
                    : Map.<Long, Scope>of();
            DrlRoundAccess.requireUnchanged(authz, actor, permissions);
            var items = rows.stream()
                    .map(row -> roundItem(row, calendar.terms().get(row.semesterId()), permissions.full(),
                            permissions.manage(), counts.getOrDefault(row.roundId(), Scope.EMPTY), false,
                            published.get(row.roundId())))
                    .toList();
            return new Collection<>(items, DrlPaging.of(page, size, result.total()),
                    permissions.manage() ? CREATE : NO_ACTIONS, new Meta("DRL", "QUAN_LY", null, calendar.years()));
        });
    }

    private record Calendar(Map<Long, SemesterIdentity> terms, List<Integer> years, String selected) {}

    // Only attached terms visible to this actor can contribute a year. Resolve labels through the
    // public historical port once and pass numeric term keys to SQL for ordering before pagination.
    private Calendar calendar(Set<Long> ids, Integer year, Integer half) {
        var terms = ids.isEmpty() ? Map.<Long, SemesterIdentity>of() : safeMap(students.semesterIdentities(ids));
        var main = terms.values().stream().filter(term -> DrlRoundPolicy.isMainSemester(term.code())).toList();
        var years = main.stream().map(term -> academicYear(term.code())).distinct()
                .sorted(Comparator.reverseOrder()).toList();
        String selected = main.stream()
                .filter(term -> year == null || academicYear(term.code()) == year)
                .filter(term -> half == null || term.code().charAt(2) - '0' == half)
                .map(term -> "[" + term.id() + "," + Integer.parseInt(term.code()) + "]")
                .collect(Collectors.joining(",", "[", "]"));
        return new Calendar(terms, years, selected);
    }

    private static int academicYear(String termCode) {
        return 2000 + Integer.parseInt(termCode.substring(0, 2));
    }

    public Collection<SemesterItem> semesters(long actor, int page, int size, String keyword) {
        DrlAccess.requireManage(authz, actor);
        try {
            return read.execute(transaction -> {
                var source = sync.acquireVerifiedSnapshotGate(Set.of("plans"));
                DrlAccess.requireManage(authz, actor);
                // Foundation pages the small academic calendar including summer terms.
                // Count and page eligible terms under the same plans gate.
                int batchSize = 100;
                var occupied = repository.occupiedSemesterIds();
                long offset = (long) page * size;
                long total = 0;
                var items = new ArrayList<SemesterItem>();
                for (int batch = 0; ; batch++) {
                    var result = students.findSemesters(source, keyword, batch, batchSize);
                    for (var term : result.items()) {
                        if (!DrlRoundPolicy.isMainSemester(term.code())) {
                            continue;
                        }
                        if (total >= offset && items.size() < size) {
                            items.add(new SemesterItem(id(term.id()), term.code(), term.name(),
                                    occupied.contains(term.id()), NO_ACTIONS));
                        }
                        total++;
                    }
                    if (result.items().isEmpty() || (batch + 1L) * batchSize >= result.totalElements()) {
                        break;
                    }
                }
                DrlAccess.requireManage(authz, actor);
                return collection(items, page, size, total, NO_ACTIONS, null);
            });
        } catch (FoundationSyncReadPort.ReadUnavailable unavailable) {
            throw DrlProblem.syncUnavailable(unavailable);
        }
    }

    public DrlView detail(long actor, long roundId) {
        DrlRoundAccess.readPermissions(authz, actor);
        return read.execute(transaction -> {
            repository.lockRoundForRead(roundId);
            DrlRoundReadPermissions permissions = DrlRoundAccess.readPermissions(authz, actor);
            if (!permissions.full() && !repository.visible(roundId, permissions)) {
                throw DrlProblem.notFound();
            }
            var view = renderRound(repository.readRound(roundId), permissions.full(), permissions.manage());
            DrlRoundAccess.requireUnchanged(authz, actor, permissions);
            return view.response();
        });
    }

    public Collection<DeadlineDetail> deadlines(long actor, long roundId, int page, int size, Long classRoundId,
                                                Long studentId) {
        DrlAccess.requireManage(authz, actor);
        return read.execute(transaction -> {
            repository.lockRoundForRead(roundId);
            DrlAccess.requireManage(authz, actor);
            var result = repository.deadlines(roundId, page, size, classRoundId, studentId);
            var rows = result.rows();
            var classIds = rows.stream().map(DeadlineRow::evaluationClassId).collect(Collectors.toSet());
            var studentIds = rows.stream().map(DeadlineRow::studentId).collect(Collectors.toSet());
            var classes = classIds.isEmpty() ? Map.<Long, TrainingClass>of()
                    : safeMap(students.classIdentities(classIds));
            var identities = studentIds.isEmpty() ? Map.<Long, StudentIdentity>of()
                    : safeMap(students.studentIdentities(studentIds));
            DrlAccess.requireManage(authz, actor);
            if (rows.isEmpty()) {
                return collection(List.of(), page, size, result.total(), NO_ACTIONS, id(roundId));
            }
            Instant now = repository.serverTime();
            var items = rows.stream()
                    .map(row -> deadlineDetail(row, classes.get(row.evaluationClassId()),
                            identities.get(row.studentId()), now))
                    .toList();
            return collection(items, page, size, result.total(), NO_ACTIONS, id(roundId));
        });
    }

    public DeadlineDetail deadline(long actor, long roundId, long ballotId) {
        DrlAccess.requireManage(authz, actor);
        return read.execute(transaction -> {
            repository.lockRoundForRead(roundId);
            DrlAccess.requireManage(authz, actor);
            var row = repository.findDeadline(roundId, ballotId);
            DrlAccess.requireManage(authz, actor);
            var view = renderDeadline(row.orElseThrow(DrlProblem::notFound));
            DrlAccess.requireManage(authz, actor);
            return view;
        });
    }

    // Acquire locks strictly in canonical order (round -> faculty -> class -> ballot).
    // Only PATCH needs update locks to preserve the before-image for audit.
    void lockManagedDeadline(long actor, long roundId, long ballotId) {
        repository.lockRoundForRead(roundId);
        var target = repository.deadlineScope(roundId, ballotId);
        // A revoked caller must not learn whether the ballot belongs to this round.
        DrlAccess.requireManage(authz, actor);
        var scope = target.orElseThrow(DrlProblem::notFound);
        repository.lockDeadline(roundId, ballotId, scope);
        DrlAccess.requireManage(authz, actor);
    }

    record RenderedRound(DrlView response, boolean deletable) {}

    RenderedRound renderRound(RoundRow row, boolean full, boolean manage) {
        SemesterIdentity semester = safeMap(students.semesterIdentities(Set.of(row.semesterId())))
                .get(row.semesterId());
        Scope scope = full ? repository.scopes(List.of(row.roundId())).getOrDefault(row.roundId(), Scope.EMPTY) : null;
        boolean deletable = manage && scope.studentCount() == 0 && canDelete(row);
        Instant publishedAt = repository.publicationTimes(List.of(row)).get(row.roundId());
        RoundItem item = roundItem(row, semester, full, manage, scope, deletable, publishedAt);
        boolean editable = manage && DrlRoundPolicy.canUpdateSchedule(row.status());
        var response = DrlView.render(mapper, new RoundDetail(item, editable ? scheduleTag(row) : null),
                "round", row.roundId(), row.version(), editable);
        return new RenderedRound(response, deletable);
    }

    static String scheduleTag(RoundRow row) {
        return "\"drl-schedule-" + row.roundId() + "-v1-" + HexFormat.of().formatHex(row.version()) + "\"";
    }

    private boolean canDelete(RoundRow row) {
        return row.status() == RoundStatus.DRAFT && repository.canRemoveEmptyScopes(row.roundId());
    }

    DeadlineDetail renderDeadline(DeadlineRow row) {
        TrainingClass evaluationClass = safeMap(students.classIdentities(Set.of(row.evaluationClassId())))
                .get(row.evaluationClassId());
        StudentIdentity identity = safeMap(students.studentIdentities(Set.of(row.studentId())))
                .get(row.studentId());
        return deadlineDetail(row, evaluationClass, identity, repository.serverTime());
    }

    private static DeadlineDetail deadlineDetail(DeadlineRow row, TrainingClass evaluationClass,
                                                 StudentIdentity identity, Instant now) {
        return new DeadlineDetail(id(row.roundId()), id(row.classRoundId()), id(row.evaluationClassId()),
                evaluationClass == null ? null : evaluationClass.name(), id(row.ballotId()), id(row.studentId()),
                identity == null ? null : identity.mssv(), identity == null ? null : identity.fullName(),
                row.selfConfirmed(), wire(row.classLockedAt()), wire(row.commonSelfDeadline()),
                wire(row.classDeadline()), wire(row.extendedSelfDeadline()),
                wire(DrlRoundPolicy.effectiveSelfDeadline(row.commonSelfDeadline(), row.extendedSelfDeadline())),
                DrlRoundPolicy.deadlineActions(row, now));
    }

    private static RoundItem roundItem(RoundRow row, SemesterIdentity semester, boolean full,
                                       boolean manage, Scope scope, boolean deletable, Instant publishedAt) {
        var actions = manage && DrlRoundPolicy.canUpdateSchedule(row.status()) ? UPDATE : NO_ACTIONS;
        if (deletable) {
            actions = List.of("update", "delete");
        }
        var window = row.schedule();
        WireSchedule schedule = full ? new WireSchedule(wire(window.selfStartAt()), wire(window.commonSelfDeadline()),
                wire(window.classStartAt()), wire(window.classDeadline())) : null;
        return new RoundItem(id(row.roundId()), row.roundCode(), row.title(), id(row.semesterId()),
                semester == null ? null : semester.code(), semester == null ? null : semester.name(),
                id(row.formVersionId()), row.formCode(), row.formVersion(), row.formTitle(), row.status(),
                wire(publishedAt), actions,
                schedule, manage ? scope : null, full && !manage
                        ? new Totals(scope.studentCount(), scope.classCount(), scope.facultyCount()) : null);
    }

    private static <K, V> Map<K, V> safeMap(Map<K, V> map) {
        return map == null ? Map.of() : map;
    }

    private static <T> Collection<T> collection(List<T> items, int page, int size, long total,
                                                 List<String> actions, String roundId) {
        return new Collection<>(items, DrlPaging.of(page, size, total), actions,
                new Meta("DRL", "QUAN_LY", roundId, null));
    }
}
