package pbl6.ctsv.mghp.source;

import static org.assertj.core.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.service.evidence.EvidenceSourceCodec;
import pbl6.ctsv.mghp.validator.decision.DecisionRules;

class SisDecisionSourceTest {
    private DecisionRules.Source source(long student, long evaluation, String rate) {
        return new DecisionRules.Source(student, (Long) null, 2610, "HP", evaluation, evaluation + 10,
                evaluation + 20, new BigDecimal(rate), 1, LocalDate.parse("2026-08-10"), LocalDate.parse("2026-12-31"));
    }

    @Test void highestRateIsSelectedPerStudentWithoutMergingOtherStudentsWithNullProcesses() {
        var winners = DecisionRules.winnersByStudent(List.of(source(71, 1, "0.5"), source(71, 2, "1"), source(72, 3, "0.7")));
        assertThat(winners).extracting(DecisionRules.Source::evaluation).containsExactly(2L, 3L);
        assertThat(winners).allSatisfy(row -> assertThat(row.process()).isNull());
    }

    @Test void legacyHashProtocolRemainsExactAndV3DoesNotMasqueradeAsV2() {
        var codec = new EvidenceSourceCodec(new ObjectMapper());
        var body = Map.of("student", "71", "semester", "2610", "scope", "HP");
        assertThat(codec.sourceHash(body, 2)).isEqualTo(codec.hash(body));
        assertThat(codec.sourceHash(body, 3)).isNotEqualTo(codec.hash(body));
        String payload = codec.encode(body);
        assertThat(codec.verifySource(payload, codec.sourceHash(body, 3), 3).path("student").asText()).isEqualTo("71");
        assertThatThrownBy(() -> codec.verifySource(payload, codec.sourceHash(body, 3), 2)).isInstanceOf(IntakeProblem.class);
    }

    @Test void excludedAssessmentsDoNotBindTheProgramOfAnEligibleSource() {
        assertThat(DecisionRules.sourceGroupProgram(null,81L,false)).isNull();
        assertThat(DecisionRules.sourceGroupProgram(null,82L,true)).isEqualTo(82L);
        assertThat(DecisionRules.sourceGroupProgram(82L,81L,false)).isEqualTo(82L);
        assertThatThrownBy(() -> DecisionRules.sourceGroupProgram(82L,81L,true))
                .isInstanceOf(IntakeProblem.class).hasMessage("BENEFIT_PROGRAM_CONFLICT");
    }
}
