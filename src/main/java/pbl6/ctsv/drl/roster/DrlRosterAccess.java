package pbl6.ctsv.drl.roster;

import java.time.Instant;
import java.time.OffsetDateTime;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.support.DrlAccess;
import pbl6.ctsv.drl.support.DrlProblem;
import pbl6.ctsv.drl.support.DrlSqlSupport;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.ReadUnavailable;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

final class DrlRosterAccess {
    private static final String ROUND_SELECT = """
            SELECT HocKyID, TrangThai, KetThucSV, DaTungCoSinhVien
            FROM dbo.RLDot
            """;
    private static final String ROUND_WRITE_LOCK = "WITH (UPDLOCK, HOLDLOCK, ROWLOCK, INDEX(PK_RLDot))";
    private static final String ROUND_READ_LOCK = "WITH (HOLDLOCK, INDEX(PK_RLDot))";
    private static final int ROUND_WAIT_SECONDS = 5;

    record Round(long id, long semesterId, int state, Instant commonDeadline, Instant now, boolean hadStudents) {
        Round(long id, long semesterId, int state, Instant commonDeadline, Instant now) {
            this(id, semesterId, state, commonDeadline, now, false);
        }
    }

    private record Schedule(long semesterId, int state, Instant commonDeadline, boolean hadStudents) {}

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
        DrlAccess.requireManage(authz, actor);
    }

    Round round(long roundId, boolean lockForWrite) {
        return readRound(roundId, lockForWrite ? ROUND_WRITE_LOCK : ROUND_READ_LOCK);
    }

    Round exclusiveRound(long roundId) {
        return readRound(roundId, "WITH (XLOCK, HOLDLOCK, ROWLOCK, INDEX(PK_RLDot))");
    }

    private Round readRound(long roundId, String hint) {
        Schedule schedule;
        try {
            schedule = jdbc.query(connection -> {
                var statement = connection.prepareStatement(ROUND_SELECT + hint + " WHERE ID = ?");
                statement.setLong(1, roundId);
                statement.setQueryTimeout(ROUND_WAIT_SECONDS);
                return statement;
            }, (row, index) -> new Schedule(row.getLong(1), row.getInt(2),
                    row.getObject(3, OffsetDateTime.class).toInstant(), row.getBoolean(4)))
                    .stream().findFirst().orElseThrow(DrlProblem::notFound);
        } catch (CannotAcquireLockException | QueryTimeoutException busy) {
            throw DrlProblem.conflict("DRL_ROSTER_BUSY",
                    "Đợt đang được xử lý. Hãy kiểm tra biên nhận trước khi thử lại.");
        }
        // Read the time only after the statement has acquired its lock.
        return new Round(roundId, schedule.semesterId(), schedule.state(), schedule.commonDeadline(), serverTime(),
                schedule.hadStudents());
    }

    StudentReferenceSource identities() {
        return students;
    }

    Instant serverTime() {
        return DrlSqlSupport.serverTime(jdbc);
    }

    boolean canAdd(Round round) {
        return round.state() == 0 || (round.state() == 1 && round.now().isBefore(round.commonDeadline()));
    }

    void requireOpen(Round round) {
        if (round.state() == 2) {
            throw DrlProblem.conflict("DRL_PUBLISHED_ROSTER_LOCKED", "Đợt đã công bố.");
        }
        if (!canAdd(round)) {
            throw DrlProblem.conflict("DRL_ROSTER_WINDOW_CLOSED",
                    "Đã quá hạn tự đánh giá chung của đợt, không thể bổ sung danh sách xét.");
        }
    }

    VerifiedSourceContext source() {
        try {
            return references.openSnapshot();
        } catch (ReadUnavailable unavailable) {
            throw DrlProblem.syncUnavailable(unavailable);
        }
    }

    void requireSemester(VerifiedSourceContext source, Round round) {
        if (students.semesterStatus(source, round.semesterId()) != StudentReferenceSource.SemesterStatus.PRESENT) {
            throw DrlProblem.conflict("DRL_SEMESTER_NOT_PRESENT",
                    "Học kỳ của đợt không còn hiện diện ở nguồn đã bàn giao.");
        }
    }
}
