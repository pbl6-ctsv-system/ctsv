package pbl6.ctsv.drl.dto.personal;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.util.List;
import pbl6.ctsv.drl.dto.DrlPaging;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.dto.form.DrlFormResponse;

public final class DrlPersonalResponse {
    private DrlPersonalResponse() {}

    public record Meta(String moduleCode, String scope) {}
    public record Collection(List<Item> items, DrlPaging page, List<String> allowedActions, Meta meta) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Item(String ballotId, String roundId, String semesterId, String roundCode, String roundName,
                       String semesterName, String semesterCode, boolean extendedDeadline, String selfTotal, String classTotal,
                       String lockedClassTotal, String lockedClassScoreSource, RoundStatus roundStatus,
                       String selfStartAt, String effectiveSelfDeadline, boolean selfConfirmed, String selfConfirmedAt,
                       String classLockedAt, String draftState, String officeTotal, String finalScore,
                       String classRating, String finalRating, boolean published, String adjustmentReason,
                       String adjustedAt, List<String> allowedActions) {}

    public record Score(String criterionId, String selfScore) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Detail(@JsonUnwrapped Item ballot, DrlFormResponse.Detail form, List<Score> scores,
                         String draftTotal, String studentName, String studentCode, String className,
                         String serverTime) {}
}
