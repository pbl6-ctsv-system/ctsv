package pbl6.ctsv.shcn.lichhop;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.time.*;
import java.util.*;
import java.util.stream.IntStream;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.shcn.lichhop.adapter.*;
import pbl6.ctsv.shcn.lichhop.config.LichHopSchedulingProperties;
import pbl6.ctsv.shcn.lichhop.port.SchedulingDataFailure;
import pbl6.ctsv.shcn.lichhop.port.SchedulingDataModels.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Boundary doubles: verifies emitted arguments and mapping/rules, NEVER SQL Server execution. */
class LichHopAdaptersTest {
    private final LocalDate saturday = LocalDate.of(2026, 12, 12);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final LichHopSchedulingProperties properties = new LichHopSchedulingProperties();
    private final ObjectMapper json = new ObjectMapper();

    @BeforeEach @SuppressWarnings("unchecked") void transactionAndSource() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenAnswer(call -> {
            String sql = call.getArgument(0);
            if (sql.contains("FROM dbo.he_thong_ngoai")) return List.of(9L);
            return List.of();
        });
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(Object[].class))).thenReturn(true);
    }
    @AfterEach void clearTransaction() { TransactionSynchronizationManager.clear(); }
    private JdbcGvcnTimetableAdapter teachers() { return new JdbcGvcnTimetableAdapter(jdbc, json, properties, "SYNTHETIC"); }
    private JdbcLocalRoomAllocationAdapter rooms() { return new JdbcLocalRoomAllocationAdapter(jdbc, properties, "SYNTHETIC"); }

    @Test void adaptersRejectReadsOutsideCallerTransaction() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
        assertThatThrownBy(() -> teachers().loadHolidayDates(saturday, saturday)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> rooms().loadActiveRooms()).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(jdbc);
    }

    @Test void missingSemesterDataFailsStrictInsteadOfReportingFreeTeachers() {
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(Object[].class))).thenReturn(false);
        assertThatThrownBy(() -> teachers().loadBusySlots("2610", Set.of("GV1"), saturday, saturday))
            .isInstanceOf(SchedulingDataFailure.class).extracting("code").isEqualTo("SHCN_THIEU_DU_LIEU_LOP_HOC_PHAN");
        verify(jdbc, never()).query(contains("dbo.lich_su_dung_phong"), any(RowMapper.class), any(Object[].class));
    }

    @Test void availabilityAndReadinessUseTheSameSyncedSemesterAndStaff() {
        var until = saturday.plusDays(2);
        teachers().loadBusySlots("2520", Set.of("GV1"), saturday, until);
        var readiness = ArgumentCaptor.forClass(String.class);
        var teaching = ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForObject(readiness.capture(), eq(Boolean.class), eq(9L), eq("2520"));
        verify(jdbc).query(teaching.capture(), any(RowMapper.class), eq(9L), eq("2520"),
                eq(saturday), eq(until), eq("[\"GV1\"]"));
        for (String sql : List.of(readiness.getValue(), teaching.getValue())) {
            assertThat(sql).doesNotContain("shcn.shcn_lop_hoc_phan")
                .contains("dbo.lop_hoc_phan", "dbo.hoc_ky", "dbo.can_bo", "hk.id=lhp.hoc_ky_id", "cb.id=lhp.can_bo_id",
                    "lhp.he_thong_nguon_id=?", "hk.ma=?", "hk.he_thong_nguon_id=lhp.he_thong_nguon_id",
                    "cb.he_thong_nguon_id=lhp.he_thong_nguon_id", "lhp.dang_hien_dien_nguon=1",
                    "hk.dang_hien_dien_nguon=1", "cb.dang_hien_dien_nguon=1", "cb.ma_cb");
        }
        assertThat(teaching.getValue()).contains("ls.he_thong_nguon_id=", "ls.dang_hien_dien_nguon=1",
            "ls.ma_lop_hoc_phan_nguon COLLATE Latin1_General_100_BIN2", "ls.ngay_su_dung_nguon BETWEEN ? AND ?",
            "ISNULL(ls.co_ngay_le_nguon,0)<>1");
        verify(jdbc).query(contains("FROM shcn.shcn_lich_hop_lop"), any(RowMapper.class),
            eq(saturday), eq(until), eq("[\"GV1\"]"));
    }

    @Test void nonStrictMissingDataWarnsAndStillReadsExistingShcnMeetings() {
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(Object[].class))).thenReturn(false);
        properties.setRequireLopHocPhanData(false);
        assertThat(teachers().loadBusySlots("2610", Set.of("GV1"), saturday, saturday)).isEmpty();
        verify(jdbc).query(contains("FROM shcn.shcn_lich_hop_lop"), any(RowMapper.class), any(Object[].class));
    }

    @Test @SuppressWarnings("unchecked") void noOrAmbiguousSourceFailsClosed() {
        when(jdbc.query(contains("FROM dbo.he_thong_ngoai"), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());
        assertThatThrownBy(() -> rooms().loadActiveRooms()).isInstanceOf(SchedulingDataFailure.class);
        when(jdbc.query(contains("FROM dbo.he_thong_ngoai"), any(RowMapper.class), any(Object[].class))).thenReturn(List.of(9L, 10L));
        assertThatThrownBy(() -> teachers().loadHolidayDates(saturday, saturday)).isInstanceOf(SchedulingDataFailure.class);
    }

    @Test void malformedInputsDoNotReachSql() {
        assertThatThrownBy(() -> teachers().loadBusySlots("2610", Set.of("x".repeat(33)), saturday, saturday)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> teachers().loadHolidayDates(saturday, saturday.minusDays(1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> rooms().loadRoomBusyAndLockSlots(null, saturday)).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(jdbc);
    }

    @Test void thousandsOfTeacherCodesUseOneJsonParameterAndConstantQueryCount() throws Exception {
        var teachers = new LinkedHashSet<String>();
        IntStream.range(0, 2500).forEach(i -> teachers.add("GV" + i));
        teachers().loadBusySlots("2610", teachers, saturday, saturday.plusDays(10));
        var payload = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).query(contains("dbo.lich_su_dung_phong"), any(RowMapper.class), payload.capture());
        assertThat(payload.getValue()).hasSize(5);
        assertThat(json.readTree((String) payload.getValue()[4])).hasSize(2500);
        verify(jdbc, times(3)).query(anyString(), any(RowMapper.class), any(Object[].class));
    }

    @Test @SuppressWarnings("unchecked") void dirtySourcePeriodsAreSkippedWithoutBreakingOtherRows() throws Exception {
        when(jdbc.query(contains("dbo.lich_su_dung_phong"), any(RowMapper.class), any(Object[].class))).thenAnswer(call -> {
            RowMapper<GvcnBusySlot> mapper = call.getArgument(1);
            var row = mock(ResultSet.class);
            when(row.getString("teacher_code")).thenReturn("GV1");
            when(row.getObject("slot_date", LocalDate.class)).thenReturn(saturday);
            when(row.getObject("first_period", Integer.class)).thenReturn(null, 12, 11);
            when(row.getObject("last_period", Integer.class)).thenReturn(12, 11, 12);
            return Arrays.asList(mapper.mapRow(row, 0), mapper.mapRow(row, 1), mapper.mapRow(row, 2));
        });
        assertThat(teachers().loadBusySlots("2610", Set.of("GV1"), saturday, saturday))
            .containsExactly(new GvcnBusySlot("GV1", saturday, new PeriodSlot(11, 12), null));
    }

    @Test void lockRangesIntersectBothHeadersDetailsAndRequestedDates() {
        var locks = RoomLockRules.expand("F101", saturday.minusDays(3), saturday.plusDays(3),
            saturday.minusDays(1), saturday.plusDays(1), saturday, saturday.plusDays(2),
            false, false, true, false, false, properties);
        assertThat(locks).containsExactly(
            new RoomBusyInterval("F101", saturday, new PeriodSlot(1, 5), null),
            new RoomBusyInterval("F101", saturday.plusDays(1), new PeriodSlot(1, 5), null));
    }

    @Test void weekendHeaderFlagOverridesSessionAndEmptyFlagsLockWholeDay() {
        assertThat(RoomLockRules.expand("F101", saturday, saturday, saturday, saturday, saturday, saturday,
            true, false, true, false, false, properties)).containsExactly(
                new RoomBusyInterval("F101", saturday, new PeriodSlot(1, 14), null));
        assertThat(RoomLockRules.expand("H101", saturday, saturday, saturday, saturday, saturday, saturday,
            false, false, false, false, false, properties)).containsExactly(
                new RoomBusyInterval("H101", saturday, new PeriodSlot(1, 14), null));
    }

    @Test void afternoonAndEveningFlagsProduceSeparateIntervals() {
        assertThat(RoomLockRules.expand("E101", saturday, saturday, saturday, saturday, saturday, saturday,
            false, false, false, true, true, properties)).extracting(RoomBusyInterval::periods)
                .containsExactly(new PeriodSlot(6, 10), new PeriodSlot(11, 14));
    }

    @Test void disjointLocksProduceNoOccupancy() {
        assertThat(RoomLockRules.expand("F101", saturday, saturday, saturday.plusDays(1), saturday.plusDays(2),
            saturday, saturday.plusDays(10), false, false, true, false, false, properties)).isEmpty();
    }

    @Test void localHandlesAreUniqueAndDoNotWriteAnyTable() {
        var first = rooms().reserveRoom(7, 42, "F101", saturday, new PeriodSlot(11, 12));
        var second = rooms().reserveRoom(7, 42, "F101", saturday, new PeriodSlot(11, 12));
        assertThat(first.reference()).startsWith("LOCAL-SHCN-7-42-").isNotEqualTo(second.reference());
        assertThat(first.roomCode()).isEqualTo("F101");
        rooms().releaseReservation(first);
        verifyNoInteractions(jdbc);
    }

    @Test void localHandleRejectsCrossSessionAndOversizedRoomCodes() {
        assertThatThrownBy(() -> rooms().reserveRoom(7, 42, "F101", saturday, new PeriodSlot(5, 6))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> rooms().reserveRoom(7, 42, "F".repeat(33), saturday, new PeriodSlot(11, 12))).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(jdbc);
    }
}
