package pbl6.ctsv.drl.service.scoring;

import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import pbl6.ctsv.drl.service.scoring.DrlScoring.CellInput;
import pbl6.ctsv.drl.service.scoring.DrlScoring.CellScore;
import pbl6.ctsv.drl.service.scoring.DrlScoring.Column;
import pbl6.ctsv.drl.service.scoring.DrlScoring.GroupTotal;
import pbl6.ctsv.drl.service.scoring.DrlScoring.Issue;
import pbl6.ctsv.drl.service.scoring.DrlScoring.Mode;
import pbl6.ctsv.drl.service.scoring.DrlScoring.Rejected;
import pbl6.ctsv.drl.service.scoring.DrlScoring.Scope;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.assertj.core.api.Assertions.tuple;

class DrlScoringTest {
    @Test
    void keepsEachGroupSeparateAndSumsTheWholeVariableCriterionSet() {
        var form = DrlScoringFixture.form("10.0",
                DrlScoringFixture.group("G1", 1, "4.0", DrlScoringFixture.criterion("A", 1, "3.0"),
                        DrlScoringFixture.guidance("NOTE", 2, "A"), DrlScoringFixture.criterion("B", 3, "3.0")),
                DrlScoringFixture.group("G2", 2, "6.0", DrlScoringFixture.criterion("C", 1, "6.0")));

        var result = new DrlScoring(form).score(Mode.CLASS_SAVE, List.of(new CellInput("C", "4.05"),
                new CellInput("B", "2.34"), new CellInput("A", "1.25")));

        assertThat(result.scores()).containsExactly(new CellScore("A", "1.3"), new CellScore("B", "2.3"),
                new CellScore("C", "4.1"));
        assertThat(result.groupTotals()).containsExactly(new GroupTotal("G1", "3.6"), new GroupTotal("G2", "4.1"));
        assertThat(result.total()).isEqualTo("7.7");
    }

    @Test
    void reportsOnlyTheGroupThatExceedsItsCeilingWhenTheBallotStillFits() {
        var form = DrlScoringFixture.form("10.0",
                DrlScoringFixture.group("G1", 1, "4.0", DrlScoringFixture.criterion("A", 1, "3.0"),
                        DrlScoringFixture.criterion("B", 2, "3.0")),
                DrlScoringFixture.group("G2", 2, "6.0", DrlScoringFixture.criterion("C", 1, "6.0")));

        Rejected failure = catchThrowableOfType(() -> new DrlScoring(form).score(Mode.CLASS_SAVE,
                List.of(new CellInput("A", "2.35"), new CellInput("B", "2.35"), new CellInput("C", "0"))),
                Rejected.class);

        assertThat(failure).isNotNull();
        assertThat(failure.errors()).singleElement().satisfies(issue -> {
            assertThat(issue.code()).isEqualTo("DRL_SCORE_TOTAL_EXCEEDED");
            assertThat(issue.scope()).isEqualTo(Scope.GROUP);
            assertThat(issue.groupId()).isEqualTo("G1");
            assertThat(issue.column()).isEqualTo(Column.CLASS);
        });
    }

    @Test
    void doesNotRoundLegacyGroupAndBallotCeilingsUpToFitTheTotal() {
        var scoring = new DrlScoring(DrlScoringFixture.pair("3.0", "4.75"));

        Rejected failure = catchThrowableOfType(() -> scoring.score(Mode.CLASS_SAVE,
                List.of(new CellInput("A", "2.35"), new CellInput("B", "2.35"))), Rejected.class);

        assertThat(failure).isNotNull();
        assertThat(failure.errors()).extracting(Issue::scope).containsExactly(Scope.GROUP, Scope.BALLOT);
    }

    @Test
    void preservesEveryBlankInAnAllBlankDraft() {
        var result = new DrlScoring(DrlScoringFixture.pair("5.0", "10.0")).score(Mode.SELF_DRAFT,
                List.of(new CellInput("A", null), new CellInput("B", null)));

        assertThat(result.scores()).containsExactly(new CellScore("A", null), new CellScore("B", null));
        assertThat(result.total()).isEqualTo("0.0");
    }

    @Test
    void reportsAnOfficeWriteErrorAtTheRequiredOfficeTotalField() {
        Rejected failure = catchThrowableOfType(() -> scoring("100.0").normalizeOfficeTotal(null), Rejected.class);

        assertThat(failure).isNotNull();
        assertThat(failure.errors()).singleElement().satisfies(issue -> {
            assertThat(issue.code()).isEqualTo("DRL_ADJUSTMENT_TOTAL_INVALID");
            assertThat(issue.scope()).isEqualTo(Scope.FIELD);
            assertThat(issue.field()).isEqualTo("officeTotal");
            assertThat(issue.column()).isNull();
        });
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("wrongCriterionSets")
    void rejectsMissingDuplicateGuidanceAndForeignCriteria(String description, List<CellInput> inputs,
                                                          String invalidCriterion) {
        var scoring = new DrlScoring(DrlScoringFixture.pair("5.0", "10.0"));

        Rejected failure = catchThrowableOfType(() -> scoring.score(Mode.SELF_CONFIRM, inputs), Rejected.class);

        assertThat(failure).as(description).isNotNull();
        assertThat(failure.errors()).extracting(Issue::code, Issue::scope, Issue::criterionId, Issue::column)
                .contains(tuple("DRL_SCORE_DETAIL_INVALID", Scope.CELL, invalidCriterion, Column.SELF));
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void collectsEveryInvalidCellWithItsColumnWithoutReturningAPartialScore(Mode mode) {
        var scoring = new DrlScoring(DrlScoringFixture.pair("5.0", "10.0"));

        Rejected failure = catchThrowableOfType(() -> scoring.score(mode,
                List.of(new CellInput("A", "-1"), new CellInput("B", "5.04"))), Rejected.class);

        assertThat(failure).isNotNull();
        Column column = mode == Mode.CLASS_SAVE ? Column.CLASS : Column.SELF;
        assertThat(failure.errors()).extracting(Issue::code, Issue::scope, Issue::groupId,
                        Issue::criterionId, Issue::column)
                .containsExactly(tuple("DRL_SCORE_DETAIL_INVALID", Scope.CELL, "G", "A", column),
                        tuple("DRL_SCORE_DETAIL_INVALID", Scope.CELL, "G", "B", column));
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void rejectsAValidRawCellWhoseRoundedScoreExceedsALegacyCeiling(Mode mode) {
        var scoring = new DrlScoring(DrlScoringFixture.pair("2.35", "4.7"));

        Rejected failure = catchThrowableOfType(() -> scoring.score(mode,
                List.of(new CellInput("A", "2.35"), new CellInput("B", "0"))), Rejected.class);

        assertThat(failure).isNotNull();
        assertThat(failure.errors()).singleElement().satisfies(issue -> {
            assertThat(issue.code()).isEqualTo("DRL_SCORE_DETAIL_INVALID");
            assertThat(issue.scope()).isEqualTo(Scope.CELL);
            assertThat(issue.criterionId()).isEqualTo("A");
        });
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void rejectsNormalizedTotalsBeyondTheOriginalGroupAndBallotCeilings(Mode mode) {
        var scoring = new DrlScoring(DrlScoringFixture.pair("3.0", "4.7"));

        Rejected failure = catchThrowableOfType(() -> scoring.score(mode,
                List.of(new CellInput("A", "2.35"), new CellInput("B", "2.35"))), Rejected.class);

        assertThat(failure).isNotNull();
        Column column = mode == Mode.CLASS_SAVE ? Column.CLASS : Column.SELF;
        assertThat(failure.errors()).extracting(Issue::code, Issue::scope, Issue::groupId, Issue::column)
                .containsExactly(tuple("DRL_SCORE_TOTAL_EXCEEDED", Scope.GROUP, "G", column),
                        tuple("DRL_SCORE_TOTAL_EXCEEDED", Scope.BALLOT, null, column));
    }

    @Test
    void allowsScoresAtAllCeilingsIncludingAZeroPointCriterion() {
        var form = DrlScoringFixture.form("5.0", DrlScoringFixture.group("G", 1, "5.0",
                DrlScoringFixture.criterion("A", 1, "0.0"), DrlScoringFixture.criterion("B", 2, "5.0")));
        var scoring = new DrlScoring(form);

        assertThat(scoring.score(Mode.CLASS_SAVE,
                List.of(new CellInput("A", "0.00"), new CellInput("B", "5.0"))).total()).isEqualTo("5.0");
        assertThatThrownBy(() -> scoring.score(Mode.CLASS_SAVE,
                List.of(new CellInput("A", "0.01"), new CellInput("B", "0"))))
                .isInstanceOf(Rejected.class).hasMessage("DRL_SCORE_DETAIL_INVALID");
    }

    @Test
    void addsNormalizedCellsInPinnedOrderAndIgnoresGuidanceRows() {
        var scoring = new DrlScoring(DrlScoringFixture.pair("5.0", "10.0"));

        var result = scoring.score(Mode.SELF_DRAFT,
                List.of(new CellInput("B", "2.35"), new CellInput("A", "2.35")));

        assertThat(result.formVersionId()).isEqualTo("1");
        assertThat(result.column()).isEqualTo(Column.SELF);
        assertThat(result.scores()).containsExactly(new CellScore("A", "2.4"), new CellScore("B", "2.4"));
        assertThat(result.groupTotals()).containsExactly(new GroupTotal("G", "4.8"));
        assertThat(result.total()).isEqualTo("4.8");
    }

    @Test
    void keepsDraftBlanksAndNormalizesAnExplicitZero() {
        var scoring = new DrlScoring(DrlScoringFixture.pair("5.0", "10.0"));

        var draft = scoring.score(Mode.SELF_DRAFT,
                List.of(new CellInput("A", null), new CellInput("B", "0")));

        assertThat(draft.scores()).containsExactly(new CellScore("A", null), new CellScore("B", "0.0"));
        assertThat(draft.total()).isEqualTo("0.0");
    }

    @ParameterizedTest
    @ValueSource(strings = {"SELF_CONFIRM", "CLASS_SAVE"})
    void convertsBlanksToZeroOnlyForConfirmationAndClassSave(Mode mode) {
        var scoring = new DrlScoring(DrlScoringFixture.pair("5.0", "10.0"));

        var result = scoring.score(mode, List.of(new CellInput("A", null), new CellInput("B", null)));

        assertThat(result.scores()).containsExactly(new CellScore("A", "0.0"), new CellScore("B", "0.0"));
        assertThat(result.total()).isEqualTo("0.0");
        assertThat(result.column()).isEqualTo(mode == Mode.CLASS_SAVE ? Column.CLASS : Column.SELF);
    }

    @Test
    void normalizesTheOfficeTotalOnceAtTheRatingBoundary() {
        assertThat(scoring("100.0").normalizeOfficeTotal("79.96")).isEqualTo("80.0");
    }

    @ParameterizedTest
    @CsvSource(value = {"0|0.0", "0002|2.0", "2.30|2.3", "2.35|2.4", "99.95|100.0", "100.00|100.0"},
            delimiter = '|')
    void acceptsTheExactDecimalGrammarAndRoundsHalfUp(String raw, String expected) {
        assertThat(scoring("100.0").normalizeOfficeTotal(raw)).isEqualTo(expected);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " ", " 2", "2 ", "2\n", "-0", "-1", "+2", "2,3", "1e0", ".2", "2.",
            "2.300", "2.345", "NaN", "Infinity", "２.３", "100.04", "100.05", "1000"})
    void rejectsInvalidOfficeTotalsWithoutAcceptingTheRoundedValue(String raw) {
        assertThatThrownBy(() -> scoring("100.0").normalizeOfficeTotal(raw))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("DRL_ADJUSTMENT_TOTAL_INVALID");
    }

    @Test
    void checksTheUnroundedLegacyCeilingAgainAfterRounding() {
        assertThat(scoring("2.35").normalizeOfficeTotal("2.30")).isEqualTo("2.3");
        assertThatThrownBy(() -> scoring("2.35").normalizeOfficeTotal("2.35"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("DRL_ADJUSTMENT_TOTAL_INVALID");
    }

    private static DrlScoring scoring(String maximum) {
        return new DrlScoring(DrlScoringFixture.pair(maximum, maximum));
    }

    private static Stream<Arguments> wrongCriterionSets() {
        return Stream.of(
                Arguments.of("missing criterion", List.of(new CellInput("A", null)), "B"),
                Arguments.of("empty column", List.of(), "A"),
                Arguments.of("duplicate after a blank", List.of(new CellInput("A", null),
                        new CellInput("A", "0"), new CellInput("B", "0")), "A"),
                Arguments.of("guidance", List.of(new CellInput("A", "0"), new CellInput("B", "0"),
                        new CellInput("NOTE", "0")), "NOTE"),
                Arguments.of("another pinned version", List.of(new CellInput("A", "0"), new CellInput("B", "0"),
                        new CellInput("FOREIGN", "0")), "FOREIGN"));
    }
}
