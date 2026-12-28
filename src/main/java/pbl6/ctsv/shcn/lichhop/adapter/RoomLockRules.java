package pbl6.ctsv.shcn.lichhop.adapter;

import java.time.*;
import java.util.*;
import pbl6.ctsv.shcn.lichhop.config.LichHopSchedulingProperties;
import pbl6.ctsv.shcn.lichhop.port.SchedulingDataModels.*;

/** Pure expansion of the source lock intersection, independent of SQL. */
public final class RoomLockRules {
    private RoomLockRules() {
    }

    public static List<RoomBusyInterval> expand(String room, LocalDate headerFrom, LocalDate headerUntil,
            LocalDate detailFrom, LocalDate detailUntil, LocalDate requestFrom, LocalDate requestUntil,
            boolean saturday, boolean sunday, boolean morning, boolean afternoon, boolean evening,
            LichHopSchedulingProperties properties) {
        if (room == null || room.isBlank() || headerFrom == null || headerUntil == null || detailFrom == null
                || detailUntil == null)
            return List.of();
        var from = Collections.max(List.of(headerFrom, detailFrom, requestFrom));
        var until = Collections.min(List.of(headerUntil, detailUntil, requestUntil));
        var result = new ArrayList<RoomBusyInterval>();
        for (var date = from; !date.isAfter(until); date = date.plusDays(1)) {
            boolean wholeDay = date.getDayOfWeek() == DayOfWeek.SATURDAY && saturday
                    || date.getDayOfWeek() == DayOfWeek.SUNDAY && sunday || !morning && !afternoon && !evening;
            if (wholeDay)
                result.add(new RoomBusyInterval(room, date, new PeriodSlot(1, properties.getMaxPeriodsPerDay()),
                        null));
            else {
                var enabled = List.of(morning, afternoon, evening);
                for (int i = 0; i < 3; i++)
                    if (enabled.get(i)) {
                        var session = properties.sessions().get(i);
                        result.add(new RoomBusyInterval(room, date,
                                new PeriodSlot(session.getFirst(), session.getLast()), null));
                    }
            }
        }
        return List.copyOf(result);
    }
}
