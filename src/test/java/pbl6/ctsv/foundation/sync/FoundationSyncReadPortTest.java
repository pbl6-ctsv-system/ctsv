package pbl6.ctsv.foundation.sync;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource.CandidateFilter;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

class FoundationSyncReadPortTest {
    @Test
    void rejectsInvalidAndEmptySetsBeforeOpeningAnyConnection() {
        var port = new JdbcFoundationSyncReadPort(new JdbcTemplate(), "test", new SyncReadinessInspector());
        assertThatIllegalArgumentException().isThrownBy(() -> port.acquireVerifiedSnapshotGate(null));
        assertThatIllegalArgumentException().isThrownBy(() -> port.acquireVerifiedSnapshotGate(Set.of()));
        assertThatIllegalArgumentException().isThrownBy(() -> port.acquireVerifiedSnapshotGate(Set.of("Students")));
        assertThatIllegalArgumentException().isThrownBy(() -> port.acquireVerifiedSnapshotGate(Collections.singleton(null)));
        assertThatIllegalStateException().isThrownBy(() -> port.acquireVerifiedSnapshotGate(Set.of("units")));
    }

    @Test
    void rejectsUnsupportedTypesAndNonPositiveIds() {
        assertThatIllegalArgumentException().isThrownBy(() ->
                new CandidateFilter(1, null, "HEDT", null, null, null, Set.of(), Set.of()));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new CandidateFilter(0, null, null, null, null, null, Set.of(), Set.of()));
    }

    @Test
    void validatesEveryCandidateIdSetBeforeCopying() {
        for (var bad : List.of(Set.of(-1L), Set.of(0L), Collections.<Long>singleton(null))) {
            assertThatIllegalArgumentException().isThrownBy(() ->
                    new CandidateFilter(1, null, null, null, bad, null, Set.of(), Set.of()));
            assertThatIllegalArgumentException().isThrownBy(() ->
                    new CandidateFilter(1, null, null, null, null, bad, Set.of(), Set.of()));
            assertThatIllegalArgumentException().isThrownBy(() ->
                    new CandidateFilter(1, null, null, null, null, null, bad, Set.of()));
            assertThatIllegalArgumentException().isThrownBy(() ->
                    new CandidateFilter(1, null, null, null, null, null, Set.of(), bad));
        }
        assertThatIllegalArgumentException().isThrownBy(() ->
                new CandidateFilter(1, null, null, null, null, null, null, Set.of()));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new CandidateFilter(1, null, null, null, null, null, Set.of(), null));
    }

    @Test
    void largeStudentIdSelectionsAreNotBoundByTheSqlParameterLimit() {
        var ids = LongStream.rangeClosed(1, 5000).boxed().toList();
        assertThatCode(() -> StudentReferenceSource.validateStudentIds(ids)).doesNotThrowAnyException();
        assertThatIllegalArgumentException().isThrownBy(() -> StudentReferenceSource.validateStudentIds(List.of(0L)));
    }
}
