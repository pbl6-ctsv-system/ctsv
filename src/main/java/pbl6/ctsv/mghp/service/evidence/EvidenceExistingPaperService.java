package pbl6.ctsv.mghp.service.evidence;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import pbl6.ctsv.foundation.api.FoundationAccess.Identity;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;
import pbl6.ctsv.mghp.entity.evidence.EvidenceConfirmation;
import pbl6.ctsv.mghp.entity.evidence.EvidenceConfirmationBasis;
import pbl6.ctsv.mghp.entity.evidence.EvidenceDuty;
import pbl6.ctsv.mghp.entity.intake.IntakeApplication;
import pbl6.ctsv.mghp.entity.intake.IntakeDocument;
import pbl6.ctsv.mghp.entity.intake.IntakeDocumentCheck;
import pbl6.ctsv.mghp.entity.intake.IntakeSubmission;
import pbl6.ctsv.mghp.repository.evidence.EvidenceLifecycleRepository;
import pbl6.ctsv.mghp.repository.intake.IntakeRepository;
import pbl6.ctsv.mghp.service.intake.SupplementService;
import pbl6.ctsv.mghp.validator.evidence.EvidenceLifecycleRules;

import static pbl6.ctsv.mghp.HandlerException.IntakeProblem.*;
import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class EvidenceExistingPaperService {

    public final EvidenceContextService contexts;

    public final EvidenceLifecycleRepository evidenceLifecycleRepository;

    public final IntakeRepository intakeRepository;

    public EvidenceExistingPaperService(EvidenceContextService contexts) {
        this.contexts = contexts;
        this.evidenceLifecycleRepository = contexts.evidenceLifecycleRepository;
        this.intakeRepository = contexts.intakeRepository;
    }

    public ApplicationDetail confirm(Identity actor, long dutyId, JsonNode n, String tag) {
        shape(n, List.of("documentId", "reason", "expiryKind", "issuedOn", "expiresOn", "proofFrom", "proofUntil",
                "checkIds"));
        var duty = evidenceLifecycleRepository.find(EvidenceDuty.class, dutyId);
        var ctx = contexts.writable(actor, duty.contextId, tag);
        if (!"needed".equals(duty.status) || duty.confirmationId != null)
            throw conflict("SUPPLEMENT_STATE_CONFLICT");
        var doc = evidenceLifecycleRepository.find(IntakeDocument.class, id(n.get("documentId"), "documentId"));
        var submission = evidenceLifecycleRepository.find(IntakeSubmission.class, doc.versionId);
        if (!ctx.rootId.equals(submission.applicationId) || !doc.requirementId.equals(duty.requirementId)
                && !evidenceLifecycleRepository.documentType(doc.id, duty.typeId))
            throw conflict("EVIDENCE_SOURCE_CONFLICT");
        var v = new EvidenceConfirmation();
        v.documentId = doc.id;
        v.submissionId = doc.versionId;
        v.contextId = ctx.id;
        v.dutyId = duty.id;
        v.typeId = duty.typeId;
        v.subject = duty.subject;
        v.result = "satisfied";
        v.reason = text(n.get("reason"), "reason", 4000, false);
        if (v.reason == null || v.reason.isBlank())
            v.reason = "Đã kiểm căn cứ hiện có và xác minh metadata cho học kỳ đang xử lý.";
        v.expiryKind = SupplementService.choice(n, "expiryKind", Set.of("dated", "none", "unknown"));
        v.issuedOn = date(n.get("issuedOn"), "issuedOn", false);
        v.expiresOn = date(n.get("expiresOn"), "expiresOn", false);
        v.proofFrom = date(n.get("proofFrom"), "proofFrom", true);
        v.proofUntil = date(n.get("proofUntil"), "proofUntil", true);
        EvidenceLifecycleRules.dates(v.expiryKind, v.expiresOn, v.proofFrom, v.proofUntil);
        var term = evidenceLifecycleRepository.findHocKyForEvidenceExistingPaperConfirm(ctx.semesterId);
        if (!EvidenceLifecycleRules.covers(v.proofFrom, v.proofUntil, (LocalDate) term.get("starts"),
                (LocalDate) term.get("ends"))
                || v.expiresOn != null && v.expiresOn.isBefore((LocalDate) term.get("ends"))
                || v.expiryKind.equals("unknown"))
            throw conflict("EVIDENCE_PERIOD_NOT_COVERED");
        contexts.requirePeriodicSource(ctx, duty, doc.id);
        var ids = array(n.get("checkIds"), "checkIds", true).stream().map(a -> id(a, "checkIds")).toList();
        if (ids.size() > 5 || new HashSet<>(ids).size() != ids.size())
            throw invalid("checkIds");
        var checks = ids.stream().map(a -> evidenceLifecycleRepository.find(IntakeDocumentCheck.class, a)).toList();
        for (var check : checks)
            if (!doc.id.equals(check.documentId) || !evidenceLifecycleRepository
                .findKetQuaKiemTraGiayToForEvidenceExistingPaperConfirm(doc.id, check.kind, check.id)
                .isEmpty())
                throw conflict("EVIDENCE_CHECKS_INCOMPLETE");
        if (!EvidenceLifecycleRules.checksReady(doc.id, contexts.parse(duty.rules).path("hardCopy").asBoolean(),
                checks.stream()
                    .map(x -> new EvidenceLifecycleRules.Check(x.id, x.documentId, x.kind,
                            "hard_copy".equals(x.kind) && "received".equals(x.result) ? "pass" : x.result))
                    .toList()))
            throw conflict("EVIDENCE_CHECKS_INCOMPLETE");
        var root = intakeRepository.find(IntakeApplication.class, ctx.rootId);
        long owner = ((Number) evidenceLifecycleRepository.findSinhVienForEvidenceExistingPaperConfirm(root.studentId)
            .get("owner")).longValue();
        intakeRepository.fileHash(owner, intakeRepository.fileId(doc), root);
        v.rules = duty.rules;
        v.actorId = actor.userId();
        v.at = contexts.now();
        v.finalized = false;
        evidenceLifecycleRepository.save(v);
        for (var check : checks) {
            var basis = new EvidenceConfirmationBasis();
            basis.confirmationId = v.id;
            basis.documentId = doc.id;
            basis.checkId = check.id;
            basis.kind = check.kind;
            evidenceLifecycleRepository.save(basis);
        }
        evidenceLifecycleRepository.flush();
        v.finalized = true;
        evidenceLifecycleRepository.flush();
        duty.confirmationId = v.id;
        duty.status = "satisfied";
        evidenceLifecycleRepository.touch(ctx);
        contexts.audit(ctx, null, duty.id, actor, "EL_VERIFY_EXISTING_PAPER", v.reason, null, null, null);
        return contexts.duty(actor, dutyId);
    }

}
