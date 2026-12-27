package pbl6.ctsv.mghp.application;

import static org.assertj.core.api.Assertions.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.validator.decision.DecisionRules;

class DecisionBoundaryPartitionsTest {
    private DecisionRules.Source source(long student, long semester, String scope, long evaluation, String rate) {
        return new DecisionRules.Source(student, (Long)null, semester, scope, evaluation, evaluation, evaluation,
                new BigDecimal(rate), null, LocalDate.parse("2026-09-01"), LocalDate.parse("2027-01-31"));
    }

    @Test void groupingSeparatesStudentsTermsAndScopesWhenProcessesAreNull() {
        var sources = List.of(source(1, 1, "HP", 11, "0.5"), source(1, 1, "HP", 12, "1"),
                source(2, 1, "HP", 21, "0.7"), source(1, 2, "HP", 31, "0.25"), source(1, 1, "OTHER", 41, "0.5"));
        assertThat(DecisionRules.winnersByStudent(sources)).extracting(DecisionRules.Source::evaluation)
                .containsExactly(12L, 21L, 31L, 41L);
    }

    @ParameterizedTest
    @ValueSource(strings={"-0.000000001", "1.000000001"})
    void ratesOutsideTheInclusiveBoundsIdentifyTheInvalidField(String rate) {
        assertThatThrownBy(() -> DecisionRules.winnersByStudent(List.of(source(1, 1, "HP", 11, rate))))
                .isInstanceOfSatisfying(IntakeProblem.class, error -> {
                    assertThat(error.status).isEqualTo(400);
                    assertThat(error.field).isEqualTo("eligiblePeriods");
                });
    }

    @Test void adjacentWinningPeriodsAreKeptSeparateAndAnOverlappingDayIsRejected() {
        var first = source(1, 1, "HP", 11, "1");
        var second = new DecisionRules.Source(1, (Long)null, 1, "HP", 11, 11, 12, BigDecimal.ONE, null,
                first.to().plusDays(1), first.to().plusDays(10));
        assertThat(DecisionRules.winnersByStudent(List.of(second, first))).containsExactly(first, second);
        var overlap = new DecisionRules.Source(1, (Long)null, 1, "HP", 11, 11, 12, BigDecimal.ONE, null,
                first.to(), first.to().plusDays(10));
        assertThatThrownBy(() -> DecisionRules.winnersByStudent(List.of(first, overlap))).hasMessage("INTERVAL_CONFLICT");
    }
}
