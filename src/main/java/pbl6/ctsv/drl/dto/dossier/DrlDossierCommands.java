package pbl6.ctsv.drl.dto.dossier;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import pbl6.ctsv.drl.exception.DrlProblem;

public final class DrlDossierCommands {
    private DrlDossierCommands() {}

    public enum AttendanceStatus {
        PRESENT, EXCUSED_ABSENCE, UNEXCUSED_ABSENCE;
        public static AttendanceStatus fromDatabase(Integer value) {
            if (value == null) {
                return null;
            }
            return switch (value) {
                case 0 -> PRESENT;
                case 1 -> EXCUSED_ABSENCE;
                case 2 -> UNEXCUSED_ABSENCE;
                default -> throw new IllegalStateException("Invalid stored attendance");
            };
        }
    }

    public record Field<T>(boolean present, T value) {}
    public record AttendanceChange(long ballotId, AttendanceStatus attendanceStatus) {}
    public record Meeting(Instant startedAt, Instant endedAt, String location, String content, String recommendations) {
        public static final Meeting EMPTY = new Meeting(null, null, null, null, null);
        public List<String> missingFields() {
            var missing = new ArrayList<String>();
            if (startedAt == null) {
                missing.add("startedAt");
            }
            if (endedAt == null) {
                missing.add("endedAt");
            }
            if (location == null) {
                missing.add("location");
            }
            if (content == null) {
                missing.add("content");
            }
            return List.copyOf(missing);
        }
    }
    public record MeetingPatch(Field<Instant> startedAt, Field<Instant> endedAt, Field<String> location,
                               Field<String> content, Field<String> recommendations) {
        public Meeting merge(Meeting old) {
            var result = new Meeting(value(startedAt, old.startedAt()), value(endedAt, old.endedAt()),
                    value(location, old.location()), value(content, old.content()),
                    value(recommendations, old.recommendations()));
            if (result.startedAt() != null && result.endedAt() != null
                    && result.endedAt().isBefore(result.startedAt())) {
                throw DrlProblem.invalidField("endedAt", "Giờ kết thúc phải từ giờ bắt đầu trở đi.");
            }
            return new Meeting(sqlTime(result.startedAt()), sqlTime(result.endedAt()), result.location(),
                    result.content(), result.recommendations());
        }

        // Match DrlWire's seven fractional digits before deciding whether to write and audit.
        private static Instant sqlTime(Instant time) {
            return time == null ? null : time.minusNanos(time.getNano() % 100);
        }

        private static <T> T value(Field<T> field, T old) {
            return field.present() ? field.value() : old;
        }
    }
}
