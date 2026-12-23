package pbl6.ctsv.mghp.validator.intake;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import pbl6.ctsv.mghp.HandlerException.ConfigFailure;
import pbl6.ctsv.mghp.dto.intake.TimelineModels.Schedule;

import static pbl6.ctsv.mghp.dto.intake.TimelineModels.*;

public final class TimelineRules {

    public static final String FIELDS = "supplementPlannedStartAt,supplementPlannedEndAt,reviewPlannedStartAt,councilPlannedDate,signingPlannedStartAt,signingPlannedEndAt,publicationPlannedStartAt,publicationPlannedEndAt";

    public static Schedule parse(JsonNode node) {
        ConfigRules.shape(node, FIELDS);
        var plan = new Schedule(instant(node, "supplementPlannedStartAt"), instant(node, "supplementPlannedEndAt"),
                instant(node, "reviewPlannedStartAt"), ConfigRules.date(node, "councilPlannedDate"),
                instant(node, "signingPlannedStartAt"), instant(node, "signingPlannedEndAt"),
                instant(node, "publicationPlannedStartAt"), instant(node, "publicationPlannedEndAt"));
        pair(plan.supplementPlannedStartAt(), plan.supplementPlannedEndAt(), "supplementPlannedEndAt");
        pair(plan.signingPlannedStartAt(), plan.signingPlannedEndAt(), "signingPlannedEndAt");
        pair(plan.publicationPlannedStartAt(), plan.publicationPlannedEndAt(), "publicationPlannedEndAt");
        return plan;
    }

    public static Instant instant(JsonNode node, String field) {
        var value = ConfigRules.instant(node, field);
        if (value != null && value.getNano() % 100 != 0)
            throw ConfigFailure.invalid(field);
        return value;
    }

    public static void pair(Instant from, Instant to, String field) {
        if (from != null && to != null && from.isAfter(to))
            throw ConfigFailure.invalid(field);
    }

    private TimelineRules() {
    }

}
