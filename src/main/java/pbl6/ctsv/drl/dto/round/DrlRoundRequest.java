package pbl6.ctsv.drl.dto.round;

import java.time.Instant;
import java.util.List;

public final class DrlRoundRequest {
    private DrlRoundRequest() {}

    public record Schedule(Instant selfStartAt, Instant commonSelfDeadline, Instant classStartAt,
                           Instant classDeadline) {}

    public record CreateInput(String roundCode, String title, long semesterId, long formVersionId,
                              Schedule schedule) {}

    public record ScheduleInput(Schedule schedule, String reason, String title) {}

    public record BulkDeadlineInput(List<Long> ballotIds, Instant extendedSelfDeadline, String reason) {}

    public record DeadlineInput(Instant extendedSelfDeadline, String reason) {}
}
