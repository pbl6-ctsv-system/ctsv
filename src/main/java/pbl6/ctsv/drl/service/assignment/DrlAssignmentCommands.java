package pbl6.ctsv.drl.service.assignment;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.authz.DrlAccess;
import pbl6.ctsv.drl.authz.DrlContextualRoleContributor;
import pbl6.ctsv.drl.dto.DrlView;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.dto.DrlWire;
import pbl6.ctsv.drl.dto.assignment.DrlAssignmentRequest.ClassroomInput;
import pbl6.ctsv.drl.dto.assignment.DrlAssignmentRequest.FacultyInput;
import pbl6.ctsv.drl.dto.roster.DrlRosterFilter.Role;
import pbl6.ctsv.drl.exception.DrlProblem.FieldIssue;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.repository.assignment.DrlAssignmentRepository.Scope;
import pbl6.ctsv.drl.repository.assignment.DrlAssignmentRepository;
import pbl6.ctsv.drl.service.assignment.DrlAssignmentReader.Representation;
import pbl6.ctsv.drl.service.assignment.DrlAssignmentReader.Snapshot;
import pbl6.ctsv.drl.service.roster.DrlAssignmentValidator.ClassPeople;
import pbl6.ctsv.drl.service.roster.DrlAssignmentValidator.FacultyPerson;
import pbl6.ctsv.drl.service.roster.DrlAssignmentValidator;
import pbl6.ctsv.drl.service.round.DrlRoundReader;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.ReadUnavailable;

/** Owns the transaction from the source gate through the audit and the final representation. */
public final class DrlAssignmentCommands {
    private record Locked(Snapshot snapshot, Representation current) {
        void requireUnblocked(Role role) {
            var user = current.facts().assignedUser(snapshot.rows().getFirst(), role);
            DrlAssignmentViews.requireUnblocked(snapshot, role, user);
        }
    }

    private final TransactionTemplate transaction;
    private final FoundationAuthzPort authz;
    private final DrlReferenceData references;
    private final DrlAssignmentRepository store;
    private final DrlAssignmentReader reader;
    private final DrlAssignmentValidator validator;
    private final DrlRoundReader rounds;
    private final DrlContextualRoleContributor roles;
    private final DrlAssignmentDocuments documents;

    public DrlAssignmentCommands(PlatformTransactionManager transactions, FoundationAuthzPort authz,
                                 DrlReferenceData references, DrlAssignmentRepository store,
                                 DrlAssignmentReader reader, DrlAssignmentValidator validator,
                                 DrlRoundReader rounds, DrlContextualRoleContributor roles,
                                 DrlAssignmentDocuments documents) {
        this.transaction = new TransactionTemplate(transactions);
        this.authz = authz;
        this.references = references;
        this.store = store;
        this.reader = reader;
        this.validator = validator;
        this.rounds = rounds;
        this.roles = roles;
        this.documents = documents;
    }

    public DrlView saveClass(long actor, long roundId, long classRoundId, String tag,
                             ClassroomInput input) {
        return execute(actor, roundId, classRoundId, null, tag, locked -> {
            Snapshot snapshot = locked.snapshot();
            Scope before = snapshot.rows().getFirst();
            requireCurrentFaculty(locked, before);
            String explanation = editReason(snapshot, input.reason());
            Long leaderId = input.leaderStudentId();
            Long advisorId = input.advisorStaffId();
            validateClass(locked, before, leaderId, advisorId);
            DrlAccess.requireManage(authz, actor);
            store.saveClass(actor, snapshot.round(), before, leaderId, advisorId, explanation, locked.current().version());
            documents.replaceClass(snapshot, before, leaderId, advisorId);
            return afterEdit(locked, classRoundId, null);
        });
    }

    public DrlView saveFaculty(long actor, long roundId, long facultyRoundId, String tag,
                               FacultyInput input) {
        return execute(actor, roundId, null, facultyRoundId, tag, locked -> {
            Snapshot snapshot = locked.snapshot();
            Scope before = snapshot.rows().getFirst();
            String explanation = editReason(snapshot, input.reason());
            Long representativeId = input.representativeStaffId();
            validateFaculty(locked, before, representativeId);
            DrlAccess.requireManage(authz, actor);
            store.saveFaculty(actor, snapshot.round(), before, representativeId, explanation, locked.current().version());
            documents.replaceFaculty(snapshot, representativeId);
            return afterEdit(locked, null, facultyRoundId);
        });
    }

    public DrlView open(long actor, long roundId, String tag) {
        return execute(actor, roundId, null, null, tag, locked -> {
            validateOpening(locked);
            DrlAccess.requireManage(authz, actor);
            store.open(actor, roundId, locked.current().version(), locked.current().started());
            roles.invalidateAfterCommit();
            return rounds.detail(actor, roundId);
        });
    }

    private DrlView execute(long actor, long roundId, Long classRoundId, Long facultyRoundId, String tag,
                            Function<Locked, DrlView> action) {
        DrlAccess.requireManage(authz, actor);
        try {
            boolean historical = store.published(roundId);
            return transaction.execute(tx -> {
                var source = historical ? null : references.openSnapshot();
                var locked = store.lock(roundId, classRoundId, facultyRoundId);
                // A grant can expire while waiting. Do not reveal whether the requested path exists first.
                DrlAccess.requireManage(authz, actor);
                var round = locked.orElseThrow(DrlProblem::notFound);
                var snapshot = reader.snapshot(round, classRoundId, facultyRoundId, source);
                var current = reader.render(snapshot, classRoundId, facultyRoundId, true);
                DrlView.requireCurrentTag(tag, current.view().etag());
                var result = action.apply(new Locked(snapshot, current));
                DrlAccess.requireManage(authz, actor);
                return result;
            });
        } catch (ReadUnavailable unavailable) {
            throw DrlProblem.syncUnavailable(unavailable);
        } catch (DataAccessException | TransactionException failure) {
            throw DrlProblem.rejectedWrite(failure);
        }
    }

    private DrlView afterEdit(Locked locked, Long classRoundId, Long facultyRoundId) {
        var before = locked.snapshot();
        var after = reader.snapshot(before.round(), classRoundId, facultyRoundId, before.source());
        return reader.render(after, classRoundId, facultyRoundId, false, locked.current().facts().serving()).view();
    }

    private void validateOpening(Locked locked) {
        var snapshot = locked.snapshot();
        // Defense-in-depth: GET omits ETag outside DRAFT, so stale callers normally fail at If-Match (412).
        if (snapshot.round().status() != RoundStatus.DRAFT) {
            throw DrlProblem.conflict("DRL_ROUND_CHANGE_FORBIDDEN", "Chỉ có thể mở đợt đã lập.");
        }
        if (snapshot.rows().stream().noneMatch(row -> row.ballotCount() > 0)) {
            throw DrlProblem.emptyRound();
        }
        var classes = new ArrayList<ClassPeople>();
        var faculties = new ArrayList<FacultyPerson>();
        for (Scope row : snapshot.rows()) {
            faculties.add(new FacultyPerson(row.facultyId(), row.representativeStaffId()));
            if (row.classRoundId() != null) {
                requireCurrentFaculty(locked, row);
                classes.add(new ClassPeople(row.evaluationClassId(), row.leaderStudentId(), row.advisorStaffId()));
            }
        }
        var facts = locked.current().facts();
        validator.requireValid(snapshot.source(), snapshot.round().semesterId(), true,
                classes, faculties.stream().distinct().toList(), facts.serving(), facts.leaders());
    }

    private void validateClass(Locked locked, Scope before, Long leaderId, Long advisorId) {
        var snapshot = locked.snapshot();
        boolean leaderChanged = !Objects.equals(leaderId, before.leaderStudentId());
        boolean advisorChanged = !Objects.equals(advisorId, before.advisorStaffId());
        boolean open = snapshot.round().status() == RoundStatus.OPEN;
        if (open) {
            var missing = new ArrayList<FieldIssue>(2);
            if (leaderId == null) {
                missing.add(new FieldIssue("leaderStudentId", true, "Không thể bỏ trống phân công khi đợt đang mở."));
            }
            if (advisorId == null) {
                missing.add(new FieldIssue("advisorStaffId", true, "Không thể bỏ trống phân công khi đợt đang mở."));
            }
            if (!missing.isEmpty()) {
                throw DrlProblem.invalidRosterAssignments(missing);
            }
            if (leaderChanged) {
                locked.requireUnblocked(Role.LEADER);
            }
            if (advisorChanged) {
                locked.requireUnblocked(Role.ADVISOR);
            }
        }
        // Correct each position independently. Opening still validates every saved assignment.
        var proposed = new ClassPeople(before.evaluationClassId(),
                leaderChanged ? leaderId : null, advisorChanged ? advisorId : null);
        var facts = locked.current().facts();
        validator.requireValidEdit(snapshot.source(), snapshot.round().semesterId(), List.of(proposed), List.of(),
                facts.serving(), facts.leaders());
        if (!leaderChanged && !advisorChanged) {
            throw DrlProblem.noChange();
        }
    }

    private void validateFaculty(Locked locked, Scope before, Long representativeId) {
        var snapshot = locked.snapshot();
        boolean changed = !Objects.equals(representativeId, before.representativeStaffId());
        boolean open = snapshot.round().status() == RoundStatus.OPEN;
        if (open) {
            requirePerson(representativeId, "representativeStaffId");
        }
        if (!changed) {
            throw DrlProblem.noChange();
        }
        if (open) {
            locked.requireUnblocked(Role.REPRESENTATIVE);
        }
        var proposed = new FacultyPerson(before.facultyId(), representativeId);
        validator.requireValidEdit(snapshot.source(), snapshot.round().semesterId(), List.of(), List.of(proposed),
                locked.current().facts().serving(), null);
    }

    private static void requirePerson(Long id, String field) {
        if (id == null) {
            throw DrlProblem.invalidRosterAssignments(
                    List.of(new FieldIssue(field, true, "Không thể bỏ trống phân công khi đợt đang mở.")));
        }
    }

    private static void requireCurrentFaculty(Locked locked, Scope row) {
        if (locked.current().facts().scopeChanged(row.evaluationClassId())) {
            throw DrlProblem.conflict("DRL_ROSTER_SCOPE_CHANGED", "Khoa quản lý lớp không còn khớp.");
        }
    }

    private static String editReason(Snapshot snapshot, String reason) {
        // Defense-in-depth: GET omits ETag on PUBLISHED, so stale callers normally fail at If-Match (412).
        if (snapshot.round().status() == RoundStatus.PUBLISHED) {
            throw DrlProblem.conflict("DRL_PUBLISHED_ROSTER_LOCKED", "Đợt đã công bố.");
        }
        String value = reason == null ? "" : DrlWire.trimText(reason);
        if (snapshot.round().status() == RoundStatus.DRAFT && value.isEmpty()) {
            return null;
        }
        if (value.length() < 5 || value.length() > 500) {
            throw DrlProblem.invalidField("reason", "Lý do cần từ 5 đến 500 ký tự.");
        }
        return value;
    }
}
