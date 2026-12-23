package pbl6.ctsv.mghp.service.evaluation;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.entity.evaluation.EligibilityEvidence;
import pbl6.ctsv.mghp.entity.evaluation.EligibilityPeriod;
import pbl6.ctsv.mghp.entity.intake.IntakeDocument;
import pbl6.ctsv.mghp.entity.intake.IntakeDocumentCheck;
import pbl6.ctsv.mghp.entity.intake.IntakeSemesterRequest;
import pbl6.ctsv.mghp.entity.intake.IntakeSubmission;
import pbl6.ctsv.mghp.mapper.intake.IntakeMapping;
import pbl6.ctsv.mghp.repository.evaluation.EvaluationRepository;
import pbl6.ctsv.mghp.repository.intake.IntakeRepository;
import pbl6.ctsv.mghp.service.evidence.EvidenceSourceManifest;
import pbl6.ctsv.mghp.validator.decision.DecisionRules;

@Component
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public final class ReviewSourceAccess {

    public record Blocker(String applicationId, String submissionId, String code) {
    }

    public record Snapshot(String sha256, int eligibleCount, int excludedCount, List<Blocker> blockers) {
    }

    private final IntakeRepository intakeRepository;

    private final EvaluationRepository evaluations;

    private final EvaluationService service;

    private final ObjectMapper json;

    private final EvidenceSourceManifest manifests;

    public ReviewSourceAccess(IntakeRepository intakeRepository, EvaluationRepository evaluations,
            EvaluationService service, ObjectMapper json, EvidenceSourceManifest manifests) {
        this.intakeRepository = intakeRepository;
        this.evaluations = evaluations;
        this.service = service;
        this.json = json;
        this.manifests = manifests;
    }

    /**
     * Intake handoff is independent of hard-copy assessment: do not require XET to finish
     * online review.
     */
    public Snapshot readIntake(long roundId) {
        evaluations.flush();
        var facts = new ArrayList<Object>();
        var blockers = new ArrayList<Blocker>();
        int eligible = 0, excluded = 0;
        var heads = evaluations.findHoSoForReviewSourceAccessReadIntake(roundId, roundId);
        facts.add(heads);
        for (var head : heads) {
            String state = Objects.toString(head.get("status"), "");
            if (Set.of("rejected", "withdrawn").contains(state)) {
                excluded++;
                continue;
            }
            if ("approved".equals(state) && head.get("submissionId") != null) {
                eligible++;
                continue;
            }
            blockers.add(new Blocker(head.get("id").toString(), Objects.toString(head.get("submissionId"), null),
                    "INTAKE_UNRESOLVED"));
        }
        var supplements = evaluations.findYeuCauBoSungForReviewSourceAccessReadIntake(roundId);
        facts.add(supplements);
        for (var s : supplements) {
            var items = evaluations.findNoiDungBoSungForReviewSourceAccessReadIntake(s.get("id"));
            facts.add(items);
            String state = Objects.toString(s.get("status"), "");
            if (!Set.of("completed", "cancelled").contains(state) || "completed".equals(state) && items.stream()
                .anyMatch(i -> !Set.of("satisfied", "unsatisfied", "not_applicable")
                    .contains(Objects.toString(i.get("result"), ""))))
                blockers.add(new Blocker(s.get("root").toString(), null, "SUPPLEMENT_UNRESOLVED"));
        }
        return snapshot(facts, eligible, excluded, blockers);
    }

    public Snapshot read(long roundId) {
        var round = evaluations.findDotXetForReviewSourceAccessRead(roundId);
        if (round.get("closedAt") != null && (Integer.valueOf(2).equals(round.get("protocol"))
                || Integer.valueOf(3).equals(round.get("protocol"))))
            return manifests.frozen(roundId);
        var legacy = readLegacy(roundId);
        return round.get("closedAt") != null ? legacy : manifests.prepare(roundId, legacy).snapshot();
    }

    public record Seal(int protocol, String sha256, String payload) {
    }

    public Seal seal(long roundId, String expected, long actor, Instant at) {
        var round = evaluations.findDotXetForReviewSourceAccessSeal(roundId);
        if (round.get("closedAt") != null)
            throw IntakeProblem.conflict("EVIDENCE_SOURCE_CONFLICT");
        var prepared = manifests.prepare(roundId, readLegacy(roundId));
        if (!prepared.hash().equals(expected) || !prepared.snapshot().blockers().isEmpty())
            throw IntakeProblem.conflict("EVIDENCE_SOURCE_CONFLICT");
        return new Seal(3, prepared.hash(), manifests.persist(roundId, prepared, actor, at));
    }

    public List<DecisionRules.Source> decisionSources(long roundId) {
        return manifests.decisionSources(roundId);
    }

    private Snapshot readLegacy(long roundId) {
        evaluations.flush();
        var facts = new ArrayList<Object>();
        var blockers = new ArrayList<Blocker>();
        int eligible = 0, excluded = 0;
        var emptyRoots = evaluations.findHoSoForReviewSourceAccessReadLegacy(roundId);
        facts.add(emptyRoots);
        for (var root : emptyRoots)
            if (!"withdrawn".equals(root.get("state")))
                blockers.add(new Blocker(root.get("id").toString(), null, "MISSING_SUBMISSION"));
        var heads = evaluations.findPhienBanHoSoForReviewSourceAccessReadLegacy(roundId, roundId);
        for (var head : heads) {
            long rootId = ((Number) head.get("root")).longValue(), subId = ((Number) head.get("id")).longValue();
            var root = intakeRepository.root(rootId);
            var sub = intakeRepository.find(IntakeSubmission.class, subId);
            facts.add(IntakeMapping.map("root", root.id, "status", root.status, "fence",
                    Base64.getEncoder().encodeToString(root.fence), "submission", sub.id));
            if ("withdrawn".equals(root.status) || "rejected".equals(root.status)) {
                excluded++;
                continue;
            }
            var requests = intakeRepository.children(IntakeSemesterRequest.class, "versionId", subId, "id");
            if (requests.isEmpty())
                blockers.add(block(rootId, subId, "MISSING_REQUESTED_SEMESTER"));
            for (var request : requests) {
                var chain = evaluations.sourceChain(root.id, sub.benefitId, request.semesterId,
                        request.policyVersionId);
                facts.add(IntakeMapping.map("semester", request.semesterId, "policy", request.policyVersionId));
                if (chain.isEmpty()) {
                    blockers.add(block(rootId, subId, "MISSING_ASSESSMENT"));
                    continue;
                }
                var e = chain.getFirst();
                facts.add(IntakeMapping.map("evaluation", e.id, "fence", Base64.getEncoder().encodeToString(e.fence),
                        "source", e.submissionId, "update", e.updateSubmissionId, "current", e.current, "state",
                        e.status, "result", e.result, "scope", e.scopeCode));
                if (e.trainingSourceJson != null) {
                    facts.add(IntakeMapping.map("trainingSource", e.trainingSourceJson, "trainingResolution", e.trainingResolutionJson));
                }
                else {
                    facts.add(intakeRepository.student(e.studentId));
                    facts.add(evaluations.findQuaTrinhTheoHocForReviewSourceAccessReadLegacy(e.processId));
                }
                facts.add(evaluations.findHocKyForReviewSourceAccessReadLegacy(e.semesterId));
                facts.add(evaluations.findPhienBanChinhSachForReviewSourceAccessReadLegacy(e.policyVersionId));
                if (e.benefitId != null)
                    facts.add(evaluations.findQuyenHuongForReviewSourceAccessReadLegacy(e.benefitId));
                for (var evidence : evaluations.children(EligibilityEvidence.class, e.id)) {
                    facts.add(IntakeMapping.map("evidence", evidence.id, "result", evidence.result, "from",
                            evidence.from, "to", evidence.to));
                    var d = intakeRepository.find(IntakeDocument.class, evidence.documentId);
                    facts.add(IntakeMapping.map("document", d.id, "file", intakeRepository.fileId(d), "expires",
                            d.expiresOn));
                    facts.add(evaluations.findTepDinhKemForReviewSourceAccessReadLegacy(intakeRepository.fileId(d)));
                    facts.add(intakeRepository.children(IntakeDocumentCheck.class, "documentId", d.id, "id")
                        .stream()
                        .map(c -> IntakeMapping.map("id", c.id, "kind", c.kind, "result", c.result, "previous",
                                c.previousId))
                        .toList());
                }
                facts.add(evaluations.children(EligibilityPeriod.class, e.id)
                    .stream()
                    .map(p -> IntakeMapping.map("id", p.id, "from", p.from, "to", p.to, "evidence", p.evidence))
                    .toList());
                Long source = sub.benefitId == null ? e.submissionId : e.updateSubmissionId;
                if (!"confirmed".equals(e.status) || !Boolean.TRUE.equals(e.current) || !Objects.equals(source, subId)
                        || !Objects.equals(e.roundId, roundId)
                        || e.trainingSourceJson == null && !Objects.equals(e.observedAt, intakeRepository.student(e.studentId).get("observedAt"))) {
                    blockers.add(block(rootId, subId, "STALE_OR_UNCONFIRMED_ASSESSMENT"));
                    continue;
                }
                try {
                    service.ready(e);
                }
                catch (IntakeProblem failure) {
                    blockers.add(block(rootId, subId, "ASSESSMENT_SOURCE_NOT_READY"));
                    continue;
                }
                if ("dat".equals(e.result))
                    eligible++;
                else if (Set.of("khong_dat", "can_xac_minh").contains(e.result) && e.reason != null
                        && !e.reason.isBlank())
                    excluded++;
                else
                    blockers.add(block(rootId, subId, "UNRESOLVED_ASSESSMENT"));
            }
        }
        // Unanswered/expired rounds and unfinished items are blockers, even when no
        // current application is eligible.
        var supplements = evaluations.findYeuCauBoSungForReviewSourceAccessReadLegacy(roundId);
        facts.add(supplements);
        for (var s : supplements) {
            var items = evaluations.findNoiDungBoSungForReviewSourceAccessReadLegacy(s.get("id"));
            facts.add(items);
            if (!Set.of("completed", "cancelled").contains(Objects.toString(s.get("status"), ""))
                    || "completed".equals(s.get("status")) && items.stream()
                        .anyMatch(i -> !Set.of("satisfied", "unsatisfied", "not_applicable")
                            .contains(Objects.toString(i.get("result"), ""))))
                blockers.add(new Blocker(s.get("root").toString(), null, "SUPPLEMENT_UNRESOLVED"));
        }
        return snapshot(facts, eligible, excluded, blockers);
    }

    private Snapshot snapshot(Object facts, int eligible, int excluded, List<Blocker> blockers) {
        try {
            return new Snapshot(
                    HexFormat.of()
                        .formatHex(MessageDigest.getInstance("SHA-256")
                            .digest(json.writeValueAsBytes(IntakeMapping.wire(facts)))),
                    eligible, excluded, List.copyOf(blockers));
        }
        catch (NoSuchAlgorithmException | JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Blocker block(long root, long sub, String code) {
        return new Blocker(Long.toString(root), Long.toString(sub), code);
    }

}
