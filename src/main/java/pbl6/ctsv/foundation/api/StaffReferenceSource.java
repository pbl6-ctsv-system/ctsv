package pbl6.ctsv.foundation.api;

import java.util.List;
import java.util.Map;
import java.util.Set;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;

/** Source positions are facts, never authorization decisions. */
public interface StaffReferenceSource {
    enum FacultyPosition { TRUONG_KHOA, PHO_TRUONG_KHOA, NONE }

    /** Unit group comes from the current employing unit. Historical reads carry no eligibility facts. */
    record Staff(long id, String code, String fullName, Long userId, Long employingUnitId,
                 FacultyPosition position, boolean present, String unitGroupCode) {
        public Staff(long id, String code, String fullName, Long userId, Long employingUnitId,
                     FacultyPosition position, boolean present) {
            this(id, code, fullName, userId, employingUnitId, position, present, null);
        }
    }

    /** Display by attached PK, including retired and source-absent staff. */
    Map<Long, Staff> staffIdentities(Set<Long> staffIds);

    List<Staff> findServingStaff(VerifiedSourceContext context, Set<Long> unitIds, Set<FacultyPosition> positions);

    /** Matches the current employing unit's group, independently of the staff member's original department. */
    List<Staff> findServingStaffByUnitGroup(VerifiedSourceContext context, String groupCode);

    List<Staff> findStaffByClassManagingUnit(VerifiedSourceContext context, long classId, String query);

    /** Distinct serving homeroom teachers assigned for this semester, regardless of employing unit. */
    Map<Long, List<Staff>> findAssignedHomeroomTeachers(
            VerifiedSourceContext context, long semesterId, Set<Long> classIds);
}
