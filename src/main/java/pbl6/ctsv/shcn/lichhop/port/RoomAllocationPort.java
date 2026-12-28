package pbl6.ctsv.shcn.lichhop.port;

import java.time.LocalDate;
import java.util.List;
import pbl6.ctsv.shcn.lichhop.port.SchedulingDataModels.*;

/** School-wide authorization belongs to the service. All reads require its transaction. */
public interface RoomAllocationPort {
    List<RoomInfo> loadActiveRooms();

    List<RoomBusyInterval> loadRoomBusyAndLockSlots(LocalDate tuNgay, LocalDate denNgay);

    default RoomAvailability loadAvailability(LocalDate from, LocalDate until) {
        return new RoomAvailability(loadActiveRooms(), loadRoomBusyAndLockSlots(from, until));
    }

    /** Single-date manual lookup; bulk scheduling must reuse loadAvailability instead. */
    default List<RoomInfo> findAvailableRooms(LocalDate date, PeriodSlot periods, Long excludeMeetingId) {
        return loadAvailability(date, date).findAvailableRooms(date, periods, excludeMeetingId);
    }

    /**
     * Local implementation issues a handle only. Caller rechecks occupancy under its global booking
     * lock and persists this handle together with the schedule in the SAME transaction before commit.
     * An HTTP implementation can instead acquire a remote booking behind this interface.
     */
    RoomReservation reserveRoom(long roundId, long meetingId, String roomCode, LocalDate date,
            PeriodSlot periods);

    /** Local implementation has no external resource; caller clears/replaces the schedule atomically. */
    void releaseReservation(RoomReservation reservation);
}
