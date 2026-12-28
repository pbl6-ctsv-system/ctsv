package pbl6.ctsv.foundation.api;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** Read-only view of Foundation semesters in the caller's transaction. */
public interface AcademicSemesterSource {
    record Semester(long id, String code, String name, String sourceAcademicYear, LocalDate startDate,
                    LocalDate endDate, String milestoneVerificationStatus, boolean present, byte[] version) {
        public Semester {
            version = version == null ? null : version.clone();
        }

        @Override
        public byte[] version() {
            return version == null ? null : version.clone();
        }
    }

    record Page(List<Semester> items, int page, int size, long totalElements) {
        public Page {
            items = List.copyOf(items);
        }
    }

    Page findPage(String q, int page, int size);

    /**
     * All dated candidates on/before cutoff, ordered by start date descending, code/id ascending.
     * Consumers traversing multiple pages need a single SERIALIZABLE transaction to keep offsets stable.
     */
    Page findStartedPage(LocalDate cutoff, int page, int size);

    /** Locks the source through the end of the caller's transaction. */
    Optional<Semester> findById(long id);

    /** Same lock and projection as findById. Missing IDs are absent from the result. */
    default java.util.Map<Long,Semester> findByIds(List<Long> ids) {
        if(ids.size()>1000)throw new IllegalArgumentException("Semester batch too large");
        var result=new java.util.HashMap<Long,Semester>();
        for(long id:new java.util.LinkedHashSet<>(ids))findById(id).ifPresent(s->result.put(id,s));
        return result;
    }

    /** Resolve labels for up to 1000 semester IDs in the caller's transaction. */
    java.util.Map<Long,String> codesById(List<Long> ids);
}
