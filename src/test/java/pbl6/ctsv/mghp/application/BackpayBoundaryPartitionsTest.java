package pbl6.ctsv.mghp.application;

import static org.assertj.core.api.Assertions.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.validator.backpay.BackpayRules;

class BackpayBoundaryPartitionsTest {
    private static final LocalDate SOURCE = LocalDate.parse("2026-09-01");

    @ParameterizedTest
    @CsvSource({"-0.0000000001,0,source_unverified", "0,0,zero_tuition", "0.0000000001,0,eligible",
            "8000000,0,eligible", "8000000,0.000000001,positive_rate", "8000000,1,positive_rate"})
    void paidTuitionAndDiscountHaveDistinctZeroBoundaries(String paid, String rate, String expected) {
        assertThat(BackpayRules.reason(SOURCE, SOURCE.minusDays(1), new BigDecimal(paid), new BigDecimal(rate), true, false))
                .isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"-1,eligible", "0,source_period_or_later", "1,source_period_or_later"})
    void eligibleTermMustStrictlyPrecedeTheSourceTerm(long offset, String expected) {
        assertThat(BackpayRules.reason(SOURCE, SOURCE.plusDays(offset), BigDecimal.TEN, BigDecimal.ZERO, true, false))
                .isEqualTo(expected);
    }

    @Test void noSourceIsDifferentFromNoRecordedDiscount() {
        assertThat(BackpayRules.reason(SOURCE, SOURCE.minusDays(1), BigDecimal.TEN, null, true, false)).isEqualTo("eligible");
        assertThat(BackpayRules.reason(SOURCE, SOURCE.minusDays(1), null, BigDecimal.ZERO, true, false)).isEqualTo("source_unverified");
        assertThat(BackpayRules.reason(SOURCE, SOURCE.minusDays(1), BigDecimal.TEN, BigDecimal.ZERO, false, false)).isEqualTo("source_unverified");
    }

    @Test void selectionRejectsNullNonpositiveDuplicateAndForeignIdentifiers() {
        for (var ids : Arrays.<List<Long>>asList(null, List.of(), Arrays.asList(1L, null), List.of(0L), List.of(-1L), List.of(1L,1L), List.of(2L))) {
            assertThatThrownBy(() -> BackpayRules.selection(ids, Set.of(1L))).isInstanceOfSatisfying(IntakeProblem.class,
                    error -> {
                        assertThat(error.status).isEqualTo(400);
                        assertThat(error.field).isEqualTo("semesterIds");
                    });
        }
    }
}
