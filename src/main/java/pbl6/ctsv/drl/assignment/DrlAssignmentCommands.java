package pbl6.ctsv.drl.assignment;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.assignment.DrlAssignmentModels.Scope;
import pbl6.ctsv.drl.assignment.DrlAssignmentReader.Representation;
import pbl6.ctsv.drl.assignment.DrlAssignmentReader.Snapshot;
import pbl6.ctsv.drl.authz.DrlContextualRoleContributor;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.roster.DrlAssignmentValidator;
import pbl6.ctsv.drl.roster.DrlAssignmentValidator.ClassPeople;
import pbl6.ctsv.drl.roster.DrlAssignmentValidator.FacultyPerson;
import pbl6.ctsv.drl.roster.DrlRosterModels.Role;
import pbl6.ctsv.drl.round.DrlRoundAccess;
import pbl6.ctsv.drl.round.DrlRoundModels.RoundStatus;
import pbl6.ctsv.drl.round.DrlRoundModels.View;
import pbl6.ctsv.drl.round.DrlRoundReader;
import pbl6.ctsv.drl.web.DrlProblemAdvice;
import pbl6.ctsv.drl.web.DrlProblemAdvice.FieldIssue;
import pbl6.ctsv.drl.web.DrlRequestHeaders;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.ReadUnavailable;

/** Owns the transaction from the source gate through the audit and the final representation. */
public final class DrlAssignmentCommands {
    private record Locked(Snapshot snapshot, Representation current) {}

    private final TransactionTemplate transaction;
    private final FoundationAuthzPort authz;
    private final DrlReferenceData references;
    private final DrlAssignmentStore store;
    private final DrlAssignmentReader reader;
    private final DrlAssignmentValidator validator;
    private final DrlAssignmentWrites writes;
    private final DrlRoundReader rounds;
    private final DrlContextualRoleContributor roles;

    DrlAssignmentCommands(PlatformTransactionManager transactions, FoundationAuthzPort authz,
                          DrlReferenceData references, DrlAssignmentStore store, DrlAssignmentReader reader,
                          DrlAssignmentValidator validator, DrlAssignmentWrites writes,
                          DrlRoundReader rounds, DrlContextualRoleContributor roles) {
        this.transaction = new TransactionTemplate(transactions);
        this.authz = authz;
        this.references = references;
        this.store = store;
        this.reader = reader;
        this.validator = validator;
        this.writes = writes;
        this.rounds = rounds;
        this.roles = roles;
    }

    public View saveClass(long actor, long roundId, long classRoundId, String tag,
                          Long leaderId, Long advisorId, String reason) {
        return execute(actor, roundId, classRoundId, null, tag, locked -> {
            Snapshot snapshot = locked.snapshot();
            Scope before = snapshot.rows().getFirst();
            requireCurrentFaculty(locked, before);
            String explanation = editReason(snapshot, reason);
            validateClass(snapshot, before, leaderId, advisorId);
            DrlRoundAccess.requireManage(authz, actor);
            writes.saveClass(actor, snapshot.round(), before, leaderId, advisorId, explanation, locked.current().version());
            return afterEdit(snapshot, classRoundId, null);
        });
    }

    public View saveFaculty(long actor, long roundId, long facultyRoundId, String tag,
                            Long representativeId, String reason) {
        return execute(actor, roundId, null, facultyRoundId, tag, locked -> {
            Snapshot snapshot = locked.snapshot();
            Scope before = snapshot.rows().getFirst();
            String explanation = editReason(snapshot, reason);
            validateFaculty(snapshot, before, representativeId);
            DrlRoundAccess.requireManage(authz, actor);
            writes.saveFaculty(actor, snapshot.round(), before, representativeId, explanation, locked.current().version());
            return afterEdit(snapshot, null, facultyRoundId);
        });
    }

    public View open(long actor, long roundId, String tag) {
        return execute(actor, roundId, null, null, tag, locked -> {
            validateOpening(locked);
            DrlRoundAccess.requireManage(authz, actor);
            writes.open(actor, roundId, locked.current().version());
            roles.invalidateAfterCommit();
            return rounds.detail(actor, roundId);
        });
    }

    private View execute(long actor, long roundId, Long classRoundId, Long facultyRoundId, String tag,
                         Function<Locked, View> action) {
        DrlRoundAccess.requireManage(authz, actor);
        try {
            boolean historical = store.published(roundId);
            return transaction.execute(tx -> {
                var source = historical ? null : references.openSnapshot();
                var locked = writes.lock(roundId, classRoundId, facultyRoundId);
                // A grant can expire while waiting. Do not reveal whether the requested path exists first.
                DrlRoundAccess.requireManage(authz, actor);
                var round = locked.orElseThrow(DrlProblemAdvice::notFound);
                var snapshot = reader.snapshot(round, classRoundId, facultyRoundId, source);
                var current = reader.render(snapshot, classRoundId, facultyRoundId, true);
                DrlRequestHeaders.requireCurrentTag(tag, current.view().etag());
                return action.apply(new Locked(snapshot, current));
            });
        } catch (ReadUnavailable unavailable) {
            throw DrlProblemAdvice.syncUnavailable(unavailable);
        } catch (DataAccessException | TransactionException failure) {
            throw DrlProblemAdvice.rejectedWrite(failure);
        }
    }

    private View afterEdit(Snapshot before, Long classRoundId, Long facultyRoundId) {
        var after = reader.snapshot(before.round(), classRoundId, facultyRoundId, before.source());
        return reader.render(after, classRoundId, facultyRoundId, false).view();
    }

    private void validateOpening(Locked locked) {
        var snapshot = locked.snapshot();
        if (snapshot.round().status() != RoundStatus.DRAFT) {
            throw DrlProblemAdvice.roundConflict("DRL_ROUND_CHANGE_FORBIDDEN", "Chỉ có thể mở đợt đã lập.");
        }
        if (snapshot.rows().stream().noneMatch(row -> row.ballotCount() > 0)) {
            throw DrlProblemAdvice.emptyRound();
        }
        var classes = new ArrayList<ClassPeople>();
        var faculties = new ArrayList<FacultyPerson>();
        for (Scope row : snapshot.rows()) {
            faculties.add(new FacultyPerson(row.facultyId(), row.representativeStaffId()));
            if (row.classRoundId() != null) {
                requireCurrentFaculty(locked, row);
                classes.add(new ClassPeople(row.evaluationClassId(), row.facultyId(), row.leaderStudentId(),
                        row.advisorStaffId()));
            }
        }
        validator.requireValid(snapshot.source(), snapshot.round().semesterId(), true,
                classes, faculties.stream().distinct().toList());
    }

    private void validateClass(Snapshot snapshot, Scope before, Long leaderId, Long advisorId) {
        boolean leaderChanged = !Objects.equals(leaderId, before.leaderStudentId());
        boolean advisorChanged = !Objects.equals(advisorId, before.advisorStaffId());
        boolean open = snapshot.round().status() == RoundStatus.OPEN;
        if (open) {
            requirePerson(leaderId, "leaderStudentId");
            requirePerson(advisorId, "advisorStaffId");
            if (leaderChanged) {
                DrlAssignmentViews.requireUnblocked(snapshot, Role.LEADER);
            }
            if (advisorChanged) {
                DrlAssignmentViews.requireUnblocked(snapshot, Role.ADVISOR);
            }
        }
        // An unchanged incumbent may have left the class or faculty since the round opened.
        var proposed = new ClassPeople(before.evaluationClassId(), before.facultyId(),
                open && !leaderChanged ? null : leaderId, open && !advisorChanged ? null : advisorId);
        validator.requireValidEdit(snapshot.source(), snapshot.round().semesterId(), List.of(proposed), List.of());
        if (!leaderChanged && !advisorChanged) {
            throw DrlProblemAdvice.noChange();
        }
    }

    private void validateFaculty(Snapshot snapshot, Scope before, Long representativeId) {
        boolean changed = !Objects.equals(representativeId, before.representativeStaffId());
        if (snapshot.round().status() == RoundStatus.OPEN) {
            requirePerson(representativeId, "representativeStaffId");
            if (!changed) {
                throw DrlProblemAdvice.noChange();
            }
            DrlAssignmentViews.requireUnblocked(snapshot, Role.REPRESENTATIVE);
        }
        var proposed = new FacultyPerson(before.facultyId(), representativeId);
        validator.requireValidEdit(snapshot.source(), snapshot.round().semesterId(), List.of(), List.of(proposed));
        if (!changed) {
            throw DrlProblemAdvice.noChange();
        }
    }

    private static void requirePerson(Long id, String field) {
        if (id == null) {
            throw DrlProblemAdvice.invalidRosterAssignments(
                    List.of(new FieldIssue(field, true, "Không thể bỏ trống phân công khi đợt đang mở.")));
        }
    }

    private static void requireCurrentFaculty(Locked locked, Scope row) {
        if (locked.current().facts().scopeChanged(row.evaluationClassId())) {
            throw DrlProblemAdvice.roundConflict("DRL_ROSTER_SCOPE_CHANGED", "Khoa quản lý lớp không còn khớp.");
        }
    }

    private static String editReason(Snapshot snapshot, String reason) {
        if (snapshot.round().status() == RoundStatus.PUBLISHED) {
            throw DrlProblemAdvice.roundConflict("DRL_PUBLISHED_ROSTER_LOCKED", "Đợt đã công bố.");
        }
        String value = reason == null ? "" : reason.strip();
        if (snapshot.round().status() == RoundStatus.DRAFT && value.isEmpty()) {
            return null;
        }
        if (value.length() < 5 || value.length() > 500) {
            throw DrlProblemAdvice.invalidField("reason", "Lý do cần từ 5 đến 500 đơn vị UTF-16.");
        }
        return value;
    }
}
