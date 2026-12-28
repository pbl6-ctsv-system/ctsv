package pbl6.ctsv.shcn.lichhop.engine;

import java.time.LocalDate;
import java.util.*;
import pbl6.ctsv.shcn.lichhop.config.LichHopSchedulingProperties;
import pbl6.ctsv.shcn.lichhop.port.SchedulingDataModels.*;

/** Pure deterministic two-pass allocator. Never calls JDBC, a clock, or a remote port. */
public final class LichHopSchedulerEngine {
    public record Meeting(long id, String classCode, String teacherCode, String mode, LocalDate from,
            LocalDate until) {
    }

    public record Allocation(long meetingId, LocalDate date, PeriodSlot periods, String roomCode,
            String error) {
    }

    private final LichHopSchedulingProperties properties;

    public LichHopSchedulerEngine(LichHopSchedulingProperties properties) {
        properties.validate();
        this.properties = properties;
    }

    public List<Allocation> schedule(PeriodSlot priority, List<Meeting> candidates,
            Map<String, Long> teacherLoads, List<GvcnBusySlot> teaching, List<RoomInfo> rooms,
            List<RoomBusyInterval> occupancy, Set<LocalDate> holidays) {
        if (!properties.isWithinSession(priority))
            throw new IllegalArgumentException("Priority must fit one session");
        var teachers = new BusyIndex();
        var physical = new BusyIndex();
        teaching.forEach(s -> teachers.add(s.teacherCode(), s.date(), s.periods()));
        occupancy.forEach(s -> physical.add(s.roomCode(), s.date(), s.periods()));
        var dates = new HashMap<Long, List<LocalDate>>();
        for (var c : candidates)
            dates.put(c.id(), c.from().datesUntil(c.until().plusDays(1)).filter(
                    d -> !properties.getExcludeDaysOfWeek().contains(d.getDayOfWeek()) && !holidays.contains(d))
                    .toList());
        var loads = new HashMap<String, Long>();
        candidates.forEach(c -> loads.merge(c.teacherCode(), 1L, Long::sum));
        loads.putAll(teacherLoads);
        var ordered = candidates.stream().sorted(Comparator
                .comparingInt((Meeting c) -> dates.get(c.id()).size())
                .thenComparing(Comparator.comparingLong((Meeting c) -> loads.getOrDefault(c.teacherCode(), 0L))
                        .reversed())
                .thenComparingInt(c -> "OFFLINE".equals(c.mode()) ? 0 : 1).thenComparing(Meeting::classCode)
                .thenComparingLong(Meeting::id)).toList();
        var groups = rooms.stream().map(RoomInfo::priorityGroup).distinct().sorted().toList();
        var results = new HashMap<Long, Allocation>();
        var teacherHasSpace = new HashSet<Long>();
        for (var candidate : ordered) {
            var found = find(candidate, dates.get(candidate.id()), List.of(priority), rooms, groups, teachers,
                    physical, teacherHasSpace);
            if (found != null)
                reserve(candidate, found, results, teachers, physical);
        }
        var sessions = properties.fallbackSessions();
        int length = priority.lastPeriod() - priority.firstPeriod() + 1;
        for (var candidate : ordered)
            if (!results.containsKey(candidate.id())) {
                for (var session : sessions) {
                    var blocks = new ArrayList<PeriodSlot>();
                    for (int first = session.getFirst(); first + length - 1 <= session.getLast(); first++) {
                        var slot = new PeriodSlot(first, first + length - 1);
                        if (!slot.equals(priority))
                            blocks.add(slot);
                    }
                    var found = find(candidate, dates.get(candidate.id()), blocks, rooms, groups, teachers,
                            physical, teacherHasSpace);
                    if (found != null) {
                        reserve(candidate, found, results, teachers, physical);
                        break;
                    }
                }
                if (!results.containsKey(candidate.id()))
                    results.put(candidate.id(), new Allocation(candidate.id(), null, null, null,
                            teacherHasSpace.contains(candidate.id())
                                    ? "GVCN có tiết trống nhưng không còn phòng học trống."
                                    : "GVCN trùng lịch giảng dạy/SHCN trên toàn bộ khung ngày khả dụng."));
            }
        return ordered.stream().map(c -> results.get(c.id())).toList();
    }

    private Allocation find(Meeting c, List<LocalDate> days, List<PeriodSlot> slots, List<RoomInfo> rooms,
            List<Integer> groups, BusyIndex teachers, BusyIndex physical, Set<Long> teacherHasSpace) {
        if ("ONLINE".equals(c.mode())) {
            for (var day : days)
                for (var slot : slots)
                    if (teachers.free(c.teacherCode(), day, slot))
                        return new Allocation(c.id(), day, slot, null, null);
            return null;
        }
        // A roomless catalog still needs teacher availability to report the correct failure reason.
        for (var day : days)
            for (var slot : slots)
                if (teachers.free(c.teacherCode(), day, slot))
                    teacherHasSpace.add(c.id());
        for (int group : groups)
            for (var day : days)
                for (var slot : slots)
                    if (teachers.free(c.teacherCode(), day, slot)) {
                        for (var room : rooms)
                            if (room.priorityGroup() == group && physical.free(room.code(), day, slot))
                                return new Allocation(c.id(), day, slot, room.code(), null);
                    }
        return null;
    }

    private static void reserve(Meeting c, Allocation a, Map<Long, Allocation> results, BusyIndex teachers,
            BusyIndex rooms) {
        results.put(c.id(), a);
        teachers.add(c.teacherCode(), a.date(), a.periods());
        if (a.roomCode() != null)
            rooms.add(a.roomCode(), a.date(), a.periods());
    }

    private static final class BusyIndex {
        private final Map<String, Map<LocalDate, List<PeriodSlot>>> data = new HashMap<>();

        void add(String code, LocalDate date, PeriodSlot slot) {
            data.computeIfAbsent(code, k -> new HashMap<>()).computeIfAbsent(date, k -> new ArrayList<>())
                    .add(slot);
        }

        boolean free(String code, LocalDate date, PeriodSlot slot) {
            return data.getOrDefault(code, Map.of()).getOrDefault(date, List.of()).stream()
                    .noneMatch(slot::overlaps);
        }
    }
}
