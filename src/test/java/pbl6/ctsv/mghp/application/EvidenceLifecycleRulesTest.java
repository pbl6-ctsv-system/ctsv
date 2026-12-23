package pbl6.ctsv.mghp.application;

import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.validator.evidence.EvidenceLifecycleRules;
import static org.junit.jupiter.api.Assertions.*;


class EvidenceLifecycleRulesTest {
    final Instant deadline=Instant.parse("2026-12-10T10:00:00Z");
    @Test void oneResponseAndInclusiveCommonDeadline() {
        assertTrue(EvidenceLifecycleRules.canRespond("open",deadline,deadline));
        assertFalse(EvidenceLifecycleRules.canRespond("open",deadline,deadline.plusNanos(1)));
        assertFalse(EvidenceLifecycleRules.canRespond("responded",deadline,deadline.minusSeconds(1)));
    }
    @Test void exceptionalExtensionMustMatchRealTimeAndUnsealedContext() {
        assertTrue(EvidenceLifecycleRules.canExtend("open",deadline,deadline.minusSeconds(1),false,false));
        assertFalse(EvidenceLifecycleRules.canExtend("open",deadline,deadline.plusSeconds(1),false,false));
        assertTrue(EvidenceLifecycleRules.canExtend("expired",deadline,deadline.plusSeconds(1),true,false));
        assertFalse(EvidenceLifecycleRules.canExtend("responded",deadline,deadline.plusSeconds(1),true,false));
        assertFalse(EvidenceLifecycleRules.canExtend("open",deadline,deadline.plusSeconds(1),true,true));
    }
    @Test void noResponseCanEndOnlyAfterDeadlineWithoutFakingAResponse() {
        assertEquals("no_response",EvidenceLifecycleRules.outcome("open",deadline,deadline.plusSeconds(1),List.of()));
        assertThrows(IntakeProblem.class,()->EvidenceLifecycleRules.outcome("open",deadline,deadline,List.of()));
        assertEquals("partly_unsatisfied",EvidenceLifecycleRules.outcome("responded",deadline,deadline,List.of("satisfied","unsatisfied")));
        assertEquals("all_satisfied",EvidenceLifecycleRules.outcome("responded",deadline,deadline,List.of("satisfied")));
        assertThrows(IntakeProblem.class,()->EvidenceLifecycleRules.outcome("responded",deadline,deadline,List.of("needs_verification")));
    }
    @Test void actualExpiryUnknownAndNoExpiryAreDifferent() {
        var now=LocalDate.of(2026,11,30);
        assertTrue(EvidenceLifecycleRules.expiring("dated",now.plusDays(30),now));
        assertFalse(EvidenceLifecycleRules.expiring("unknown",null,now));
        assertFalse(EvidenceLifecycleRules.expiring("none",null,now));
        assertFalse(EvidenceLifecycleRules.expiring("dated",now.plusDays(31),now));
        assertThrows(IntakeProblem.class,()->EvidenceLifecycleRules.dates("none",now.plusDays(1),now,now.plusDays(30)));
    }
    @Test void proofCoverageDoesNotMeanPastVerificationCoversNextTerm() {
        var a=LocalDate.of(2026,9,1);var b=LocalDate.of(2027,1,31);
        assertTrue(EvidenceLifecycleRules.covers(a,b,a,b));
        assertFalse(EvidenceLifecycleRules.covers(a,b,b,b.plusDays(30)));
        assertFalse(EvidenceLifecycleRules.covers(null,null,a,b));
    }
    @Test void finalVerificationPinsEachKindToSameDocument() {
        var checks=List.of(new EvidenceLifecycleRules.Check(1,10,"form","pass"),
            new EvidenceLifecycleRules.Check(2,10,"content","pass"),new EvidenceLifecycleRules.Check(3,10,"validity","pass"),
            new EvidenceLifecycleRules.Check(4,10,"subject","pass"));
        assertTrue(EvidenceLifecycleRules.checksReady(10,false,checks));
        assertFalse(EvidenceLifecycleRules.checksReady(10,true,checks));
        assertFalse(EvidenceLifecycleRules.checksReady(11,false,checks));
    }
}
