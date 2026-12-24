package pbl6.ctsv.drl.repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.exception.DrlProblem;

/** SQL Server transaction helpers for ordered locks, conditional writes and the UTC server clock. */
public final class DrlSqlSupport {
    /** Fixed zero-row table probes that activate an implicit JDBC transaction before {@code sp_getapplock}. */
    public enum LockProbe {
        ADJUSTMENT("dbo.RLDieuChinhDiem WHERE NguoiDieuChinhID = 0"),
        SIGNING("dbo.RLLenhKy WHERE NguoiDungID = 0"),
        FORM("dbo.RLBieuMau WHERE ID = 0"),
        ROUND_RECEIPT("dbo.RLDotBienNhan WHERE NguoiDungID = 0"),
        ROSTER_RECEIPT("dbo.RLDanhSachXetBienNhan WHERE NguoiDungID = 0");

        private final String fromClause;

        LockProbe(String fromClause) {
            this.fromClause = fromClause;
        }
    }

    private DrlSqlSupport() {}

    /**
     * Acquires an exclusive transaction-scoped app lock without waiting.
     * The zero-row probe ensures an implicit JDBC transaction is active before {@code sp_getapplock}.
     */
    public static void acquireCommandLock(JdbcTemplate jdbc, LockProbe probe, String resource, String failureDetail) {
        String sql = """
                DECLARE @result int;
                IF @@TRANCOUNT = 0 SELECT @result = COUNT(*) FROM %s;
                EXEC @result = sys.sp_getapplock @Resource = ?, @LockMode = 'Exclusive',
                     @LockOwner = 'Transaction', @LockTimeout = 0;
                SELECT @result;
                """.formatted(probe.fromClause);
        Integer result = jdbc.queryForObject(sql, Integer.class, resource);
        if (result != null && result == -1) {
            throw DrlProblem.commandInProgress();
        }
        if (result == null || result < 0) {
            throw new DataAccessResourceFailureException(failureDetail);
        }
    }

    public static void requireCas(int changed) {
        if (changed != 1) {
            throw DrlProblem.staleIfMatch();
        }
    }

    /**
     * Call after locking the parent ballot exclusively and before writing any child score.
     * The score trigger takes this same range; acquire it before child X locks so adjacent
     * first inserts wait at their shared boundary instead of converting locks in opposite order.
     * Both score UPDATEs use this index too. A clustered scan can take update locks on
     * another ballot's newly inserted rows even when the target ballots are disjoint.
     */
    public static void lockScoreRange(JdbcTemplate jdbc, long ballotId) {
        jdbc.queryForList("""
                SELECT ID FROM dbo.RLPhieuDiemCT WITH
                    (UPDLOCK, HOLDLOCK, INDEX(UQ_RLPhieuDiemCT_Phieu_TieuChi), FORCESEEK)
                WHERE PhieuID=? ORDER BY BieuMauCTID
                """, Long.class, ballotId);
    }

    public static void requireWrite(int changed, String message) {
        if (changed != 1) {
            throw new DataAccessResourceFailureException(message);
        }
    }

    public static Instant serverTime(JdbcTemplate jdbc) {
        return jdbc.queryForObject("SELECT TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00') AS NowUtc",
                (row, index) -> row.getObject(1, OffsetDateTime.class).toInstant());
    }
}
