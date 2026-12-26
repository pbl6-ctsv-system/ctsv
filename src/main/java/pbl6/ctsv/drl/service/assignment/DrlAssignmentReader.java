package pbl6.ctsv.drl.service.assignment;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Set;
import java.util.function.BiFunction;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.authz.DrlAccess;
import pbl6.ctsv.drl.dto.DrlPaging;
import pbl6.ctsv.drl.dto.DrlView;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.dto.assignment.DrlAssignmentResponse.Options;
import pbl6.ctsv.drl.dto.assignment.DrlAssignmentResponse.OptionsMeta;
import pbl6.ctsv.drl.dto.roster.DrlRosterFilter.AdvisorScope;
import pbl6.ctsv.drl.dto.roster.DrlRosterFilter.Role;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.reference.DrlReferenceData.AssignmentStaff;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.repository.assignment.DrlAssignmentRepository.Round;
import pbl6.ctsv.drl.repository.assignment.DrlAssignmentRepository.Scope;
import pbl6.ctsv.drl.repository.assignment.DrlAssignmentRepository;
import pbl6.ctsv.drl.service.assignment.DrlAssignmentSources.Facts;
import pbl6.ctsv.drl.service.roster.DrlPeopleOptions;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.ReadUnavailable;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

public final class DrlAssignmentReader {
    record Snapshot(Round round, List<Scope> rows, VerifiedSourceContext source,
                    DrlAssignmentDocuments.Prepared prepared) {}
    record Representation(DrlView view, byte[] version, Facts facts, boolean started) {}

    private final DrlAssignmentRepository store;
    private final TransactionTemplate read;
    private final FoundationAuthzPort authz;
    private final DrlReferenceData references;
    private final StudentReferenceSource students;
    private final DrlAssignmentSources sources;
    private final ObjectMapper mapper;
    private final DrlPeopleOptions people;
    private final DrlAssignmentDocuments documents;

    public DrlAssignmentReader(DrlAssignmentRepository store, PlatformTransactionManager transactions,
                               FoundationAuthzPort authz, DrlReferenceData references,
                               StudentReferenceSource students, StaffReferenceSource staff,
                               DrlPeopleOptions people, ObjectMapper mapper, DrlAssignmentDocuments documents) {
        this.store = store;
        this.read = new TransactionTemplate(transactions);
        this.read.setReadOnly(true);
        this.authz = authz;
        this.references = references;
        this.students = students;
        this.sources = new DrlAssignmentSources(references, students, staff);
        this.people = people;
        this.mapper = mapper;
        this.documents = documents;
    }

    public DrlView view(long actor, long roundId, Long classRoundId, Long facultyRoundId) {
        return read(actor, roundId, classRoundId, facultyRoundId, false,
                (snapshot, manage) -> render(snapshot, classRoundId, facultyRoundId, false, null, manage).view());
    }

    Representation render(Snapshot snapshot, Long classRoundId, Long facultyRoundId, boolean forPrecondition) {
        return render(snapshot, classRoundId, facultyRoundId, forPrecondition, null);
    }

    Representation render(Snapshot snapshot, Long classRoundId, Long facultyRoundId, boolean forPrecondition,
                          AssignmentStaff preloadedServing) {
        return render(snapshot, classRoundId, facultyRoundId, forPrecondition, preloadedServing, true);
    }

    private Representation render(Snapshot snapshot, Long classRoundId, Long facultyRoundId, boolean forPrecondition,
                                  AssignmentStaff preloadedServing, boolean manage) {
        Round round = snapshot.round();
        var rows = snapshot.rows();
        boolean draft = round.status() == RoundStatus.DRAFT;
        boolean detail = classRoundId != null || facultyRoundId != null;
        boolean tagged = manage && (forPrecondition || draft || (round.status() == RoundStatus.OPEN && detail));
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
        boolean started = false;
        if (classRoundId != null) {
            var item = DrlAssignmentViews.classroom(round, rows.getFirst(), facts, snapshot.prepared(), manage);
            view = DrlView.render(mapper, item, "assignment-class", classRoundId, version, tagged);
        } else if (facultyRoundId != null) {
            var item = DrlAssignmentViews.faculty(round, rows, facts, snapshot.prepared(), manage);
            view = DrlView.render(mapper, item, "assignment-faculty", facultyRoundId, version, tagged);
        } else {
            var opening = draft ? store.opening(round.id(),
                    students.semesterIdentities(Set.of(round.semesterId())).get(round.semesterId())) : null;
            started = opening != null && opening.started();
            view = DrlView.render(mapper, DrlAssignmentViews.overview(round, rows, facts, opening, snapshot.prepared(), manage),
                    "assignments", round.id(), version, tagged);
        }
        return new Representation(view, version, facts, started);
    }

    public Options options(long actor, long roundId, Role role, long scopeId, AdvisorScope advisorScope,
                           String keyword, int page, int size) {
        boolean faculty = role == Role.REPRESENTATIVE;
        return read(actor, roundId, faculty ? null : scopeId, faculty ? scopeId : null, true, (snapshot, manage) -> {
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
        Long user = snapshot.prepared().needsUser(snapshot.rows(), role)
                ? sources.assignedUser(snapshot.source(), snapshot.round().semesterId(), snapshot.rows().getFirst(), role)
                : null;
        DrlAssignmentViews.requireUnblocked(snapshot, role, user);
    }

    Snapshot snapshot(Round round, Long classRoundId, Long facultyRoundId, VerifiedSourceContext source) {
        var rows = store.scopes(round.id(), round.status(), classRoundId, facultyRoundId);
        if (round.status() == RoundStatus.PUBLISHED) {
            return new Snapshot(round, rows, null, DrlAssignmentDocuments.Prepared.EMPTY);
        }
        if (source == null || students.semesterStatus(source, round.semesterId())
                != StudentReferenceSource.SemesterStatus.PRESENT) {
            throw DrlProblem.conflict("DRL_SEMESTER_NOT_PRESENT",
                    "Học kỳ của đợt không còn hiện diện ở nguồn đã bàn giao.");
        }
        return new Snapshot(round, rows, source, round.status() == RoundStatus.OPEN
                ? documents.load(rows) : DrlAssignmentDocuments.Prepared.EMPTY);
    }

    private boolean permission(long actor, boolean options) {
        if (!options) return DrlAccess.requireSavedReader(authz, actor);
        DrlAccess.requireManage(authz, actor);
        return true;
    }

    private <T> T read(long actor, long roundId, Long classRoundId, Long facultyRoundId, boolean options,
                       BiFunction<Snapshot, Boolean, T> query) {
        permission(actor, options);
        // Publication is terminal. Decide whether the first operation in the transaction needs the live gate.
        boolean historical = store.published(roundId);
        try {
            return read.execute(tx -> {
                var source = historical ? null : references.openSnapshot();
                Round round = store.lockRound(roundId);
                boolean manage = permission(actor, options);
                var result = query.apply(snapshot(round, classRoundId, facultyRoundId, source), manage);
                if (permission(actor, options) != manage) {
                    throw DrlProblem.publicFailure(403, "PERMISSION_REVOKED_OR_CHANGED");
                }
                return result;
            });
        } catch (ReadUnavailable unavailable) {
            throw DrlProblem.syncUnavailable(unavailable);
        }
    }
}
