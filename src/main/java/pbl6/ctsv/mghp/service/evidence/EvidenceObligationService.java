package pbl6.ctsv.mghp.service.evidence;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import pbl6.ctsv.foundation.api.FoundationAccess.Identity;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;
import pbl6.ctsv.mghp.entity.evidence.EvidenceConfirmation;
import pbl6.ctsv.mghp.entity.evidence.EvidenceContext;
import pbl6.ctsv.mghp.entity.evidence.EvidenceDuty;
import pbl6.ctsv.mghp.repository.evidence.EvidenceLifecycleRepository;
import pbl6.ctsv.mghp.repository.intake.IntakeRepository;
import pbl6.ctsv.mghp.service.intake.SupplementService;
import pbl6.ctsv.mghp.validator.evidence.EvidenceLifecycleRules;

import static pbl6.ctsv.mghp.HandlerException.IntakeProblem.*;
import static pbl6.ctsv.mghp.mapper.intake.IntakeMapping.*;
import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class EvidenceObligationService {

    public final EvidenceContextService contexts;

    public final EvidenceLifecycleRepository evidenceLifecycleRepository;

    public final IntakeRepository intakeRepository;

    public EvidenceObligationService(EvidenceContextService contexts) {
        this.contexts = contexts;
        this.evidenceLifecycleRepository = contexts.evidenceLifecycleRepository;
        this.intakeRepository = contexts.intakeRepository;
    }

    public ApplicationDetail note(Identity actor, long id, JsonNode n, String tag) {
        shape(n, List.of("reason"));
        var d = evidenceLifecycleRepository.find(EvidenceDuty.class, id);
        var ctx = contexts.writable(actor, d.contextId, tag);
        contexts.audit(ctx, null, id, actor, "EL_DUTY_NOTE", SupplementService.reason(n), null, null, null);
        evidenceLifecycleRepository.touch(ctx);
        return contexts.duty(actor, id);
    }

    public ApplicationDetail reuse(Identity actor, long id, JsonNode n, String tag) {
        shape(n, List.of("confirmationId", "reason"));
        var d = evidenceLifecycleRepository.find(EvidenceDuty.class, id);
        var ctx = contexts.writable(actor, d.contextId, tag);
        if (!"needed".equals(d.status))
            throw conflict("SUPPLEMENT_STATE_CONFLICT");
        var proof = evidenceLifecycleRepository.find(EvidenceConfirmation.class,
                id(n.get("confirmationId"), "confirmationId"));
        var old = evidenceLifecycleRepository.find(EvidenceContext.class, proof.contextId);
        if (!Boolean.TRUE.equals(proof.finalized) || !ctx.rootId.equals(old.rootId) || !d.typeId.equals(proof.typeId)
                || !d.subject.equals(proof.subject) || !"satisfied".equals(proof.result)
                || !evidenceLifecycleRepository.findXacNhanMinhChungForEvidenceObligationReuse(proof.id).isEmpty())
            throw conflict("EVIDENCE_SOURCE_CONFLICT");
        var term = evidenceLifecycleRepository.findHocKyForEvidenceObligationReuse(ctx.semesterId);
        if (!EvidenceLifecycleRules.covers(proof.proofFrom, proof.proofUntil, (LocalDate) term.get("starts"),
                (LocalDate) term.get("ends"))
                || proof.expiresOn != null && proof.expiresOn.isBefore((LocalDate) term.get("ends"))
                || "unknown".equals(proof.expiryKind))
            throw conflict("EVIDENCE_PERIOD_NOT_COVERED");
        contexts.requirePeriodicSource(ctx, d, proof.documentId);
        var rule = contexts.parse(d.rules);
        var flags = rule.path("configuration");
        if (flags.path("eachSemester").asBoolean() && !old.semesterId.equals(ctx.semesterId))
            throw conflict("EVIDENCE_PERIOD_NOT_COVERED");
        if (flags.path("eachAcademicYear").asBoolean()) {
            var oldYear = evidenceLifecycleRepository.findHocKyForEvidenceObligationReuse2(old.semesterId)
                .get("academicYear");
            if (term.get("academicYear") == null || !term.get("academicYear").equals(oldYear))
                throw conflict("EVIDENCE_PERIOD_NOT_COVERED");
        }
        var basis = evidenceLifecycleRepository.findCanCuXacNhanMinhChungForEvidenceObligationReuse(proof.id);
        if (!EvidenceLifecycleRules.checksReady(proof.documentId, rule.path("hardCopy").asBoolean(),
                basis.stream()
                    .map(b -> new EvidenceLifecycleRules.Check(((Number) b.get("id")).longValue(), proof.documentId,
                            b.get("kind").toString(),
                            "hard_copy".equals(b.get("kind")) && "received".equals(b.get("result")) ? "pass"
                                    : b.get("result").toString()))
                    .toList()))
            throw conflict("EVIDENCE_CHECKS_INCOMPLETE");
        d.confirmationId = proof.id;
        d.status = "satisfied";
        evidenceLifecycleRepository.touch(ctx);
        contexts.audit(ctx, null, d.id, actor, "EL_REUSE_VERIFIED", SupplementService.reason(n), null, null, null);
        return contexts.duty(actor, id);
    }

    public Object scan(Identity actor, JsonNode n) {
        if (n.size() == 1)
            shape(n, List.of("semesterId"));
        else
            shape(n, List.of("semesterId", "afterRootId", "size"));
        long term = id(n.get("semesterId"), "semesterId"),
                after = n.hasNonNull("afterRootId") ? id(n.get("afterRootId"), "afterRootId") : 0;
        int size = n.has("size") ? page(n.path("size").asText(), "size", 50, 1, 100) : 50;
        contexts.config.lockWrites();
        var calendar = evidenceLifecycleRepository.findHocKyForEvidenceObligationScan(term);
        if (calendar.get("starts") == null || calendar.get("ends") == null)
            throw invalid("semesterId");
        var roots = evidenceLifecycleRepository.findHoSoForEvidenceObligationScan(size, after);
        int created = 0, missingConfig = 0;
        long cursor = after;
        for (var row : roots) {
            long root = ((Number) row.get("id")).longValue();
            cursor = root;
            long policy = ((Number) row.get("policy")).longValue();
            var requirements = evidenceLifecycleRepository.requirementOptions(policy);
            var configured = requirements.stream().filter(q -> q.get("rules") != null).toList();
            if (configured.isEmpty()) {
                missingConfig++;
                continue;
            }
            var previous = evidenceLifecycleRepository.findNguCanhCapNhatMinhChungForEvidenceObligationScan(root, term,
                    policy);
            EvidenceContext ctx = previous.isEmpty() ? null : evidenceLifecycleRepository.find(EvidenceContext.class,
                    ((Number) previous.getFirst().get("id")).longValue());
            if (ctx != null && (evidenceLifecycleRepository.sealed(ctx) || contexts.superseded(ctx)))
                continue;
            for (var req : configured) {
                var rule = contexts.parse(req.get("rules").toString());
                boolean periodic = rule.path("eachSemester").asBoolean() || rule.path("eachAcademicYear").asBoolean();
                var temporary = new EvidenceContext();
                temporary.policyVersionId = policy;
                long type = contexts.resolveType(temporary, req);
                String subject = Objects.toString(req.get("subject"), "theo_yeu_cau_chinh_sach");
                var proofs = evidenceLifecycleRepository.confirmations(root, type, subject);
                boolean expires = rule.path("trackActualExpiry").asBoolean() && proofs.stream()
                    .anyMatch(p -> "satisfied".equals(p.result) && p.expiresOn != null
                            && !p.expiresOn.isAfter(LocalDate.now(contexts.clock).plusDays(30)));
                boolean missingDates = rule.path("trackActualExpiry").asBoolean()
                        && (proofs.isEmpty() || "unknown".equals(proofs.getFirst().expiryKind));
                if (!periodic && !expires && !missingDates)
                    continue;
                if (ctx == null) {
                    var pv = contexts.config.policy(policy);
                    var body = contexts.codec.json.createObjectNode()
                        .put("semesterId", Long.toString(term))
                        .put("policyVersionId", Long.toString(policy))
                        .put("scopeCode", pv.get("scopeCode").toString())
                        .putNull("roundId")
                        .put("reason", "Rà soát quy tắc minh chứng theo học kỳ");
                    long context = Long.parseLong(
                            contexts.create(actor, root, body, contexts.reads.detail(intakeRepository.root(root)).tag())
                                .body()
                                .get("id")
                                .toString());
                    ctx = evidenceLifecycleRepository.find(EvidenceContext.class, context);
                }
                if (evidenceLifecycleRepository.duties(ctx.id)
                    .stream()
                    .anyMatch(d -> d.typeId == type && d.subject.equals(subject)))
                    continue;
                var d = new EvidenceDuty();
                d.contextId = ctx.id;
                d.typeId = type;
                d.requirementId = ((Number) req.get("id")).longValue();
                d.subject = subject;
                d.rules = contexts.ruleSnapshot(req);
                d.reason = periodic && expires ? "Đến kỳ bổ sung và giấy sắp/đã hết hạn" : periodic
                        ? "Đến kỳ bổ sung minh chứng"
                        : missingDates ? "Cần xác minh metadata ngày của giấy" : "Giấy sắp/đã hết hạn cần rà soát";
                d.neededBy = (LocalDate) calendar.get("starts");
                d.status = "needed";
                d.actorId = actor.userId();
                d.at = contexts.now();
                evidenceLifecycleRepository.save(d);
                created++;
                contexts.audit(ctx, null, d.id, actor, "EL_RULE_DUTY", d.reason, null, null, null);
            }
            if (ctx != null)
                evidenceLifecycleRepository.touch(ctx);
        }
        return map("processed", roots.size(), "created", created, "missingRuleConfiguration", missingConfig,
                "nextRootId", roots.size() == size ? cursor : null);
    }

}
