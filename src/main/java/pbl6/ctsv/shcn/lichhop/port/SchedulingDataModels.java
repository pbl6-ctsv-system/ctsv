package pbl6.ctsv.shcn.lichhop.port;

import java.time.LocalDate;
import java.util.Objects;

/** Provider-neutral values. No persistence entities or transport types cross these ports. */
public final class SchedulingDataModels {
    private SchedulingDataModels() {
    }

    public record PeriodSlot(int firstPeriod, int lastPeriod) {
        public PeriodSlot {
            if (firstPeriod < 1 || lastPeriod < firstPeriod)
                throw new IllegalArgumentException("Invalid period interval");
        }

        public boolean overlaps(PeriodSlot other) {
            return firstPeriod <= other.lastPeriod && other.firstPeriod <= lastPeriod;
        }
    }

    /** meetingId is null for teaching/exams, populated for an existing SHCN meeting. */
    public record GvcnBusySlot(String teacherCode, LocalDate date, PeriodSlot periods, Long meetingId) {
    }

    public record RoomInfo(String code, String building, int priorityGroup) {
    }

    /** meetingId is null for source occupancy/locks; these must never be excluded during editing. */
    public record RoomBusyInterval(String roomCode, LocalDate date, PeriodSlot periods, Long meetingId) {
    }

    public record RoomReservation(String reference, long roundId, long meetingId, String roomCode,
            LocalDate date, PeriodSlot periods) {
        public RoomReservation {
            Objects.requireNonNull(reference);
            Objects.requireNonNull(roomCode);
            Objects.requireNonNull(date);
            Objects.requireNonNull(periods);
            if (roundId <= 0 || meetingId <= 0 || reference.isBlank() || roomCode.isBlank()) {
                throw new IllegalArgumentException("Invalid local reservation");
            }
        }
    }
}
