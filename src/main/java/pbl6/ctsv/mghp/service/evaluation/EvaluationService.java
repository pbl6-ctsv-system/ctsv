package pbl6.ctsv.mghp.service.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import pbl6.ctsv.foundation.api.FoundationAccess.Identity;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;
import pbl6.ctsv.mghp.entity.evaluation.EligibilityCriterion;
import pbl6.ctsv.mghp.entity.evaluation.EligibilityEvaluation;
import pbl6.ctsv.mghp.entity.evaluation.EligibilityEvidence;
import pbl6.ctsv.mghp.entity.evaluation.EligibilityPeriod;
import pbl6.ctsv.mghp.entity.intake.IntakeDocument;
import pbl6.ctsv.mghp.entity.intake.IntakeDocumentCheck;
import pbl6.ctsv.mghp.entity.intake.IntakeSubmission;
import pbl6.ctsv.mghp.repository.evaluation.EvaluationRepository;
import pbl6.ctsv.mghp.repository.intake.IntakeRepository;
import pbl6.ctsv.mghp.repository.intake.OnlineChecklistRepository;
import pbl6.ctsv.mghp.service.evidence.EvidenceEvaluationAccess;
import pbl6.ctsv.mghp.service.intake.ApplicationReads;
import pbl6.ctsv.mghp.service.round.IntakeConfiguration;
import pbl6.ctsv.mghp.validator.evaluation.EvaluationRules;
import pbl6.ctsv.mghp.validator.evaluation.ReviewLifecycleRules;

import static pbl6.ctsv.mghp.HandlerException.IntakeProblem.*;
import static pbl6.ctsv.mghp.mapper.intake.IntakeMapping.*;
import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class EvaluationService {

    public static final List<String> FIELDS = List.of("applicationId", "submissionId", "benefitId",
            "updateSubmissionId", "processId", "semesterId", "policyVersionId", "scopeCode", "result", "reason",
            "timeEvidence", "ageReferenceDate", "birthDateUsed", "statusHistoryId", "criteria", "evidence",
            "eligiblePeriods", "trainingResolution");

    private final EvaluationRepository evaluationRepository;

    private final IntakeRepository intakeRepository;

    private final IntakeConfiguration config;

    private final ObjectMapper json;

    private final Clock clock;

    private final OnlineChecklistRepository checklists;

    private final EvidenceEvaluationAccess evidenceSource;
    private final pbl6.ctsv.mghp.service.source.MghpTrainingSourceService training;

    public EvaluationService(EvaluationRepository evaluationRepository, IntakeRepository intakeRepository,
            IntakeConfiguration config, ObjectMapper json, Clock clock, OnlineChecklistRepository checklists,
            EvidenceEvaluationAccess evidenceSource, pbl6.ctsv.mghp.service.source.MghpTrainingSourceService training) {
        this.evidenceSource = evidenceSource;
        this.evaluationRepository = evaluationRepository;
        this.intakeRepository = intakeRepository;
        this.config = config;
        this.json = json;
        this.clock = clock;
        this.checklists = checklists;
        this.training = training;
    }

    public ApplicationDetail read(long id) {
        return view(evaluationRepository.evaluation(id));
    }

    private EligibilityEvaluation parse(JsonNode b) {
        var e = new EligibilityEvaluation();
        if (b.has("evidenceContextId")) {
            e.evidenceContextId = id(b.get("evidenceContextId"), "evidenceContextId");
            var legacy = b.deepCopy();
            ((ObjectNode) legacy).remove("evidenceContextId");
            shape(legacy, FIELDS);
        }
        else
            shape(b, FIELDS);
        e.applicationId = nullableId(b, "applicationId");
        e.submissionId = nullableId(b, "submissionId");
        e.benefitId = nullableId(b, "benefitId");
        e.updateSubmissionId = nullableId(b, "updateSubmissionId");
        if (e.applicationId != null ? (e.submissionId == null || e.benefitId != null || e.updateSubmissionId != null)
                : (e.benefitId == null || e.submissionId != null))
            throw invalid("source");
        e.processId = nullableId(b, "processId");
        e.sisSourceRequested = e.processId == null || b.hasNonNull("trainingResolution");
        e.trainingResolutionJson = training.encode(training.resolution(b.get("trainingResolution")));
        e.semesterId = id(b.get("semesterId"), "semesterId");
        e.policyVersionId = id(b.get("policyVersionId"), "policyVersionId");
        e.scopeCode = text(b.get("scopeCode"), "scopeCode", 128, true);
        e.result = text(b.get("result"), "result", 128, false);
        if (e.result != null && !EvaluationRules.RESULTS.contains(e.result))
            throw invalid("result");
        e.reason = text(b.get("reason"), "reason", 16000, false);
        e.timeEvidence = text(b.get("timeEvidence"), "timeEvidence", 16000, false);
        e.ageReferenceDate = date(b.get("ageReferenceDate"), "ageReferenceDate", false);
        e.birthDateUsed = date(b.get("birthDateUsed"), "birthDateUsed", false);
        e.statusHistoryId = nullableId(b, "statusHistoryId");
        return e;
    }

    private void source(EligibilityEvaluation e) {
        if (e.evidenceContextId != null) {
            evidenceSource.source(e);
            var root = intakeRepository.root(e.applicationId);
            if (e.sisSourceRequested || e.trainingSourceJson != null || root.processId == null)
                captureTraining(e, training.program(root.programId, root.processId));
            return;
        }
        var policy = config.policy(e.policyVersionId);
        if (!Objects.equals(policy.get("scopeCode"), e.scopeCode))
            throw conflict("EVALUATION_SOURCE_CONFLICT");
        Long sourceSubmission;
        Long originalProgram = null;
        if (e.applicationId != null) {
            var root = intakeRepository.root(e.applicationId);
            var sub = intakeRepository.find(IntakeSubmission.class, e.submissionId);
            if (sub == null || !root.id.equals(sub.applicationId)
                    || e.processId != null && !Objects.equals(root.processId, e.processId)
                    || !Objects.equals(root.policyId.toString(), policy.get("policyId")))
                throw conflict("EVALUATION_SOURCE_CONFLICT");
            e.processId = root.processId;
            if (e.sisSourceRequested || e.trainingSourceJson != null || root.processId == null)
                originalProgram = training.program(root.programId, root.processId);
            if (!intakeRepository.versions(root.id).getFirst().id.equals(sub.id))
                throw conflict("EVALUATION_SOURCE_CONFLICT");
            if (evaluationRepository.findHocKyDeNghiForEvaluationSource(sub.id, e.semesterId, e.policyVersionId)
                .isEmpty())
                throw conflict("EVALUATION_SOURCE_CONFLICT");
            if (!ReviewLifecycleRules.canEvaluate(root.status, intakeRepository.terminalReview(root.id)))
                throw conflict("EVALUATION_SOURCE_CONFLICT");
            e.onlineChecklistId = checklists.approved(root.id, sub.id, e.policyVersionId).id;
            e.studentId = root.studentId;
            e.roundId = sub.roundId == null ? root.roundId : sub.roundId;
            sourceSubmission = sub.id;
        }
        else {
            var benefit = evaluationRepository.benefit(e.benefitId);
            if (e.processId != null && !Objects.equals(benefit.processId, e.processId)
                    || !Objects.equals(benefit.policyId.toString(), policy.get("policyId"))
                    || !benefit.scopeCode.equals(e.scopeCode))
                throw conflict("EVALUATION_SOURCE_CONFLICT");
            e.processId = benefit.processId;
            if (e.sisSourceRequested || e.trainingSourceJson != null || benefit.processId == null)
                originalProgram = training.program(benefit.programId, benefit.processId);
            e.studentId = benefit.studentId;
            sourceSubmission = benefit.submissionId;
            if (e.updateSubmissionId != null) {
                var update = intakeRepository.find(IntakeSubmission.class, e.updateSubmissionId);
                if (update == null || !e.benefitId.equals(update.benefitId)
                        || !Objects.equals(intakeRepository.root(update.applicationId).processId, e.processId)
                        || !Objects.equals(update.policyVersionId, e.policyVersionId)
                        || evaluationRepository
                            .findHocKyDeNghiForEvaluationSource2(update.id, e.semesterId, e.policyVersionId)
                            .isEmpty())
                    throw conflict("EVALUATION_SOURCE_CONFLICT");
                sourceSubmission = update.id;
                e.roundId = update.roundId;
            }
        }
        if (e.roundId != null) {
            if (e.applicationId != null)
                config.requireHardCopyOpen(e.roundId);
            else
                config.requireReviewOpen(e.roundId);
        }
        boolean sis = e.sisSourceRequested || e.trainingSourceJson != null || e.processId == null;
        if (sis) {
            captureTraining(e, originalProgram);
        }
        else {
            var process = evaluationRepository.findQuaTrinhTheoHocForEvaluationSource(e.processId);
            if (!Objects.equals(process.get("student"), e.studentId))
                throw conflict("EVALUATION_SOURCE_CONFLICT");
        }
        evaluationRepository.findHocKyForEvaluationSource(e.semesterId);
        if (e.statusHistoryId != null && evaluationRepository
            .findLichSuTrangThaiSvForEvaluationSource(e.statusHistoryId, e.processId, e.semesterId)
            .isEmpty())
            throw conflict("EVALUATION_SOURCE_CONFLICT");
        e.observedAt = (OffsetDateTime) intakeRepository.student(e.studentId).get("observedAt");
        e.ruleVersion = (String) policy.get("ruleVersion");
    }

    private void captureTraining(EligibilityEvaluation evaluation, Long originalProgram) {
        var observed = training.capture(evaluation.studentId, evaluation.semesterId);
        if (observed.program() == null || originalProgram == null)
            throw new IntakeProblem(409, "SIS_SOURCE_INCOMPLETE", "programId");
        long programId = Long.parseLong(observed.program().id());
        if (originalProgram.longValue() != programId)
            throw conflict("EVALUATION_SOURCE_CONFLICT");
        if (evaluation.id != null && evaluation.trainingSourceJson != null
                && !training.snapshot(evaluation.trainingSourceJson).sourceReference().equals(observed.sourceReference()))
            throw new IntakeProblem(409, "SIS_SOURCE_CHANGED", "trainingSource");
        var resolution = training.resolution(evaluation.trainingResolutionJson);
        if (resolution != null && resolution.evidenceDocumentId() != null) {
            var document = intakeRepository.find(IntakeDocument.class, Long.parseLong(resolution.evidenceDocumentId()));
            var submission = document == null ? null : intakeRepository.find(IntakeSubmission.class, document.versionId);
            Long allowedRoot = evaluation.applicationId;
            if (allowedRoot == null && evaluation.benefitId != null) {
                var benefit = evaluationRepository.benefit(evaluation.benefitId);
                var base = intakeRepository.find(IntakeSubmission.class, benefit.submissionId);
                allowedRoot = base.applicationId;
            }
            if (submission == null || !Objects.equals(allowedRoot, submission.applicationId))
                throw conflict("EVALUATION_SOURCE_CONFLICT");
        }
        evaluation.programId = programId;
        evaluation.trainingSourceJson = training.encode(observed);
    }

    public boolean hasSisSource(long evaluationId) {
        var evaluation = evaluationRepository.evaluation(evaluationId);
        return evaluation.trainingSourceJson != null || evaluation.processId == null;
    }

    private void lockChain(EligibilityEvaluation e) {
        intakeRepository.lockOperation(UUID.nameUUIDFromBytes(
                ("evaluation:" + (e.applicationId != null ? "app:" + e.applicationId : "benefit:" + e.benefitId) + ":"
                        + e.semesterId + ":" + e.policyVersionId + ":" + e.scopeCode)
                    .getBytes(StandardCharsets.UTF_8)));
    }

    public ApplicationDetail create(Identity actor, JsonNode body) {
        config.lockWrites();
        var e = parse(body);
        if (e.evidenceContextId == null && e.benefitId != null)
            throw new IntakeProblem(410, "EVIDENCE_UPDATE_WORKFLOW_MOVED", "request");
        source(e);
        lockChain(e);
        if (!evaluationRepository.chain(e).isEmpty())
            throw conflict("EVALUATION_SOURCE_CONFLICT");
        e.revision = 1;
        e.status = "draft";
        e.current = false;
        evaluationRepository.save(e);
        children(actor, e, body);
        evaluationRepository.audit(actor.userId(), "create_evaluation", "evaluation", e.id, e.reason);
        evaluationRepository.touch(e);
        touchParent(e);
        return view(e);
    }

    public ApplicationDetail update(Identity actor, long id, JsonNode body, String tag) {
        config.lockWrites();
        var incoming = parse(body);
        config.lockWrites();
        var e = locked(id);
        ApplicationReads.matchTag(view(e).tag(), tag);
        if (!"draft".equals(e.status))
            throw conflict("EVALUATION_IMMUTABLE");
        incoming.sisSourceRequested |= e.trainingSourceJson != null;
        source(incoming);
        if (!sameSource(e, incoming))
            throw conflict("EVALUATION_SOURCE_CONFLICT");
        e.submissionId = incoming.submissionId;
        e.updateSubmissionId = incoming.updateSubmissionId;
        e.result = incoming.result;
        e.reason = incoming.reason;
        e.timeEvidence = incoming.timeEvidence;
        e.ageReferenceDate = incoming.ageReferenceDate;
        e.birthDateUsed = incoming.birthDateUsed;
        e.statusHistoryId = incoming.statusHistoryId;
        e.observedAt = incoming.observedAt;
        e.onlineChecklistId = incoming.onlineChecklistId;
        e.programId = incoming.programId;
        e.trainingSourceJson = incoming.trainingSourceJson;
        e.trainingResolutionJson = incoming.trainingResolutionJson;
        evaluationRepository.replaceChildren(e);
        children(actor, e, body);
        evaluationRepository.audit(actor.userId(), "update_evaluation", "evaluation", e.id, e.reason);
        evaluationRepository.touch(e);
        touchParent(e);
        return view(e);
    }

    private boolean sameSource(EligibilityEvaluation a, EligibilityEvaluation b) {
        return Objects.equals(a.evidenceContextId, b.evidenceContextId)
                && Objects.equals(a.applicationId, b.applicationId) && Objects.equals(a.benefitId, b.benefitId)
                && Objects.equals(a.processId, b.processId) && a.semesterId.equals(b.semesterId)
                && a.policyVersionId.equals(b.policyVersionId) && a.scopeCode.equals(b.scopeCode);
    }

    private EligibilityEvaluation locked(long id) {
        config.lockWrites();
        var fields = evaluationRepository.findDanhGiaDieuKienForEvaluationLocked(id);
        if (fields.get("evidenceContext") instanceof Long ctx) {
            var e = evaluationRepository.evaluation(id);
            evidenceSource.context(e);
            if (e.roundId != null)
                config.requireReviewOpen(e.roundId);
            lockChain(e);
            return e;
        }
        if (fields.get("app") instanceof Long root) {
            var application = intakeRepository.root(root);
            if (intakeRepository.terminalReview(root))
                throw conflict("EVALUATION_IMMUTABLE");
            if (!ReviewLifecycleRules.canEvaluate(application.status, false))
                throw conflict("EVALUATION_SOURCE_CONFLICT");
        }
        else
            evaluationRepository.benefit((Long) fields.get("benefit"));
        var e = evaluationRepository.evaluation(id);
        if (e.roundId != null) {
            if (e.applicationId != null)
                config.requireHardCopyOpen(e.roundId);
            else
                config.requireReviewOpen(e.roundId);
        }
        lockChain(e);
        return e;
    }

    private void touchParent(EligibilityEvaluation e) {
        if (e.evidenceContextId != null)
            return;
        if (e.applicationId != null) {
            var root = intakeRepository.root(e.applicationId);
            intakeRepository.change(root, root.status, clock.instant().atOffset(ZoneOffset.UTC), null);
        }
        else
            evaluationRepository.updateQuyenHuongForEvaluationTouchParent(e.benefitId);
    }

    private void children(Identity actor, EligibilityEvaluation e, JsonNode b) {
        if (e.evidenceContextId == null && e.applicationId != null
                && !array(b.get("criteria"), "criteria", false).isEmpty())
            throw invalid("criteria");
        var now = clock.instant().atOffset(ZoneOffset.UTC);
        var ids = new HashMap<Long, Long>();
        for (var c : array(b.get("criteria"), "criteria", false)) {
            shape(c, List.of("criterionId", "result", "reasonCode", "note"));
            var r = new EligibilityCriterion();
            r.evaluationId = e.id;
            r.criterionId = id(c.get("criterionId"), "criterionId");
            if (ids.containsKey(r.criterionId)
                    || evaluationRepository.findTieuChiChinhSachForEvaluationChildren(r.criterionId, e.policyVersionId)
                        .isEmpty())
                throw invalid("criterionId");
            r.result = choice(c, "result", EvaluationRules.CRITERIA);
            r.reasonCode = text(c.get("reasonCode"), "reasonCode", 2000, false);
            r.note = text(c.get("note"), "note", 4000, false);
            r.actor = actor.userId();
            r.at = now;
            evaluationRepository.save(r);
            ids.put(r.criterionId, r.id);
        }
        Long sub = e.submissionId != null ? e.submissionId : e.updateSubmissionId != null ? e.updateSubmissionId
                : evaluationRepository.benefit(e.benefitId).submissionId;
        var used = new HashSet<String>();
        for (var item : array(b.get("evidence"), "evidence", false)) {
            if (e.evidenceContextId == null)
                shape(item, List.of("documentId", "criterionId", "from", "to", "result", "reason"));
            else
                shape(item, List.of("documentId", "criterionId", "from", "to", "result", "reason", "confirmationId"));
            var r = new EligibilityEvidence();
            r.evaluationId = e.id;
            r.documentId = id(item.get("documentId"), "documentId");
            Long criterion = nullableId(item, "criterionId");
            if (criterion != null && !ids.containsKey(criterion))
                throw invalid("criterionId");
            r.criterionResultId = ids.get(criterion);
            if (!used.add(r.documentId + ":" + criterion))
                throw invalid("evidence");
            if (e.evidenceContextId != null) {
                r.evidenceConfirmationId = id(item.get("confirmationId"), "confirmationId");
                evidenceSource.proof(e, r.documentId, r.evidenceConfirmationId);
            }
            else if (sub == null
                    || evaluationRepository.findGiayToHoSoForEvaluationChildren(r.documentId, sub, e.policyVersionId)
                        .isEmpty())
                throw conflict("EVALUATION_SOURCE_CONFLICT");
            r.from = date(item.get("from"), "from", false);
            r.to = date(item.get("to"), "to", false);
            if (r.from != null && r.to != null && r.from.isAfter(r.to))
                throw invalid("evidence");
            r.result = choice(item, "result", EvaluationRules.EVIDENCE);
            r.reason = text(item.get("reason"), "reason", 4000, false);
            if (!"dat".equals(r.result) && (r.reason == null || r.reason.isBlank()))
                throw invalid("reason");
            r.actor = actor.userId();
            r.at = now;
            evaluationRepository.save(r);
        }
        var intervals = new ArrayList<EvaluationRules.Interval>();
        for (var item : array(b.get("eligiblePeriods"), "eligiblePeriods", false)) {
            shape(item, List.of("from", "to", "evidence"));
            var r = new EligibilityPeriod();
            r.evaluationId = e.id;
            r.from = date(item.get("from"), "from", true);
            r.to = date(item.get("to"), "to", true);
            r.evidence = text(item.get("evidence"), "evidence", 16000, true);
            intervals.add(new EvaluationRules.Interval(r.from, r.to));
            r.actor = actor.userId();
            r.at = now;
            evaluationRepository.save(r);
        }
        if (!intervals.isEmpty())
            EvaluationRules.periods(intervals, LocalDate.of(1, 1, 1), LocalDate.of(9999, 12, 31));
        evaluationRepository.flush();
    }

    public static String choice(JsonNode b, String key, Set<String> allowed) {
        String v = text(b.get(key), key, 128, true);
        if (!allowed.contains(v))
            throw invalid(key);
        return v;
    }

    public ApplicationDetail confirm(Identity actor, long id, String reason, String tag) {
        var e = locked(id);
        ApplicationReads.matchTag(view(e).tag(), tag);
        if (!"draft".equals(e.status))
            throw conflict("EVALUATION_IMMUTABLE");
        if ((e.applicationId == null || !"dat".equals(e.result)) && (reason == null || reason.isBlank()))
            throw invalid("reason");
        source(e);
        readyForConfirmation(e);
        var chain = evaluationRepository.chain(e);
        if (!chain.getLast().id.equals(e.id))
            throw conflict("EVALUATION_CHAIN_CONFLICT");
        for (var old : chain)
            if (Boolean.TRUE.equals(old.current)) {
                evaluationRepository.updateDanhGiaDieuKienForEvaluationConfirm(old.id);
                evaluationRepository.refresh(old);
            }
        e.status = "confirmed";
        e.current = true;
        e.assessedBy = actor.userId();
        e.assessedAt = clock.instant().atOffset(ZoneOffset.UTC);
        evaluationRepository.audit(actor.userId(), "confirm_evaluation", "evaluation", e.id, reason);
        evaluationRepository.touch(e);
        touchParent(e);
        return view(e);
    }

    public ApplicationDetail revision(Identity actor, long id, String reason, String tag) {
        config.lockWrites();
        var old = locked(id);
        ApplicationReads.matchTag(view(old).tag(), tag);
        var chain = evaluationRepository.chain(old);
        if (!chain.getLast().id.equals(id) || !"confirmed".equals(old.status) || !Boolean.TRUE.equals(old.current))
            throw conflict("EVALUATION_CHAIN_CONFLICT");
        var wire = json.valueToTree(view(old).body());
        var body = json.createObjectNode();
        FIELDS.forEach(key -> body.set(key, wire.get(key)));
        if (old.evidenceContextId != null)
            body.put("evidenceContextId", old.evidenceContextId.toString());
        var next = parse(body);
        next.sisSourceRequested |= old.trainingSourceJson != null;
        source(next);
        next.previousId = old.id;
        next.revision = Math.addExact(old.revision, 1);
        next.revisionReason = reason;
        next.status = "draft";
        next.current = false;
        evaluationRepository.save(next);
        children(actor, next, body);
        evaluationRepository.audit(actor.userId(), "revise_evaluation", "evaluation", next.id, reason);
        evaluationRepository.touch(next);
        touchParent(next);
        return view(next);
    }

    public void readyForConfirmation(EligibilityEvaluation evaluation) {
        // Hard-copy acceptance may precede the entitlement dates. Source sealing still
        // requires those dates through ready(), before any Council/publication work.
        validateReadiness(evaluation, evaluation.applicationId != null);
    }

    public void ready(EligibilityEvaluation e) {
        validateReadiness(e, false);
    }

    private void validateReadiness(EligibilityEvaluation e, boolean allowPendingBenefitPeriod) {
        if (e.evidenceContextId != null) {
            evidenceSource.ready(e);
            return;
        }
        if (e.result == null
                || (e.applicationId == null || !"dat".equals(e.result)) && (e.reason == null || e.reason.isBlank()))
            throw conflict("EVALUATION_NOT_READY");
        var policy = config.policy(e.policyVersionId);
        var criteria = evaluationRepository.children(EligibilityCriterion.class, e.id);
        if (e.applicationId != null)
            checklists.requireApproved(e.onlineChecklistId, e.applicationId, e.submissionId, e.policyVersionId);
        boolean failed = false, unknown = false;
        for (var c : e.applicationId == null ? IntakeConfiguration.list(policy, "criteria")
                : List.<Map<String, Object>>of()) {
            var r = criteria.stream()
                .filter(x -> x.criterionId.toString().equals(c.get("id")))
                .findFirst()
                .orElse(null);
            boolean required = Boolean.TRUE.equals(c.get("required")),
                    conditional = Boolean.TRUE.equals(c.get("conditional"));
            if (r == null) {
                if (required)
                    throw conflict("EVALUATION_NOT_READY");
                continue;
            }
            if (!EvaluationRules.criterionReady(r.result, r.note, required, conditional))
                throw conflict("EVALUATION_NOT_READY");
            if (required) {
                failed |= "khong_dat".equals(r.result);
                unknown |= "can_xac_minh".equals(r.result) || "chua_xet".equals(r.result);
            }
        }
        boolean requiredUnresolved = unknown;
        var evidence = evaluationRepository.children(EligibilityEvidence.class, e.id);
        var periods = evaluationRepository.children(EligibilityPeriod.class, e.id);
        // Rejecting the paper dossier is an explicit, reasoned staff conclusion, not
        // invented failed criteria.
        if (e.applicationId != null && "khong_dat".equals(e.result)) {
            if (!periods.isEmpty())
                throw conflict("EVALUATION_NOT_READY");
            return;
        }
        unknown |= evidence.stream().anyMatch(x -> "can_xac_minh".equals(x.result));
        for (var group : IntakeConfiguration.list(policy, "documentGroups")) {
            int possible = 0;
            for (var requirement : IntakeConfiguration.list(group, "documents")) {
                var uses = evidence.stream()
                    .filter(x -> intakeRepository.find(IntakeDocument.class, x.documentId).requirementId.toString()
                        .equals(requirement.get("id")))
                    .toList();
                if (uses.isEmpty() || uses.stream().anyMatch(x -> !"khong_dat".equals(x.result)))
                    possible++;
            }
            failed |= possible < ((Number) group.get("minimumRequired")).intValue();
        }
        if (!"dat".equals(e.result)) {
            if (!periods.isEmpty() || evidence.isEmpty() || "khong_dat".equals(e.result) && !failed
                    || "can_xac_minh".equals(e.result) && !unknown)
                throw conflict("EVALUATION_NOT_READY");
            return;
        }
        if (failed || requiredUnresolved || !allowPendingBenefitPeriod && periods.isEmpty()
                || !periods.isEmpty() && (e.timeEvidence == null || e.timeEvidence.isBlank())
                || evidence.isEmpty()
                || !EvaluationRules.ageReady(config.policyCode(e.policyVersionId), e.birthDateUsed, e.ageReferenceDate))
            throw conflict("EVALUATION_NOT_READY");
        var term = evaluationRepository.findHocKyForEvaluationReady(e.semesterId);
        String code = config.policyCode(e.policyVersionId);
        if (e.benefitId != null) {
            var benefit = evaluationRepository.benefit(e.benefitId);
            if ("M8".equals(code) && (!"verified".equals(benefit.cycleStatus) || benefit.employmentUnitGroup == null
                    || "unverified".equals(benefit.employmentUnitGroup)))
                throw conflict("EVALUATION_NOT_READY");
            boolean updateRequired = "M4".equals(code) || "moi_hoc_ky".equals(benefit.updateMode)
                    || "M8".equals(code) && "udn_member".equals(benefit.employmentUnitGroup);
            if (updateRequired && (e.updateSubmissionId == null
                    || evaluationRepository.findHocKyDeNghiForEvaluationReady(e.updateSubmissionId, e.semesterId)
                        .isEmpty()))
                throw conflict("EVALUATION_NOT_READY");
        }
        if (e.trainingSourceJson != null) {
            training.requireProgram(e.studentId, e.programId);
        }
        var window = EvaluationRules.policyWindow(code, policy, term);
        EvaluationRules.periods(periods.stream().map(p -> new EvaluationRules.Interval(p.from, p.to)).toList(),
                window.from(), window.to());
        // Even before entitlement dates are known, every required group needs its own
        // accepted paper. Missing paper dates impose no extra limit in this assessment;
        // they never manufacture an entitlement interval or a permanent validity date.
        var periodsToCheck = new ArrayList<EligibilityPeriod>(periods);
        if (periodsToCheck.isEmpty())
            periodsToCheck.add(null);
        for (var period : periodsToCheck)
            for (var group : IntakeConfiguration.list(policy, "documentGroups")) {
                long count = 0;
                for (var requirement : IntakeConfiguration.list(group, "documents")) {
                    boolean accepted = false;
                    for (var use : evidence) {
                        if (!"dat".equals(use.result)
                                || e.applicationId == null && (use.from == null || use.to == null)
                                || use.from != null && use.to != null && use.from.isAfter(use.to)
                                || period != null && (use.from != null && use.from.isAfter(period.from)
                                        || use.to != null && use.to.isBefore(period.to)))
                            continue;
                        var doc = intakeRepository.find(IntakeDocument.class, use.documentId);
                        if (doc == null || !doc.requirementId.toString().equals(requirement.get("id"))
                                || e.applicationId != null && !Objects.equals(doc.versionId, e.submissionId))
                            continue;
                        if (period != null && doc.expiresOn != null && doc.expiresOn.isBefore(period.to))
                            continue;
                        // V2 is concluded by the staff approval itself; separate paper-check
                        // flags no longer gate this workflow. Keep the evidence/time rules above.
                        if (e.applicationId != null) {
                            accepted = true;
                            break;
                        }
                        var checks = intakeRepository.children(IntakeDocumentCheck.class, "documentId", doc.id,
                                "id desc");
                        boolean checked = true;
                        for (String kind : List.of("form", "content", "validity", "subject")) {
                            var latest = checks.stream().filter(c -> kind.equals(c.kind)).findFirst().orElse(null);
                            if (latest == null || !Set.of("pass", "not_applicable").contains(latest.result))
                                checked = false;
                        }
                        if (Boolean.TRUE.equals(requirement.get("hardCopyRequired")) && !checks.stream()
                            .filter(c -> "hard_copy".equals(c.kind))
                            .findFirst()
                            .map(c -> "received".equals(c.result))
                            .orElse(false))
                            checked = false;
                        accepted |= checked;
                    }
                    if (accepted)
                        count++;
                }
                if (count < ((Number) group.get("minimumRequired")).intValue())
                    throw conflict("EVALUATION_NOT_READY");
            }
    }

    public ApplicationDetail view(EligibilityEvaluation e) {
        evaluationRepository.flush();
        var chain = evaluationRepository.chain(e);
        var head = chain.getLast();
        var body = map("id", e.id, "revision", e.revision, "status",
                "confirmed".equals(e.status) && !Boolean.TRUE.equals(e.current) ? "superseded" : e.status, "result",
                e.result, "applicationId", e.applicationId, "submissionId", e.submissionId, "benefitId", e.benefitId,
                "updateSubmissionId", e.updateSubmissionId, "processId", e.processId, "semesterId", e.semesterId,
                "policyVersionId", e.policyVersionId, "scopeCode", e.scopeCode, "reason", e.reason, "timeEvidence",
                e.timeEvidence, "ageReferenceDate", e.ageReferenceDate, "birthDateUsed", e.birthDateUsed,
                "statusHistoryId", e.statusHistoryId, "previousEvaluationId", e.previousId, "chainHeadId", head.id,
                "assessedByUserId", e.assessedBy, "assessedAt", e.assessedAt, "sourceObservedAt", e.observedAt);
        if (e.trainingSourceJson != null) body.putAll(map("studentId", e.studentId, "programId", e.programId,
                "trainingSource", training.snapshot(e.trainingSourceJson),
                "trainingResolution", training.resolution(e.trainingResolutionJson)));
        var criteria = evaluationRepository.children(EligibilityCriterion.class, e.id);
        var lookup = new HashMap<Long, Long>();
        criteria.forEach(c -> lookup.put(c.id, c.criterionId));
        body.put("criteria", criteria.stream()
            .map(c -> map("criterionId", c.criterionId, "result", c.result, "reasonCode", c.reasonCode, "note", c.note))
            .toList());
        if (e.evidenceContextId != null)
            body.put("evidenceContextId", wire(e.evidenceContextId));
        body.put("onlineChecklistId", wire(e.onlineChecklistId));
        body.put("onlineChecklist", checklists.view(e.onlineChecklistId));
        body.put("evidence",
                evaluationRepository.children(EligibilityEvidence.class, e.id)
                    .stream()
                    .map(r -> e.evidenceContextId == null
                            ? map("documentId", r.documentId, "criterionId", lookup.get(r.criterionResultId), "from",
                                    r.from, "to", r.to, "result", r.result, "reason", r.reason)
                            : map("documentId", r.documentId, "criterionId", lookup.get(r.criterionResultId), "from",
                                    r.from, "to", r.to, "result", r.result, "reason", r.reason, "confirmationId",
                                    r.evidenceConfirmationId))
                    .toList());
        body.put("eligiblePeriods",
                evaluationRepository.children(EligibilityPeriod.class, e.id)
                    .stream()
                    .map(p -> map("from", p.from, "to", p.to, "evidence", p.evidence))
                    .toList());
        return new ApplicationDetail(body, tag("evaluation:" + e.id, e.fence, body));
    }

    public String tag(String identity, byte[] fence, Object body) {
        try {
            var d = MessageDigest.getInstance("SHA-256");
            d.update(identity.getBytes(StandardCharsets.UTF_8));
            d.update(fence);
            return "\"" + Base64.getUrlEncoder().withoutPadding().encodeToString(d.digest(json.writeValueAsBytes(body)))
                    + "\"";
        }
        catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

}
