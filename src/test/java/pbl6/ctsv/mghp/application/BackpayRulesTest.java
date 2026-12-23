package pbl6.ctsv.mghp.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.validator.backpay.BackpayRules;
import static org.assertj.core.api.Assertions.*;


class BackpayRulesTest {
 final LocalDate source=LocalDate.of(2026,9,1),prior=LocalDate.of(2026,2,1);
 String reason(BigDecimal paid,BigDecimal rate,boolean valid,boolean claimed){return BackpayRules.reason(source,prior,paid,rate,valid,claimed);}
 @Test void paidPositiveAndMissingRateSuggestsZeroPercent(){assertThat(reason(new BigDecimal("0.0000000001"),null,true,false)).isEqualTo("eligible");}
 @Test void zeroAndMissingTuitionAreDifferent(){assertThat(reason(BigDecimal.ZERO,BigDecimal.ZERO,true,false)).isEqualTo("zero_tuition");assertThat(reason(null,BigDecimal.ZERO,true,false)).isEqualTo("source_unverified");}
 @Test void positiveDiscountNeverSuggested(){assertThat(reason(new BigDecimal("8000000"),new BigDecimal("0.5"),true,false)).isEqualTo("positive_rate");}
 @Test void invalidSourceIsNotInterpretedAsNoDiscount(){assertThat(reason(new BigDecimal("10"),BigDecimal.ZERO,false,false)).isEqualTo("source_unverified");}
 @Test void sameAndFutureSemesterExcluded(){for(var date:List.of(source,source.plusDays(1)))assertThat(BackpayRules.reason(source,date,BigDecimal.TEN,BigDecimal.ZERO,true,false)).isEqualTo("source_period_or_later");}
 @Test void missingSemesterDateNeedsReview(){assertThat(BackpayRules.reason(source,null,BigDecimal.TEN,BigDecimal.ZERO,true,false)).isEqualTo("source_unverified");}
 @Test void alreadyClaimedSemesterNotDuplicated(){assertThat(reason(BigDecimal.TEN,BigDecimal.ZERO,true,true)).isEqualTo("already_confirmed");}
 @Test void selectionCannotBeEmptyDuplicateOrOutsideEligible(){for(var ids:List.<List<Long>>of(List.of(),List.of(1L,1L),List.of(2L)))assertThatThrownBy(()->BackpayRules.selection(ids,Set.of(1L))).isInstanceOf(IntakeProblem.class);assertThat(BackpayRules.selection(List.of(3L,1L),Set.of(1L,3L))).containsExactly(1L,3L);}
}
