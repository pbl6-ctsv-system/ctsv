package pbl6.ctsv.drl.service.adjustment;

import java.util.List;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Detail;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Rating;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.service.scoring.DrlScoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DrlAdjustmentRulesTest {
    private final DrlScoring scoring = new DrlScoring(new Detail("1", "RL", 1, null, null, "Test", "100.0", null,
            List.of(), List.of(new Rating("0.0", "Thấp"), new Rating("80.0", "Cao"))));

    @Test
    void usesThePinnedScaleAndPreservesARealZero() {
        var result = DrlAdjustmentRules.result(scoring, "85.0", "0");
        assertThat(result.finalScore()).isEqualTo("0.0");
        assertThat(result.finalRating().label()).isEqualTo("Thấp");
        assertThat(result.classRating().label()).isEqualTo("Cao");
        assertThat(DrlAdjustmentRules.result(scoring, "60.0", "79.96").finalRating().label()).isEqualTo("Cao");
    }

    @Test
    void rejectsOverflowBeforeRounding() {
        assertThatThrownBy(() -> DrlAdjustmentRules.result(scoring, "60.0", "100.04"))
                .isInstanceOfSatisfying(DrlProblem.class, problem -> {
                    assertThat(problem.status().value()).isEqualTo(400);
                    assertThat(problem.errorCode()).isEqualTo("DRL_ADJUSTMENT_TOTAL_INVALID");
                });
    }

    @Test
    void correctionRequiresHistoryAndUnchangedTotal() {
        assertThatThrownBy(() -> DrlAdjustmentRules.check(true, "60.0", "60.0", null, null, "Sửa", 7))
                .isInstanceOf(DrlProblem.class);
        assertThatThrownBy(() -> DrlAdjustmentRules.check(true, "60.0", "65.0", "Cũ", 8L, "Sửa", 7))
                .isInstanceOf(DrlProblem.class);
        DrlAdjustmentRules.check(true, "60.0", "60.0", "Cũ", 8L, "Sửa", 8);
        DrlAdjustmentRules.check(true, "60.0", "60.0", "Cũ", 8L, "Cũ", 7);
    }

    @Test
    void noChangeIsNotASecondReceipt() {
        assertThatThrownBy(() -> DrlAdjustmentRules.check(false, "60.0", "60.0", "Cũ", 8L, "Cũ", 8))
                .isInstanceOfSatisfying(DrlProblem.class, problem -> assertThat(problem.status().value()).isEqualTo(422));
    }
}
