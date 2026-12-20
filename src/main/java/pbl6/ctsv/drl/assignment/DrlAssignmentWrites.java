package pbl6.ctsv.drl.assignment;

import java.util.Objects;
import java.util.Optional;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.assignment.DrlAssignmentModels.Round;
import pbl6.ctsv.drl.assignment.DrlAssignmentModels.Scope;
import pbl6.ctsv.drl.support.DrlProblem;
import pbl6.ctsv.drl.support.DrlSqlSupport;
import pbl6.ctsv.drl.support.DrlWire;
import pbl6.ctsv.drl.support.DrlWire.RoundStatus;
import pbl6.ctsv.shared.audit.AuditWriter;

/** Locks, companion CAS, domain writes and audit within the caller's transaction. */
final class DrlAssignmentWrites {
    private static final String LOCK_FOR_OPEN = """
            SELECT HocKyID, TrangThai FROM dbo.RLDot WITH (XLOCK, HOLDLOCK, ROWLOCK, INDEX(PK_RLDot))
            WHERE ID = ?
            """;
    private static final String LOCK_FOR_ASSIGNMENT = """
            SELECT HocKyID, TrangThai FROM dbo.RLDot WITH (UPDLOCK, HOLDLOCK, ROWLOCK, INDEX(PK_RLDot))
            WHERE ID = ?
            """;

    // A sort on a joined locking read may happen after the locks. Seek each PK in cursor order instead.
    // Take X on the root being edited before CAS: a GET can hold S on that root while reading its companion.
    private static final String LOCK_SCOPES = """
            DECLARE @round bigint = ?, @class bigint = ?, @faculty bigint = ?;
            DECLARE @kind int, @id bigint, @locked bigint, @found int = 0;
            DECLARE assignmentRoots CURSOR LOCAL FAST_FORWARD FOR
                WITH paths AS (
                    SELECT k.ID AS FacultyID, l.ID AS ClassID
                    FROM dbo.RLKhoaDot k
                    LEFT JOIN dbo.RLLopDot l ON l.KhoaDotID = k.ID
                    WHERE k.DotID = @round AND (@faculty IS NULL OR k.ID = @faculty)
                      AND (@class IS NULL OR l.ID = @class)
                )
                SELECT DISTINCT 1 AS Kind, FacultyID AS ID FROM paths
                UNION ALL
                SELECT 2, ClassID FROM paths WHERE ClassID IS NOT NULL
                ORDER BY Kind, ID;
            OPEN assignmentRoots;
            FETCH NEXT FROM assignmentRoots INTO @kind, @id;
            WHILE @@FETCH_STATUS = 0
            BEGIN
                SET @locked = NULL;
                IF @kind = 1 AND @faculty IS NOT NULL
                    SELECT @locked = ID FROM dbo.RLKhoaDot WITH (XLOCK, HOLDLOCK, ROWLOCK, INDEX(PK_RLKhoaDot))
                    WHERE ID = @id AND DotID = @round;
                ELSE IF @kind = 1
                    SELECT @locked = ID FROM dbo.RLKhoaDot WITH (UPDLOCK, HOLDLOCK, ROWLOCK, INDEX(PK_RLKhoaDot))
                    WHERE ID = @id AND DotID = @round;
                ELSE IF @class IS NOT NULL
                    SELECT @locked = ID FROM dbo.RLLopDot WITH (XLOCK, HOLDLOCK, ROWLOCK, INDEX(PK_RLLopDot))
                    WHERE ID = @id;
                ELSE
                    SELECT @locked = ID FROM dbo.RLLopDot WITH (UPDLOCK, HOLDLOCK, ROWLOCK, INDEX(PK_RLLopDot))
                    WHERE ID = @id;
                IF @locked IS NULL
                BEGIN
                    SET @found = -1;
                    BREAK;
                END;
                SET @found = 1;
                FETCH NEXT FROM assignmentRoots INTO @kind, @id;
            END;
            CLOSE assignmentRoots;
            DEALLOCATE assignmentRoots;
            SELECT @found;
            """;

    private static final String WRITE_FAILURE = "Locked assignment root was unavailable for update";
    private final JdbcTemplate jdbc;
    private final AuditWriter audit = new AuditWriter();

    DrlAssignmentWrites(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    Optional<Round> lock(long roundId, Long classRoundId, Long facultyRoundId) {
        boolean opening = classRoundId == null && facultyRoundId == null;
        var round = jdbc.query(opening ? LOCK_FOR_OPEN : LOCK_FOR_ASSIGNMENT,
                (row, index) -> new Round(roundId, row.getLong(1), DrlWire.roundStatus(row.getInt(2))),
                roundId).stream().findFirst();
        if (round.isEmpty()) {
            return Optional.empty();
        }
        int found = jdbc.queryForObject(LOCK_SCOPES, Integer.class, roundId, classRoundId, facultyRoundId);
        if (found < 0 || (!opening && found == 0)) {
            return Optional.empty();
        }
        return round;
    }

    void saveClass(long actor, Round round, Scope before, Long leaderId, Long advisorId, String reason, byte[] version) {
        long id = before.classRoundId();
        DrlSqlSupport.requireCas(jdbc.update("""
                UPDATE dbo.RLLopDotPhienBan SET LanGhi = LanGhi + 1 WHERE LopDotID = ? AND PhienBan = ?
                """, id, version));
        DrlSqlSupport.requireWrite(jdbc.update("""
                UPDATE dbo.RLLopDot SET LopTruongID = ?, GVCNID = ? WHERE ID = ? AND KhoaDotID = ?
                """, leaderId, advisorId, id, before.facultyRoundId()), WRITE_FAILURE);
        long auditId = appendAudit(actor, action(round), "RLLopDot", id, reason);
        auditReference(auditId, "LopTruongID", before.leaderStudentId(), leaderId);
        auditReference(auditId, "GVCNID", before.advisorStaffId(), advisorId);
    }

    void saveFaculty(long actor, Round round, Scope before, Long representativeId, String reason, byte[] version) {
        long id = before.facultyRoundId();
        DrlSqlSupport.requireCas(jdbc.update("""
                UPDATE dbo.RLKhoaDotPhienBan SET LanGhi = LanGhi + 1 WHERE KhoaDotID = ? AND PhienBan = ?
                """, id, version));
        DrlSqlSupport.requireWrite(jdbc.update("""
                UPDATE dbo.RLKhoaDot SET DaiDienKhoaID = ? WHERE ID = ? AND DotID = ?
                """, representativeId, id, round.id()), WRITE_FAILURE);
        long auditId = appendAudit(actor, action(round), "RLKhoaDot", id, reason);
        auditReference(auditId, "DaiDienKhoaID", before.representativeStaffId(), representativeId);
    }

    void open(long actor, long roundId, byte[] version) {
        DrlSqlSupport.requireCas(jdbc.update("""
                UPDATE dbo.RLDotPhienBan SET LanGhi = LanGhi + 1 WHERE DotID = ? AND PhienBan = ?
                """, roundId, version));
        // Even an up-to-date preview can expire while validating all classes under the exclusive round lock.
        int changed = jdbc.update("""
                UPDATE dbo.RLDot SET TrangThai = 1 WHERE ID = ? AND TrangThai = 0 AND SYSUTCDATETIME() < KetThucSV
                """, roundId);
        if (changed == 0) {
            throw DrlProblem.conflict("DRL_ROUND_SELF_DEADLINE_PASSED",
                    "Đã hết thời gian tự đánh giá. Hãy điều chỉnh lịch trước khi mở đợt.");
        }
        DrlSqlSupport.requireWrite(changed, WRITE_FAILURE);
        appendAudit(actor, "RL_MO_DOT", "RLDot", roundId, null);
    }

    private static String action(Round round) {
        return round.status() == RoundStatus.OPEN ? "RL_THAY_NGUOI" : "RL_PHAN_CONG";
    }

    private long appendAudit(long actor, String action, String type, long id, String reason) {
        return jdbc.execute((ConnectionCallback<Long>) connection -> audit.append(
                connection, actor, null, null, action, type, Long.toString(id), reason, null));
    }

    private void auditReference(long auditId, String field, Long before, Long after) {
        if (Objects.equals(before, after)) {
            return;
        }
        jdbc.update("""
                INSERT dbo.chi_tiet_nhat_ky_thao_tac
                    (nhat_ky_id, ten_truong, kieu_gia_tri, trang_thai_gia_tri_cu, trang_thai_gia_tri_moi,
                     tham_chieu_cu, tham_chieu_moi)
                VALUES (?, ?, N'tham_chieu', ?, ?, ?, ?)
                """, auditId, field, before == null ? "null" : "co_gia_tri", after == null ? "null" : "co_gia_tri",
                Objects.toString(before, null), Objects.toString(after, null));
    }
}
