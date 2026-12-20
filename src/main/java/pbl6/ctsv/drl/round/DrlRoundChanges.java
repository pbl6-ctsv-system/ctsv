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
import pbl6.ctsv.drl.support.DrlWire.RoundStatus;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.shared.audit.AuditWriter;

/** Writes pinned-round settings, unused-draft removal and personal deadlines with atomic audit. */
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

    public void deleteDraft(long actor, long roundId, String suppliedTag, String reason) {
        DrlAccess.requireManage(access, actor);
        try {
            transaction.executeWithoutResult(status -> {
                var row = lockForChange(actor, roundId, suppliedTag);
                if (!reader.canDelete(row)) {
                    throw DrlProblem.conflict("DRL_ROUND_DELETE_FORBIDDEN",
                            "Chỉ xóa đợt đã lập chưa từng có sinh viên và chưa phát sinh dữ liệu liên quan.");
                }
                requireVersion(row);
                // The creation receipt and any zero-add receipts are durable history, even after deletion.
                DrlSqlSupport.requireWrite(jdbc.update("""
                        DELETE FROM dbo.RLDotPhienBanKetQua WHERE DotID = ? AND PhienBanKetQua = 0
                        """, roundId), WRITE_FAILURE);
                DrlSqlSupport.requireWrite(jdbc.update("""
                        DELETE FROM dbo.RLDot WHERE ID = ? AND TrangThai = 0 AND DaTungCoSinhVien = 0
                        """, roundId), WRITE_FAILURE);
                auditDeletion(actor, row, reason);
                DrlAccess.requireManage(access, actor);
            });
        } catch (DataAccessException | TransactionException failure) {
            throw DrlProblem.rejectedWrite(failure);
        }
    }

    private DrlView changeSchedule(long actor, long roundId, String suppliedTag, ScheduleInput input) {
        var row = lockForChange(actor, roundId, suppliedTag);
        if (input.title() != null && row.status() != RoundStatus.DRAFT) {
            throw DrlProblem.conflict("DRL_ROUND_CHANGE_FORBIDDEN", "Chỉ được sửa thông tin trước khi mở đợt.");
        }
        boolean rename = input.title() != null && !row.title().equals(input.title());
        if (!rename && row.schedule().equals(input.schedule())) {
            throw DrlProblem.noChange();
        }
        if (row.status() == RoundStatus.OPEN) {
            validateSchedule(row, input.schedule(), reader.serverTime());
        }
        requireVersion(row);
        writeSchedule(roundId, input);
        auditSchedule(actor, row, input, rename);
        var saved = reader.renderRound(reader.readRound(roundId), true, true);
        DrlAccess.requireManage(access, actor);
        return saved;
    }

    private DrlView changeDeadline(long actor, long roundId, long ballotId, String suppliedTag, DeadlineInput input) {
        reader.lockManagedDeadline(actor, roundId, ballotId);
        var row = reader.readDeadline(roundId, ballotId);
        requireOpenForDeadline(row);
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
        var saved = reader.renderDeadline(reader.readDeadline(roundId, ballotId), false);
        DrlAccess.requireManage(access, actor);
        return saved;
    }

    private RoundRow lockForChange(long actor, long roundId, String suppliedTag) {
        var ids = jdbc.queryForList("""
                SELECT ID FROM dbo.RLDot WITH (XLOCK, HOLDLOCK, ROWLOCK, INDEX(PK_RLDot)) WHERE ID = ?
                """, Long.class, roundId);
        DrlAccess.requireManage(access, actor);
        if (ids.isEmpty()) {
            throw DrlProblem.notFound();
        }
        var row = reader.readRound(roundId);
        if (!DrlRoundPolicy.canUpdateSchedule(row.status())) {
            throw roundPublished();
        }
        var current = reader.renderRound(row, true, true);
        DrlAccess.requireManage(access, actor);
        DrlView.requireCurrentTag(suppliedTag, current.etag());
        return row;
    }

    private void requireVersion(RoundRow row) {
        DrlSqlSupport.requireCas(jdbc.update("""
                UPDATE dbo.RLDotPhienBan SET LanGhi = LanGhi + 1 WHERE DotID = ? AND PhienBan = ?
                """, row.roundId(), row.version()));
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

    private void writeSchedule(long roundId, ScheduleInput input) {
        Schedule proposed = input.schedule();
        DrlSqlSupport.requireWrite(jdbc.update("""
                UPDATE dbo.RLDot
                SET TenDot = COALESCE(?, TenDot),
                    BatDauSV = CONVERT(datetimeoffset(7), ?),
                    KetThucSV = CONVERT(datetimeoffset(7), ?),
                    BatDauLop = CONVERT(datetimeoffset(7), ?),
                    KetThucLop = CONVERT(datetimeoffset(7), ?)
                WHERE ID = ?
                """, input.title(), DrlWire.wire(proposed.selfStartAt()), DrlWire.wire(proposed.commonSelfDeadline()),
                DrlWire.wire(proposed.classStartAt()), DrlWire.wire(proposed.classDeadline()), roundId), WRITE_FAILURE);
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

    private static void requireOpenForDeadline(DeadlineRow row) {
        if (row.status() == RoundStatus.DRAFT) {
            throw DrlProblem.conflict("DRL_ROUND_CHANGE_FORBIDDEN",
                    "Chỉ quản lý hạn gia hạn cá nhân khi đợt đang mở.");
        }
        if (row.status() == RoundStatus.PUBLISHED) {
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
        return !jdbc.queryForList("""
                SELECT TOP (1) p.ID
                FROM dbo.RLKhoaDot AS k WITH (FORCESEEK)
                INNER LOOP JOIN dbo.RLLopDot AS l WITH (FORCESEEK) ON l.KhoaDotID = k.ID
                INNER LOOP JOIN dbo.RLPhieu AS p WITH (FORCESEEK) ON p.LopDotID = l.ID
                WHERE k.DotID = ? AND l.NgayChotLop IS NULL AND l.NgayLapHoSo IS NULL AND p.XacNhanSV = 0
                  AND p.HanGiaHanSV > CONVERT(datetimeoffset(7), ?)
                  AND (? = 1 OR p.HanGiaHanSV <= CONVERT(datetimeoffset(7), ?)
                             OR p.HanGiaHanSV > CONVERT(datetimeoffset(7), ?))
                """, Long.class, roundId, DrlWire.wire(now), interrupts ? 1 : 0,
                DrlWire.wire(proposed.commonSelfDeadline()), DrlWire.wire(proposed.classDeadline())).isEmpty();
    }

    private void auditDeletion(long actor, RoundRow row, String reason) {
        long auditId = appendAudit(actor, "RL_XOA_DOT", "RLDot", row.roundId(), reason);
        var s = row.schedule();
        jdbc.update("""
                INSERT dbo.chi_tiet_nhat_ky_thao_tac
                    (nhat_ky_id, ten_truong, kieu_gia_tri, trang_thai_gia_tri_cu, trang_thai_gia_tri_moi, chuoi_cu)
                SELECT ?, columnName, N'chuoi', N'co_gia_tri', N'khong_ton_tai', oldValue
                FROM (VALUES (N'MaDot', ?), (N'TenDot', ?), (N'HocKyID', ?), (N'BieuMauID', ?),
                             (N'TrangThai', N'0'), (N'BatDauSV', ?), (N'KetThucSV', ?),
                             (N'BatDauLop', ?), (N'KetThucLop', ?)) AS previous(columnName, oldValue)
                """, auditId, row.roundCode(), row.title(), Long.toString(row.semesterId()),
                Long.toString(row.formVersionId()), DrlWire.wire(s.selfStartAt()), DrlWire.wire(s.commonSelfDeadline()),
                DrlWire.wire(s.classStartAt()), DrlWire.wire(s.classDeadline()));
    }

    private void auditSchedule(long actor, RoundRow row, ScheduleInput input, boolean rename) {
        var before = row.schedule();
        var after = input.schedule();
        String action = input.title() == null ? "RL_SUA_LICH" : "RL_SUA_DOT";
        long auditId = appendAudit(actor, action, "RLDot", row.roundId(), input.reason());
        if (rename) {
            jdbc.update("""
                    INSERT dbo.chi_tiet_nhat_ky_thao_tac
                        (nhat_ky_id, ten_truong, kieu_gia_tri, trang_thai_gia_tri_cu, trang_thai_gia_tri_moi,
                         chuoi_cu, chuoi_moi)
                    VALUES (?, N'TenDot', N'chuoi', N'co_gia_tri', N'co_gia_tri', ?, ?)
                    """, auditId, row.title(), input.title());
        }
        if (before.equals(after)) {
            return;
        }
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
        return DrlProblem.conflict("DRL_ROUND_CHANGE_FORBIDDEN", "Đợt đã công bố.");
    }

    private static DrlProblem deadlineConflict(String detail) {
        return DrlProblem.conflict("DRL_PERSONAL_DEADLINE_CONFLICT", detail);
    }
}
