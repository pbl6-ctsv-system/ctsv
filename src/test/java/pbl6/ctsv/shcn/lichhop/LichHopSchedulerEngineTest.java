package pbl6.ctsv.shcn.lichhop;

import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.shcn.lichhop.config.LichHopSchedulingProperties;
import pbl6.ctsv.shcn.lichhop.engine.LichHopSchedulerEngine;
import pbl6.ctsv.shcn.lichhop.engine.LichHopSchedulerEngine.*;
import pbl6.ctsv.shcn.lichhop.port.SchedulingDataModels.*;
import static org.assertj.core.api.Assertions.*;

class LichHopSchedulerEngineTest {
    final LocalDate monday = LocalDate.of(2026,12,14);
    final PeriodSlot priority = new PeriodSlot(11,12);
    final LichHopSchedulerEngine engine = new LichHopSchedulerEngine(new LichHopSchedulingProperties());
    final List<RoomInfo> rooms = List.of(new RoomInfo("F101","F",0),new RoomInfo("H101","H",1));
    Meeting meeting(long id,String teacher,String mode,LocalDate from,LocalDate until) { return new Meeting(id,"L"+id,teacher,mode,from,until); }
    List<Allocation> run(List<Meeting> meetings,List<GvcnBusySlot> teachers,List<RoomBusyInterval> busy,Set<LocalDate> holidays) {
        return engine.schedule(priority,meetings,Map.of(),teachers,rooms,busy,holidays);
    }
    @Test void usesPriorityOnNextDateBeforeAnyFallback() {
        var out=run(List.of(meeting(1,"GV1","OFFLINE",monday,monday.plusDays(1))),
            List.of(new GvcnBusySlot("GV1",monday,priority,null)),List.of(),Set.of()).getFirst();
        assertThat(out.date()).isEqualTo(monday.plusDays(1));assertThat(out.periods()).isEqualTo(priority);
    }
    @Test void triesAllDatesInFBeforeHToday() {
        var out=run(List.of(meeting(1,"GV1","OFFLINE",monday,monday.plusDays(1))),List.of(),
            List.of(new RoomBusyInterval("F101",monday,priority,null)),Set.of()).getFirst();
        assertThat(out.roomCode()).isEqualTo("F101");assertThat(out.date()).isEqualTo(monday.plusDays(1));
    }
    @Test void oneTeacherWithThreeClassesNeverOverlaps() {
        var out=run(List.of(meeting(3,"GV","OFFLINE",monday,monday.plusDays(2)),meeting(1,"GV","OFFLINE",monday,monday.plusDays(2)),meeting(2,"GV","ONLINE",monday,monday.plusDays(2))),List.of(),List.of(),Set.of());
        assertThat(out).extracting(Allocation::date).doesNotHaveDuplicates();assertThat(out).allMatch(a->a.error()==null);
    }
    @Test void fallbackPrefersEveningThenAfternoonAndNeverCrossesSessions() {
        var out=run(List.of(meeting(1,"GV","ONLINE",monday,monday)),List.of(new GvcnBusySlot("GV",monday,priority,null)),List.of(),Set.of()).getFirst();
        assertThat(out.periods()).isEqualTo(new PeriodSlot(13,14));
        out=run(List.of(meeting(1,"GV","ONLINE",monday,monday)),List.of(new GvcnBusySlot("GV",monday,new PeriodSlot(11,14),null)),List.of(),Set.of()).getFirst();
        assertThat(out.periods()).isEqualTo(new PeriodSlot(6,7));
    }
    @Test void onlineSucceedsWithNoPhysicalRooms() {
        var out=engine.schedule(priority,List.of(meeting(1,"GV","ONLINE",monday,monday)),Map.of(),List.of(),List.of(),List.of(),Set.of()).getFirst();
        assertThat(out.error()).isNull();assertThat(out.roomCode()).isNull();assertThat(out.periods()).isEqualTo(priority);
    }
    @Test void excludesSundayAndHolidayButAllowsSaturday() {
        var saturday=monday.minusDays(2);
        var out=run(List.of(meeting(1,"GV","ONLINE",saturday,monday)),List.of(),List.of(),Set.of(saturday)).getFirst();
        assertThat(out.date()).isEqualTo(monday);
        assertThat(run(List.of(meeting(1,"GV","ONLINE",saturday,saturday)),List.of(),List.of(),Set.of()).getFirst().date()).isEqualTo(saturday);
    }
    @Test void distinguishesTeacherBusyFromNoRooms() {
        var input=List.of(meeting(1,"GV","OFFLINE",monday,monday));
        var busy=run(input,List.of(new GvcnBusySlot("GV",monday,new PeriodSlot(1,14),42L)),List.of(),Set.of()).getFirst();
        assertThat(busy.error()).contains("GVCN");
        var noRoom=engine.schedule(priority,input,Map.of(),List.of(),List.of(),List.of(),Set.of()).getFirst();
        assertThat(noRoom.error()).contains("phòng");assertThat(noRoom.date()).isNull();
    }
    @Test void constrainedClassesAndTeacherLoadDetermineStableOrder() {
        var input=List.of(meeting(2,"B","ONLINE",monday,monday),meeting(1,"A","ONLINE",monday,monday.plusDays(1)),meeting(3,"C","OFFLINE",monday,monday));
        var out=engine.schedule(priority,input,Map.of("B",4L,"C",1L),List.of(),rooms,List.of(),Set.of());
        assertThat(out).extracting(Allocation::meetingId).containsExactly(2L,3L,1L);
    }
    @Test void roundOneForAllClassesPrecedesFallbackForAnyClass() {
        // L1 has no room in priority. Its fallback must not consume L2's only preferred room.
        var input=List.of(meeting(1,"A","OFFLINE",monday,monday),meeting(2,"B","OFFLINE",monday,monday));
        var teacherBusy=List.of(new GvcnBusySlot("A",monday,new PeriodSlot(11,11),null));
        var out=run(input,teacherBusy,List.of(),Set.of());
        assertThat(out.stream().filter(a->a.meetingId()==2).findFirst().orElseThrow().periods()).isEqualTo(priority);
    }
    @Test void existingBookingsAndExpandedRetryAreRespected() {
        var old=new GvcnBusySlot("GV",monday,new PeriodSlot(1,14),99L);
        var out=run(List.of(meeting(1,"GV","ONLINE",monday,monday.plusDays(1))),List.of(old),List.of(),Set.of()).getFirst();
        assertThat(out.date()).isEqualTo(monday.plusDays(1));
    }
    @Test void roomBusyIntervalsIncludeEndpointsAndReserveImmediatelyInMemory() {
        var out=engine.schedule(priority,List.of(meeting(1,"A","OFFLINE",monday,monday),meeting(2,"B","OFFLINE",monday,monday)),Map.of(),List.of(),
            List.of(new RoomInfo("F101","F",0)),List.of(),Set.of());
        assertThat(out.getFirst().periods()).isEqualTo(priority);assertThat(out.get(1).periods()).isEqualTo(new PeriodSlot(13,14));
    }
    @Test void invalidCrossSessionPriorityFailsBeforeScheduling() {
        assertThatThrownBy(()->engine.schedule(new PeriodSlot(5,6),List.of(),Map.of(),List.of(),rooms,List.of(),Set.of())).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void fallbackSessionPreferenceCanBeConfiguredWithoutChangingTheEngine() {
        var properties=new LichHopSchedulingProperties();
        new org.springframework.boot.context.properties.bind.Binder(new org.springframework.boot.context.properties.source.MapConfigurationPropertySource(
            Map.of("ctsv.shcn.scheduling.fallback-session-order","MORNING,AFTERNOON,EVENING")))
            .bind("ctsv.shcn.scheduling",org.springframework.boot.context.properties.bind.Bindable.ofInstance(properties));
        var out=new LichHopSchedulerEngine(properties).schedule(priority,List.of(meeting(1,"GV","ONLINE",monday,monday)),Map.of(),
            List.of(new GvcnBusySlot("GV",monday,priority,null)),List.of(),List.of(),Set.of()).getFirst();
        assertThat(out.periods()).isEqualTo(new PeriodSlot(1,2));
    }
}
