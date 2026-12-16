package pbl6.ctsv.drl.round;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.Objects;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.round.DrlRoundModels.DeadlineInput;
import pbl6.ctsv.drl.round.DrlRoundModels.Schedule;
import pbl6.ctsv.drl.round.DrlRoundModels.ScheduleInput;
import pbl6.ctsv.drl.round.DrlRoundModels.View;
import pbl6.ctsv.drl.round.DrlRoundReader.DeadlineRow;
import pbl6.ctsv.drl.round.DrlRoundReader.RoundRow;
import pbl6.ctsv.drl.web.DrlProblemAdvice;
import pbl6.ctsv.drl.web.DrlRequestHeaders;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.shared.audit.AuditWriter;

/** Changes a round's schedule or a single ballot deadline and records the change in the same transaction. */
public final class DrlRoundChanges {
    private static final DateTimeFormatter DB_UTC = new DateTimeFormatterBuilder().appendInstant(7).toFormatter();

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

    public View patchSchedule(long actor, long roundId, String suppliedTag, ScheduleInput input) {
        DrlRoundAccess.requireManage(access, actor);
        try {
            return transaction.execute(status -> changeSchedule(actor, roundId, suppliedTag, input));
        } catch (DataAccessException | TransactionException failure) {
            throw DrlProblemAdvice.rejectedWrite(failure);
        }
    }

    public View patchDeadline(long actor, long roundId, long ballotId, String suppliedTag, DeadlineInput input) {
        DrlRoundAccess.requireManage(access, actor);
        try {
            return transaction.execute(status -> changeDeadline(actor, roundId, ballotId, suppliedTag, input));
        } catch (DataAccessException | TransactionException failure) {
            throw DrlProblemAdvice.rejectedWrite(failure);
        }
    }

    private View changeSchedule(long actor, long roundId, String suppliedTag, ScheduleInput input) {
        lockRoundForSchedule(roundId);
        DrlRoundAccess.requireManage(access, actor);
        var row = reader.readRound(roundId);
        if (!DrlRoundPolicy.canUpdateSchedule(row.status())) {
            throw roundPublished();
        }
        DrlRequestHeaders.requireCurrentTag(suppliedTag, reader.renderRound(row, true, true).etag());

        validateSchedule(row, input.schedule(), reader.serverTime());
        requireCas(jdbc.update("""
                UPDATE dbo.RLDotPhienBan SET LanGhi = LanGhi + 1 WHERE DotID = ? AND PhienBan = ?
                """, roundId, row.version()));
        writeSchedule(roundId, input.schedule());
        auditSchedule(actor, roundId, input.reason(), row.schedule(), input.schedule());
        return reader.renderRound(reader.readRound(roundId), true, true);
    }

    private View changeDeadline(long actor, long roundId, long ballotId, String suppliedTag, DeadlineInput input) {
        reader.lockRoundForRead(roundId);
        reader.lockDeadlineWithinRound(roundId, ballotId);
        DrlRoundAccess.requireManage(access, actor);
        var row = reader.readDeadline(roundId, ballotId);
        var now = reader.serverTime();
        DrlRequestHeaders.requireCurrentTag(suppliedTag, reader.renderDeadline(row, now, true).etag());

        var proposed = input.extendedSelfDeadline();
        validateDeadline(row, proposed, now);
        requireCas(jdbc.update("""
                UPDATE dbo.RLPhieuPhienBan SET LanGhi = LanGhi + 1 WHERE PhieuID = ? AND PhienBan = ?
                """, ballotId, row.version()));
        requireWrite(jdbc.update("""
                UPDATE dbo.RLPhieu SET HanGiaHanSV = CONVERT(datetimeoffset(7), ?) WHERE ID = ?
                """, utc(proposed), ballotId));
        auditDeadline(actor, ballotId, input.reason(), row.extendedSelfDeadline(), proposed);
        return reader.renderDeadline(reader.readDeadline(roundId, ballotId), reader.serverTime(), true);
    }

    private void lockRoundForSchedule(long roundId) {
        if (jdbc.queryForList("""
                SELECT ID FROM dbo.RLDot WITH (XLOCK, HOLDLOCK, ROWLOCK, INDEX(PK_RLDot)) WHERE ID = ?
                """, Long.class, roundId).isEmpty()) {
            throw DrlProblemAdvice.notFound();
        }
    }

    private void validateSchedule(RoundRow row, Schedule proposed, Instant now) {
        var current = row.schedule();
        if (current.equals(proposed)) {
            throw DrlProblemAdvice.noChange();
        }
        if (DrlRoundPolicy.changesLockedSchedule(current, proposed, now)) {
            throw deadlineConflict("Khung chấm cấp lớp đã bắt đầu. Chỉ có thể kéo dài hạn chấm của lớp.");
        }
        if (cutsPersonalDeadline(row.roundId(), current, proposed, now)) {
            throw deadlineConflict("Lịch mới cắt thời gian tự đánh giá của phiếu có hạn riêng đang hiệu lực.");
        }
    }

    private void writeSchedule(long roundId, Schedule proposed) {
        requireWrite(jdbc.update("""
                UPDATE dbo.RLDot
                SET BatDauSV = CONVERT(datetimeoffset(7), ?),
                    KetThucSV = CONVERT(datetimeoffset(7), ?),
                    BatDauLop = CONVERT(datetimeoffset(7), ?),
                    KetThucLop = CONVERT(datetimeoffset(7), ?)
                WHERE ID = ?
                """, utc(proposed.selfStartAt()), utc(proposed.commonSelfDeadline()), utc(proposed.classStartAt()),
                utc(proposed.classDeadline()), roundId));
    }

    private static void validateDeadline(DeadlineRow row, Instant proposed, Instant now) {
        requireDeadlineScope(row);
        if (Objects.equals(row.extendedSelfDeadline(), proposed)) {
            throw DrlProblemAdvice.noChange();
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
            throw DrlProblemAdvice.roundConflict("DRL_CLASS_RESULT_LOCKED", "Lớp đã chốt hoặc đã lập hồ sơ.");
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
                """, Long.class, roundId, utc(now), interrupts ? 1 : 0, utc(proposed.selfStartAt()),
                utc(proposed.classDeadline())).isEmpty();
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
                """, auditId, column, auditValueState(before), auditValueState(after), utc(before), utc(after));
    }

    private static String utc(Instant value) {
        return value == null ? null : DB_UTC.format(value);
    }

    private static String auditValueState(Instant value) {
        return value == null ? "null" : "co_gia_tri";
    }

    private static void requireCas(int changed) {
        if (changed != 1) {
            throw DrlProblemAdvice.staleIfMatch();
        }
    }

    private static void requireWrite(int changed) {
        if (changed != 1) {
            throw new DataAccessResourceFailureException("Locked DRL root was unavailable for update");
        }
    }

    private static DrlProblemAdvice.Problem roundPublished() {
        return DrlProblemAdvice.roundConflict("DRL_ROUND_CHANGE_FORBIDDEN", "Đợt đã công bố.");
    }

    private static DrlProblemAdvice.Problem deadlineConflict(String detail) {
        return DrlProblemAdvice.roundConflict("DRL_PERSONAL_DEADLINE_CONFLICT", detail);
    }
}
