package pbl6.ctsv.foundation.repository;

import java.util.Collection;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.StudentReferenceSource.SemesterStatus;
import pbl6.ctsv.foundation.sync.JdbcFoundationSyncReadPort;

final class ReferenceQueries {
    private ReferenceQueries() {}

    static String ids(Collection<Long> ids) {
        if (ids == null || ids.stream().anyMatch(id -> id == null || id <= 0)) {
            throw new IllegalArgumentException("Expected positive CTSV IDs");
        }
        return ids.stream().distinct().map(String::valueOf).collect(Collectors.joining(",", "[", "]"));
    }

    static void requirePositive(long id) {
        if (id <= 0) {
            throw new IllegalArgumentException("Expected a positive CTSV ID");
        }
    }

    static void requireTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Foundation lookups require a local transaction");
        }
    }

    static SemesterStatus semesterStatus(NamedParameterJdbcTemplate jdbc, VerifiedSourceContext context, long id) {
        requirePositive(id);
        long source = JdbcFoundationSyncReadPort.requireSource(context, "plans");
        var present = jdbc.query("""
                SELECT dang_hien_dien_nguon FROM dbo.hoc_ky
                WHERE id = :id AND he_thong_nguon_id = :source
                """, Map.of("id", id, "source", source), (row, index) -> row.getBoolean(1));
        if (present.isEmpty()) {
            return SemesterStatus.NOT_FOUND;
        }
        return present.getFirst() ? SemesterStatus.PRESENT : SemesterStatus.ABSENT_FROM_SOURCE;
    }

    static void requireSemester(NamedParameterJdbcTemplate jdbc, VerifiedSourceContext context, long id) {
        if (semesterStatus(jdbc, context, id) != SemesterStatus.PRESENT) {
            throw new IllegalArgumentException("Expected a current semester from the verified source");
        }
    }
}
