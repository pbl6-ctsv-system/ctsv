package pbl6.ctsv.mghp.service.evidence;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import pbl6.ctsv.foundation.api.FoundationAccess.Identity;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;
import pbl6.ctsv.mghp.entity.evidence.EvidenceConfirmation;
import pbl6.ctsv.mghp.entity.evidence.EvidenceConfirmationBasis;
import pbl6.ctsv.mghp.entity.evidence.EvidenceContext;
import pbl6.ctsv.mghp.entity.evidence.EvidenceDuty;
import pbl6.ctsv.mghp.entity.intake.IntakeDocument;
import pbl6.ctsv.mghp.entity.intake.IntakeDocumentCheck;
import pbl6.ctsv.mghp.entity.intake.IntakeSubmission;
import pbl6.ctsv.mghp.entity.intake.IntakeSupplementItem;
import pbl6.ctsv.mghp.repository.evidence.EvidenceLifecycleRepository;
import pbl6.ctsv.mghp.repository.intake.IntakeRepository;
import pbl6.ctsv.mghp.service.intake.SupplementService;
import pbl6.ctsv.mghp.validator.evidence.EvidenceLifecycleRules;

import static pbl6.ctsv.mghp.HandlerException.IntakeProblem.*;
import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class EvidenceVerificationService {

    public final EvidenceRequestService requests;

    public final EvidenceContextService contexts;

    public final IntakeRepository intakeRepository;

    public final EvidenceLifecycleRepository evidenceLifecycleRepository;

    public EvidenceVerificationService(EvidenceRequestService requests) {
        this.requests = requests;
        this.contexts = requests.contexts;
        this.intakeRepository = requests.intakeRepository;
        this.evidenceLifecycleRepository = requests.evidenceLifecycleRepository;
    }

    public IntakeSupplementItem lock(Identity actor, long id, String tag) {
        var x = intakeRepository.find(IntakeSupplementItem.class, id);
        if (x == null || x.evidenceDutyId == null)
            throw missing();
        var s = requests.writable(actor, x.supplementId, tag);
        if (!"responded".equals(s.status)
                || x.result != null && EvidenceLifecycleRules.FINAL_RESULTS.contains(x.result))
            throw conflict("SUPPLEMENT_STATE_CONFLICT");
        return x;
    }

    public ApplicationDetail check(Identity actor, long id, JsonNode n, String tag) {
        shape(n, List.of("kind", "result", "note"));
        var x = lock(actor, id, tag);
        if (x.responseDocumentId == null)
            throw conflict("EVIDENCE_CHECKS_INCOMPLETE");
        String kind = SupplementService.choice(n, "kind", EvidenceLifecycleRules.CHECK_KINDS),
                result = SupplementService.choice(n, "result",
                        Set.of("pass", "fail", "needs_verification", "not_applicable"));
        var previous = intakeRepository
            .children(IntakeDocumentCheck.class, "documentId", x.responseDocumentId, "id desc")
            .stream()
            .filter(v -> kind.equals(v.kind))
            .findFirst()
            .orElse(null);
        var v = new IntakeDocumentCheck();
        v.documentId = x.responseDocumentId;
        v.kind = kind;
        v.result = result;
        v.note = text(n.get("note"), "note", 4000, false);
        v.actorId = actor.userId();
        v.checkedAt = contexts.now();
        v.previousId = previous == null ? null : previous.id;
        intakeRepository.save(v);
        var s = intakeRepository.supplement(x.supplementId);
        evidenceLifecycleRepository.touch(s);
        return requests.view(s);
    }

    public ApplicationDetail confirm(Identity actor, long id, JsonNode n, String tag) {
        shape(n, List.of("result", "reason", "expiryKind", "issuedOn", "expiresOn", "proofFrom", "proofUntil",
                "checkIds", "sourceConfirmationId"));
        var x = lock(actor, id, tag);
        var s = intakeRepository.supplement(x.supplementId);
        var duty = evidenceLifecycleRepository.find(EvidenceDuty.class, x.evidenceDutyId);
        var context = evidenceLifecycleRepository.find(EvidenceContext.class, s.evidenceContextId);
        String result = SupplementService.choice(n, "result", Set.of("satisfied", "unsatisfied"));
        String reason = text(n.get("reason"), "reason", 4000, !result.equals("satisfied"));
        if (x.responseDocumentId == null) {
            if (!result.equals("unsatisfied"))
                throw conflict("EVIDENCE_CHECKS_INCOMPLETE");
            x.result = result;
            x.reviewerId = actor.userId();
            x.reviewedAt = contexts.now();
            duty.status = result;
            evidenceLifecycleRepository.touch(s);
            contexts.audit(context, s, duty.id, actor, "EL_MISSING_UNSATISFIED", reason, null, null,
                    s.contentRevisionId);
            return requests.view(s);
        }
        var document = intakeRepository.find(IntakeDocument.class, x.responseDocumentId);
        var submission = intakeRepository.find(IntakeSubmission.class, document.versionId);
        if (!Objects.equals(submission.supplementId, s.id) || !Objects.equals(submission.evidenceContextId, context.id)
                || !Objects.equals(document.evidenceTypeId, duty.typeId)
                || !Objects.equals(document.evidenceSubject, duty.subject))
            throw conflict("EVIDENCE_SOURCE_CONFLICT");
        var v = new EvidenceConfirmation();
        v.documentId = document.id;
        v.submissionId = document.versionId;
        v.contextId = context.id;
        v.itemId = x.id;
        v.typeId = duty.typeId;
        v.subject = duty.subject;
        v.result = result;
        v.reason = reason;
        v.expiryKind = SupplementService.choice(n, "expiryKind", Set.of("dated", "none", "unknown"));
        v.issuedOn = date(n.get("issuedOn"), "issuedOn", false);
        v.expiresOn = date(n.get("expiresOn"), "expiresOn", false);
        v.proofFrom = date(n.get("proofFrom"), "proofFrom", false);
        v.proofUntil = date(n.get("proofUntil"), "proofUntil", false);
        EvidenceLifecycleRules.dates(v.expiryKind, v.expiresOn, v.proofFrom, v.proofUntil);
        if (v.issuedOn != null && v.expiresOn != null && v.issuedOn.isAfter(v.expiresOn))
            throw invalid("issuedOn");
        var ids = array(n.get("checkIds"), "checkIds", false).stream().map(a -> id(a, "checkIds")).toList();
        if (ids.size() > 5 || new HashSet<>(ids).size() != ids.size())
            throw invalid("checkIds");
        var checks = ids.stream().map(a -> evidenceLifecycleRepository.find(IntakeDocumentCheck.class, a)).toList();
        for (var check : checks) {
            if (!document.id.equals(check.documentId))
                throw invalid("checkIds");
            if (!evidenceLifecycleRepository
                .findKetQuaKiemTraGiayToForEvidenceVerificationConfirm(document.id, check.kind, check.id)
                .isEmpty())
                throw conflict("EVIDENCE_CHECKS_INCOMPLETE");
        }
        var rule = contexts.parse(duty.rules);
        boolean hard = rule.path("hardCopy").asBoolean();
        if (result.equals("satisfied")) {
            if (!EvidenceLifecycleRules.checksReady(document.id, hard,
                    checks.stream()
                        .map(a -> new EvidenceLifecycleRules.Check(a.id, a.documentId, a.kind, a.result))
                        .toList()))
                throw conflict("EVIDENCE_CHECKS_INCOMPLETE");
            var term = evidenceLifecycleRepository.findHocKyForEvidenceVerificationConfirm(context.semesterId);
            var start = (LocalDate) term.get("starts");
            var end = (LocalDate) term.get("ends");
            if (!EvidenceLifecycleRules.covers(v.proofFrom, v.proofUntil, start, end)
                    || v.expiresOn != null && v.expiresOn.isBefore(end) || v.expiryKind.equals("unknown"))
                throw conflict("EVIDENCE_PERIOD_NOT_COVERED");
        }
        v.sourceId = nullableId(n, "sourceConfirmationId");
        if (v.sourceId != null) {
            var old = evidenceLifecycleRepository.find(EvidenceConfirmation.class, v.sourceId);
            if (!"satisfied".equals(old.result) || !old.typeId.equals(duty.typeId) || !old.subject.equals(duty.subject)
                    || !evidenceLifecycleRepository.find(EvidenceContext.class, old.contextId).rootId
                        .equals(context.rootId)
                    || !Objects.equals(document.sourceDocumentId, old.documentId))
                throw invalid("sourceConfirmationId");
        }
        v.rules = duty.rules;
        v.actorId = actor.userId();
        v.at = contexts.now();
        v.dutyId = duty.id;
        v.finalized = false;
        evidenceLifecycleRepository.save(v);
        for (var check : checks) {
            var b = new EvidenceConfirmationBasis();
            b.confirmationId = v.id;
            b.documentId = document.id;
            b.checkId = check.id;
            b.kind = check.kind;
            evidenceLifecycleRepository.save(b);
        }
        evidenceLifecycleRepository.flush();
        v.finalized = true;
        evidenceLifecycleRepository.flush();
        x.result = result;
        x.reviewerId = actor.userId();
        x.reviewedAt = contexts.now();
        duty.status = result;
        duty.confirmationId = v.id;
        evidenceLifecycleRepository.touch(s);
        contexts.audit(context, s, duty.id, actor, "EL_VERIFY_FINAL",
                reason == null ? "Giấy đã được xác minh cho học kỳ đang xử lý." : reason, null, null,
                s.contentRevisionId);
        return requests.view(s);
    }

}
