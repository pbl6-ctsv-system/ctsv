package pbl6.ctsv.mghp.service.evidence;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.entity.evaluation.EligibilityEvaluation;
import pbl6.ctsv.mghp.entity.evaluation.EligibilityEvidence;
import pbl6.ctsv.mghp.entity.evaluation.EligibilityPeriod;
import pbl6.ctsv.mghp.entity.evidence.EvidenceConfirmation;
import pbl6.ctsv.mghp.entity.evidence.EvidenceContext;
import pbl6.ctsv.mghp.entity.evidence.EvidenceSealedMember;
import pbl6.ctsv.mghp.entity.evidence.EvidenceSealedSource;
import pbl6.ctsv.mghp.entity.intake.IntakeDocument;
import pbl6.ctsv.mghp.entity.intake.IntakeDocumentCheck;
import pbl6.ctsv.mghp.mapper.intake.IntakeMapping;
import pbl6.ctsv.mghp.repository.decision.DecisionRepository;
import pbl6.ctsv.mghp.repository.evaluation.EvaluationRepository;
import pbl6.ctsv.mghp.repository.evidence.EvidenceLifecycleRepository;
import pbl6.ctsv.mghp.repository.intake.IntakeRepository;
import pbl6.ctsv.mghp.service.evaluation.EvaluationService;
import pbl6.ctsv.mghp.service.evaluation.ReviewSourceAccess;
import pbl6.ctsv.mghp.service.round.IntakeConfiguration;
import pbl6.ctsv.mghp.validator.decision.DecisionRules;

import static pbl6.ctsv.mghp.HandlerException.IntakeProblem.*;
import static pbl6.ctsv.mghp.mapper.intake.IntakeMapping.*;

@Component
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class EvidenceSourceManifest {

    public record Prepared(Map<String, Object> body, String hash, ReviewSourceAccess.Snapshot snapshot) {
    }

    public final DecisionRepository decisions;

    public final IntakeRepository intakeRepository;

    public final EvidenceLifecycleRepository evidenceLifecycleRepository;

    public final EvaluationRepository evaluations;

    public final EvaluationService service;

    public final EvidenceSourceCodec codec;

    public final IntakeConfiguration config;
    private final pbl6.ctsv.mghp.service.source.MghpTrainingSourceService training;

    public EvidenceSourceManifest(DecisionRepository decisions, IntakeRepository intakeRepository,
            EvidenceLifecycleRepository evidenceLifecycleRepository, EvaluationRepository evaluations,
            EvaluationService service, EvidenceSourceCodec codec, IntakeConfiguration config,
            pbl6.ctsv.mghp.service.source.MghpTrainingSourceService training) {
        this.decisions = decisions;
        this.intakeRepository = intakeRepository;
        this.evidenceLifecycleRepository = evidenceLifecycleRepository;
        this.evaluations = evaluations;
        this.service = service;
        this.codec = codec;
        this.config = config;
        this.training = training;
    }

    public Prepared prepare(long round, ReviewSourceAccess.Snapshot legacy) {
        evaluations.flush();
        var blockers = new ArrayList<>(legacy.blockers());
        int eligible = legacy.eligibleCount(), excluded = legacy.excludedCount();
        // Include active work in earlier episodes of this exact round, too. Never seal an
        // active request out of reach.
        for (var pending : evidenceLifecycleRepository.findYeuCauBoSungForEvidenceSourceManifestPrepare(round))
            blockers.add(new ReviewSourceAccess.Blocker(pending.get("root").toString(), null, "SUPPLEMENT_NOT_READY"));
        var contexts = evidenceLifecycleRepository.findNguCanhCapNhatMinhChungForEvidenceSourceManifestPrepare(round);
        for (var ctx : contexts) {
            var ids = evidenceLifecycleRepository.findDanhGiaDieuKienForEvidenceSourceManifestPrepare(ctx.get("id"));
            if (ids.isEmpty()) {
                blockers.add(new ReviewSourceAccess.Blocker(ctx.get("root").toString(), null, "MISSING_ASSESSMENT"));
                continue;
            }
            var e = evidenceLifecycleRepository.find(EligibilityEvaluation.class,
                    ((Number) ids.getFirst().get("id")).longValue());
            if (!"confirmed".equals(e.status) || !Boolean.TRUE.equals(e.current) || !Objects.equals(e.roundId, round)) {
                blockers.add(new ReviewSourceAccess.Blocker(ctx.get("root").toString(), null,
                        "STALE_OR_UNCONFIRMED_ASSESSMENT"));
                continue;
            }
            try {
                service.ready(e);
                if ("dat".equals(e.result)) {
                    eligible++;
                    if (conflicting(e, round))
                        blockers.add(new ReviewSourceAccess.Blocker(ctx.get("root").toString(), null,
                                "EVIDENCE_SOURCE_CONFLICT"));
                }
                else
                    excluded++;
            }
            catch (IntakeProblem failure) {
                blockers.add(new ReviewSourceAccess.Blocker(ctx.get("root").toString(), null, failure.getMessage()));
            }
        }
        var ids = evidenceLifecycleRepository.findDanhGiaDieuKienForEvidenceSourceManifestPrepare2(round);
        var groups = new TreeMap<String, Map<String, Object>>();
        for (var row : ids) {
            var e = evidenceLifecycleRepository.find(EligibilityEvaluation.class, ((Number) row.get("id")).longValue());
            try {
                service.ready(e);
            }
            catch (IntakeProblem invalid) {
                continue;
            }
            Long programId = training.program(e.programId, e.processId);
            if ("dat".equals(e.result) && programId == null) {
                blockers.add(new ReviewSourceAccess.Blocker(Objects.toString(e.applicationId, null), null, "BENEFIT_PROGRAM_UNVERIFIED"));
                continue;
            }
            String key = e.studentId + ":" + e.semesterId + ":" + e.scopeCode;
            var group = groups.computeIfAbsent(key,
                    k -> map("studentId", e.studentId, "programId", null, "processId", null, "semesterId", e.semesterId, "scopeCode", e.scopeCode, "members",
                            new ArrayList<Map<String, Object>>(), "sources", new ArrayList<Map<String, Object>>()));
            try {
                Long selected = group.get("programId") == null ? null : Long.valueOf(group.get("programId").toString());
                group.put("programId", wire(DecisionRules.sourceGroupProgram(selected, programId, "dat".equals(e.result))));
            }
            catch (IntakeProblem conflict) {
                blockers.add(new ReviewSourceAccess.Blocker(Objects.toString(e.applicationId, null), null, "BENEFIT_PROGRAM_CONFLICT"));
                continue;
            }
            @SuppressWarnings("unchecked")
            var members = (List<Map<String, Object>>) group.get("members");
            @SuppressWarnings("unchecked")
            var sources = (List<Map<String, Object>>) group.get("sources");
            var proof = evaluations.children(EligibilityEvidence.class, e.id);
            if (proof.isEmpty())
                members.add(member(e, null));
            else
                for (var use : proof)
                    members.add(member(e, use));
            if ("dat".equals(e.result)) {
                var policy = config.policy(e.policyVersionId);
                for (var period : evaluations.children(EligibilityPeriod.class, e.id))
                    sources.add(map("student", e.studentId, "program", programId, "process", null, "semester", e.semesterId, "scope",
                            e.scopeCode, "evaluation", e.id, "policyVersion", e.policyVersionId, "period", period.id,
                            "rate", policy.get("rate"), "priority", policy.get("tiePriority"), "from", period.from,
                            "to", period.to));
            }
        }
        var body = map("protocol", 3, "roundId", round, "legacyHash", legacy.sha256(), "eligibleCount", eligible,
                "excludedCount", excluded, "groups", new ArrayList<>(groups.values()));
        String hash = codec.sourceHash(body, 3);
        return new Prepared(body, hash,
                new ReviewSourceAccess.Snapshot(hash, eligible, excluded, List.copyOf(blockers)));
    }

    public boolean conflicting(EligibilityEvaluation e, long round) {
        return decisions.conflictingStudentAward(e.studentId, e.semesterId, e.scopeCode, round);
    }

    public Map<String, Object> member(EligibilityEvaluation e, EligibilityEvidence use) {
        var body = map("evaluationId", e.id, "contextId", e.evidenceContextId, "documentId",
                use == null ? null : use.documentId, "confirmationId", use == null ? null : use.evidenceConfirmationId,
                "assessment", service.view(e).body());
        if (use != null) {
            var doc = evidenceLifecycleRepository.find(IntakeDocument.class, use.documentId);
            long file = intakeRepository.fileId(doc);
            body.put("paper",
                    map("id", doc.id, "submissionId", doc.versionId, "requirementId", doc.requirementId,
                            "sourceDocumentId", doc.sourceDocumentId, "issuedOn", doc.issuedOn, "expiresOn",
                            doc.expiresOn, "fileId", file));
            body.put("file", wire(evidenceLifecycleRepository.findTepDinhKemForEvidenceSourceManifestMember(file)));
            if (use.evidenceConfirmationId != null) {
                var v = evidenceLifecycleRepository.find(EvidenceConfirmation.class, use.evidenceConfirmationId);
                body.put("verification",
                        map("id", v.id, "documentId", v.documentId, "result", v.result, "expiryKind", v.expiryKind,
                                "expiresOn", v.expiresOn, "proofFrom", v.proofFrom, "proofUntil", v.proofUntil,
                                "ruleSnapshot", v.rules));
                body.put("checks",
                        evidenceLifecycleRepository.findCanCuXacNhanMinhChungForEvidenceSourceManifestMember(v.id)
                            .stream()
                            .map(IntakeMapping::wire)
                            .toList());
            }
            else
                body.put("checks",
                        intakeRepository.children(IntakeDocumentCheck.class, "documentId", doc.id, "id")
                            .stream()
                            .map(k -> map("id", k.id, "kind", k.kind, "result", k.result, "previousId", k.previousId))
                            .toList());
        }
        return body;
    }

    public String persist(long round, Prepared p, long actor, Instant at) {
        if (!p.snapshot.blockers().isEmpty())
            throw conflict("EVIDENCE_SOURCE_CONFLICT");
        var now = at.atOffset(ZoneOffset.UTC);
        var data = codec.json.valueToTree(p.body);
        for (var group : data.path("groups")) {
            var source = new EvidenceSealedSource();
            source.roundId = round;
            source.processId = null;
            source.studentId = Long.parseLong(group.path("studentId").asText());
            source.semesterId = Long.parseLong(group.path("semesterId").asText());
            source.scope = group.path("scopeCode").asText();
            source.protocol = 3;
            source.payload = codec.encode(group);
            source.hash = codec.sourceHash(group, 3);
            source.actorId = actor;
            source.at = now;
            evidenceLifecycleRepository.save(source);
            for (var m : group.path("members")) {
                var member = new EvidenceSealedMember();
                member.sourceId = source.id;
                member.evaluationId = Long.parseLong(m.path("evaluationId").asText());
                member.contextId = nullableLong(m, "contextId");
                member.documentId = nullableLong(m, "documentId");
                member.confirmationId = nullableLong(m, "confirmationId");
                member.payload = codec.encode(m);
                member.hash = codec.sourceHash(m, 3);
                evidenceLifecycleRepository.save(member);
            }
        }
        evidenceLifecycleRepository.flush();
        for (var ctx : evidenceLifecycleRepository.findNguCanhCapNhatMinhChungForEvidenceSourceManifestPersist(round)) {
            var c = evidenceLifecycleRepository.find(EvidenceContext.class, ((Number) ctx.get("id")).longValue());
            c.status = "sealed";
        }
        evidenceLifecycleRepository.flush();
        return codec.encode(p.body);
    }

    public JsonNode read(long round) {
        var header = evidenceLifecycleRepository.findDotXetForEvidenceSourceManifestRead(round);
        int protocol = header.get("protocol") instanceof Number number ? number.intValue() : 0;
        if ((protocol != 2 && protocol != 3) || header.get("closedAt") == null
                || header.get("payload") == null)
            throw conflict("EVIDENCE_SOURCE_CONFLICT");
        var body = codec.verifySource(header.get("payload").toString(), header.get("hash").toString(), protocol);
        if (!body.path("roundId").asText().equals(Long.toString(round)) || body.path("protocol").asInt() != protocol)
            throw conflict("EVIDENCE_SOURCE_CONFLICT");
        var groups = evidenceLifecycleRepository.findNguonChotDotForEvidenceSourceManifestRead(round);
        if (groups.size() != body.path("groups").size())
            throw conflict("EVIDENCE_SOURCE_CONFLICT");
        var expected = new HashMap<String, JsonNode>();
        for (var group : body.path("groups"))
            expected.put(codec.sourceHash(group, protocol), group);
        for (var group : groups) {
            var stored = codec.verifySource(group.get("payload").toString(), group.get("hash").toString(), protocol);
            var wanted = expected.remove(group.get("hash").toString());
            if (wanted == null || !stored.equals(wanted))
                throw conflict("EVIDENCE_SOURCE_CONFLICT");
            var members = evidenceLifecycleRepository
                .findThanhPhanNguonChotForEvidenceSourceManifestRead(group.get("id"));
            if (members.size() != stored.path("members").size())
                throw conflict("EVIDENCE_SOURCE_CONFLICT");
            var hashes = new HashMap<String, Integer>();
            stored.path("members").forEach(m -> hashes.merge(codec.sourceHash(m, protocol), 1, Integer::sum));
            for (var m : members) {
                codec.verifySource(m.get("payload").toString(), m.get("hash").toString(), protocol);
                String hash = m.get("hash").toString();
                if (hashes.getOrDefault(hash, 0) < 1)
                    throw conflict("EVIDENCE_SOURCE_CONFLICT");
                hashes.put(hash, hashes.get(hash) - 1);
            }
        }
        return body;
    }

    public ReviewSourceAccess.Snapshot frozen(long round) {
        var body = read(round);
        return new ReviewSourceAccess.Snapshot(codec.sourceHash(body, body.path("protocol").asInt()), body.path("eligibleCount").asInt(),
                body.path("excludedCount").asInt(), List.of());
    }

    public List<DecisionRules.Source> decisionSources(long round) {
        var result = new ArrayList<DecisionRules.Source>();
        for (var group : read(round).path("groups"))
            for (var s : group.path("sources"))
                result.add(new DecisionRules.Source(s.path("student").asLong(), nullableLong(s, "process"),
                        s.path("semester").asLong(), s.path("scope").asText(), s.path("evaluation").asLong(),
                        s.path("policyVersion").asLong(), s.path("period").asLong(),
                        new BigDecimal(s.path("rate").asText()),
                        s.path("priority").isNull() ? null : s.path("priority").asInt(),
                        LocalDate.parse(s.path("from").asText()), LocalDate.parse(s.path("to").asText())));
        return List.copyOf(result);
    }

    private static Long nullableLong(JsonNode n, String key) {
        return n.path(key).isNull() || n.path(key).isMissingNode() ? null : Long.valueOf(n.path(key).asText());
    }

}
