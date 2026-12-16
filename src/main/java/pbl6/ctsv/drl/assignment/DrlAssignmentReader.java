package pbl6.ctsv.drl.assignment;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.assignment.DrlAssignmentModels.Round;
import pbl6.ctsv.drl.assignment.DrlAssignmentModels.Scope;
import pbl6.ctsv.drl.assignment.DrlAssignmentSources.Facts;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.roster.DrlPeopleOptions;
import pbl6.ctsv.drl.roster.DrlRosterModels.Role;
import pbl6.ctsv.drl.roster.DrlRosterQueries.Option;
import pbl6.ctsv.drl.round.DrlRoundAccess;
import pbl6.ctsv.drl.round.DrlRoundModels.RoundStatus;
import pbl6.ctsv.drl.round.DrlRoundModels.View;
import pbl6.ctsv.drl.round.DrlRoundReader.Paging;
import pbl6.ctsv.drl.web.DrlProblemAdvice;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.ReadUnavailable;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

public final class DrlAssignmentReader {
    public record Options(List<Option> items, Paging page, List<String> allowedActions,
                          Map<String, String> meta) {}

    record Snapshot(Round round, List<Scope> rows, VerifiedSourceContext source) {}
    record Representation(View view, byte[] version, Facts facts) {}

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
                        ObjectMapper mapper) {
        this.store = store;
        this.read = new TransactionTemplate(transactions);
        this.read.setReadOnly(true);
        this.authz = authz;
        this.references = references;
        this.students = students;
        this.sources = sources;
        this.mapper = mapper;
        this.people = new DrlPeopleOptions(references);
    }

    public View view(long actor, long roundId, Long classRoundId, Long facultyRoundId) {
        return read(actor, roundId, classRoundId, facultyRoundId,
                snapshot -> render(snapshot, classRoundId, facultyRoundId, false).view());
    }

    Representation render(Snapshot snapshot, Long classRoundId, Long facultyRoundId, boolean forPrecondition) {
        Round round = snapshot.round();
        var rows = snapshot.rows();
        boolean draft = round.status() == RoundStatus.DRAFT;
        boolean detail = classRoundId != null || facultyRoundId != null;
        boolean tagged = forPrecondition || draft || (round.status() == RoundStatus.OPEN && detail);
        byte[] version = tagged ? store.version(round.id(), classRoundId, facultyRoundId) : null;
        var facts = sources.load(snapshot.source(), round.semesterId(), draft, rows);
        View view;
        if (classRoundId != null) {
            var item = DrlAssignmentViews.classroom(round, rows.getFirst(), facts);
            view = View.render(mapper, item, "assignment-class", classRoundId, version, tagged);
        } else if (facultyRoundId != null) {
            var item = DrlAssignmentViews.faculty(round, rows, facts);
            view = View.render(mapper, item, "assignment-faculty", facultyRoundId, version, tagged);
        } else {
            view = View.render(mapper, DrlAssignmentViews.overview(round, rows, facts),
                    "assignments", round.id(), version, tagged);
        }
        return new Representation(view, version, facts);
    }

    public Options options(long actor, long roundId, Role role, long scopeId, String keyword, int page, int size) {
        boolean faculty = role == Role.REPRESENTATIVE;
        return read(actor, roundId, faculty ? null : scopeId, faculty ? scopeId : null, snapshot -> {
            requireSelectable(snapshot, role);
            Scope row = snapshot.rows().getFirst();
            long sourceId = faculty ? row.facultyId() : row.evaluationClassId();
            var result = people.find(snapshot.source(), snapshot.round().semesterId(), role, sourceId, keyword, page, size);
            long total = result.totalElements();
            var meta = Map.of("moduleCode", "DRL", "scope", "QUAN_LY", "roundId", Long.toString(roundId),
                    "role", role.name(), faculty ? "facultyRoundId" : "classRoundId", Long.toString(scopeId));
            return new Options(result.items(), new Paging(page, size, total, Math.ceilDiv(total, size)), List.of(), meta);
        });
    }

    private void requireSelectable(Snapshot snapshot, Role role) {
        if (snapshot.round().status() == RoundStatus.PUBLISHED) {
            throw DrlProblemAdvice.roundConflict("DRL_PUBLISHED_ROSTER_LOCKED", "Đợt đã công bố.");
        }
        if (role != Role.REPRESENTATIVE && !sources.matchesFaculty(snapshot.source(), snapshot.rows().getFirst())) {
            throw DrlProblemAdvice.roundConflict("DRL_ROSTER_SCOPE_CHANGED", "Khoa quản lý lớp không còn khớp.");
        }
        DrlAssignmentViews.requireUnblocked(snapshot, role);
    }

    Snapshot snapshot(Round round, Long classRoundId, Long facultyRoundId, VerifiedSourceContext source) {
        var rows = store.scopes(round.id(), classRoundId, facultyRoundId);
        if (round.status() == RoundStatus.PUBLISHED) {
            return new Snapshot(round, rows, null);
        }
        if (source == null || students.semesterStatus(source, round.semesterId())
                != StudentReferenceSource.SemesterStatus.PRESENT) {
            throw DrlProblemAdvice.roundConflict("DRL_SEMESTER_NOT_PRESENT",
                    "Học kỳ của đợt không còn hiện diện ở nguồn đã bàn giao.");
        }
        return new Snapshot(round, rows, source);
    }

    private <T> T read(long actor, long roundId, Long classRoundId, Long facultyRoundId, Function<Snapshot, T> query) {
        // Publication is terminal. Decide whether the first operation in the transaction needs the live gate.
        boolean historical = store.published(roundId);
        try {
            return read.execute(tx -> {
                var source = historical ? null : references.openSnapshot();
                Round round = store.lockRound(roundId);
                DrlRoundAccess.requireManage(authz, actor);
                return query.apply(snapshot(round, classRoundId, facultyRoundId, source));
            });
        } catch (ReadUnavailable unavailable) {
            throw DrlProblemAdvice.syncUnavailable(unavailable);
        }
    }
}
