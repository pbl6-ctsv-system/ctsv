package pbl6.ctsv.mghp.service.evidence;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import pbl6.ctsv.mghp.entity.evaluation.EligibilityCriterion;
import pbl6.ctsv.mghp.entity.evaluation.EligibilityEvaluation;
import pbl6.ctsv.mghp.entity.evaluation.EligibilityEvidence;
import pbl6.ctsv.mghp.entity.evaluation.EligibilityPeriod;
import pbl6.ctsv.mghp.entity.evidence.EvidenceConfirmation;
import pbl6.ctsv.mghp.entity.evidence.EvidenceContext;
import pbl6.ctsv.mghp.entity.intake.IntakeDocument;
import pbl6.ctsv.mghp.entity.intake.IntakeSubmission;
import pbl6.ctsv.mghp.repository.decision.DecisionRepository;
import pbl6.ctsv.mghp.repository.evaluation.EvaluationRepository;
import pbl6.ctsv.mghp.service.round.IntakeConfiguration;
import pbl6.ctsv.mghp.validator.evaluation.EvaluationRules;
import pbl6.ctsv.mghp.validator.evidence.EvidenceLifecycleRules;
import pbl6.ctsv.mghp.validator.intake.SupplementRules;

import static pbl6.ctsv.mghp.HandlerException.IntakeProblem.*;

@Component
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class EvidenceEvaluationAccess {

    public final EvidenceContextService contexts;

    public final EvaluationRepository evaluationRepository;

    public final DecisionRepository decisions;
    private final pbl6.ctsv.mghp.service.source.MghpTrainingSourceService training;

    public EvidenceEvaluationAccess(EvidenceContextService contexts, EvaluationRepository evaluationRepository,
            DecisionRepository decisions, pbl6.ctsv.mghp.service.source.MghpTrainingSourceService training) {
        this.contexts = contexts;
        this.evaluationRepository = evaluationRepository;
        this.decisions = decisions;
        this.training = training;
    }

    public EvidenceContext context(EligibilityEvaluation e) {
        var ctx = contexts.evidenceLifecycleRepository.lockContext(e.evidenceContextId);
        contexts.requireMutable(ctx);
        return ctx;
    }

    public boolean conflictingGrant(EligibilityEvaluation e) {
        return e.trainingSourceJson != null ? decisions.conflictingStudentAward(e.studentId, e.semesterId, e.scopeCode, e.roundId)
                : decisions.conflictingAward(e.processId, e.semesterId, e.scopeCode, e.roundId);
    }

    public void source(EligibilityEvaluation e) {
        var ctx = context(e);
        var root = contexts.intakeRepository.root(ctx.rootId);
        if (!Objects.equals(e.applicationId, root.id) || e.benefitId != null || e.updateSubmissionId != null
                || e.processId != null && !Objects.equals(e.processId, root.processId) || !ctx.semesterId.equals(e.semesterId)
                || !ctx.policyVersionId.equals(e.policyVersionId) || !ctx.scope.equals(e.scopeCode)
                || ctx.roundId == null)
            throw conflict("EVALUATION_SOURCE_CONFLICT");
        e.processId = root.processId;
        var sub = contexts.intakeRepository.find(IntakeSubmission.class, e.submissionId);
        if (sub == null || !root.id.equals(sub.applicationId)
                || ctx.sourceSubmissionId != null && !ctx.sourceSubmissionId.equals(sub.id))
            throw conflict("EVALUATION_SOURCE_CONFLICT");
        contexts.config.requireReviewOpen(ctx.roundId);
        e.roundId = ctx.roundId;
        e.studentId = root.studentId;
        e.onlineChecklistId = null;
        if (e.processId != null && contexts.evidenceLifecycleRepository.findQuaTrinhTheoHocForEvidenceEvaluationAccessSource(e.processId)
            .isEmpty())
            throw conflict("EVALUATION_SOURCE_CONFLICT");
        if (e.statusHistoryId != null && contexts.evidenceLifecycleRepository
            .findLichSuTrangThaiSvForEvidenceEvaluationAccessSource(e.statusHistoryId, e.processId, e.semesterId)
            .isEmpty())
            throw conflict("EVALUATION_SOURCE_CONFLICT");
        e.observedAt = (OffsetDateTime) contexts.intakeRepository.student(root.studentId).get("observedAt");
        e.ruleVersion = Objects.toString(contexts.config.policy(ctx.policyVersionId).get("ruleVersion"), null);
    }

    public EvidenceConfirmation proof(EligibilityEvaluation e, long document, long confirmation) {
        var v = contexts.evidenceLifecycleRepository.find(EvidenceConfirmation.class, confirmation);
        if (!Boolean.TRUE.equals(v.finalized) || !"satisfied".equals(v.result) || !v.documentId.equals(document)
                || contexts.evidenceLifecycleRepository
                    .findNghiaVuMinhChungForEvidenceEvaluationAccessProof(e.evidenceContextId, confirmation)
                    .isEmpty())
            throw conflict("EVALUATION_SOURCE_CONFLICT");
        return v;
    }

    public boolean matchesRequirement(EvidenceConfirmation v, Map<String, Object> req) {
        var doc = contexts.intakeRepository.find(IntakeDocument.class, v.documentId);
        if (doc.requirementId.toString().equals(req.get("id")))
            return true;
        return contexts.evidenceLifecycleRepository.requirementType(Long.parseLong(req.get("id").toString()), v.typeId);
    }

    public void ready(EligibilityEvaluation e) {
        var ctx = contexts.evidenceLifecycleRepository.find(EvidenceContext.class, e.evidenceContextId);
        var duties = contexts.evidenceLifecycleRepository.duties(ctx.id);
        if (!"confirmed".equals(e.status) && !"draft".equals(e.status))
            throw conflict("EVALUATION_NOT_READY");
        var requests = contexts.evidenceLifecycleRepository.requests(ctx.id);
        if (requests.stream().anyMatch(s -> SupplementRules.ACTIVE.contains(s.status)))
            throw conflict("SUPPLEMENT_NOT_READY");
        if (duties.stream().anyMatch(d -> !Set.of("satisfied", "unsatisfied").contains(d.status)))
            throw conflict("EVALUATION_NOT_READY");
        if (!"dat".equals(e.result)) {
            if (!"khong_dat".equals(e.result) || e.reason == null || e.reason.isBlank()
                    || !evaluationRepository.children(EligibilityPeriod.class, e.id).isEmpty()
                    || duties.stream().noneMatch(d -> "unsatisfied".equals(d.status))
                            && evaluationRepository.children(EligibilityCriterion.class, e.id)
                                .stream()
                                .noneMatch(v -> "khong_dat".equals(v.result) && v.note != null && !v.note.isBlank())
                            && !conflictingGrant(e))
                throw conflict("EVALUATION_NOT_READY");
            return;
        }
        var policy = contexts.config.policy(e.policyVersionId);
        var criteria = evaluationRepository.children(EligibilityCriterion.class, e.id);
        if (!EvaluationRules.ageReady(contexts.config.policyCode(e.policyVersionId), e.birthDateUsed,
                e.ageReferenceDate))
            throw conflict("EVALUATION_NOT_READY");
        for (var definition : IntakeConfiguration.list(policy, "criteria")) {
            if (!Boolean.TRUE.equals(definition.get("required")))
                continue;
            var result = criteria.stream()
                .filter(x -> x.criterionId.toString().equals(definition.get("id")))
                .findFirst()
                .orElse(null);
            if (result == null || !"dat".equals(result.result)
                    && !("khong_ap_dung".equals(result.result) && Boolean.TRUE.equals(definition.get("conditional"))
                            && result.note != null && !result.note.isBlank()))
                throw conflict("EVALUATION_NOT_READY");
        }
        var term = contexts.evidenceLifecycleRepository.findHocKyForEvidenceEvaluationAccessReady(e.semesterId);
        EvaluationRules.Interval window;
        if (e.trainingSourceJson != null) {
            training.requireProgram(e.studentId, e.programId);
            window = EvaluationRules.window(contexts.config.policyCode(e.policyVersionId), policy, term,
                    training.snapshot(e.trainingSourceJson), training.resolution(e.trainingResolutionJson));
        }
        else {
            var process = contexts.evidenceLifecycleRepository.findQuaTrinhTheoHocForEvidenceEvaluationAccessReady(e.processId);
            window = EvaluationRules.window(contexts.config.policyCode(e.policyVersionId), policy, term, process);
        }
        var periods = evaluationRepository.children(EligibilityPeriod.class, e.id);
        if (periods.isEmpty() || e.timeEvidence == null || e.timeEvidence.isBlank())
            throw conflict("EVALUATION_NOT_READY");
        EvaluationRules.periods(periods.stream().map(p -> new EvaluationRules.Interval(p.from, p.to)).toList(),
                window.from(), window.to());
        var uses = evaluationRepository.children(EligibilityEvidence.class, e.id);
        if (uses.isEmpty())
            throw conflict("EVALUATION_NOT_READY");
        for (var use : uses) {
            if (use.evidenceConfirmationId == null || !"dat".equals(use.result))
                throw conflict("EVALUATION_NOT_READY");
            var v = proof(e, use.documentId, use.evidenceConfirmationId);
            if (!Boolean.TRUE.equals(v.finalized))
                throw conflict("EVIDENCE_SOURCE_CONFLICT");
        }
        for (var period : periods)
            for (var group : IntakeConfiguration.list(policy, "documentGroups")) {
                int count = 0;
                for (var req : IntakeConfiguration.list(group, "documents")) {
                    if (uses.stream().anyMatch(use -> {
                        var v = contexts.evidenceLifecycleRepository.find(EvidenceConfirmation.class,
                                use.evidenceConfirmationId);
                        return matchesRequirement(v, req)
                                && EvidenceLifecycleRules.covers(v.proofFrom, v.proofUntil, period.from, period.to)
                                && EvidenceLifecycleRules.covers(use.from, use.to, period.from, period.to)
                                && (v.expiresOn == null || !v.expiresOn.isBefore(period.to));
                    }))
                        count++;
                }
                if (count < ((Number) group.get("minimumRequired")).intValue())
                    throw conflict("EVIDENCE_PERIOD_NOT_COVERED");
            }
    }

}
