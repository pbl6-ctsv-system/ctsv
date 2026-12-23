package pbl6.ctsv.mghp.source;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.entity.decision.DecisionLine;
import pbl6.ctsv.mghp.entity.evaluation.EligibilityBenefit;
import pbl6.ctsv.mghp.entity.evaluation.EligibilityEvaluation;
import pbl6.ctsv.mghp.entity.intake.MghpRow;
import pbl6.ctsv.mghp.entity.publication.Publication;
import pbl6.ctsv.mghp.entity.publication.PublicationResult;
import pbl6.ctsv.mghp.repository.evaluation.EvaluationRepository;
import pbl6.ctsv.mghp.repository.publication.PublicationRepository;
import pbl6.ctsv.mghp.service.publication.PublicationService;
import pbl6.ctsv.mghp.service.round.IntakeConfiguration;
import pbl6.ctsv.mghp.service.source.MghpTrainingSourceService;

class SisPublicationIdentityTest {
    private final PublicationRepository repository = mock(PublicationRepository.class);
    private final EvaluationRepository evaluations = mock(EvaluationRepository.class);
    private final IntakeConfiguration config = mock(IntakeConfiguration.class);
    private final MghpTrainingSourceService training = mock(MghpTrainingSourceService.class);
    private final OffsetDateTime now = OffsetDateTime.parse("2026-12-22T10:00:00Z");

    private PublicationService service() {
        when(config.policy(4001)).thenReturn(Map.of("policyId", "41"));
        var evaluation = new EligibilityEvaluation();
        evaluation.programId = 3001L;
        when(evaluations.evaluation(201)).thenReturn(evaluation);
        when(training.program(3001L, null)).thenReturn(3001L);
        return new PublicationService(null, repository, null, null, evaluations, config, null, null,
                Clock.systemUTC(), mock(PlatformTransactionManager.class), training);
    }

    private DecisionLine line() {
        var line = new DecisionLine();
        line.id = 501L;
        line.studentId = 71L;
        line.policyVersionId = 4001L;
        line.evaluationId = 201L;
        line.submissionId = 101L;
        line.scope = "HP";
        line.semesterId = 2610L;
        line.from = LocalDate.parse("2026-08-10");
        line.to = LocalDate.parse("2026-12-31");
        line.rate = BigDecimal.ONE;
        return line;
    }

    private EligibilityBenefit existing() {
        var benefit = new EligibilityBenefit();
        benefit.id = 91L;
        benefit.studentId = 71L;
        benefit.programId = 3001L;
        when(repository.benefitsForStudent(71, 41, "HP")).thenReturn(List.of(benefit));
        return benefit;
    }

    @Test void programConflictStopsPublicationBeforeAnyEntitlementIsAllocated() {
        var service = service();
        doThrow(IntakeProblem.conflict("BENEFIT_PROGRAM_CONFLICT")).when(training).requireProgram(71, 3001);
        assertThatThrownBy(() -> service.apply(line(), new Publication(), 61, now))
                .isInstanceOf(IntakeProblem.class).hasMessage("BENEFIT_PROGRAM_CONFLICT");
        verifyNoInteractions(repository);
    }

    @Test void aPreviouslySealedLegacyLineCannotBypassTheOneProgramRule() {
        var service = service();
        var legacy = line();
        legacy.processId = 81L;
        var evaluation = new EligibilityEvaluation();
        evaluation.processId = 81L;
        when(evaluations.evaluation(201)).thenReturn(evaluation);
        when(training.program(null, 81L)).thenReturn(3001L);
        doThrow(IntakeProblem.conflict("BENEFIT_PROGRAM_CONFLICT")).when(training).requireProgram(71, 3001);
        assertThatThrownBy(() -> service.apply(legacy, new Publication(), 61, now))
                .isInstanceOf(IntakeProblem.class).hasMessage("BENEFIT_PROGRAM_CONFLICT");
        verifyNoInteractions(repository);
    }

    @Test void anUnrelatedRootCannotTakeOverAnExistingEntitlement() {
        var service = service();
        existing();
        when(repository.sameBenefitRoot(91, 101)).thenReturn(false);
        assertThatThrownBy(() -> service.apply(line(), new Publication(), 61, now))
                .isInstanceOf(IntakeProblem.class).hasMessage("PUBLICATION_CONFLICT");
        verify(repository, never()).save(any(MghpRow.class));
    }

    @Test void aLinkedNextSemesterSourceReusesTheBenefitAndKeepsItsRecognizedProgram() {
        var service = service();
        existing();
        when(repository.sameBenefitRoot(91, 101)).thenReturn(true);
        service.apply(line(), new Publication(), 61, now);
        var rows = ArgumentCaptor.forClass(MghpRow.class);
        verify(repository, atLeastOnce()).save(rows.capture());
        var result = rows.getAllValues().stream().filter(PublicationResult.class::isInstance)
                .map(PublicationResult.class::cast).findFirst().orElseThrow();
        assertThat(result.studentId).isEqualTo(71L);
        assertThat(result.programId).isEqualTo(3001L);
        assertThat(result.processId).isNull();
        assertThat(result.code).doesNotContain("null");
    }
}
