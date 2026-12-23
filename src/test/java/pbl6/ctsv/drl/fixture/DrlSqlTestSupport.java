package pbl6.ctsv.drl.fixture;

import com.microsoft.sqlserver.jdbc.SQLServerException;
import java.sql.Connection;
import java.time.Duration;
import java.util.concurrent.Future;
import javax.sql.DataSource;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/** Shared rollback, SQL-error, lock-wait, and publication helpers for real-SQL DRL ITs. */
public final class DrlSqlTestSupport {
    private DrlSqlTestSupport() {}

    @FunctionalInterface
    public interface SqlTransaction {
        void run(Connection connection, JdbcTemplate jdbc) throws Exception;
    }

    public static JdbcTemplate jdbc(Connection connection) {
        return new JdbcTemplate(new SingleConnectionDataSource(connection, true));
    }

    /** Close only a synthetic CHECK committed for a second session to observe. */
    public static int closeSigningCheck(JdbcTemplate db, long actor, long command) {
        return db.update("""
                UPDATE l SET TrangThai='FAILED', KetThuc=CapNhat,
                    HttpGoc=409, KetQuaGoc='DRL_SIGNING_CERTIFICATE_INVALID'
                FROM dbo.RLLenhKy l
                WHERE l.ID=? AND l.NguoiDungID=? AND l.TrangThai='IN_PROGRESS' AND l.GiaiDoan='CHECK'
                    AND l.KetThuc IS NULL AND l.LanTaiLenID IS NULL AND l.LanKyID IS NULL
                    AND NOT EXISTS (SELECT 1 FROM dbo.lan_goi_dich_vu_ky WHERE buoc_ky_id=l.BuocKyID)
                    AND NOT EXISTS (SELECT 1 FROM dbo.bien_nhan_ky WHERE buoc_ky_id=l.BuocKyID)
                """, command, actor);
    }

    public static void inRollback(DataSource source, SqlTransaction scenario) throws Exception {
        try (var connection = source.getConnection()) {
            connection.setAutoCommit(false);
            var jdbc = jdbc(connection);
            try {
                scenario.run(connection, jdbc);
            } finally {
                if (!connection.isClosed()) {
                    connection.rollback();
                }
            }
        }
    }

    public static SQLServerException assertSqlError(int expectedCode, Runnable mutation) {
        Throwable failure = catchThrowable(mutation::run);
        assertThat(failure).as("SQL Server should reject with error %s", expectedCode).isNotNull();
        Throwable root = NestedExceptionUtils.getMostSpecificCause(failure);
        assertThat(root).isInstanceOf(SQLServerException.class);
        var sql = (SQLServerException) root;
        assertThat(sql.getErrorCode()).isEqualTo(expectedCode);
        return sql;
    }

    public static SQLServerException assertSqlError(int expectedCode, String messagePart, Runnable mutation) {
        var sql = assertSqlError(expectedCode, mutation);
        assertThat(sql.getMessage()).contains(messagePart);
        return sql;
    }

    public static void awaitSqlBlock(DataSource source, int waiter, int owner) throws Exception {
        try (var connection = source.getConnection()) {
            awaitSqlBlock(jdbc(connection), waiter, owner);
        }
    }

    public static void awaitSqlBlock(JdbcTemplate observer, int waiter, int owner) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (System.nanoTime() < deadline) {
            if (observer.queryForObject("""
                    SELECT COUNT(*) FROM sys.dm_exec_requests
                    WHERE session_id = ? AND blocking_session_id = ? AND wait_type LIKE 'LCK_M_%'
                    """, Integer.class, waiter, owner) == 1) {
                return;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("Expected SQL session " + waiter + " to wait on transaction " + owner);
    }

    public static void awaitBlockedOnCurrentSession(JdbcTemplate jdbc, Future<ResultActions> waiting) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (System.nanoTime() < deadline) {
            if (waiting.isDone()) {
                int status = waiting.get().andReturn().getResponse().getStatus();
                throw new AssertionError("Competing request returned HTTP " + status + " before lock release");
            }
            if (jdbc.queryForObject("""
                    SELECT COUNT(*) FROM sys.dm_exec_requests
                    WHERE blocking_session_id = @@SPID AND wait_type LIKE 'LCK_M_%' AND database_id = DB_ID()
                    """, Integer.class) > 0) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("No competing SQL session waited for the active transaction");
    }

    public static void publishDossier(JdbcTemplate jdbc, long round, long facultyRound, long classRound, long actor) {
        jdbc.update("UPDATE dbo.RLDot SET TrangThai = 1 WHERE ID = ?", round);
        DrlDossierFixture.closeClass(jdbc, classRound);
        DrlDossierFixture.pair(jdbc, classRound);
        DrlDossierFixture.complete(jdbc, classRound);
        jdbc.update("""
                UPDATE dbo.RLLopDot SET NgayGuiKhoa = SYSUTCDATETIME(), NgayKhoaKy = SYSUTCDATETIME(),
                       NguoiXNCTSVID = ?, NgayXNCTSV = SYSUTCDATETIME() WHERE ID = ?
                """, actor, classRound);
        jdbc.update("UPDATE dbo.RLKhoaDot SET NgayGuiCTSV = SYSUTCDATETIME() WHERE ID = ?", facultyRound);
        jdbc.update("UPDATE dbo.RLDot SET TrangThai = 2, PhienBanKetQuaCongBo = 0 WHERE ID = ?", round);
    }
}
