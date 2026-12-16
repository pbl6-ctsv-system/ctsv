package pbl6.ctsv.drl.support;

import java.time.Instant;
import java.time.OffsetDateTime;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;

/** Shared SQL Server transaction helpers (app locks, companion CAS and UTC server clock). */
public final class DrlSqlSupport {
    /** Fixed zero-row table probes that activate an implicit JDBC transaction before {@code sp_getapplock}. */
    public enum LockProbe {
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
        Integer result = jdbc.queryForObject(
                "DECLARE @result int;\n"
                        + "IF @@TRANCOUNT = 0 SELECT @result = COUNT(*) FROM " + probe.fromClause + ";\n"
                        + "EXEC @result = sys.sp_getapplock @Resource = ?, @LockMode = 'Exclusive',\n"
                        + "     @LockOwner = 'Transaction', @LockTimeout = 0;\n"
                        + "SELECT @result;\n",
                Integer.class, resource);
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
