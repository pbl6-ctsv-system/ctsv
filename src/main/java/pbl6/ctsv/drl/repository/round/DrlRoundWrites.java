package pbl6.ctsv.drl.repository.round;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.dto.DrlWire;
import pbl6.ctsv.drl.dto.round.DrlRoundRequest.CreateInput;
import pbl6.ctsv.drl.dto.round.DrlRoundRequest.BulkDeadlineInput;
import pbl6.ctsv.drl.dto.round.DrlRoundRequest.DeadlineInput;
import pbl6.ctsv.drl.dto.round.DrlRoundRequest.Schedule;
import pbl6.ctsv.drl.dto.round.DrlRoundRequest.ScheduleInput;
import pbl6.ctsv.drl.dto.round.DrlRoundResponse.BulkDeadlineResult;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.DrlSqlSupport;
import pbl6.ctsv.drl.repository.round.DrlRoundRepository.DeadlineRow;
import pbl6.ctsv.drl.repository.round.DrlRoundRepository.RoundRow;
import pbl6.ctsv.shared.audit.AuditWriter;

/** Mutations, associated audit entries and creation receipts within the caller's transaction. */
public final class DrlRoundWrites {
    public record Receipt(String roundId, byte[] fingerprint) {}

    private static final String WRITE_FAILURE = "Locked DRL root was unavailable for update";
    private final JdbcTemplate jdbc;
    private final AuditWriter audit = new AuditWriter();

    public DrlRoundWrites(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void lockCreation(long actor, UUID key) {
        DrlSqlSupport.acquireCommandLock(jdbc, DrlSqlSupport.LockProbe.ROUND_RECEIPT,
                "drl:round:create:" + actor + ":" + key, "Could not acquire the create round command lock");
    }

    public Optional<Receipt> receipt(long actor, UUID key) {
        return jdbc.query("""
                SELECT DotID, MaBamYeuCau FROM dbo.RLDotBienNhan
                WHERE NguoiDungID = ? AND MaChongTrung = CONVERT(uniqueidentifier, ?)
                """, (row, index) -> new Receipt(row.getString(1), row.getBytes(2)), actor, key.toString())
                .stream().findFirst();
    }

    public boolean isSealedForm(long formVersionId) {
        return jdbc.query("""
                SELECT DaNiemPhong FROM dbo.RLBieuMau WITH (HOLDLOCK) WHERE ID = ?
                """, (row, index) -> row.getBoolean(1), formVersionId)
                .stream().findFirst().orElseThrow(DrlProblem::notFound);
    }

    public String insertRound(long actor, UUID key, CreateInput input, byte[] fingerprint, String code) {
        var schedule = input.schedule();
        long roundId = jdbc.queryForObject("""
                INSERT dbo.RLDot (MaDot, TenDot, HocKyID, BieuMauID, BatDauSV, KetThucSV, BatDauLop, KetThucLop)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?);
                SELECT CONVERT(bigint, SCOPE_IDENTITY());
                """, Long.class, code, input.title(), input.semesterId(), input.formVersionId(),
                schedule.selfStartAt().atOffset(ZoneOffset.UTC), schedule.commonSelfDeadline().atOffset(ZoneOffset.UTC),
                schedule.classStartAt().atOffset(ZoneOffset.UTC), schedule.classDeadline().atOffset(ZoneOffset.UTC));
        jdbc.update("INSERT dbo.RLDotPhienBanKetQua (DotID, PhienBanKetQua) VALUES (?, 0)", roundId);
        String id = Long.toString(roundId);
        var details = Map.of(
                "MaDot", code, "TenDot", input.title(),
                "HocKyID", Long.toString(input.semesterId()), "BieuMauID", Long.toString(input.formVersionId()),
                "BatDauSV", schedule.selfStartAt().toString(), "KetThucSV", schedule.commonSelfDeadline().toString(),
                "BatDauLop", schedule.classStartAt().toString(), "KetThucLop", schedule.classDeadline().toString());
        jdbc.execute((ConnectionCallback<Long>) connection -> audit.append(
                connection, actor, null, key, "RL_TAO_DOT", "RLDot", id, null, details));
        jdbc.update("""
                INSERT dbo.RLDotBienNhan (NguoiDungID, MaChongTrung, MaBamYeuCau, DotID)
                VALUES (?, CONVERT(uniqueidentifier, ?), ?, ?)
                """, actor, key.toString(), fingerprint, roundId);
        return id;
    }

    public boolean lockForChange(long roundId) {
        return !jdbc.queryForList("""
                SELECT ID FROM dbo.RLDot WITH (XLOCK, HOLDLOCK, ROWLOCK, INDEX(PK_RLDot)) WHERE ID = ?
                """, Long.class, roundId).isEmpty();
    }

    public void deleteDraft(long actor, RoundRow row, String reason) {
        long roundId = row.roundId();
        auditDeletion(actor, row, reason);
        // Older empty drafts may still have scope rows. Never remove a ballot, meeting or document here.
        jdbc.update("""
                DELETE l FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                WHERE k.DotID=? AND NOT EXISTS (SELECT 1 FROM dbo.RLPhieu p WHERE p.LopDotID=l.ID)
                """, roundId);
        jdbc.update("DELETE FROM dbo.RLKhoaDot WHERE DotID=?", roundId);
        // Creation and roster receipts survive deletion.
        DrlSqlSupport.requireWrite(jdbc.update("""
                DELETE FROM dbo.RLDotPhienBanKetQua WHERE DotID = ? AND PhienBanKetQua = 0
                """, roundId), WRITE_FAILURE);
        DrlSqlSupport.requireCas(jdbc.update("""
                DELETE FROM dbo.RLDot WHERE ID = ? AND PhienBan = ? AND TrangThai = 0
                """, roundId, row.version()));
    }

    public void writeSchedule(long actor, RoundRow row, ScheduleInput input, boolean rename) {
        long roundId = row.roundId();
        Schedule proposed = input.schedule();
        DrlSqlSupport.requireCas(jdbc.update("""
                UPDATE dbo.RLDot
                SET TenDot = COALESCE(?, TenDot),
                    BatDauSV = CONVERT(datetimeoffset(7), ?),
                    KetThucSV = CONVERT(datetimeoffset(7), ?),
                    BatDauLop = CONVERT(datetimeoffset(7), ?),
                    KetThucLop = CONVERT(datetimeoffset(7), ?)
                WHERE ID = ? AND PhienBan = ?
                """, input.title(), DrlWire.wire(proposed.selfStartAt()), DrlWire.wire(proposed.commonSelfDeadline()),
                DrlWire.wire(proposed.classStartAt()), DrlWire.wire(proposed.classDeadline()), roundId, row.version()));
        auditSchedule(actor, row, input, rename);
    }

    // Materialize the validated ID array once and index it for the joins.
    private static final String BALLOT_IDS = """
            DECLARE @ids TABLE (id bigint PRIMARY KEY, seq int IDENTITY UNIQUE);
            INSERT @ids (id) SELECT id FROM OPENJSON(CAST(? AS nvarchar(max))) WITH (id bigint '$');
            """;

    private static final String SELECTED_BALLOTS = """
            FROM @ids ids
            JOIN dbo.RLPhieu p ON p.ID = ids.id
            JOIN dbo.RLLopDot l ON l.ID = p.LopDotID
            JOIN dbo.RLKhoaDot k ON k.ID = l.KhoaDotID
            WHERE k.DotID = ?
            """;

    public BulkDeadlineResult deadlineCounts(long roundId, BulkDeadlineInput input) {
        return jdbc.queryForObject(BALLOT_IDS + """
                SELECT COUNT(*) selected, COUNT(CASE WHEN category = 1 THEN 1 END) confirmed,
                       COUNT(CASE WHEN category = 2 THEN 1 END) locked,
                       COUNT(CASE WHEN category = 3 THEN 1 END) unchanged,
                       COUNT(CASE WHEN category = 4 THEN 1 END) eligible
                FROM (
                    SELECT CASE WHEN p.XacNhanSV = 1 THEN 1
                                WHEN l.NgayChotLop IS NOT NULL OR l.NgayLapHoSo IS NOT NULL THEN 2
                                WHEN p.HanGiaHanSV >= CONVERT(datetimeoffset(7), ?) THEN 3
                                ELSE 4 END AS category
                """ + SELECTED_BALLOTS + ") classified",
                (rs, index) -> new BulkDeadlineResult(Long.toString(roundId), rs.getInt("selected"),
                        rs.getInt("confirmed"), rs.getInt("locked"), rs.getInt("unchanged"), rs.getInt("eligible"), 0),
                input.ballotIds().toString(), DrlWire.wire(input.extendedSelfDeadline()), roundId);
    }

    public int extendDeadlines(long actor, long roundId, BulkDeadlineInput input, Instant common) {
        // OUTPUT captures only changed rows. Match generated audit IDs by ballot, never by insertion order.
        return jdbc.queryForObject(BALLOT_IDS + """
                DECLARE @until datetimeoffset(7) = CONVERT(datetimeoffset(7), ?),
                        @common datetimeoffset(7) = CONVERT(datetimeoffset(7), ?);
                DECLARE @changed TABLE (id bigint PRIMARY KEY, old_end datetimeoffset(7));
                DECLARE @events TABLE (audit_id bigint, ballot nvarchar(32));
                -- Bound inserted/deleted joins in TR_RLPhieu_PhamVi without committing partial batches.
                DECLARE @start int = 1, @last int = (SELECT MAX(seq) FROM @ids), @step int = 200;
                WHILE @start <= @last
                BEGIN
                    UPDATE p SET HanGiaHanSV = @until
                    OUTPUT inserted.ID, deleted.HanGiaHanSV INTO @changed
                """ + SELECTED_BALLOTS + """
                      AND ids.seq >= @start AND ids.seq < @start + @step
                      AND p.XacNhanSV = 0 AND l.NgayChotLop IS NULL AND l.NgayLapHoSo IS NULL
                      AND (p.HanGiaHanSV IS NULL OR p.HanGiaHanSV < @until);
                    SET @start += @step;
                END;

                INSERT dbo.nhat_ky_thao_tac
                    (su_kien_id, loai_chu_the_thao_tac, nguoi_dung_id, hanh_dong,
                     loai_doi_tuong, doi_tuong_id, ly_do, thoi_diem_tao)
                OUTPUT inserted.id, inserted.doi_tuong_id INTO @events
                SELECT NEWID(), N'operator', ?, IIF(old_end IS NULL, N'CAP_HAN_SV', N'SUA_HAN_SV'),
                       N'RLPhieu', CONVERT(nvarchar(32), id), ?, TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00')
                FROM @changed;

                INSERT dbo.chi_tiet_nhat_ky_thao_tac
                    (nhat_ky_id, ten_truong, kieu_gia_tri, trang_thai_gia_tri_cu, trang_thai_gia_tri_moi,
                     thoi_diem_cu, thoi_diem_moi)
                SELECT e.audit_id, v.field_name, N'thoi_diem', IIF(v.previous IS NULL, N'null', N'co_gia_tri'),
                       N'co_gia_tri', v.previous, @until
                FROM @events e JOIN @changed c ON c.id = CONVERT(bigint, e.ballot)
                CROSS APPLY (VALUES (N'HanGiaHanSV', c.old_end),
                                    (N'HanHieuLucSV', IIF(c.old_end > @common, c.old_end, @common))) v(field_name, previous);
                SELECT COUNT(*) FROM @events;
                """, Integer.class, input.ballotIds().toString(), DrlWire.wire(input.extendedSelfDeadline()),
                DrlWire.wire(common), roundId, actor, input.reason());
    }

    public void writeDeadline(long actor, DeadlineRow row, DeadlineInput input,
                              Instant effectiveBefore, Instant effectiveAfter) {
        long ballotId = row.ballotId();
        var proposed = input.extendedSelfDeadline();
        DrlSqlSupport.requireWrite(jdbc.update("""
                UPDATE dbo.RLPhieu SET HanGiaHanSV = CONVERT(datetimeoffset(7), ?) WHERE ID = ?
                """, DrlWire.wire(proposed), ballotId), WRITE_FAILURE);
        var before = row.extendedSelfDeadline();
        String action;
        if (proposed == null) {
            action = "HUY_HAN_SV";
        } else if (before == null) {
            action = "CAP_HAN_SV";
        } else {
            action = "SUA_HAN_SV";
        }
        long auditId = appendAudit(actor, action, "RLPhieu", ballotId, input.reason());
        auditTime(auditId, "HanGiaHanSV", before, proposed);
        auditTime(auditId, "HanHieuLucSV", effectiveBefore, effectiveAfter);
    }

    public boolean cutsPersonalDeadline(long roundId, Schedule proposed, Instant now, boolean interrupts) {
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
        jdbc.update("""
                INSERT dbo.chi_tiet_nhat_ky_thao_tac
                    (nhat_ky_id, ten_truong, kieu_gia_tri, trang_thai_gia_tri_cu, trang_thai_gia_tri_moi, chuoi_cu)
                SELECT ?, N'removedScopes', N'chuoi', N'co_gia_tri', N'khong_ton_tai',
                    (SELECT k.ID AS facultyRoundId, k.KhoaID AS facultyId, k.DaiDienKhoaID AS representativeStaffId,
                            l.ID AS classRoundId, l.LopID AS classId, l.LopTruongID AS leaderStudentId,
                            l.GVCNID AS advisorStaffId
                     FROM dbo.RLKhoaDot k LEFT JOIN dbo.RLLopDot l ON l.KhoaDotID=k.ID
                     WHERE k.DotID=? ORDER BY k.ID,l.ID FOR JSON PATH)
                WHERE EXISTS (SELECT 1 FROM dbo.RLKhoaDot WHERE DotID=?)
                """, auditId, row.roundId(), row.roundId());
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
}
