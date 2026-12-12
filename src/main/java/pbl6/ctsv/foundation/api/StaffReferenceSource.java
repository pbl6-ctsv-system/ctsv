package pbl6.ctsv.foundation.api;

import java.util.List;
import java.util.Map;
import java.util.Set;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;

/** Source positions are facts, never authorization decisions. */
public interface StaffReferenceSource {
    enum FacultyPosition { TRUONG_KHOA, PHO_TRUONG_KHOA, NONE }

    record Staff(long id, String code, String fullName, Long userId, Long employingUnitId,
                 FacultyPosition position, boolean present) {}

    /** Display by attached PK, including retired and source-absent staff. */
    Map<Long, Staff> staffIdentities(Set<Long> staffIds);

    List<Staff> findServingStaff(VerifiedSourceContext context, Set<Long> unitIds, Set<FacultyPosition> positions);

    List<Staff> findStaffByClassManagingUnit(VerifiedSourceContext context, long classId, String query);

    /** Distinct current homeroom assignments grouped by class. No inference of teaching eligibility. */
    Map<Long, List<Staff>> findAssignedHomeroomTeachers(
            VerifiedSourceContext context, long semesterId, Set<Long> classIds);
}
