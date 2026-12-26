package pbl6.ctsv.drl.service.personal;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.time.Instant;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.dto.DrlPaging;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.dto.personal.DrlPersonalResponse.Collection;
import pbl6.ctsv.drl.dto.personal.DrlPersonalResponse.Detail;
import pbl6.ctsv.drl.dto.personal.DrlPersonalResponse.Item;
import pbl6.ctsv.drl.dto.personal.DrlPersonalResponse.Score;
import pbl6.ctsv.drl.dto.personal.DrlPersonalResponse.Meta;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.form.DrlFormRepository;
import pbl6.ctsv.drl.repository.personal.DrlPersonalRepository;
import pbl6.ctsv.drl.repository.personal.DrlPersonalRepository.Row;
import pbl6.ctsv.drl.service.scoring.DrlScoring;
import pbl6.ctsv.drl.service.scoring.DrlScoring.CellInput;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

import static pbl6.ctsv.drl.dto.DrlWire.id;
import static pbl6.ctsv.drl.dto.DrlWire.wire;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.SINH_VIEN;

public final class DrlPersonalService {
    private static final String READ = "drl.self.read";
    private static final String WRITE = "drl.self.interact";
    private final DrlPersonalRepository repository;
    private final DrlFormRepository forms;
    private final TransactionTemplate transaction;
    private final FoundationAuthzPort authz;
    private final StudentReferenceSource students;

    public DrlPersonalService(DrlPersonalRepository repository, DrlFormRepository forms,
                              PlatformTransactionManager transactions, FoundationAuthzPort authz,
                              StudentReferenceSource students) {
        this.repository = repository;
        this.forms = forms;
        this.transaction = new TransactionTemplate(transactions);
        this.authz = authz;
        this.students = students;
    }

    public Collection list(UserIdentity actor, String lifecycle, int page, int size) {
        requireStudent(actor);
        requirePermission(READ);
        return transaction.execute(status -> {
            var result = repository.list(actor.studentId(), "HISTORY".equals(lifecycle) ? RoundStatus.PUBLISHED : RoundStatus.OPEN,
                    page, size);
            var ids = result.rows().stream().map(Row::semesterId).collect(Collectors.toSet());
            var terms = ids.isEmpty() ? Map.<Long, StudentReferenceSource.SemesterIdentity>of()
                    : safe(students.semesterIdentities(ids));
            Instant now = repository.serverTime();
            boolean writable = permission(WRITE);
            var items = result.rows().stream().map(row -> item(row,
                    terms.get(row.semesterId()), now, writable)).toList();
            requirePermission(READ);
            return new Collection(items, DrlPaging.of(page, size, result.total()), List.of(), new Meta("DRL", "CA_NHAN"));
        });
    }

    public Detail detail(UserIdentity actor, long ballotId) {
        Row target = requireOwner(actor, ballotId);
        requirePermission(READ);
        return transaction.execute(status -> {
            repository.lock(target, false);
            Row row = requireOwner(actor, ballotId);
            requirePermission(READ);
            var form = forms.load(row.formVersionId());
            Instant now = repository.serverTime();
            boolean hidden = now.isBefore(row.selfStartAt());
            Map<String, String> stored = hidden ? Map.of() : repository.scores(ballotId);
            var scores = form.groups().stream().flatMap(group -> group.criteria().stream())
                    .filter(criterion -> "SCORING".equals(criterion.kind()))
                    .map(criterion -> new Score(criterion.criterionId(), stored.get(criterion.criterionId()))).toList();
            var identities = safe(students.studentIdentities(Set.of(row.studentId())));
            var classes = safe(students.classIdentities(Set.of(row.classId())));
            var terms = safe(students.semesterIdentities(Set.of(row.semesterId())));
            var student = identities.get(row.studentId());
            var classroom = classes.get(row.classId());
            var term = terms.get(row.semesterId());
            var item = item(row, term, now, permission(WRITE));
            String draftTotal = hidden || row.detailCount() == 0 ? null : total(row);
            requirePermission(READ);
            return new Detail(item, form, scores, draftTotal, student == null ? null : student.fullName(),
                    student == null ? null : student.mssv(), classroom == null ? null : classroom.name(), wire(now));
        });
    }

    public void write(UserIdentity actor, long ballotId, boolean confirm, Supplier<List<CellInput>> payload) {
        Row target = requireOwner(actor, ballotId);
        requirePermission(WRITE);
        requireWritable(target, repository.serverTime());
        // Reading HTTP input can block. Finish it before opening a database transaction.
        List<CellInput> inputs = payload.get();
        try {
            transaction.executeWithoutResult(status -> {
                repository.lock(target, true);
                Row row = requireOwner(actor, ballotId);
                requirePermission(WRITE);
                Instant now = repository.serverTime();
                requireWritable(row, now);
                var form = forms.load(row.formVersionId());
                var scoring = new DrlScoring(form);
                try {
                    var scores = scoring.score(confirm ? DrlScoring.Mode.SELF_CONFIRM : DrlScoring.Mode.SELF_DRAFT, inputs);
                    repository.save(actor.userId(), row, scores, confirm, now);
                } catch (DrlScoring.Rejected rejected) {
                    throw DrlProblem.scoreRejected(ballotId, rejected);
                }
                requirePermission(WRITE);
            });
        } catch (DataAccessException | TransactionException failure) {
            throw DrlProblem.rejectedWrite(failure);
        }
    }

    private Row requireOwner(UserIdentity actor, long ballotId) {
        Row row = repository.find(ballotId).orElseThrow(DrlProblem::notFound);
        if (actor == null || actor.studentId() == null || actor.studentId() != row.studentId()
                || row.status() == RoundStatus.DRAFT) {
            throw DrlProblem.notFound();
        }
        return row;
    }

    private static void requireStudent(UserIdentity actor) {
        if (actor == null || actor.studentId() == null) {
            throw DrlProblem.forbidden(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
        }
    }

    private void requirePermission(String permission) {
        var decision = authz.checkDynamic(SINH_VIEN, DRL, permission);
        if (decision == null || !decision.allowed()) {
            throw DrlProblem.forbidden(decision == null ? AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED) : decision);
        }
    }

    private boolean permission(String permission) {
        var decision = authz.checkDynamic(SINH_VIEN, DRL, permission);
        return decision != null && decision.allowed();
    }

    private static void requireWritable(Row row, Instant now) {
        if (row.status() == RoundStatus.PUBLISHED) {
            throw DrlProblem.forbiddenState("ROUND_READ_ONLY", "Đợt đã công bố và chỉ được xem.");
        }
        if (row.classLockedAt() != null) {
            throw DrlProblem.conflict("DRL_CLASS_RESULT_LOCKED", "Lớp đã chốt điểm.");
        }
        if (row.selfConfirmed()) {
            throw DrlProblem.conflict("DRL_INDIVIDUAL_SCORE_CONFIRMED", "Bạn đã xác nhận và không thể sửa điểm cá nhân.");
        }
        if (now.isBefore(row.selfStartAt()) || !now.isBefore(deadline(row))) {
            throw DrlProblem.forbiddenState("ACTION_FORBIDDEN_IN_STATE", "Hiện không trong thời gian tự đánh giá.");
        }
    }

    private static Item item(Row row, StudentReferenceSource.SemesterIdentity term, Instant now, boolean writePermission) {
        boolean hidden = now.isBefore(row.selfStartAt());
        String state;
        if (hidden) {
            state = "HIDDEN";
        } else if (row.selfConfirmed()) {
            state = "CONFIRMED";
        } else {
            state = row.detailCount() == 0 ? "NOT_SAVED" : "SAVED";
        }
        String selfTotal = null;
        if (!hidden) {
            if (row.selfConfirmed()) {
                selfTotal = total(row);
            } else if (row.classLockedAt() != null || !now.isBefore(deadline(row))) {
                selfTotal = "0.0";
            }
        }
        boolean writable = writePermission && row.status() == RoundStatus.OPEN && row.classLockedAt() == null
                && !row.selfConfirmed() && !hidden && now.isBefore(deadline(row));
        String classTotal = row.classLockedAt() != null && row.lockedClassTotal() != null
                ? row.lockedClassTotal() : row.storedClassTotal();
        String finalScore = row.officeTotal() == null ? classTotal : row.officeTotal();
        return new Item(id(row.ballotId()), id(row.roundId()), id(row.semesterId()), row.roundCode(), row.roundName(),
                term == null ? null : term.name(), term == null ? null : term.code(),
                row.extendedSelfDeadline() != null && row.extendedSelfDeadline().isAfter(row.commonSelfDeadline()),
                selfTotal, classTotal, row.lockedClassTotal(), row.lockedClassScoreSource(), row.status(),
                wire(row.selfStartAt()), wire(deadline(row)), row.selfConfirmed(),
                wire(row.selfConfirmedAt()), wire(row.classLockedAt()), state,
                row.officeTotal(), finalScore,
                classTotal == null ? null : row.classRating(), finalScore == null ? null : row.finalRating(),
                row.status() == RoundStatus.PUBLISHED, row.reason(), wire(row.adjustedAt()),
                writable ? List.of("update", "submit") : List.of());
    }

    private static String total(Row row) {
        return row.storedTotal() == null ? "0.0" : row.storedTotal();
    }

    private static Instant deadline(Row row) {
        return row.extendedSelfDeadline() != null && row.extendedSelfDeadline().isAfter(row.commonSelfDeadline())
                ? row.extendedSelfDeadline() : row.commonSelfDeadline();
    }

    private static <K, V> Map<K, V> safe(Map<K, V> values) {
        return values == null ? Map.of() : values;
    }
}
