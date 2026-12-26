package pbl6.ctsv.drl.service.classroom;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.dto.DrlPaging;
import pbl6.ctsv.drl.dto.DrlWire;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.dto.classroom.DrlClassResponse.BallotItem;
import pbl6.ctsv.drl.dto.classroom.DrlClassResponse.ClassItem;
import pbl6.ctsv.drl.dto.classroom.DrlClassResponse.Collection;
import pbl6.ctsv.drl.dto.classroom.DrlClassResponse.Detail;
import pbl6.ctsv.drl.dto.classroom.DrlClassResponse.Meta;
import pbl6.ctsv.drl.dto.classroom.DrlClassResponse.Score;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository.Ballot;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository.Cell;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository.Classroom;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository.Snapshot;
import pbl6.ctsv.drl.repository.form.DrlFormRepository;
import pbl6.ctsv.drl.service.scoring.DrlScoring;
import pbl6.ctsv.drl.service.scoring.DrlScoring.CellInput;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.GVCN;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.LOP_TRUONG;

/** Authorizes the attached class and coordinates each command in one short transaction. */
public final class DrlClassService {
    private static final String READ = "drl.class.read";
    private static final String WRITE = "drl.class.manage";
    private final DrlClassRepository store;
    private final DrlFormRepository forms;
    private final TransactionTemplate transaction;
    private final FoundationAuthzPort authz;
    private final DrlClassView view;

    public DrlClassService(DrlClassRepository repository, DrlFormRepository forms,
                           PlatformTransactionManager transactions, FoundationAuthzPort authz,
                           StudentReferenceSource students, StaffReferenceSource staff) {
        this.store = repository;
        this.forms = forms;
        this.transaction = new TransactionTemplate(transactions);
        this.authz = authz;
        this.view = new DrlClassView(repository, students, staff);
    }

    public Collection<ClassItem> list(UserIdentity actor, String lifecycle, int page, int size) {
        if (actor == null || (actor.studentId() == null && actor.staffId() == null)) {
            throw DrlProblem.forbidden(denied());
        }
        return transaction.execute(status -> {
            var roles = store.assignedRoles(actor.studentId(), actor.staffId());
            var leader = roles.leader() ? authz.checkDynamic(LOP_TRUONG, DRL, READ) : null;
            var advisor = roles.advisor() ? authz.checkDynamic(GVCN, DRL, READ) : null;
            if (!allowed(leader) && !allowed(advisor)) {
                throw DrlProblem.forbidden(leader != null ? leader : advisor == null ? denied() : advisor);
            }
            var rows = store.assigned(actor.studentId(), actor.staffId(), allowed(leader), allowed(advisor),
                    "HISTORY".equals(lifecycle) ? RoundStatus.PUBLISHED : RoundStatus.OPEN);
            var selected = rows.stream().skip((long) page * size).limit(size).toList();
            var lockedOrder = selected.stream().sorted(Comparator.comparingLong(Classroom::roundId)
                    .thenComparingLong(Classroom::facultyRoundId).thenComparingLong(Classroom::classRoundId)).toList();
            var projections = new HashMap<Long, DrlClassView.Model>();
            for (Classroom target : lockedOrder) {
                requireRead(actor, target);
                store.lockClass(target, false);
                Classroom row = scope(actor, target.classRoundId());
                requireRead(actor, row);
                var result = view.load(row, canManage(actor, row));
                projections.put(row.classRoundId(), result);
            }
            var milestones = store.milestones(selected.stream().map(Classroom::classRoundId).toList());
            var items = selected.stream().map(row -> {
                var model = projections.get(row.classRoundId());
                return view.classItem(model, requireRead(actor, model.classroom()), milestones.get(row.classRoundId()));
            }).toList();
            return new Collection<>(items, DrlPaging.of(page, size, rows.size()), List.of(), new Meta("DRL", "LOP"));
        });
    }

    public ClassItem overview(UserIdentity actor, long classRoundId) {
        Classroom target = scope(actor, classRoundId);
        requireRead(actor, target);
        return transaction.execute(status -> {
            store.lockClass(target, false);
            Classroom row = scope(actor, classRoundId);
            requireRead(actor, row);
            return context(actor, view.load(row, canManage(actor, row)));
        });
    }

    public Collection<BallotItem> ballots(UserIdentity actor, long classRoundId, String keyword, String filter,
                                         int page, int size) {
        Classroom target = scope(actor, classRoundId);
        requireRead(actor, target);
        return transaction.execute(status -> {
            store.lockClass(target, false);
            Classroom row = scope(actor, classRoundId);
            requireRead(actor, row);
            var model = view.load(row, canManage(actor, row));
            if (!model.visible() && !Set.of("ALL", "WAITING_SELF").contains(filter)) {
                throw forbiddenTime();
            }
            String search = DrlWire.fold(keyword);
            var result = model.rows().stream().map(ballot -> view.ballotItem(model, ballot))
                    .filter(item -> search.isEmpty() || DrlWire.fold(item.studentCode()).contains(search)
                            || DrlWire.fold(item.studentName()).contains(search))
                    .filter(item -> matches(item, filter))
                    .sorted(Comparator.comparing((BallotItem item) -> item.studentCode() == null ? "" : item.studentCode())
                            .thenComparing(item -> Long.parseLong(item.ballotId()))).toList();
            requireRead(actor, row);
            return new Collection<>(result.stream().skip((long) page * size).limit(size).toList(),
                    DrlPaging.of(page, size, result.size()), List.of(), new Meta("DRL", "LOP"));
        });
    }

    public Detail detail(UserIdentity actor, long classRoundId, long ballotId) {
        Classroom target = scope(actor, classRoundId);
        requireBallot(target, ballotId);
        requireRead(actor, target);
        return transaction.execute(status -> {
            store.lockClass(target, false);
            store.lockBallot(classRoundId, ballotId, false);
            Classroom row = scope(actor, classRoundId);
            requireRead(actor, row);
            if (store.serverTime().isBefore(row.classStartAt())) {
                throw forbiddenTime();
            }
            var model = view.load(row, canManage(actor, row));
            var form = forms.load(row.formVersionId());
            Ballot ballot = findBallot(model.rows(), ballotId);
            var stored = store.ballotCells(classRoundId, ballotId).stream()
                    .collect(Collectors.toMap(Cell::criterionId, value -> value));
            var scores = form.groups().stream().flatMap(group -> group.criteria().stream())
                    .filter(criterion -> "SCORING".equals(criterion.kind())).map(criterion -> {
                        var cell = stored.get(criterion.criterionId());
                        return new Score(criterion.criterionId(), ballot.selfConfirmed() && cell != null ? cell.selfScore() : null,
                                ballot.classScored() && cell != null ? cell.classScore() : null);
                    }).toList();
            return new Detail(view.ballotItem(model, ballot), context(actor, model), form, scores,
                    DrlWire.wire(model.now()));
        });
    }

    public void save(UserIdentity actor, long classRoundId, long ballotId, Supplier<List<CellInput>> payload) {
        Classroom target = scope(actor, classRoundId);
        Ballot initial = requireBallot(target, ballotId);
        requireManage(actor, target);
        requireWriteState(target, store.serverTime(), false);
        requireConfirmed(initial);
        List<CellInput> inputs = payload.get();
        try {
            transaction.executeWithoutResult(status -> {
                store.lockClass(target, false);
                store.lockBallot(classRoundId, ballotId, true);
                Classroom row = scope(actor, classRoundId);
                Ballot ballot = requireBallot(row, ballotId);
                requireManage(actor, row);
                Instant now = store.serverTime();
                requireWriteState(row, now, false);
                requireConfirmed(ballot);
                try {
                    var scored = new DrlScoring(forms.load(row.formVersionId())).score(DrlScoring.Mode.CLASS_SAVE, inputs);
                    store.save(actor.userId(), ballot, scored, now);
                } catch (DrlScoring.Rejected rejected) {
                    throw DrlProblem.scoreRejected(ballotId, rejected);
                }
                requireManage(actor, row);
            });
        } catch (DataAccessException | TransactionException error) {
            throw DrlProblem.rejectedWrite(error);
        }
    }

    public void close(UserIdentity actor, long classRoundId, Runnable payloadCheck) {
        Classroom target = scope(actor, classRoundId);
        requireManage(actor, target);
        requireWriteState(target, store.serverTime(), true);
        payloadCheck.run();
        try {
            transaction.executeWithoutResult(status -> {
                store.lockClass(target, true);
                store.lockBallots(classRoundId);
                Classroom row = scope(actor, classRoundId);
                requireManage(actor, row);
                Instant now = store.serverTime();
                requireWriteState(row, now, true);
                var ballots = store.ballots(classRoundId);
                var cells = store.cells(classRoundId).stream().collect(Collectors.groupingBy(Cell::ballotId));
                var scoring = new DrlScoring(forms.load(row.formVersionId()));
                now = store.serverTime();
                requireWriteState(row, now, true);
                var snapshots = new ArrayList<Snapshot>();
                for (Ballot ballot : ballots) {
                    String total = savedTotal(scoring, ballot, cells.getOrDefault(ballot.ballotId(), List.of()));
                    if (!DrlClassView.blockers(row, ballot, now, total).isEmpty()) {
                        throw DrlProblem.conflict("DRL_CLASS_LOCK_NOT_READY",
                                "Lớp còn phiếu chưa đủ điều kiện chốt. Hãy đọc lại danh sách phiếu chặn.");
                    }
                    snapshots.add(new Snapshot(ballot.ballotId(), ballot.selfConfirmed() ? total : "0.0",
                            ballot.selfConfirmed() ? "LT_CHAM" : "KHONG_TU_DANH_GIA"));
                }
                store.close(actor.userId(), row, snapshots, now);
                requireManage(actor, row);
            });
        } catch (DataAccessException | TransactionException error) {
            throw DrlProblem.rejectedWrite(error);
        }
    }

    /** Never let CLASS_SAVE turn a missing stored class cell into a zero during closure. */
    private static String savedTotal(DrlScoring scoring, Ballot ballot, List<Cell> cells) {
        if (!ballot.classScored() || cells.isEmpty()
                || cells.stream().anyMatch(cell -> !DrlClassView.normalized(cell.classScore()))) {
            return null;
        }
        try {
            return scoring.score(DrlScoring.Mode.CLASS_SAVE, cells.stream()
                    .map(cell -> new CellInput(cell.criterionId(), cell.classScore())).toList()).total();
        } catch (DrlScoring.Rejected invalidColumn) {
            return null;
        }
    }

    private static boolean matches(BallotItem item, String status) {
        return switch (status) {
            case "WAITING_SELF" -> !item.selfConfirmed();
            case "WAITING_CLASS" -> item.selfConfirmed() && !Boolean.TRUE.equals(item.classScored());
            case "CLASS_SAVED" -> Boolean.TRUE.equals(item.classScored());
            case "BLOCKING" -> !item.blockingReasons().isEmpty();
            default -> true;
        };
    }

    private Classroom scope(UserIdentity actor, long classRoundId) {
        Classroom row = store.find(classRoundId).orElseThrow(DrlProblem::notFound);
        if (row.status() == RoundStatus.DRAFT || (!isLeader(actor, row) && !isAdvisor(actor, row))) {
            throw DrlProblem.notFound();
        }
        return row;
    }

    private Ballot requireBallot(Classroom row, long ballotId) {
        return store.findBallot(row.classRoundId(), ballotId).orElseThrow(DrlProblem::notFound);
    }

    private static Ballot findBallot(List<Ballot> rows, long ballotId) {
        return rows.stream().filter(row -> row.ballotId() == ballotId).findFirst().orElseThrow(DrlProblem::notFound);
    }

    private ClassItem context(UserIdentity actor, DrlClassView.Model model) {
        long id = model.classroom().classRoundId();
        var milestones = store.milestones(List.of(id)).get(id);
        return view.classItem(model, requireRead(actor, model.classroom()), milestones);
    }

    private List<String> requireRead(UserIdentity actor, Classroom row) {
        var leader = isLeader(actor, row) ? authz.checkDynamic(LOP_TRUONG, DRL, READ) : null;
        var advisor = isAdvisor(actor, row) ? authz.checkDynamic(GVCN, DRL, READ) : null;
        if (!allowed(leader) && !allowed(advisor)) {
            throw DrlProblem.forbidden(leader != null ? leader : advisor == null ? denied() : advisor);
        }
        var roles = new ArrayList<String>(2);
        if (allowed(leader)) roles.add("lop_truong");
        if (allowed(advisor)) roles.add("gvcn");
        return List.copyOf(roles);
    }

    private boolean canManage(UserIdentity actor, Classroom row) {
        return isLeader(actor, row) && allowed(authz.checkDynamic(LOP_TRUONG, DRL, WRITE));
    }

    private void requireManage(UserIdentity actor, Classroom row) {
        if (!isLeader(actor, row)) {
            throw DrlProblem.forbidden(denied());
        }
        var decision = authz.checkDynamic(LOP_TRUONG, DRL, WRITE);
        if (!allowed(decision)) {
            throw DrlProblem.forbidden(decision == null ? denied() : decision);
        }
    }

    private static boolean isLeader(UserIdentity actor, Classroom row) {
        return actor != null && actor.studentId() != null && actor.studentId().equals(row.leaderId());
    }

    private static boolean isAdvisor(UserIdentity actor, Classroom row) {
        return actor != null && actor.staffId() != null && actor.staffId().equals(row.advisorId());
    }

    private static boolean allowed(AuthorizationDecision value) {
        return value != null && value.allowed();
    }

    private static AuthorizationDecision denied() {
        return AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED);
    }

    private static void requireConfirmed(Ballot ballot) {
        if (!ballot.selfConfirmed()) {
            throw DrlProblem.conflict("DRL_STUDENT_NOT_CONFIRMED", "Sinh viên chưa xác nhận tự đánh giá.");
        }
    }

    private static DrlProblem forbiddenTime() {
        return DrlProblem.forbiddenState("ACTION_FORBIDDEN_IN_STATE", "Chức năng chưa mở hoặc đã hết khung ghi điểm lớp.");
    }

    private static void requireWriteState(Classroom row, Instant now, boolean close) {
        if (row.status() == RoundStatus.PUBLISHED) {
            throw DrlProblem.forbiddenState("ROUND_READ_ONLY", "Đợt đã công bố và chỉ được xem.");
        }
        if (row.classLockedAt() != null) {
            throw DrlProblem.conflict("DRL_CLASS_RESULT_LOCKED", "Lớp đã chốt điểm.");
        }
        if (now.isBefore(row.classStartAt()) || (!close && !now.isBefore(row.classDeadline()))) {
            throw forbiddenTime();
        }
    }
}
