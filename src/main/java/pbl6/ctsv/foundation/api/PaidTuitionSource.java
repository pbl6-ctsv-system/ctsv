package pbl6.ctsv.foundation.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Shared read-only paid-tuition facts, CTSV IDs, caller's local transaction. No HB/SIS calls. */
public interface PaidTuitionSource {
 int MAX_STUDENT_IDS=256;
 record Fact(long id,long studentId,long semesterId,String semesterCode,String semesterName,String academicYear,
             LocalDate startsOn,LocalDate endsOn,String milestoneState,BigDecimal paid,String sourceHash,
             String normalizationState,String normalizationError,boolean present){}
 List<Fact> read(List<Long> studentIds);
}
