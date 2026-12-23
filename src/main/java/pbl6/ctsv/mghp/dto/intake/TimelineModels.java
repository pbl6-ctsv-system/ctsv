package pbl6.ctsv.mghp.dto.intake;

import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

public final class TimelineModels {

    public record Schedule(Instant supplementPlannedStartAt, Instant supplementPlannedEndAt,
            Instant reviewPlannedStartAt, LocalDate councilPlannedDate, Instant signingPlannedStartAt,
            Instant signingPlannedEndAt, Instant publicationPlannedStartAt, Instant publicationPlannedEndAt) {
        public Map<String, Object> view() {
            var m = new LinkedHashMap<String, Object>();
            m.put("supplementPlannedStartAt", string(supplementPlannedStartAt));
            m.put("supplementPlannedEndAt", string(supplementPlannedEndAt));
            m.put("reviewPlannedStartAt", string(reviewPlannedStartAt));
            m.put("councilPlannedDate", string(councilPlannedDate));
            m.put("signingPlannedStartAt", string(signingPlannedStartAt));
            m.put("signingPlannedEndAt", string(signingPlannedEndAt));
            m.put("publicationPlannedStartAt", string(publicationPlannedStartAt));
            m.put("publicationPlannedEndAt", string(publicationPlannedEndAt));
            return m;
        }

        public static Schedule empty() {
            return new Schedule(null, null, null, null, null, null, null, null);
        }

        public boolean unplanned() {
            return view().values().stream().allMatch(Objects::isNull);
        }
    }

    public static String string(Object value) {
        return value == null ? null : value.toString();
    }

    private TimelineModels() {
    }

}
