package pbl6.ctsv.drl.service.scoring;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Rating;
import pbl6.ctsv.drl.service.scoring.DrlScoring.Bucket;
import pbl6.ctsv.drl.service.scoring.DrlScoring.LockedScore;
import pbl6.ctsv.drl.service.scoring.DrlScoring.LockedScoreSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

class DrlScoringDistributionTest {
    @Test
    void includesEveryBallotAndTheNonAssessmentSnapshotInTheClassDistribution() {
        var scoring = new DrlScoring(DrlScoringFixture.rl2120Ratings());
        var snapshots = List.of(new LockedScore("S1", "90.0", LockedScoreSource.LT_CHAM),
                new LockedScore("S2", "76.0", LockedScoreSource.LT_CHAM),
                new LockedScore("S3", "0.0", LockedScoreSource.KHONG_TU_DANH_GIA));

        var buckets = scoring.distribution(List.of("S1", "S2", "S3"), snapshots);

        assertThat(buckets).extracting(bucket -> bucket.rating().minScore(), Bucket::count,
                        Bucket::denominator, Bucket::percentage)
                .containsExactly(tuple("0.0", 1L, 3L, "33.3"), tuple("35.0", 0L, 3L, "0.0"),
                        tuple("50.0", 0L, 3L, "0.0"), tuple("65.0", 1L, 3L, "33.3"),
                        tuple("80.0", 0L, 3L, "0.0"), tuple("90.0", 1L, 3L, "33.3"));
        assertThat(buckets).allSatisfy(bucket -> assertThat(bucket.roundingNote()).contains("HALF_UP", "100%"));
    }

    @Test
    void returnsAnUndefinedPercentageForAnEmptyRosterAtEveryPinnedThreshold() {
        var buckets = new DrlScoring(DrlScoringFixture.rl2120Ratings()).distribution(List.of(), List.of());

        assertThat(buckets).hasSize(6).allSatisfy(bucket -> {
            assertThat(bucket.count()).isZero();
            assertThat(bucket.denominator()).isZero();
            assertThat(bucket.percentage()).isNull();
            assertThat(bucket.roundingNote()).isNotBlank();
        });
    }

    @ParameterizedTest
    @CsvSource({"1, 16, 6.3, 93.8", "4, 127, 3.1, 96.9", "1, 1, 100.0, 0.0"})
    void roundsOnlyTheFinalRatioHalfUpWithoutForcingOneHundredPercent(int highCount, int denominator,
                                                                   String highPercentage, String lowPercentage) {
        var scoring = new DrlScoring(DrlScoringFixture.rl2120Ratings());
        var roster = IntStream.range(0, denominator).mapToObj(Integer::toString).toList();
        var snapshots = new ArrayList<LockedScore>();
        for (int i = 0; i < denominator; i++) {
            snapshots.add(new LockedScore(roster.get(i), i < highCount ? "90.0" : "0.0", LockedScoreSource.LT_CHAM));
        }

        var buckets = scoring.distribution(roster, snapshots);

        assertThat(buckets.getFirst().percentage()).isEqualTo(lowPercentage);
        assertThat(buckets.getLast().percentage()).isEqualTo(highPercentage);
        assertThat(buckets.getLast().count()).isEqualTo(highCount);
        assertThat(buckets.getLast().denominator()).isEqualTo(denominator);
    }

    @Test
    void keepsDistinctThresholdsWithEqualLabelsInSeparateBuckets() {
        var form = DrlScoringFixture.ratings(DrlScoringFixture.pair("5.0", "10.0"),
                new Rating("8.15", "Cùng tên"), new Rating("0.0", "Cùng tên"));
        var snapshots = List.of(new LockedScore("S1", "8.1", LockedScoreSource.LT_CHAM),
                new LockedScore("S2", "8.2", LockedScoreSource.LT_CHAM));

        var buckets = new DrlScoring(form).distribution(List.of("S1", "S2"), snapshots);

        assertThat(buckets).extracting(bucket -> bucket.rating().minScore(), Bucket::count, Bucket::percentage)
                .containsExactly(tuple("0.0", 1L, "50.0"), tuple("8.15", 1L, "50.0"));
    }

    @Test
    void keepsTheOriginalClassDistributionAfterAnOfficeAdjustment() {
        var scoring = new DrlScoring(DrlScoringFixture.rl2120Ratings());
        var current = scoring.result("76.0", "76.0", "0.0");

        var buckets = scoring.distribution(List.of("S1"),
                List.of(new LockedScore("S1", "76.0", LockedScoreSource.LT_CHAM)));

        assertThat(current.finalRating().label()).isEqualTo("Kém");
        assertThat(buckets.get(3).rating().label()).isEqualTo("Khá");
        assertThat(buckets.get(3).percentage()).isEqualTo("100.0");
        assertThat(buckets.getFirst().count()).isZero();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("incompleteOrInvalidSnapshots")
    void rejectsAnIncompleteOrInconsistentRosterInsteadOfChangingTheDenominator(String description,
            List<String> roster, List<LockedScore> snapshots) {
        var scoring = new DrlScoring(DrlScoringFixture.rl2120Ratings());

        assertThatThrownBy(() -> scoring.distribution(roster, snapshots)).as(description)
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static Stream<Arguments> incompleteOrInvalidSnapshots() {
        var zero = new LockedScore("S1", "0.0", LockedScoreSource.LT_CHAM);
        return Stream.of(
                Arguments.of("missing snapshot", List.of("S1", "S2"), List.of(zero)),
                Arguments.of("duplicate snapshot", List.of("S1"), List.of(zero, zero)),
                Arguments.of("foreign snapshot", List.of("S2"), List.of(zero)),
                Arguments.of("duplicate roster entry", List.of("S1", "S1"), List.of(zero)),
                Arguments.of("empty roster with a snapshot", List.of(), List.of(zero)),
                Arguments.of("absent total", List.of("S1"),
                        List.of(new LockedScore("S1", null, LockedScoreSource.LT_CHAM))),
                Arguments.of("absent source", List.of("S1"), List.of(new LockedScore("S1", "0.0", null))),
                Arguments.of("nonzero non-assessment", List.of("S1"),
                        List.of(new LockedScore("S1", "1.0", LockedScoreSource.KHONG_TU_DANH_GIA))),
                Arguments.of("unnormalized total", List.of("S1"),
                        List.of(new LockedScore("S1", "79.96", LockedScoreSource.LT_CHAM))),
                Arguments.of("total above the pinned ceiling", List.of("S1"),
                        List.of(new LockedScore("S1", "100.1", LockedScoreSource.LT_CHAM))));
    }
}
