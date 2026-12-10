package pbl6.ctsv.shcn.lichhop;

import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.shcn.lichhop.config.LichHopSchedulingProperties;
import pbl6.ctsv.shcn.lichhop.port.RoomAvailability;
import pbl6.ctsv.shcn.lichhop.port.SchedulingDataModels.*;
import static org.assertj.core.api.Assertions.*;

class SchedulingModelsTest {
    private final LocalDate day = LocalDate.of(2026, 12, 12);

    @Test void overlapIncludesBothEndpointsButNotAdjacentPeriods() {
        var slot = new PeriodSlot(11, 12);
        assertThat(slot.overlaps(new PeriodSlot(12, 14))).isTrue();
        assertThat(slot.overlaps(new PeriodSlot(13, 14))).isFalse();
        assertThat(new PeriodSlot(10, 11).overlaps(slot)).isTrue();
    }

    @Test void invalidPeriodRangesAreRejected() {
        assertThatThrownBy(() -> new PeriodSlot(0, 2)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PeriodSlot(5, 4)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void sessionBoundariesPreventCrossSessionMeetings() {
        var properties = new LichHopSchedulingProperties();
        properties.validate();
        assertThat(properties.isWithinSession(new PeriodSlot(11, 14))).isTrue();
        assertThat(properties.isWithinSession(new PeriodSlot(5, 6))).isFalse();
        assertThat(properties.isWithinSession(new PeriodSlot(10, 11))).isFalse();
        assertThat(properties.isWithinSession(new PeriodSlot(14, 15))).isFalse();
        assertThat(properties.getExcludeDaysOfWeek()).containsExactly(DayOfWeek.SUNDAY);
    }

    @Test void overlappingOrIncompleteSessionsFailConfiguration() {
        var properties = new LichHopSchedulingProperties();
        properties.setAfternoonPeriods(List.of(5, 6, 7, 8, 9, 10));
        assertThatThrownBy(properties::validate).isInstanceOf(IllegalArgumentException.class);
        properties.setAfternoonPeriods(List.of(7, 8, 9, 10));
        assertThatThrownBy(properties::validate).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void roomOrderUsesPriorityThenFallbackAndExcludesSpecialBuildings() {
        var properties = new LichHopSchedulingProperties();
        assertThat(properties.buildingGroup("F")).isEqualTo(0);
        assertThat(properties.buildingGroup("H")).isEqualTo(1);
        assertThat(properties.buildingGroup("E")).isEqualTo(2);
        assertThat(properties.buildingGroup("S")).isEqualTo(3);
        assertThat(properties.buildingGroup("AVL")).isEqualTo(-1);
        properties.setFallbackBuildings(List.of("P"));
        assertThatThrownBy(properties::validate).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void roomWithoutSourceBuildingIsNotAnEligibleCandidate() {
        assertThat(new LichHopSchedulingProperties().buildingGroup(null)).isEqualTo(-1);
    }

    @Test void availabilityIndexesRoomDateAndExcludesOnlyTheEditedMeeting() {
        var rooms = List.of(new RoomInfo("F101", "F", 0), new RoomInfo("H101", "H", 1));
        var busy = new ArrayList<>(List.of(
            new RoomBusyInterval("F101", day, new PeriodSlot(11, 12), 42L),
            new RoomBusyInterval("H101", day.plusDays(1), new PeriodSlot(11, 12), null)));
        var snapshot = new RoomAvailability(rooms, busy);
        busy.clear();
        assertThat(snapshot.findAvailableRooms(day, new PeriodSlot(12, 13), null)).extracting(RoomInfo::code).containsExactly("H101");
        assertThat(snapshot.findAvailableRooms(day, new PeriodSlot(12, 13), 42L)).extracting(RoomInfo::code).containsExactly("F101", "H101");
        assertThat(snapshot.findAvailableRooms(day, new PeriodSlot(13, 14), null)).hasSize(2);
    }

    @Test void excludingMeetingNeverExcludesSourceOccupancyOrOtherMeetings() {
        var room = new RoomInfo("F101", "F", 0);
        var snapshot = new RoomAvailability(List.of(room), List.of(
            new RoomBusyInterval("F101", day, new PeriodSlot(11, 12), null),
            new RoomBusyInterval("F101", day, new PeriodSlot(11, 12), 42L)));
        assertThat(snapshot.findAvailableRooms(day, new PeriodSlot(11, 12), 42L)).isEmpty();
    }
}
