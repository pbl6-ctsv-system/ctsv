package pbl6.ctsv.drl.service.roster;

import java.time.Instant;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.QueryTimeoutException;
import pbl6.ctsv.drl.authz.DrlAccess;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.repository.roster.DrlRosterReadRepository.RoundLock;
import pbl6.ctsv.drl.repository.roster.DrlRosterReadRepository.Schedule;
import pbl6.ctsv.drl.repository.roster.DrlRosterReadRepository;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.ReadUnavailable;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

public final class DrlRosterAccess {
    record Round(long id, long semesterId, RoundStatus state, Instant commonDeadline) {
        boolean canAdd(Instant now) {
            return state == RoundStatus.DRAFT || (state == RoundStatus.OPEN && now.isBefore(commonDeadline));
        }
    }

    private final DrlRosterReadRepository repository;
    private final FoundationAuthzPort authz;
    private final DrlReferenceData references;
    private final StudentReferenceSource students;

    public DrlRosterAccess(DrlRosterReadRepository repository, FoundationAuthzPort authz, DrlReferenceData references,
                           StudentReferenceSource students) {
        this.repository = repository;
        this.authz = authz;
        this.references = references;
        this.students = students;
    }

    void requireSavedReader(long actor) {
        DrlAccess.requireSavedReader(authz, actor);
    }

    void requireManage(long actor) {
        DrlAccess.requireManage(authz, actor);
    }

    Round round(long roundId, RoundLock lock) {
        Schedule schedule;
        try {
            schedule = repository.schedule(roundId, lock);
        } catch (CannotAcquireLockException | QueryTimeoutException busy) {
            throw DrlProblem.conflict("DRL_ROSTER_BUSY",
                    "Đợt đang được xử lý. Hãy kiểm tra biên nhận trước khi thử lại.");
        }
        return new Round(roundId, schedule.semesterId(), schedule.state(), schedule.commonDeadline());
    }

    StudentReferenceSource identities() {
        return students;
    }

    Instant serverTime() {
        return repository.serverTime();
    }

    void requireOpen(Round round) {
        if (round.state() == RoundStatus.PUBLISHED) {
            throw DrlProblem.conflict("DRL_PUBLISHED_ROSTER_LOCKED", "Đợt đã công bố.");
        }
        // Read the clock after any lock wait. A draft has no time limit.
        if (round.state() == RoundStatus.OPEN && !round.canAdd(serverTime())) {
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
