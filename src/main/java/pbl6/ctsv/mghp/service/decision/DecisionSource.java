package pbl6.ctsv.mghp.service.decision;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.entity.evaluation.EligibilityEvaluation;
import pbl6.ctsv.mghp.entity.evaluation.EligibilityPeriod;
import pbl6.ctsv.mghp.repository.decision.DecisionRepository;
import pbl6.ctsv.mghp.repository.evaluation.EvaluationRepository;
import pbl6.ctsv.mghp.repository.intake.IntakeRepository;
import pbl6.ctsv.mghp.service.evaluation.EvaluationService;
import pbl6.ctsv.mghp.service.evaluation.ReviewSourceAccess;
import pbl6.ctsv.mghp.service.round.IntakeConfiguration;
import pbl6.ctsv.mghp.validator.decision.DecisionRules;

@Component
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class DecisionSource {

    public record Ready(String sha, OffsetDateTime closedAt, List<DecisionRules.Source> sources,
            List<DecisionRules.Source> winners) {
    }

    public final IntakeRepository intakeRepository;

    public final EvaluationRepository evaluations;

    public final EvaluationService evaluationService;

    public final ReviewSourceAccess preflight;

    public final IntakeConfiguration config;

    public final DecisionRepository decisions;
    private final pbl6.ctsv.mghp.service.source.MghpTrainingSourceService training;

    public DecisionSource(IntakeRepository intakeRepository, EvaluationRepository evaluations,
            EvaluationService evaluationService, ReviewSourceAccess preflight, IntakeConfiguration config,
            DecisionRepository decisions, pbl6.ctsv.mghp.service.source.MghpTrainingSourceService training) {
        this.intakeRepository = intakeRepository;
        this.evaluations = evaluations;
        this.evaluationService = evaluationService;
        this.preflight = preflight;
        this.config = config;
        this.decisions = decisions;
        this.training = training;
    }

    public Ready ready(long roundId) {
        var round = decisions.findDotXetForDecisionSourceReady(roundId);
        if (round.get("closedAt") == null)
            throw IntakeProblem.conflict("DECISION_NOT_READY");
        var current = preflight.read(roundId);
        if (!current.blockers().isEmpty() || !Objects.equals(current.sha256(), round.get("sourceHash")))
            throw IntakeProblem.conflict("DECISION_NOT_READY");
        if (Integer.valueOf(2).equals(round.get("protocol")) || Integer.valueOf(3).equals(round.get("protocol"))) {
            var sources = preflight.decisionSources(roundId);
            boolean sis = Integer.valueOf(3).equals(round.get("protocol"));
            var winners = sis ? DecisionRules.winnersByStudent(sources) : DecisionRules.winners(sources);
            if (winners.isEmpty())
                throw IntakeProblem.conflict("DECISION_NOT_READY");
            requirePrograms(winners);
            for (var s : winners) {
                if (decisions.studentPublished(s.student(), s.semester(), s.scope()))
                    throw IntakeProblem.conflict("DECISION_NOT_READY");
                if (sis ? decisions.conflictingStudentAward(s.student(), s.semester(), s.scope(), roundId)
                        : decisions.conflictingAward(s.process(), s.semester(), s.scope(), roundId))
                    throw IntakeProblem.conflict("EVIDENCE_SOURCE_CONFLICT");
            }
            return new Ready(current.sha256(), (OffsetDateTime) round.get("closedAt"), sources, winners);
        }
        var sources = new ArrayList<DecisionRules.Source>();
        var ids = decisions.findDanhGiaDieuKienForDecisionSourceReady(roundId, roundId);
        for (var row : ids) {
            var e = intakeRepository.find(EligibilityEvaluation.class, ((Number) row.get("id")).longValue());
            evaluationService.ready(e);
            var policy = config.policy(e.policyVersionId);
            var rate = new BigDecimal(policy.get("rate").toString());
            Integer priority = policy.get("tiePriority") == null ? null
                    : Integer.valueOf(policy.get("tiePriority").toString());
            for (var p : evaluations.children(EligibilityPeriod.class, e.id))
                sources.add(new DecisionRules.Source(e.studentId.longValue(), e.processId.longValue(),
                        e.semesterId.longValue(), e.scopeCode, e.id.longValue(), e.policyVersionId.longValue(),
                        p.id.longValue(), rate, priority, p.from, p.to));
        }
        var winners = DecisionRules.winners(sources);
        if (winners.isEmpty())
            throw IntakeProblem.conflict("DECISION_NOT_READY");
        requirePrograms(winners);
        for (var s : winners)
            if (decisions.studentPublished(s.student(), s.semester(), s.scope()))
                throw IntakeProblem.conflict("DECISION_NOT_READY");
        return new Ready(current.sha256(), (OffsetDateTime) round.get("closedAt"), List.copyOf(sources), winners);
    }

    private void requirePrograms(List<DecisionRules.Source> winners) {
        var recognized = new java.util.HashMap<Long, Long>();
        for (var source : winners) {
            var evaluation = evaluations.evaluation(source.evaluation());
            Long program = training.program(evaluation.programId, evaluation.processId);
            recognized.put(source.student(), DecisionRules.sourceGroupProgram(recognized.get(source.student()), program, true));
            training.requireProgram(source.student(), program);
        }
    }

}
