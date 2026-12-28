package pbl6.ctsv.shcn.lichhop.config;

import java.time.DayOfWeek;
import java.util.*;
import java.util.stream.IntStream;
import org.springframework.boot.context.properties.ConfigurationProperties;
import pbl6.ctsv.shcn.lichhop.port.SchedulingDataModels.PeriodSlot;

@ConfigurationProperties(prefix = "ctsv.shcn.scheduling")
public class LichHopSchedulingProperties {
    public enum Session {
        MORNING, AFTERNOON, EVENING
    }

    private List<String> priorityBuildings = List.of("F", "H", "E");
    private List<String> fallbackBuildings = List.of("B", "A", "C", "G", "S");
    private List<Integer> morningPeriods = List.of(1, 2, 3, 4, 5);
    private List<Integer> afternoonPeriods = List.of(6, 7, 8, 9, 10);
    private List<Integer> eveningPeriods = List.of(11, 12, 13, 14);
    private List<Session> fallbackSessionOrder = List.of(Session.EVENING, Session.AFTERNOON, Session.MORNING);
    private Set<DayOfWeek> excludeDaysOfWeek = Set.of(DayOfWeek.SUNDAY);
    private boolean requireLopHocPhanData = true;
    private int maxPeriodsPerDay = 14;
    private int maxAttempts = 3;
    private int lockTimeoutMs = 10000;
    private int queryTimeoutSeconds = 30;

    public void validate() {
        if (fallbackSessionOrder.size() != 3
                || !new HashSet<>(fallbackSessionOrder).equals(EnumSet.allOf(Session.class))) {
            throw new IllegalArgumentException("Fallback must contain each session exactly once");
        }
        var buildings = new ArrayList<>(priorityBuildings);
        buildings.addAll(fallbackBuildings);
        if (priorityBuildings.isEmpty()
                || buildings.stream()
                        .anyMatch(v -> v == null || v.isBlank() || Set.of("AVL", "HL", "P").contains(v))
                || new HashSet<>(buildings).size() != buildings.size()) {
            throw new IllegalArgumentException("Invalid/duplicate scheduling buildings");
        }
        var periods = new ArrayList<Integer>();
        for (var session : sessions()) {
            if (session.isEmpty() || session.getFirst() < 1 || !session
                    .equals(IntStream.rangeClosed(session.getFirst(), session.getLast()).boxed().toList())) {
                throw new IllegalArgumentException("Scheduling sessions must be consecutive");
            }
            periods.addAll(session);
        }
        if (maxPeriodsPerDay < 1 || !periods.equals(IntStream.rangeClosed(1, maxPeriodsPerDay).boxed().toList())
                || maxAttempts < 1 || lockTimeoutMs < 0 || queryTimeoutSeconds < 1) {
            throw new IllegalArgumentException("Invalid scheduling periods/timeouts");
        }
    }

    public List<List<Integer>> sessions() {
        return List.of(morningPeriods, afternoonPeriods, eveningPeriods);
    }

    public List<List<Integer>> fallbackSessions() {
        return fallbackSessionOrder.stream().map(session -> switch (session) {
        case MORNING -> morningPeriods;
        case AFTERNOON -> afternoonPeriods;
        case EVENING -> eveningPeriods;
        }).toList();
    }

    public List<Session> getFallbackSessionOrder() {
        return fallbackSessionOrder;
    }

    public void setFallbackSessionOrder(List<Session> value) {
        fallbackSessionOrder = List.copyOf(value);
    }

    public boolean isWithinSession(PeriodSlot periods) {
        return sessions().stream()
                .anyMatch(s -> s.contains(periods.firstPeriod()) && s.contains(periods.lastPeriod()));
    }

    public int buildingGroup(String building) {
        if (building == null)
            return -1;
        int index = priorityBuildings.indexOf(building);
        return index >= 0 ? index : fallbackBuildings.contains(building) ? priorityBuildings.size() : -1;
    }

    public int buildingOrder(String building) {
        int index = priorityBuildings.indexOf(building);
        return index >= 0 ? index : priorityBuildings.size() + fallbackBuildings.indexOf(building);
    }

    public List<String> getPriorityBuildings() {
        return priorityBuildings;
    }

    public void setPriorityBuildings(List<String> value) {
        priorityBuildings = List.copyOf(value);
    }

    public List<String> getFallbackBuildings() {
        return fallbackBuildings;
    }

    public void setFallbackBuildings(List<String> value) {
        fallbackBuildings = List.copyOf(value);
    }

    public List<Integer> getMorningPeriods() {
        return morningPeriods;
    }

    public void setMorningPeriods(List<Integer> value) {
        morningPeriods = List.copyOf(value);
    }

    public List<Integer> getAfternoonPeriods() {
        return afternoonPeriods;
    }

    public void setAfternoonPeriods(List<Integer> value) {
        afternoonPeriods = List.copyOf(value);
    }

    public List<Integer> getEveningPeriods() {
        return eveningPeriods;
    }

    public void setEveningPeriods(List<Integer> value) {
        eveningPeriods = List.copyOf(value);
    }

    public Set<DayOfWeek> getExcludeDaysOfWeek() {
        return excludeDaysOfWeek;
    }

    public void setExcludeDaysOfWeek(Set<DayOfWeek> value) {
        excludeDaysOfWeek = Set.copyOf(value);
    }

    public boolean isRequireLopHocPhanData() {
        return requireLopHocPhanData;
    }

    public void setRequireLopHocPhanData(boolean value) {
        requireLopHocPhanData = value;
    }

    public int getMaxPeriodsPerDay() {
        return maxPeriodsPerDay;
    }

    public void setMaxPeriodsPerDay(int value) {
        maxPeriodsPerDay = value;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public void setMaxAttempts(int value) {
        maxAttempts = value;
    }

    public int getLockTimeoutMs() {
        return lockTimeoutMs;
    }

    public void setLockTimeoutMs(int value) {
        lockTimeoutMs = value;
    }

    public int getQueryTimeoutSeconds() {
        return queryTimeoutSeconds;
    }

    public void setQueryTimeoutSeconds(int value) {
        queryTimeoutSeconds = value;
    }
}
