package pbl6.ctsv.drl.service.round;

import java.time.Instant;
import java.util.Objects;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.authz.DrlAccess;
import pbl6.ctsv.drl.dto.DrlView;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.dto.round.DrlRoundRequest.BulkDeadlineInput;
import pbl6.ctsv.drl.dto.round.DrlRoundRequest.DeadlineInput;
import pbl6.ctsv.drl.dto.round.DrlRoundRequest.Schedule;
import pbl6.ctsv.drl.dto.round.DrlRoundRequest.ScheduleInput;
import pbl6.ctsv.drl.dto.round.DrlRoundResponse.DeadlineDetail;
import pbl6.ctsv.drl.dto.round.DrlRoundResponse.BulkDeadlineResult;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.round.DrlRoundRepository.DeadlineRow;
import pbl6.ctsv.drl.repository.round.DrlRoundRepository.RoundRow;
import pbl6.ctsv.drl.repository.round.DrlRoundRepository;
import pbl6.ctsv.drl.repository.round.DrlRoundWrites;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;

/** Writes pinned-round settings, empty-draft removal and personal deadlines with atomic audit. */
public final class DrlRoundChanges {
    private final FoundationAuthzPort access;
    private final DrlRoundWrites writes;
    private final TransactionTemplate transaction;
    private final DrlRoundReader reader;
    private final DrlRoundRepository repository;

    public DrlRoundChanges(FoundationAuthzPort access, DrlRoundWrites writes, PlatformTransactionManager transactions,
                           DrlRoundReader reader, DrlRoundRepository repository) {
        this.access = access;
        this.writes = writes;
        this.transaction = new TransactionTemplate(transactions);
        this.reader = reader;
        this.repository = repository;
    }

    public DrlView patchSchedule(long actor, long roundId, String suppliedTag, ScheduleInput input) {
        DrlAccess.requireManage(access, actor);
        try {
            return transaction.execute(status -> changeSchedule(actor, roundId, suppliedTag, input));
        } catch (DataAccessException | TransactionException failure) {
            throw DrlProblem.rejectedWrite(failure);
        }
    }

    public DeadlineDetail patchDeadline(long actor, long roundId, long ballotId, DeadlineInput input) {
        DrlAccess.requireManage(access, actor);
        try {
            return transaction.execute(status -> changeDeadline(actor, roundId, ballotId, input));
        } catch (DataAccessException | TransactionException failure) {
            throw DrlProblem.rejectedWrite(failure);
        }
    }

    public BulkDeadlineResult bulkDeadlines(long actor, long roundId, BulkDeadlineInput input, boolean apply) {
        DrlAccess.requireManage(access, actor);
        try {
            return transaction.execute(status -> {
                // All individual writes hold a shared round lock through commit. Serialize a batch
                // with those writes before checking the server clock, scope and remaining eligibility.
                if (apply) {
                    if (!writes.lockForChange(roundId)) {
                        throw DrlProblem.notFound();
                    }
                } else {
                    repository.lockRoundForRead(roundId);
                }
                DrlAccess.requireManage(access, actor);
                var round = repository.readRound(roundId);
                requireOpenForDeadline(round.status());
                var schedule = round.schedule();
                var proposed = input.extendedSelfDeadline();
                if (!proposed.isAfter(repository.serverTime()) || !proposed.isAfter(schedule.commonSelfDeadline())
                        || proposed.isAfter(schedule.classDeadline())) {
                    throw deadlineConflict("Hạn mới phải sau giờ hiện tại và hạn chung, đồng thời không vượt hạn chấm của lớp.");
                }
                var counts = writes.deadlineCounts(roundId, input);
                if (counts.selectedCount() != input.ballotIds().size()) {
                    throw DrlProblem.notFound();
                }
                int updated = apply && counts.eligibleCount() > 0
                        ? writes.extendDeadlines(actor, roundId, input, schedule.commonSelfDeadline()) : 0;
                if (apply && updated != counts.eligibleCount()) {
                    throw deadlineConflict("Danh sách đủ điều kiện đã thay đổi. Hãy kiểm tra lại.");
                }
                DrlAccess.requireManage(access, actor);
                return new BulkDeadlineResult(counts.roundId(), counts.selectedCount(), counts.confirmedCount(),
                        counts.lockedCount(), counts.unchangedCount(), counts.eligibleCount(), updated);
            });
        } catch (DataAccessException | TransactionException failure) {
            throw DrlProblem.rejectedWrite(failure);
        }
    }

    public void deleteDraft(long actor, long roundId, String suppliedTag, String reason) {
        DrlAccess.requireManage(access, actor);
        try {
            transaction.executeWithoutResult(status -> {
                var row = lockForChange(actor, roundId);
                var current = reader.renderRound(row, true, true);
                DrlAccess.requireManage(access, actor);
                DrlView.requireCurrentTag(suppliedTag, current.response().etag());
                if (!current.deletable()) {
                    throw DrlProblem.conflict("DRL_ROUND_DELETE_FORBIDDEN",
                            "Chỉ xóa đợt đã lập khi danh sách xét đang trống.");
                }
                writes.deleteDraft(actor, row, reason);
                DrlAccess.requireManage(access, actor);
            });
        } catch (DataAccessException | TransactionException failure) {
            throw DrlProblem.rejectedWrite(failure);
        }
    }

    private DrlView changeSchedule(long actor, long roundId, String suppliedTag, ScheduleInput input) {
        var row = lockForChange(actor, roundId);
        DrlView.requireCurrentTag(suppliedTag, DrlRoundReader.scheduleTag(row));
        if (input.title() != null && row.status() != RoundStatus.DRAFT) {
            throw DrlProblem.conflict("DRL_ROUND_CHANGE_FORBIDDEN", "Chỉ được sửa thông tin trước khi mở đợt.");
        }
        boolean rename = input.title() != null && !row.title().equals(input.title());
        if (!rename && row.schedule().equals(input.schedule())) {
            throw DrlProblem.noChange();
        }
        if (row.status() == RoundStatus.OPEN) {
            validateSchedule(row, input.schedule(), repository.serverTime());
        }
        writes.writeSchedule(actor, row, input, rename);
        var saved = reader.renderRound(repository.readRound(roundId), true, true).response();
        DrlAccess.requireManage(access, actor);
        return saved;
    }

    private DeadlineDetail changeDeadline(long actor, long roundId, long ballotId, DeadlineInput input) {
        reader.lockManagedDeadline(actor, roundId, ballotId);
        var row = repository.readDeadline(roundId, ballotId);
        requireOpenForDeadline(row.status());

        var proposed = input.extendedSelfDeadline();
        validateDeadline(row, proposed, repository.serverTime());
        writes.writeDeadline(actor, row, input,
                DrlRoundPolicy.effectiveSelfDeadline(row.commonSelfDeadline(), row.extendedSelfDeadline()),
                DrlRoundPolicy.effectiveSelfDeadline(row.commonSelfDeadline(), proposed));
        var saved = reader.renderDeadline(repository.readDeadline(roundId, ballotId));
        DrlAccess.requireManage(access, actor);
        return saved;
    }

    private RoundRow lockForChange(long actor, long roundId) {
        boolean exists = writes.lockForChange(roundId);
        DrlAccess.requireManage(access, actor);
        if (!exists) {
            throw DrlProblem.notFound();
        }
        var row = repository.readRound(roundId);
        if (!DrlRoundPolicy.canUpdateSchedule(row.status())) {
            throw roundPublished();
        }
        return row;
    }

    private void validateSchedule(RoundRow row, Schedule proposed, Instant now) {
        var current = row.schedule();
        if (DrlRoundPolicy.changesLockedSchedule(current, proposed, now)) {
            throw deadlineConflict("Khung chấm cấp lớp đã bắt đầu. Chỉ có thể kéo dài hạn chấm của lớp.");
        }
        if (cutsPersonalDeadline(row.roundId(), current, proposed, now)) {
            throw deadlineConflict("Lịch mới cắt thời gian tự đánh giá của phiếu có hạn riêng đang hiệu lực.");
        }
    }

    private static void validateDeadline(DeadlineRow row, Instant proposed, Instant now) {
        if (DrlRoundPolicy.isClassLocked(row)) {
            throw DrlProblem.conflict("DRL_CLASS_RESULT_LOCKED", "Lớp đã chốt hoặc đã lập hồ sơ.");
        }
        if (row.selfConfirmed()) {
            throw deadlineConflict("Sinh viên đã xác nhận điểm tự đánh giá.");
        }
        if (Objects.equals(row.extendedSelfDeadline(), proposed)) {
            throw DrlProblem.noChange();
        }
        if (!DrlRoundPolicy.isPermittedDeadline(row, now, proposed)) {
            throw deadlineConflict("Hạn riêng phải sau giờ hiện tại và hạn chung, đồng thời không vượt hạn chấm của lớp.");
        }
    }

    private static void requireOpenForDeadline(RoundStatus status) {
        if (status == RoundStatus.DRAFT) {
            throw DrlProblem.conflict("DRL_ROUND_CHANGE_FORBIDDEN",
                    "Chỉ quản lý hạn gia hạn cá nhân khi đợt đang mở.");
        }
        if (status == RoundStatus.PUBLISHED) {
            throw roundPublished();
        }
    }

    private boolean cutsPersonalDeadline(long roundId, Schedule current, Schedule proposed, Instant now) {
        if (current.selfStartAt().equals(proposed.selfStartAt())
                && current.commonSelfDeadline().equals(proposed.commonSelfDeadline())
                && current.classDeadline().equals(proposed.classDeadline())) {
            return false;
        }
        boolean interrupts = DrlRoundPolicy.interruptsStartedSelfAssessment(current, proposed, now);
        return writes.cutsPersonalDeadline(roundId, proposed, now, interrupts);
    }

    private static DrlProblem roundPublished() {
        return DrlProblem.conflict("DRL_ROUND_CHANGE_FORBIDDEN", "Đợt đã công bố.");
    }

    private static DrlProblem deadlineConflict(String detail) {
        return DrlProblem.conflict("DRL_PERSONAL_DEADLINE_CONFLICT", detail);
    }
}
