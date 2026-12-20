package pbl6.ctsv.drl.service.form;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import pbl6.ctsv.drl.exception.DrlProblem;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DrlFormPayloadTest {
    private static final String FORM = """
            {"formCode":"RL1","title":"  Điểm\\ncuối kỳ  ","maxScore":"10","groups":[
              {"name":"I","displayOrder":2,"maxScore":"10","criteria":[
                {"criterionCode":"HD","displayOrder":3,"kind":"GUIDANCE","content":"Hướng dẫn","parentCriterionCode":"A"},
                {"criterionCode":"A","displayOrder":9,"kind":"SCORING","content":"Điểm","maxScore":"7.2"},
                {"criterionCode":"B","displayOrder":1,"kind":"SCORING","content":"Bổ sung","maxScore":"5"}
              ]}
            ],"ratingThresholds":[{"label":"Tốt","minScore":"8.5"},{"label":"Kém","minScore":"0"}]}
            """;

    @Test
    void canonicalizesKeyOrderNullsDecimalsAndCodesWithoutSortingArraysOrTrimmingContent() throws Exception {
        String equivalent = FORM
                .replace("\"formCode\":\"RL1\"", "\"generalInstructions\":null,\"formCode\":\"\u00a0RL1\u3000\"")
                .replace("\"10\"", "\"010.0\"")
                .replace("\"A\"", "\"\u0085A\u2007\"")
                .replace("\"kind\":\"GUIDANCE\"", "\"maxScore\":null,\"kind\":\"GUIDANCE\"")
                .replace("\"kind\":\"SCORING\"", "\"parentCriterionCode\":null,\"kind\":\"SCORING\",\"outlineLabel\":null")
                .replace("\"label\":\"Kém\",\"minScore\":\"0\"", "\"minScore\":\"0.0\",\"label\":\"Kém\"");
        String canonical = normalize(FORM);
        assertThat(normalize(equivalent)).isEqualTo(canonical);
        var tree = new ObjectMapper().readTree(canonical);
        assertThat(tree.get("title").textValue()).isEqualTo("  Điểm\ncuối kỳ  ");
        assertThat(tree.at("/groups/0/criteria/0/parentCriterionCode").textValue()).isEqualTo("A");
        assertThat(tree.at("/groups/0/criteria/1/maxScore").textValue()).isEqualTo("7.2");
        assertThat(tree.at("/groups/0/criteria/2/displayOrder").intValue()).isEqualTo(1);
        assertThat(tree.at("/ratingThresholds/0/minScore").textValue()).isEqualTo("8.5");
        assertThat(normalize(FORM.replace("Tốt", "Khá"))).isNotEqualTo(canonical);
    }

    @Test
    void takesTheCodeOnlyFromThePathForADerivedVersion() {
        String derived = FORM.replace("\"formCode\":\"RL1\",", "");
        assertThat(DrlFormPayload.normalize(derived.getBytes(StandardCharsets.UTF_8), true)).doesNotContain("formCode");
        assertThatThrownBy(() -> normalize(derived)).isInstanceOf(DrlProblem.class);
        assertThatThrownBy(() -> DrlFormPayload.normalize(FORM.getBytes(StandardCharsets.UTF_8), true))
                .isInstanceOf(DrlProblem.class);
    }

    @Test
    void measuresTheRequestLimitInUtf8BytesAndRejectsMalformedText() {
        String padded = FORM + " ".repeat(1_048_576 - FORM.getBytes(StandardCharsets.UTF_8).length);
        assertThat(normalize(padded)).isEqualTo(normalize(FORM));
        assertThatThrownBy(() -> normalize(padded + " ")).isInstanceOf(DrlProblem.class);
        byte[] broken = FORM.getBytes(StandardCharsets.UTF_8);
        broken[FORM.indexOf("RL1")] = (byte) 0xff;
        assertThatThrownBy(() -> DrlFormPayload.normalize(broken, false)).isInstanceOf(DrlProblem.class);
    }

    @Test
    void allowsACriterionToReachTheGroupMaximumEvenWhenTheOtherCriteriaAddMore() throws Exception {
        String normalized = normalize(FORM.replace("\"7.2\"", "\"10.0\""));
        assertThat(new ObjectMapper().readTree(normalized).at("/groups/0/criteria/1/maxScore").textValue())
                .isEqualTo("10");
    }

    @Test
    void acceptsTheUtf16AndDecimalBoundariesWithoutRoundingConfiguredScores() {
        String atLimit = FORM.replace("RL1", "🟢".repeat(32))
                .replace("\"10\"", "\"999.9\"").replace("\"7.2\"", "\"0.0\"")
                .replace("\"8.5\"", "\"999.9\"");
        assertThat(normalize(atLimit)).contains("\"maxScore\":\"0\"", "\"minScore\":\"999.9\"");
        assertThatThrownBy(() -> normalize(atLimit.replace("🟢".repeat(32), "🟢".repeat(32) + "A")))
                .isInstanceOf(DrlProblem.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "null", "[]", "{}", "{\"formCode\":", "true", "1", "  "})
    void requiresOneCompleteFormObject(String invalid) {
        assertThatThrownBy(() -> normalize(invalid)).isInstanceOf(DrlProblem.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"7.2", "null", "true", "{}", "\"\"", "\"-0\"", "\"+2\"", "\" 1\"", "\"7,1\"",
            "\"1e0\"", "\".2\"", "\"1.\"", "\"1000\"", "\"7.20\"", "\"7.25\"", "\"7.250\"", "\"０.５\""})
    void rejectsWronglyTypedOrInexactScores(String invalid) {
        assertThatThrownBy(() -> normalize(FORM.replace("\"7.2\"", invalid)))
                .isInstanceOf(DrlProblem.class);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidTrees")
    void rejectsMalformedTree(String description, String literal, String replacement) {
        String invalid = FORM.replace(literal, replacement);
        assertThat(invalid).as(description).isNotEqualTo(FORM);
        assertThatThrownBy(() -> normalize(invalid)).isInstanceOf(DrlProblem.class);
    }

    @Test
    void reportsGuidanceParentErrorCodeWhenParentIsAbsentOrBlank() {
        for (String invalid : new String[] {
                FORM.replace(",\"parentCriterionCode\":\"A\"", ""),
                FORM.replace("\"parentCriterionCode\":\"A\"", "\"parentCriterionCode\":null"),
                FORM.replace("\"parentCriterionCode\":\"A\"", "\"parentCriterionCode\":\"  \"")}) {
            assertThatThrownBy(() -> normalize(invalid))
                    .isInstanceOf(DrlProblem.class)
                    .satisfies(error -> {
                        var problem = (DrlProblem) error;
                        assertThat(problem.errorCode()).isEqualTo("DRL_GUIDANCE_PARENT_INVALID");
                        assertThat(problem.errors()).singleElement()
                                .extracting(DrlProblem.ErrorLocation::field)
                                .isEqualTo("groups[0].criteria[0].parentCriterionCode");
                    });
        }
    }

    private static Stream<Arguments> invalidTrees() {
        return Stream.of(
                Arguments.of("form and group exceed range", "\"10\"", "\"1000\""),
                Arguments.of("form maximum in hundredths", "\"maxScore\":\"10\",\"groups\"", "\"maxScore\":\"10.00\",\"groups\""),
                Arguments.of("group maximum in hundredths", "\"maxScore\":\"10\",\"criteria\"", "\"maxScore\":\"10.00\",\"criteria\""),
                Arguments.of("threshold in hundredths", "\"8.5\"", "\"8.15\""),
                Arguments.of("second JSON document", "}]}\n", "}]} {}\n"),
                Arguments.of("actor injection", "\"title\":", "\"actor\":7,\"title\":"),
                Arguments.of("group ID", "\"name\":\"I\"", "\"groupId\":\"1\",\"name\":\"I\""),
                Arguments.of("duplicate nested key", "\"content\":\"Điểm\"", "\"content\":\"A\",\"content\":\"B\""),
                Arguments.of("empty code", "RL1", "\u00a0\u3000"),
                Arguments.of("blank title", "  Điểm\\ncuối kỳ  ", "\u2007\\t"),
                Arguments.of("unpaired surrogate", "RL1", "\\uD800"),
                Arguments.of("group name length", "\"I\"", "\"" + "x".repeat(513) + "\""),
                Arguments.of("group score total", "\"name\":\"I\",\"displayOrder\":2,\"maxScore\":\"10\"",
                        "\"name\":\"I\",\"displayOrder\":2,\"maxScore\":\"9\""),
                Arguments.of("order string", "\"displayOrder\":2", "\"displayOrder\":\"2\""),
                Arguments.of("zero order", "\"displayOrder\":3", "\"displayOrder\":0"),
                Arguments.of("fractional order", "\"displayOrder\":3", "\"displayOrder\":3.0"),
                Arguments.of("oversized order", "\"displayOrder\":3", "\"displayOrder\":2147483648"),
                Arguments.of("duplicate order", "\"displayOrder\":3", "\"displayOrder\":9"),
                Arguments.of("invalid kind", "SCORING", "SCORING "),
                Arguments.of("score above group", "\"7.2\"", "\"10.1\""),
                Arguments.of("guidance with score", "\"parentCriterionCode\":", "\"maxScore\":\"0\",\"parentCriterionCode\":"),
                Arguments.of("absent parent", ",\"parentCriterionCode\":\"A\"", ""),
                Arguments.of("blank parent", "\"parentCriterionCode\":\"A\"", "\"parentCriterionCode\":\"  \""),
                Arguments.of("oversized parent", "\"parentCriterionCode\":\"A\"", "\"parentCriterionCode\":\"" + "A".repeat(65) + "\""),
                Arguments.of("scoring with parent", "\"maxScore\":\"7.2\"", "\"maxScore\":\"7.2\",\"parentCriterionCode\":\"A\""),
                Arguments.of("repeated threshold", "\"8.5\"", "\"0.0\""),
                Arguments.of("threshold above form", "\"8.5\"", "\"10.1\""),
                Arguments.of("missing zero threshold", "\"minScore\":\"0\"", "\"minScore\":\"1\""),
                Arguments.of("blank rating label", "Kém", "\\n"));
    }

    private static String normalize(String json) {
        return DrlFormPayload.normalize(json.getBytes(StandardCharsets.UTF_8), false);
    }
}
