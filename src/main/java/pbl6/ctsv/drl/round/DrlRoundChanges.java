package pbl6.ctsv.drl.round;

import java.time.Instant;
import java.util.Objects;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.round.DrlRoundModels.DeadlineInput;
import pbl6.ctsv.drl.round.DrlRoundModels.Schedule;
import pbl6.ctsv.drl.round.DrlRoundModels.ScheduleInput;
import pbl6.ctsv.drl.round.DrlRoundReader.DeadlineRow;
import pbl6.ctsv.drl.round.DrlRoundReader.RoundRow;
import pbl6.ctsv.drl.support.DrlAccess;
import pbl6.ctsv.drl.support.DrlProblem;
import pbl6.ctsv.drl.support.DrlSqlSupport;
import pbl6.ctsv.drl.support.DrlView;
import pbl6.ctsv.drl.support.DrlWire;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.shared.audit.AuditWriter;

/** Changes a round's schedule or a single ballot deadline and records the change in the same transaction. */
public final class DrlRoundChanges {
    private static final String WRITE_FAILURE = "Locked DRL root was unavailable for update";

    private final FoundationAuthzPort access;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final DrlRoundReader reader;
    private final AuditWriter audit = new AuditWriter();

    public DrlRoundChanges(FoundationAuthzPort access, JdbcTemplate jdbc, PlatformTransactionManager transactions,
                           DrlRoundReader reader) {
        this.access = access;
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactions);
        this.reader = reader;
    }

    public DrlView patchSchedule(long actor, long roundId, String suppliedTag, ScheduleInput input) {
        DrlAccess.requireManage(access, actor);
        try {
            return transaction.execute(status -> changeSchedule(actor, roundId, suppliedTag, input));
        } catch (DataAccessException | TransactionException failure) {
            throw DrlProblem.rejectedWrite(failure);
        }
    }

    public DrlView patchDeadline(long actor, long roundId, long ballotId, String suppliedTag, DeadlineInput input) {
        DrlAccess.requireManage(access, actor);
        try {
            return transaction.execute(status -> changeDeadline(actor, roundId, ballotId, suppliedTag, input));
        } catch (DataAccessException | TransactionException failure) {
            throw DrlProblem.rejectedWrite(failure);
        }
    }

    private DrlView changeSchedule(long actor, long roundId, String suppliedTag, ScheduleInput input) {
        lockRoundForSchedule(roundId);
        DrlAccess.requireManage(access, actor);
        var row = reader.readRound(roundId);
        if (!DrlRoundPolicy.canUpdateSchedule(row.status())) {
            throw roundPublished();
        }
        var current = reader.renderRound(row, true, true);
        DrlAccess.requireManage(access, actor);
        DrlView.requireCurrentTag(suppliedTag, current.etag());

        validateSchedule(row, input.schedule(), reader.serverTime());
        DrlSqlSupport.requireCas(jdbc.update("""
                UPDATE dbo.RLDotPhienBan SET LanGhi = LanGhi + 1 WHERE DotID = ? AND PhienBan = ?
                """, roundId, row.version()));
        writeSchedule(roundId, input.schedule());
        auditSchedule(actor, roundId, input.reason(), row.schedule(), input.schedule());
        var saved = reader.renderRound(reader.readRound(roundId), true, true);
        DrlAccess.requireManage(access, actor);
        return saved;
    }

    private DrlView changeDeadline(long actor, long roundId, long ballotId, String suppliedTag, DeadlineInput input) {
        reader.lockManagedDeadline(actor, roundId, ballotId);
        var row = reader.readDeadline(roundId, ballotId);
        var current = reader.renderDeadline(row, true);
        DrlAccess.requireManage(access, actor);
        DrlView.requireCurrentTag(suppliedTag, current.etag());

        var proposed = input.extendedSelfDeadline();
        validateDeadline(row, proposed, reader.serverTime());
        DrlSqlSupport.requireCas(jdbc.update("""
                UPDATE dbo.RLPhieuPhienBan SET LanGhi = LanGhi + 1 WHERE PhieuID = ? AND PhienBan = ?
                """, ballotId, row.version()));
        DrlSqlSupport.requireWrite(jdbc.update("""
                UPDATE dbo.RLPhieu SET HanGiaHanSV = CONVERT(datetimeoffset(7), ?) WHERE ID = ?
                """, DrlWire.wire(proposed), ballotId), WRITE_FAILURE);
        auditDeadline(actor, ballotId, input.reason(), row.extendedSelfDeadline(), proposed);
        var saved = reader.renderDeadline(reader.readDeadline(roundId, ballotId), true);
        DrlAccess.requireManage(access, actor);
        return saved;
    }

    private void lockRoundForSchedule(long roundId) {
        if (jdbc.queryForList("""
                SELECT ID FROM dbo.RLDot WITH (XLOCK, HOLDLOCK, ROWLOCK, INDEX(PK_RLDot)) WHERE ID = ?
                """, Long.class, roundId).isEmpty()) {
            throw DrlProblem.notFound();
        }
    }

    private void validateSchedule(RoundRow row, Schedule proposed, Instant now) {
        var current = row.schedule();
        if (current.equals(proposed)) {
            throw DrlProblem.noChange();
        }
        if (DrlRoundPolicy.changesLockedSchedule(current, proposed, now)) {
            throw deadlineConflict("Khung chấm cấp lớp đã bắt đầu. Chỉ có thể kéo dài hạn chấm của lớp.");
        }
        if (cutsPersonalDeadline(row.roundId(), current, proposed, now)) {
            throw deadlineConflict("Lịch mới cắt thời gian tự đánh giá của phiếu có hạn riêng đang hiệu lực.");
        }
    }

    private void writeSchedule(long roundId, Schedule proposed) {
        DrlSqlSupport.requireWrite(jdbc.update("""
                UPDATE dbo.RLDot
                SET BatDauSV = CONVERT(datetimeoffset(7), ?),
                    KetThucSV = CONVERT(datetimeoffset(7), ?),
                    BatDauLop = CONVERT(datetimeoffset(7), ?),
                    KetThucLop = CONVERT(datetimeoffset(7), ?)
                WHERE ID = ?
                """, DrlWire.wire(proposed.selfStartAt()), DrlWire.wire(proposed.commonSelfDeadline()),
                DrlWire.wire(proposed.classStartAt()), DrlWire.wire(proposed.classDeadline()), roundId), WRITE_FAILURE);
    }

    private static void validateDeadline(DeadlineRow row, Instant proposed, Instant now) {
        requireDeadlineScope(row);
        if (Objects.equals(row.extendedSelfDeadline(), proposed)) {
            throw DrlProblem.noChange();
        }
        if (!DrlRoundPolicy.isPermittedDeadline(row, now, proposed)) {
            throw deadlineConflict("Hạn riêng phải sau giờ hiện tại và hạn chung, đồng thời không vượt hạn chấm của lớp.");
        }
    }

    private static void requireDeadlineScope(DeadlineRow row) {
        if (!DrlRoundPolicy.canUpdateSchedule(row.status())) {
            throw roundPublished();
        }
        if (DrlRoundPolicy.isClassLocked(row)) {
            throw DrlProblem.roundConflict("DRL_CLASS_RESULT_LOCKED", "Lớp đã chốt hoặc đã lập hồ sơ.");
        }
        if (row.selfConfirmed()) {
            throw deadlineConflict("Sinh viên đã xác nhận điểm tự đánh giá.");
        }
    }

    private boolean cutsPersonalDeadline(long roundId, Schedule current, Schedule proposed, Instant now) {
        if (current.selfStartAt().equals(proposed.selfStartAt())
                && current.classDeadline().equals(proposed.classDeadline())) {
            return false;
        }
        boolean interrupts = DrlRoundPolicy.interruptsStartedSelfAssessment(current, proposed, now);
        return !jdbc.queryForList("""
                SELECT TOP (1) p.ID
                FROM dbo.RLKhoaDot AS k WITH (FORCESEEK)
                INNER LOOP JOIN dbo.RLLopDot AS l WITH (FORCESEEK) ON l.KhoaDotID = k.ID
                INNER LOOP JOIN dbo.RLPhieu AS p WITH (FORCESEEK) ON p.LopDotID = l.ID
                WHERE k.DotID = ? AND l.NgayChotLop IS NULL AND l.NgayLapHoSo IS NULL AND p.XacNhanSV = 0
                  AND p.HanGiaHanSV > CONVERT(datetimeoffset(7), ?)
                  AND (? = 1 OR p.HanGiaHanSV <= CONVERT(datetimeoffset(7), ?)
                             OR p.HanGiaHanSV > CONVERT(datetimeoffset(7), ?))
                """, Long.class, roundId, DrlWire.wire(now), interrupts ? 1 : 0, DrlWire.wire(proposed.selfStartAt()),
                DrlWire.wire(proposed.classDeadline())).isEmpty();
    }

    private void auditSchedule(long actor, long roundId, String reason, Schedule before, Schedule after) {
        long auditId = appendAudit(actor, "RL_SUA_LICH", "RLDot", roundId, reason);
        auditTime(auditId, "BatDauSV", before.selfStartAt(), after.selfStartAt());
        auditTime(auditId, "KetThucSV", before.commonSelfDeadline(), after.commonSelfDeadline());
        auditTime(auditId, "BatDauLop", before.classStartAt(), after.classStartAt());
        auditTime(auditId, "KetThucLop", before.classDeadline(), after.classDeadline());
    }

    private void auditDeadline(long actor, long ballotId, String reason, Instant before, Instant after) {
        String action;
        if (after == null) {
            action = "HUY_HAN_SV";
        } else if (before == null) {
            action = "CAP_HAN_SV";
        } else {
            action = "SUA_HAN_SV";
        }
        long auditId = appendAudit(actor, action, "RLPhieu", ballotId, reason);
        auditTime(auditId, "HanGiaHanSV", before, after);
    }

    private long appendAudit(long actor, String action, String objectType, long objectId, String reason) {
        return jdbc.execute((ConnectionCallback<Long>) connection -> audit.append(
                connection, actor, null, null, action, objectType, Long.toString(objectId), reason, null));
    }

    private void auditTime(long auditId, String column, Instant before, Instant after) {
        jdbc.update("""
                INSERT dbo.chi_tiet_nhat_ky_thao_tac
                    (nhat_ky_id, ten_truong, kieu_gia_tri, trang_thai_gia_tri_cu, trang_thai_gia_tri_moi,
                     thoi_diem_cu, thoi_diem_moi)
                VALUES (?, ?, N'thoi_diem', ?, ?, CONVERT(datetimeoffset(7), ?), CONVERT(datetimeoffset(7), ?))
                """, auditId, column, auditValueState(before), auditValueState(after),
                DrlWire.wire(before), DrlWire.wire(after));
    }

    private static String auditValueState(Instant value) {
        return value == null ? "null" : "co_gia_tri";
    }

    private static DrlProblem roundPublished() {
        return DrlProblem.roundConflict("DRL_ROUND_CHANGE_FORBIDDEN", "Đợt đã công bố.");
    }

    private static DrlProblem deadlineConflict(String detail) {
        return DrlProblem.roundConflict("DRL_PERSONAL_DEADLINE_CONFLICT", detail);
    }
}
