package pbl6.ctsv.mghp.service.evidence;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import pbl6.ctsv.foundation.api.FoundationAccess.Identity;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;
import pbl6.ctsv.mghp.entity.evidence.EvidenceConfirmation;
import pbl6.ctsv.mghp.entity.evidence.EvidenceContext;
import pbl6.ctsv.mghp.entity.evidence.EvidenceDuty;
import pbl6.ctsv.mghp.entity.evidence.EvidenceType;
import pbl6.ctsv.mghp.entity.intake.IntakeApplication;
import pbl6.ctsv.mghp.entity.intake.IntakeApplicationEvent;
import pbl6.ctsv.mghp.entity.intake.IntakeSupplement;
import pbl6.ctsv.mghp.mapper.intake.IntakeMapping;
import pbl6.ctsv.mghp.repository.evidence.EvidenceLifecycleRepository;
import pbl6.ctsv.mghp.repository.intake.IntakeRepository;
import pbl6.ctsv.mghp.service.intake.ApplicationReads;
import pbl6.ctsv.mghp.service.intake.SupplementService;
import pbl6.ctsv.mghp.service.round.IntakeConfiguration;

import static pbl6.ctsv.mghp.HandlerException.IntakeProblem.*;
import static pbl6.ctsv.mghp.mapper.intake.IntakeMapping.*;
import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class EvidenceContextService {

    public final EvidenceLifecycleRepository evidenceLifecycleRepository;

    public final IntakeRepository intakeRepository;

    public final IntakeConfiguration config;

    public final ApplicationReads reads;

    public final EvidenceSourceCodec codec;

    public final Clock clock;

    public EvidenceContextService(EvidenceLifecycleRepository evidenceLifecycleRepository, IntakeConfiguration config,
            ApplicationReads reads, EvidenceSourceCodec codec, Clock clock) {
        this.evidenceLifecycleRepository = evidenceLifecycleRepository;
        this.intakeRepository = evidenceLifecycleRepository.intake();
        this.config = config;
        this.reads = reads;
        this.codec = codec;
        this.clock = clock;
    }

    public OffsetDateTime now() {
        return clock.instant().atOffset(ZoneOffset.UTC);
    }

    public EvidenceContext context(Identity actor, long id) {
        var c = evidenceLifecycleRepository.find(EvidenceContext.class, id);
        reads.scoped(actor, c.rootId);
        return c;
    }

    public EvidenceContext writable(Identity actor, long id, String tag) {
        config.lockWrites();
        var c = evidenceLifecycleRepository.lockContext(id);
        reads.scoped(actor, c.rootId);
        ApplicationReads.matchTag(view(c).tag(), tag);
        requireMutable(c);
        return c;
    }

    public boolean superseded(EvidenceContext c) {
        return !evidenceLifecycleRepository.findNguCanhCapNhatMinhChungForEvidenceContextSuperseded(c.id).isEmpty();
    }

    public void requireMutable(EvidenceContext c) {
        if (evidenceLifecycleRepository.sealed(c) || superseded(c))
            throw conflict("EVIDENCE_CONTEXT_LOCKED");
    }

    public ApplicationDetail get(Identity actor, long id) {
        return view(context(actor, id));
    }

    public ApplicationDetail view(EvidenceContext c) {
        var root = intakeRepository.find(IntakeApplication.class, c.rootId);
        var body = map("id", c.id, "application", summary(root), "semesterId", c.semesterId, "scopeCode", c.scope,
                "continuation",
                evidenceLifecycleRepository.findLuotXetTiepForEvidenceContextView(c.id)
                    .stream()
                    .map(IntakeMapping::wire)
                    .findFirst()
                    .orElse(null),
                "policyVersionId", c.policyVersionId, "roundId", c.roundId, "sequence", c.sequence, "previousId",
                c.previousId, "publishedOriginId", c.publicationId, "sourceSubmissionId", c.sourceSubmissionId,
                "student", wire(evidenceLifecycleRepository.findSinhVienForEvidenceContextView(root.studentId)),
                "semester", wire(evidenceLifecycleRepository.findHocKyForEvidenceContextView(c.semesterId)), "policy",
                config.publicPolicy(c.policyVersionId), "activeRequest",
                evidenceLifecycleRepository.findYeuCauBoSungForEvidenceContextView(c.rootId)
                    .stream()
                    .map(IntakeMapping::wire)
                    .findFirst()
                    .orElse(null),
                "status", c.status, "readOnly", evidenceLifecycleRepository.sealed(c) || superseded(c), "superseded",
                superseded(c), "requirements",
                evidenceLifecycleRepository.requirementOptions(c.policyVersionId)
                    .stream()
                    .map(IntakeMapping::wire)
                    .toList(),
                "duties", evidenceLifecycleRepository.duties(c.id).stream().map(this::dutyBody).toList(), "requests",
                evidenceLifecycleRepository.requests(c.id)
                    .stream()
                    .map(s -> map("id", s.id, "status", s.status, "deadline", s.deadline, "reason", s.reason,
                            "revisionId", s.contentRevisionId, "outcome", s.closureOutcome))
                    .toList(),
                "evaluations",
                evidenceLifecycleRepository.findDanhGiaDieuKienForEvidenceContextView(c.id)
                    .stream()
                    .map(IntakeMapping::wire)
                    .toList(),
                "verifiedEvidence",
                evidenceLifecycleRepository.findNghiaVuMinhChungForEvidenceContextView(c.id)
                    .stream()
                    .map(IntakeMapping::wire)
                    .toList(),
                "history", history(c.id));
        return new ApplicationDetail(body,
                codec.tag("EL-context:" + c.id, Map.of("fence", HexFormat.of().formatHex(c.fence), "body", body)));
    }

    public List<Map<String, Object>> history(long context) {
        return evidenceLifecycleRepository.findNhatKyHoSoForEvidenceContextHistory(context)
            .stream()
            .map(IntakeMapping::wire)
            .toList();
    }

    public ApplicationDetail create(Identity actor, long rootId, JsonNode n, String tag) {
        shape(n, List.of("semesterId", "scopeCode", "policyVersionId", "roundId", "reason"));
        config.lockWrites();
        var root = intakeRepository.root(rootId);
        reads.match(root, tag);
        if (!evidenceLifecycleRepository.published(rootId))
            throw conflict("EVIDENCE_NOT_PUBLISHED");
        long policy = id(n.get("policyVersionId"), "policyVersionId"), term = id(n.get("semesterId"), "semesterId");
        var pv = config.policy(policy);
        String scope = text(n.get("scopeCode"), "scopeCode", 128, true);
        if (!root.policyId.toString().equals(pv.get("policyId")) || !scope.equals(pv.get("scopeCode"))
                || !"locked".equals(pv.get("status")))
            throw conflict("EVIDENCE_POLICY_MISMATCH");
        var semester = evidenceLifecycleRepository.findHocKyForEvidenceContextCreate(term);
        if (semester.get("starts") == null || semester.get("ends") == null
                || !"verified".equals(semester.get("verified")))
            throw invalid("semesterId");
        var c = new EvidenceContext();
        c.rootId = rootId;
        c.semesterId = term;
        c.scope = scope;
        c.policyVersionId = policy;
        c.roundId = nullableId(n, "roundId");
        var origin = evidenceLifecycleRepository.findDanhGiaDieuKienForEvidenceContextCreate(rootId);
        c.publicationId = ((Number) origin.get("publicationId")).longValue();
        c.sourceSubmissionId = ((Number) origin.get("submissionId")).longValue();
        if (c.roundId != null)
            validateRound(c, c.roundId);
        var former = evidenceLifecycleRepository.findNguCanhCapNhatMinhChungForEvidenceContextCreate(rootId, term,
                scope);
        if (!former.isEmpty() && !Set.of("resolved", "sealed").contains(former.getFirst().get("state")))
            throw conflict("EVIDENCE_ALREADY_PLANNED");
        c.sequence = former.isEmpty() ? 1 : ((Number) former.getFirst().get("number")).intValue() + 1;
        c.previousId = former.isEmpty() ? null : ((Number) former.getFirst().get("id")).longValue();
        c.status = "planning";
        c.actorId = actor.userId();
        c.at = now();
        evidenceLifecycleRepository.save(c);
        evidenceLifecycleRepository.flush();
        evidenceLifecycleRepository.refresh(c);
        audit(c, null, null, actor, "EL_CONTEXT_CREATE", SupplementService.reason(n), null, null, null);
        return view(c);
    }

    public void validateRound(EvidenceContext c, long round) {
        var d = evidenceLifecycleRepository.findDotXetForEvidenceContextValidateRound(round);
        if (!c.semesterId.equals(d.get("term")) || d.get("sealed") != null || "completed".equals(d.get("state")))
            throw conflict("EVIDENCE_CONTEXT_LOCKED");
        if (evidenceLifecycleRepository.findChinhSachDotXetForEvidenceContextValidateRound(round, c.policyVersionId)
            .isEmpty())
            throw conflict("EVIDENCE_POLICY_MISMATCH");
    }

    public ApplicationDetail attach(Identity actor, long id, JsonNode n, String tag) {
        shape(n, List.of("roundId", "reason"));
        var c = writable(actor, id, tag);
        if (c.roundId != null)
            throw conflict("EVIDENCE_CONTEXT_LOCKED");
        long round = id(n.get("roundId"), "roundId");
        validateRound(c, round);
        c.roundId = round;
        evidenceLifecycleRepository.touch(c);
        audit(c, null, null, actor, "EL_ATTACH_ROUND", SupplementService.reason(n), null, null, null);
        return view(c);
    }

    public ApplicationDetail addDuty(Identity actor, long contextId, JsonNode n, String tag) {
        shape(n, List.of("requirementId", "subjectKey", "reason", "neededBy"));
        var c = writable(actor, contextId, tag);
        long requirement = id(n.get("requirementId"), "requirementId");
        String subject = text(n.get("subjectKey"), "subjectKey", 128, true);
        var rule = evidenceLifecycleRepository.requirementOptions(c.policyVersionId)
            .stream()
            .filter(v -> v.get("id").toString().equals(Long.toString(requirement)))
            .findFirst()
            .orElseThrow(() -> invalid("requirementId"));
        if (rule.get("subject") != null && !Objects.equals(rule.get("subject"), subject))
            throw invalid("subjectKey");
        long type = resolveType(c, rule);
        if (evidenceLifecycleRepository.duties(c.id)
            .stream()
            .anyMatch(d -> d.typeId == type && d.subject.equals(subject)))
            throw conflict("EVIDENCE_ALREADY_PLANNED");
        var d = new EvidenceDuty();
        d.contextId = c.id;
        d.requirementId = requirement;
        d.typeId = type;
        d.subject = subject;
        d.reason = SupplementService.reason(n);
        d.rules = ruleSnapshot(rule);
        d.neededBy = date(n.get("neededBy"), "neededBy", false);
        d.status = "needed";
        d.actorId = actor.userId();
        d.at = now();
        evidenceLifecycleRepository.save(d);
        evidenceLifecycleRepository.touch(c);
        audit(c, null, d.id, actor, "EL_DUTY_CREATE", d.reason, null, null, null);
        return view(c);
    }

    public long resolveType(EvidenceContext c, Map<String, Object> requirement) {
        if (requirement.get("typeId") instanceof Number n)
            return n.longValue();
        String code = typeKey(config.policy(c.policyVersionId).get("policyId").toString(),
                requirement.get("groupCode").toString(), requirement.get("code").toString());
        var known = evidenceLifecycleRepository.findLoaiMinhChungForEvidenceContextResolveType(code);
        if (!known.isEmpty())
            return ((Number) known.getFirst().get("id")).longValue();
        var t = new EvidenceType();
        t.code = code;
        t.name = Objects.toString(requirement.get("name"), code);
        return evidenceLifecycleRepository.save(t).id;
    }

    public static String typeKey(String policy, String group, String document) {
        try {
            String identity = "policy:" + policy + ":" + group.length() + ":" + group + ":" + document.length() + ":"
                    + document;
            return "lineage:" + HexFormat.of()
                .formatHex(MessageDigest.getInstance("SHA-256").digest(identity.getBytes(StandardCharsets.UTF_16LE)));
        }
        catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public String ruleSnapshot(Map<String, Object> req) {
        JsonNode rule = codec.json.createObjectNode();
        if (req.get("rules") != null) {
            try {
                rule = codec.json.readTree(req.get("rules").toString());
            }
            catch (IOException e) {
                throw invalid("rules");
            }
        }
        var body = new LinkedHashMap<String, Object>();
        body.put("configuration", rule);
        body.put("requirementId", req.get("id").toString());
        body.put("hardCopy", Boolean.TRUE.equals(req.get("hardCopy")));
        body.put("certified", Boolean.TRUE.equals(req.get("certified")));
        body.put("legacyMode", req.get("legacyMode"));
        return codec.encode(body);
    }

    public void requirePeriodicSource(EvidenceContext context, EvidenceDuty duty, long document) {
        var flags = parse(duty.rules).path("configuration");
        if (!flags.path("eachSemester").asBoolean() && !flags.path("eachAcademicYear").asBoolean())
            return;
        // A carried declaration copy is not a fresh paper: follow immutable paper
        // provenance to its actual receipt.
        var origin = evidenceLifecycleRepository.findGiayToHoSoForEvidenceContextRequirePeriodicSource(document);
        if (origin.size() != 1)
            throw conflict("EVIDENCE_SOURCE_CONFLICT");
        long submission = ((Number) origin.getFirst().get("submission")).longValue();
        if (flags.path("eachSemester").asBoolean() && evidenceLifecycleRepository
            .findHocKyDeNghiForEvidenceContextRequirePeriodicSource(submission, context.semesterId)
            .isEmpty())
            throw conflict("EVIDENCE_PERIOD_NOT_COVERED");
        if (flags.path("eachAcademicYear").asBoolean() && evidenceLifecycleRepository
            .findHocKyDeNghiForEvidenceContextRequirePeriodicSource2(context.semesterId, submission)
            .isEmpty())
            throw conflict("EVIDENCE_PERIOD_NOT_COVERED");
    }

    public Map<String, Object> dutyBody(EvidenceDuty d) {
        return map("id", d.id, "contextId", d.contextId, "typeId", d.typeId, "typeName",
                evidenceLifecycleRepository.find(EvidenceType.class, d.typeId).name, "requirementId", d.requirementId,
                "subjectKey", d.subject, "reason", d.reason, "status", d.status, "neededBy", d.neededBy,
                "confirmationId", d.confirmationId, "ruleSnapshot", parse(d.rules));
    }

    public JsonNode parse(String value) {
        try {
            return codec.json.readTree(value);
        }
        catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public ApplicationDetail duty(Identity actor, long id) {
        var d = evidenceLifecycleRepository.find(EvidenceDuty.class, id);
        var c = context(actor, d.contextId);
        var confirmations = evidenceLifecycleRepository.confirmations(c.rootId, d.typeId, d.subject)
            .stream()
            .map(this::confirmationBody)
            .toList();
        var b = new LinkedHashMap<>(dutyBody(d));
        b.put("context", view(c).body());
        b.put("confirmations", confirmations);
        b.put("availableDocuments",
                evidenceLifecycleRepository.findGiayToHoSoForEvidenceContextDuty(d.typeId, c.rootId, d.requirementId)
                    .stream()
                    .map(v -> {
                        var value = wire(v);
                        value.put("checks",
                                evidenceLifecycleRepository.findKetQuaKiemTraGiayToForEvidenceContextDuty(v.get("id"))
                                    .stream()
                                    .map(IntakeMapping::wire)
                                    .toList());
                        return value;
                    })
                    .toList());
        return new ApplicationDetail(b, view(c).tag());
    }

    public Map<String, Object> confirmationBody(EvidenceConfirmation v) {
        return map("id", v.id, "documentId", v.documentId, "submissionId", v.submissionId, "contextId", v.contextId,
                "result", v.result, "expiryKind", v.expiryKind, "issuedOn", v.issuedOn, "expiresOn", v.expiresOn,
                "proofFrom", v.proofFrom, "proofUntil", v.proofUntil, "confirmedAt", v.at, "reason", v.reason);
    }

    public void audit(EvidenceContext c, IntakeSupplement request, Long duty, Identity actor, String action,
            String reason, OffsetDateTime oldDue, OffsetDateTime newDue, Long revision) {
        var e = new IntakeApplicationEvent();
        e.applicationId = c.rootId;
        e.evidenceContextId = c.id;
        e.evidenceDutyId = duty;
        e.supplementId = request == null ? null : request.id;
        e.contentRevisionId = revision;
        e.actorId = actor.userId();
        e.actorType = "user";
        e.action = action;
        e.reason = reason;
        e.oldDeadline = oldDue;
        e.newDeadline = newDue;
        e.createdAt = now();
        e.requestId = UUID.randomUUID();
        intakeRepository.save(e);
    }

}
