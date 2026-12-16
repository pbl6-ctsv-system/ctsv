package pbl6.ctsv.drl.round;

import java.time.Instant;

public final class DrlRoundModels {
    private DrlRoundModels() {}

    public enum RoundStatus { DRAFT, OPEN, PUBLISHED }

    public record Schedule(Instant selfStartAt, Instant commonSelfDeadline, Instant classStartAt,
                           Instant classDeadline) {}

    public record CreateInput(String roundCode, String title, long semesterId, long formVersionId,
                              Schedule schedule) {}

    public record ScheduleInput(Schedule schedule, String reason) {}

    public record DeadlineInput(Instant extendedSelfDeadline, String reason) {}

    public record View(byte[] body, String etag) {}
}
