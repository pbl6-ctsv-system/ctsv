package pbl6.ctsv.drl.assignment;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.assignment.DrlAssignmentModels.Round;
import pbl6.ctsv.drl.assignment.DrlAssignmentModels.Scope;
import pbl6.ctsv.drl.assignment.DrlAssignmentSources.Facts;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.reference.DrlReferenceData.AssignmentStaff;
import pbl6.ctsv.drl.roster.DrlPeopleOptions;
import pbl6.ctsv.drl.roster.DrlRosterModels.AdvisorScope;
import pbl6.ctsv.drl.roster.DrlRosterModels.Option;
import pbl6.ctsv.drl.roster.DrlRosterModels.Role;
import pbl6.ctsv.drl.support.DrlAccess;
import pbl6.ctsv.drl.support.DrlPaging;
import pbl6.ctsv.drl.support.DrlProblem;
import pbl6.ctsv.drl.support.DrlView;
import pbl6.ctsv.drl.support.DrlWire.RoundStatus;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.ReadUnavailable;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

public final class DrlAssignmentReader {
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record OptionsMeta(String moduleCode, String scope, String roundId, String role,
                              String classRoundId, String facultyRoundId) {}

    public record Options(List<Option> items, DrlPaging page, List<String> allowedActions,
                          OptionsMeta meta) {}

    record Snapshot(Round round, List<Scope> rows, VerifiedSourceContext source) {}
    record Representation(DrlView view, byte[] version, Facts facts) {}

    private final DrlAssignmentStore store;
    private final TransactionTemplate read;
    private final FoundationAuthzPort authz;
    private final DrlReferenceData references;
    private final StudentReferenceSource students;
    private final DrlAssignmentSources sources;
    private final ObjectMapper mapper;
    private final DrlPeopleOptions people;

    DrlAssignmentReader(DrlAssignmentStore store, PlatformTransactionManager transactions, FoundationAuthzPort authz,
                        DrlReferenceData references, StudentReferenceSource students, DrlAssignmentSources sources,
                        DrlPeopleOptions people, ObjectMapper mapper) {
        this.store = store;
        this.read = new TransactionTemplate(transactions);
        this.read.setReadOnly(true);
        this.authz = authz;
        this.references = references;
        this.students = students;
        this.sources = sources;
        this.people = people;
        this.mapper = mapper;
    }

    public DrlView view(long actor, long roundId, Long classRoundId, Long facultyRoundId) {
        return read(actor, roundId, classRoundId, facultyRoundId,
                snapshot -> render(snapshot, classRoundId, facultyRoundId, false).view());
    }

    Representation render(Snapshot snapshot, Long classRoundId, Long facultyRoundId, boolean forPrecondition) {
        return render(snapshot, classRoundId, facultyRoundId, forPrecondition, null);
    }

    Representation render(Snapshot snapshot, Long classRoundId, Long facultyRoundId, boolean forPrecondition,
                          AssignmentStaff preloadedServing) {
        Round round = snapshot.round();
        var rows = snapshot.rows();
        boolean draft = round.status() == RoundStatus.DRAFT;
        boolean detail = classRoundId != null || facultyRoundId != null;
        boolean tagged = forPrecondition || draft || (round.status() == RoundStatus.OPEN && detail);
        byte[] version = tagged ? store.version(round.id(), classRoundId, facultyRoundId) : null;
        Facts facts;
        if (classRoundId != null) {
            facts = sources.loadClass(snapshot.source(), round.semesterId(), rows.getFirst(), preloadedServing);
        } else if (facultyRoundId != null) {
            facts = sources.loadFaculty(snapshot.source(), round.semesterId(), rows, preloadedServing);
        } else {
            facts = sources.load(snapshot.source(), round.semesterId(), rows);
        }
        DrlView view;
        if (classRoundId != null) {
            var item = DrlAssignmentViews.classroom(round, rows.getFirst(), facts);
            view = DrlView.render(mapper, item, "assignment-class", classRoundId, version, tagged);
        } else if (facultyRoundId != null) {
            var item = DrlAssignmentViews.faculty(round, rows, facts);
            view = DrlView.render(mapper, item, "assignment-faculty", facultyRoundId, version, tagged);
        } else {
            var opening = draft ? store.opening(round.id(),
                    students.semesterIdentities(Set.of(round.semesterId())).get(round.semesterId())) : null;
            view = DrlView.render(mapper, DrlAssignmentViews.overview(round, rows, facts, opening),
                    "assignments", round.id(), version, tagged);
        }
        return new Representation(view, version, facts);
    }

    public Options options(long actor, long roundId, Role role, long scopeId, AdvisorScope advisorScope,
                           String keyword, int page, int size) {
        boolean faculty = role == Role.REPRESENTATIVE;
        return read(actor, roundId, faculty ? null : scopeId, faculty ? scopeId : null, snapshot -> {
            requireSelectable(snapshot, role);
            Scope row = snapshot.rows().getFirst();
            long sourceId = faculty ? row.facultyId() : row.evaluationClassId();
            var result = people.find(snapshot.source(), roundId, snapshot.round().semesterId(), role, sourceId,
                    advisorScope, keyword, page, size);
            long total = result.totalElements();
            String scopeKey = Long.toString(scopeId);
            var meta = new OptionsMeta("DRL", "QUAN_LY", Long.toString(roundId), role.name(),
                    faculty ? null : scopeKey, faculty ? scopeKey : null);
            return new Options(result.items(), DrlPaging.of(page, size, total), List.of(), meta);
        });
    }

    private void requireSelectable(Snapshot snapshot, Role role) {
        if (snapshot.round().status() == RoundStatus.PUBLISHED) {
            throw DrlProblem.conflict("DRL_PUBLISHED_ROSTER_LOCKED", "Đợt đã công bố.");
        }
        if (role != Role.REPRESENTATIVE && !sources.matchesFaculty(snapshot.source(), snapshot.rows().getFirst())) {
            throw DrlProblem.conflict("DRL_ROSTER_SCOPE_CHANGED", "Khoa quản lý lớp không còn khớp.");
        }
        DrlAssignmentViews.requireUnblocked(snapshot, role);
    }

    Snapshot snapshot(Round round, Long classRoundId, Long facultyRoundId, VerifiedSourceContext source) {
        var rows = store.scopes(round.id(), round.status(), classRoundId, facultyRoundId);
        if (round.status() == RoundStatus.PUBLISHED) {
            return new Snapshot(round, rows, null);
        }
        if (source == null || students.semesterStatus(source, round.semesterId())
                != StudentReferenceSource.SemesterStatus.PRESENT) {
            throw DrlProblem.conflict("DRL_SEMESTER_NOT_PRESENT",
                    "Học kỳ của đợt không còn hiện diện ở nguồn đã bàn giao.");
        }
        return new Snapshot(round, rows, source);
    }

    private <T> T read(long actor, long roundId, Long classRoundId, Long facultyRoundId, Function<Snapshot, T> query) {
        DrlAccess.requireManage(authz, actor);
        // Publication is terminal. Decide whether the first operation in the transaction needs the live gate.
        boolean historical = store.published(roundId);
        try {
            return read.execute(tx -> {
                var source = historical ? null : references.openSnapshot();
                Round round = store.lockRound(roundId);
                DrlAccess.requireManage(authz, actor);
                return query.apply(snapshot(round, classRoundId, facultyRoundId, source));
            });
        } catch (ReadUnavailable unavailable) {
            throw DrlProblem.syncUnavailable(unavailable);
        }
    }
}
