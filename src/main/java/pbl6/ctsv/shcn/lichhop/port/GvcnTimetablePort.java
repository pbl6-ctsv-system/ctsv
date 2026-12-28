package pbl6.ctsv.shcn.lichhop.port;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import pbl6.ctsv.shcn.lichhop.port.SchedulingDataModels.GvcnBusySlot;

/** Internal caller must authorize school-wide read/schedule and open a transaction first. */
public interface GvcnTimetablePort {
    /** Includes current and other non-cancelled SHCN rounds, regardless of their semester or mode. */
    List<GvcnBusySlot> loadBusySlots(String maHocKy, Set<String> maGiaoViens, LocalDate tuNgay,
            LocalDate denNgay);

    Set<LocalDate> loadHolidayDates(LocalDate tuNgay, LocalDate denNgay);
}
