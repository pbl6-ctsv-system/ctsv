package pbl6.ctsv.foundation.api;

import java.util.List;
import java.util.Map;

/** Current class labels through sinh_vien.lop_hien_tai_id. Caller authorizes students and owns the read transaction. */
public interface StudentClassSource {
    /** At most 200 student IDs; absent class labels are omitted. No inferred membership or source writes. */
    Map<Long,String> labels(List<Long> studentIds);
}
