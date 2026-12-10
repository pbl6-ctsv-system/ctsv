package pbl6.ctsv.shcn.lichhop.port;

import java.time.LocalDate;
import java.util.*;
import pbl6.ctsv.shcn.lichhop.port.SchedulingDataModels.*;

/** Request-scoped bulk snapshot. Reuse for candidate selection, then recheck under CV-06's booking lock. */
public final class RoomAvailability {
    private final List<RoomInfo> rooms;
    private final Map<String, Map<LocalDate, List<RoomBusyInterval>>> index = new HashMap<>();

    public RoomAvailability(List<RoomInfo> rooms, List<RoomBusyInterval> busy) {
        this.rooms = List.copyOf(rooms);
        for (var interval : busy) {
            index.computeIfAbsent(interval.roomCode(), ignored -> new HashMap<>())
                .computeIfAbsent(interval.date(), ignored -> new ArrayList<>()).add(interval);
        }
    }

    public List<RoomInfo> findAvailableRooms(LocalDate date, PeriodSlot periods, Long excludeMeetingId) {
        Objects.requireNonNull(date);
        Objects.requireNonNull(periods);
        return rooms.stream().filter(room -> index.getOrDefault(room.code(), Map.of())
            .getOrDefault(date, List.of()).stream().noneMatch(busy ->
                (busy.meetingId() == null || !busy.meetingId().equals(excludeMeetingId))
                    && busy.periods().overlaps(periods))).toList();
    }
}
