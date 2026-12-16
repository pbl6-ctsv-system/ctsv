package pbl6.ctsv.drl.roster;

import java.time.Instant;
import java.time.OffsetDateTime;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.round.DrlRoundAccess;
import pbl6.ctsv.drl.web.DrlProblemAdvice;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.ReadUnavailable;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

final class DrlRosterAccess {
    private static final String ROUND_SELECT = """
            SELECT HocKyID, TrangThai, BatDauSV, KetThucSV
            FROM dbo.RLDot
            """;
    private static final String ROUND_WRITE_LOCK = "WITH (UPDLOCK, HOLDLOCK, ROWLOCK, INDEX(PK_RLDot))";
    private static final String ROUND_READ_LOCK = "WITH (HOLDLOCK, INDEX(PK_RLDot))";
    private static final int ROUND_WAIT_SECONDS = 5;

    record Round(long id, long semesterId, int state, Instant selfStart, Instant commonDeadline, Instant now) {}

    private record Schedule(long semesterId, int state, Instant selfStart, Instant commonDeadline) {}

    private final JdbcTemplate jdbc;
    private final FoundationAuthzPort authz;
    private final DrlReferenceData references;
    private final StudentReferenceSource students;

    DrlRosterAccess(JdbcTemplate jdbc, FoundationAuthzPort authz, DrlReferenceData references,
                    StudentReferenceSource students) {
        this.jdbc = jdbc;
        this.authz = authz;
        this.references = references;
        this.students = students;
    }

    void requireManage(long actor) {
        DrlRoundAccess.requireManage(authz, actor);
    }

    Round round(long roundId, boolean lockForWrite) {
        String hint = lockForWrite ? ROUND_WRITE_LOCK : ROUND_READ_LOCK;
        Schedule schedule;
        try {
            schedule = jdbc.query(connection -> {
                var statement = connection.prepareStatement(ROUND_SELECT + hint + " WHERE ID = ?");
                statement.setLong(1, roundId);
                statement.setQueryTimeout(ROUND_WAIT_SECONDS);
                return statement;
            }, (row, index) -> new Schedule(row.getLong(1), row.getInt(2),
                    row.getObject(3, OffsetDateTime.class).toInstant(),
                    row.getObject(4, OffsetDateTime.class).toInstant()))
                    .stream().findFirst().orElseThrow(DrlProblemAdvice::notFound);
        } catch (CannotAcquireLockException | QueryTimeoutException busy) {
            throw DrlProblemAdvice.roundConflict("DRL_ROSTER_BUSY",
                    "Đợt đang được xử lý. Hãy kiểm tra biên nhận trước khi thử lại.");
        }
        // Read the time only after the statement has acquired its lock.
        return new Round(roundId, schedule.semesterId(), schedule.state(), schedule.selfStart(),
                schedule.commonDeadline(), serverTime());
    }

    Instant serverTime() {
        return jdbc.queryForObject("SELECT TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00')",
                (row, index) -> row.getObject(1, OffsetDateTime.class).toInstant());
    }

    boolean canAdd(Round round) {
        return round.state() == 0 || (round.state() == 1
                && !round.now().isBefore(round.selfStart()) && round.now().isBefore(round.commonDeadline()));
    }

    void requireOpen(Round round) {
        if (round.state() == 2) {
            throw DrlProblemAdvice.roundConflict("DRL_PUBLISHED_ROSTER_LOCKED", "Đợt đã công bố.");
        }
        if (!canAdd(round)) {
            throw DrlProblemAdvice.roundConflict("DRL_ROSTER_WINDOW_CLOSED", "Đợt nằm ngoài khung tự đánh giá chung.");
        }
    }

    VerifiedSourceContext source() {
        try {
            return references.openSnapshot();
        } catch (ReadUnavailable unavailable) {
            throw DrlProblemAdvice.syncUnavailable(unavailable);
        }
    }

    void requireSemester(VerifiedSourceContext source, Round round) {
        if (students.semesterStatus(source, round.semesterId()) != StudentReferenceSource.SemesterStatus.PRESENT) {
            throw DrlProblemAdvice.roundConflict("DRL_SEMESTER_NOT_PRESENT",
                    "Học kỳ của đợt không còn hiện diện ở nguồn đã bàn giao.");
        }
    }
}
