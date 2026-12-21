package pbl6.ctsv.drl.service.scoring;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Rating;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DrlScoringResultsTest {
    @ParameterizedTest
    @CsvSource(value = {"0.0|0.0|Kém", "34.9|0.0|Kém", "35.0|35.0|Yếu", "49.9|35.0|Yếu",
            "50.0|50.0|Trung bình", "64.9|50.0|Trung bình", "65.0|65.0|Khá", "79.9|65.0|Khá",
            "80.0|80.0|Tốt", "89.9|80.0|Tốt", "90.0|90.0|Xuất sắc", "100.0|90.0|Xuất sắc"}, delimiter = '|')
    void selectsTheLargestPinnedThresholdNotExceedingTheScore(String total, String threshold, String label) {
        var scoring = new DrlScoring(DrlScoringFixture.rl2120Ratings());

        var result = scoring.result(total, null, null);

        assertThat(result.classTotal()).isEqualTo(total);
        assertThat(result.finalScore()).isEqualTo(total);
        assertThat(result.classRating()).isEqualTo(new Rating(threshold, label));
        assertThat(result.finalRating()).isEqualTo(new Rating(threshold, label));
    }

    @Test
    void givesTheLockedClassSnapshotPriorityOverALiveTotal() {
        var result = new DrlScoring(DrlScoringFixture.rl2120Ratings()).result("82.0", "76.0", null);

        assertThat(result.classTotal()).isEqualTo("76.0");
        assertThat(result.lockedClassTotal()).isEqualTo("76.0");
        assertThat(result.finalScore()).isEqualTo("76.0");
        assertThat(result.classRating().label()).isEqualTo("Khá");
        assertThat(result.finalRating().label()).isEqualTo("Khá");
    }

    @Test
    void appliesAnOfficeAdjustmentToZeroWithoutChangingTheOriginalClassResult() {
        var scoring = new DrlScoring(DrlScoringFixture.rl2120Ratings());

        var zero = scoring.result("76.0", "76.0", scoring.normalizeOfficeTotal("0"));
        var corrected = scoring.result("76.0", "76.0", scoring.normalizeOfficeTotal("75"));

        assertThat(zero.classTotal()).isEqualTo("76.0");
        assertThat(zero.classRating().label()).isEqualTo("Khá");
        assertThat(zero.officeTotal()).isEqualTo("0.0");
        assertThat(zero.finalScore()).isEqualTo("0.0");
        assertThat(zero.finalRating().label()).isEqualTo("Kém");
        assertThat(corrected.finalScore()).isEqualTo("75.0");
        assertThat(corrected.finalRating().label()).isEqualTo("Khá");
        assertThat(zero.finalScore()).isEqualTo("0.0");
    }

    @Test
    void keepsAnAbsentClassResultAndRatingDistinctFromZero() {
        var scoring = new DrlScoring(DrlScoringFixture.rl2120Ratings());

        var absent = scoring.result(null, null, null);
        var zero = scoring.result("0.00", null, null);

        assertThat(absent.classTotal()).isNull();
        assertThat(absent.lockedClassTotal()).isNull();
        assertThat(absent.officeTotal()).isNull();
        assertThat(absent.finalScore()).isNull();
        assertThat(absent.classRating()).isNull();
        assertThat(absent.finalRating()).isNull();
        assertThat(zero.classTotal()).isEqualTo("0.0");
        assertThat(zero.finalScore()).isEqualTo("0.0");
        assertThat(zero.classRating().label()).isEqualTo("Kém");
    }

    @Test
    void preservesOldHundredthThresholdsAndUsesThePinnedFormInsteadOfFixedRatingNames() {
        var form = DrlScoringFixture.ratings(DrlScoringFixture.pair("5.0", "10.0"),
                new Rating("8.15", "Cùng tên"), new Rating("0.0", "Cùng tên"));
        var scoring = new DrlScoring(form);

        assertThat(scoring.result("8.1", null, null).classRating().minScore()).isEqualTo("0.0");
        assertThat(scoring.result("8.2", null, null).classRating().minScore()).isEqualTo("8.15");
    }

    @ParameterizedTest
    @ValueSource(strings = {"-1", "100.1", "79.96", "2.300", " 76", "1e1"})
    void refusesToReroundOrUseInvalidStoredTotals(String total) {
        var scoring = new DrlScoring(DrlScoringFixture.rl2120Ratings());

        assertThatThrownBy(() -> scoring.result(total, null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> scoring.result(null, total, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> scoring.result("76.0", null, total)).isInstanceOf(IllegalArgumentException.class);
    }
}
