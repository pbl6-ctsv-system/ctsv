package pbl6.ctsv.mghp.application;

import static org.assertj.core.api.Assertions.assertThat;
import java.time.Instant;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import pbl6.ctsv.mghp.validator.intake.SupplementRules;
import pbl6.ctsv.mghp.validator.evidence.EvidenceLifecycleRules;

class SupplementBoundaryPartitionsTest {
    private static final Instant OPEN = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant DEADLINE = OPEN.plusSeconds(3600);

    @ParameterizedTest
    @CsvSource({"-1,false", "0,true", "1,true", "3599,true", "3600,true", "3601,false"})
    void onlineSupplementUsesBothInclusiveEnds(long seconds, boolean expected) {
        assertThat(SupplementRules.acceptsResponse("open", "closed", OPEN, DEADLINE, OPEN.plusSeconds(seconds)))
                .isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"open,-1,false,false,true", "open,0,false,false,true", "open,1,false,false,false",
            "expired,1,true,false,true", "open,1,true,true,false", "responded,1,true,false,false", "completed,1,true,false,false"})
    void exceptionalExtensionRequiresTheRightTimeStateAndUnsealedSource(String state, long offset,
            boolean exceptional, boolean sealed, boolean expected) {
        assertThat(EvidenceLifecycleRules.canExtend(state, DEADLINE, DEADLINE.plusSeconds(offset), exceptional, sealed))
                .isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"open,-1,true", "open,0,true", "open,1,false", "responded,-1,false", "expired,0,false", "completed,0,false"})
    void evidenceResponseCannotBeRepeatedOrSentAfterTheDeadline(String state, long offset, boolean expected) {
        assertThat(EvidenceLifecycleRules.canRespond(state, DEADLINE, DEADLINE.plusNanos(offset))).isEqualTo(expected);
    }
}
