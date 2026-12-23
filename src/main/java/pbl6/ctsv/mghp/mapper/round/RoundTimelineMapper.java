package pbl6.ctsv.mghp.mapper.round;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import pbl6.ctsv.mghp.dto.intake.TimelineModels;
import pbl6.ctsv.mghp.entity.round.RoundSchedule;

public final class RoundTimelineMapper {

    private RoundTimelineMapper() {
    }

    public static TimelineModels.Schedule plan(RoundSchedule p) {
        if (p == null)
            return TimelineModels.Schedule.empty();
        return new TimelineModels.Schedule(instant(p.supplementPlannedStartAt), instant(p.supplementPlannedEndAt),
                instant(p.reviewPlannedStartAt), p.councilPlannedDate, instant(p.signingPlannedStartAt),
                instant(p.signingPlannedEndAt), instant(p.publicationPlannedStartAt),
                instant(p.publicationPlannedEndAt));
    }

    public static RoundSchedule entity(TimelineModels.Schedule p) {
        var e = new RoundSchedule();
        e.supplementPlannedStartAt = offset(p.supplementPlannedStartAt());
        e.supplementPlannedEndAt = offset(p.supplementPlannedEndAt());
        e.reviewPlannedStartAt = offset(p.reviewPlannedStartAt());
        e.councilPlannedDate = p.councilPlannedDate();
        e.signingPlannedStartAt = offset(p.signingPlannedStartAt());
        e.signingPlannedEndAt = offset(p.signingPlannedEndAt());
        e.publicationPlannedStartAt = offset(p.publicationPlannedStartAt());
        e.publicationPlannedEndAt = offset(p.publicationPlannedEndAt());
        return e;
    }

    public static Instant instant(OffsetDateTime d) {
        return d == null ? null : d.toInstant();
    }

    public static OffsetDateTime offset(Instant d) {
        return d == null ? null : d.atOffset(ZoneOffset.UTC);
    }

}
