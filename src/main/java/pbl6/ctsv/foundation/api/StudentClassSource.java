package pbl6.ctsv.foundation.api;

import java.util.List;
import java.util.Map;

/** Current class labels through sinh_vien.lop_hien_tai_id. Caller authorizes students and owns the read transaction. */
public interface StudentClassSource {
    record Profile(long studentId,String mssv,String fullName,String className,String facultyName,boolean present) {}
    /** Minimal current profile for an authorized student's submission snapshot; no contact data. */
    default Profile profile(long studentId){throw new FoundationAccess.Failure(503,"STUDENT_PROFILE_UNAVAILABLE","studentId");}
    /** At most 200 student IDs; absent class labels are omitted. No inferred membership or source writes. */
    Map<Long,String> labels(List<Long> studentIds);
}
