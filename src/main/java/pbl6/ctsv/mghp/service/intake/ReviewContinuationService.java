package pbl6.ctsv.mghp.service.intake;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import pbl6.ctsv.foundation.api.FoundationAccess.Identity;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;
import pbl6.ctsv.mghp.entity.evidence.EvidenceContext;
import pbl6.ctsv.mghp.entity.intake.IntakeApplication;
import pbl6.ctsv.mghp.entity.intake.IntakeNotification;
import pbl6.ctsv.mghp.entity.intake.IntakeRecipient;
import pbl6.ctsv.mghp.entity.intake.ReviewContinuation;
import pbl6.ctsv.mghp.mapper.intake.IntakeMapping;
import pbl6.ctsv.mghp.repository.intake.IntakeRepository;
import pbl6.ctsv.mghp.repository.intake.ReviewContinuationRepository;
import pbl6.ctsv.mghp.service.evidence.EvidenceContextService;

import static pbl6.ctsv.mghp.mapper.intake.IntakeMapping.*;
import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class ReviewContinuationService {

    public record Accepted(Map<String, Object> body, boolean replay) {
    }

    public final ReviewContinuationRepository reviewContinuationRepository;

    public final EvidenceContextService contexts;

    public final IntakeRepository intakeRepository;

    public ReviewContinuationService(ReviewContinuationRepository reviewContinuationRepository,
            EvidenceContextService contexts) {
        this.reviewContinuationRepository = reviewContinuationRepository;
        this.contexts = contexts;
        this.intakeRepository = contexts.intakeRepository;
    }

    public String blocked(Map<String, Object> round) {
        if (!"open".equals(round.get("state")) || round.get("onlineClosedAt") != null || round.get("sealedAt") != null)
            return "Đợt phải đang công khai và chưa chốt tiếp nhận.";
        if (round.get("opensAt") == null || round.get("deadline") == null
                || contexts.clock.instant().isBefore(((OffsetDateTime) round.get("opensAt")).toInstant())
                || contexts.clock.instant().isAfter(((OffsetDateTime) round.get("deadline")).toInstant()))
            return "Chưa đến hoặc đã hết thời hạn tiếp nhận.";
        return null;
    }

    public String tag(Map<String, Object> round) {
        return contexts.codec.tag("DR-round",
                map("roundId", round.get("id"), "fence", HexFormat.of().formatHex((byte[]) round.get("fence"))));
    }

    public ApplicationDetail eligible(long round, String q, String policy, int page, int size) {
        var target = reviewContinuationRepository.round(round);
        String reason = blocked(target);
        var items = reviewContinuationRepository.eligible(round, q, policy, page, size)
            .stream()
            .map(IntakeMapping::wire)
            .toList();
        return new ApplicationDetail(map("policies", reviewContinuationRepository.policies(round), "roundId", round,
                "canReceive", reason == null, "blockedReason", reason, "items", items, "page", page, "size", size,
                "totalElements", reviewContinuationRepository.count(round, q, policy)), tag(target));
    }

    public Accepted receive(Identity actor, long targetId, JsonNode body, String supplied) {
        shape(body, List.of("operationId", "candidateIds"));
        var operation = operation(body.get("operationId"));
        var ids = array(body.get("candidateIds"), "candidateIds", true).stream()
            .map(n -> id(n, "candidateIds"))
            .sorted()
            .toList();
        if (ids.isEmpty() || ids.size() > 100 || new HashSet<>(ids).size() != ids.size())
            throw IntakeProblem.invalid("candidateIds");
        contexts.config.lockWrites();
        intakeRepository.lockOperation(operation);
        contexts.config.lock(targetId);
        String hash = contexts.codec.hash(map("round", targetId, "candidateIds", ids));
        var replay = reviewContinuationRepository.operation(operation);
        if (!replay.isEmpty()) {
            if (replay.stream().anyMatch(l -> !l.commandHash.equals(hash) || !l.targetRoundId.equals(targetId)))
                throw IntakeProblem.conflict("CONTINUATION_COMMAND_CONFLICT");
            return new Accepted(receipt(operation, targetId, replay), true);
        }
        var target = reviewContinuationRepository.round(targetId);
        ApplicationReads.matchTag(tag(target), supplied);
        if (blocked(target) != null)
            throw IntakeProblem.conflict("CONTINUATION_NOT_ELIGIBLE");
        var sources = ids.stream().map(id -> reviewContinuationRepository.eligible(targetId, id)).toList();
        if (sources.stream().map(s -> s.get("applicationId")).distinct().count() != sources.size())
            throw IntakeProblem.conflict("CONTINUATION_NOT_ELIGIBLE");
        var received = new ArrayList<ReviewContinuation>();
        for (var source : sources) {
            long rootId = ((Number) source.get("applicationId")).longValue();
            intakeRepository.root(rootId);
            var again = reviewContinuationRepository.eligible(targetId,
                    ((Number) source.get("candidateId")).longValue());
            var previous = intakeRepository.findNguCanhCapNhatMinhChungForReviewContinuationReceive(rootId,
                    target.get("semesterId"), source.get("scopeCode"));
            var context = new EvidenceContext();
            context.rootId = rootId;
            context.semesterId = ((Number) target.get("semesterId")).longValue();
            context.scope = source.get("scopeCode").toString();
            context.policyVersionId = ((Number) source.get("policyVersionId")).longValue();
            context.roundId = targetId;
            context.publicationId = null;
            context.sourceSubmissionId = ((Number) source.get("submissionId")).longValue();
            context.sequence = previous.isEmpty() ? 1 : ((Number) previous.getFirst().get("sequence")).intValue() + 1;
            context.previousId = previous.isEmpty() ? null : ((Number) previous.getFirst().get("id")).longValue();
            context.status = "processing";
            context.actorId = actor.userId();
            context.at = contexts.now();
            contexts.evidenceLifecycleRepository.save(context);
            contexts.evidenceLifecycleRepository.refresh(context);
            var link = new ReviewContinuation();
            link.rootId = rootId;
            link.candidateId = ((Number) source.get("candidateId")).longValue();
            link.evaluationId = ((Number) source.get("evaluationId")).longValue();
            link.versionId = ((Number) source.get("versionId")).longValue();
            link.sourceRoundId = ((Number) source.get("sourceRoundId")).longValue();
            link.targetRoundId = targetId;
            link.contextId = context.id;
            link.operationId = operation;
            link.commandHash = hash;
            link.actorId = actor.userId();
            link.at = contexts.now();
            reviewContinuationRepository.save(link);
            contexts.audit(context, null, null, actor, "DR_RECEIVE_CONTINUATION",
                    "Xét tiếp từ " + source.get("sourceRoundName") + ": " + source.get("reason"), null, null, null);
            var reason = "Rà soát giấy của hồ sơ được Hội đồng dời sang đợt tiếp theo.";
            var usedRequirements = intakeRepository.findCanCuDanhGiaForReviewContinuationReceive(link.evaluationId)
                .stream()
                .map(v -> v.get("id").toString())
                .collect(Collectors.toSet());
            for (var requirement : contexts.evidenceLifecycleRepository.requirementOptions(context.policyVersionId)
                .stream()
                .filter(v -> usedRequirements.contains(v.get("id").toString()))
                .toList()) {
                var n = contexts.codec.json.createObjectNode()
                    .put("requirementId", requirement.get("id").toString())
                    .put("subjectKey", Objects.toString(requirement.get("subject"), "theo_yeu_cau_chinh_sach"))
                    .put("reason", reason)
                    .putNull("neededBy");
                contexts.addDuty(actor, context.id, n, contexts.view(context).tag());
            }
            notify(rootId, actor.userId(), "Hồ sơ đã được tiếp nhận xét tiếp",
                    "Chuyên viên đã tiếp nhận hồ sơ vào đợt mới cùng học kỳ. Bạn không cần nộp lại toàn bộ; theo dõi yêu cầu bổ sung nếu có.");
            received.add(link);
        }
        reviewContinuationRepository.touchRound(targetId);
        return new Accepted(receipt(operation, targetId, received), false);
    }

    public Map<String, Object> receipt(UUID operation, long target, List<ReviewContinuation> rows) {
        return map("operationId", operation, "roundId", target, "items", rows.stream()
            .map(l -> map("id", l.id, "candidateId", l.candidateId, "applicationId", l.rootId, "contextId", l.contextId,
                    "sourceRoundId", l.sourceRoundId, "targetRoundId", l.targetRoundId, "status", "processing"))
            .toList());
    }

    public void notify(long root, long actor, String title, String message) {
        var app = intakeRepository.find(IntakeApplication.class, root);
        var owner = intakeRepository.findSinhVienForReviewContinuationNotify(app.studentId).get("id");
        if (owner == null)
            return;
        var n = new IntakeNotification();
        n.module = "MGHP";
        n.title = title;
        n.content = message;
        n.category = "mghp";
        n.objectType = "mghp_ho_so";
        n.objectId = Long.toString(root);
        n.actionUrl = "/mghp/ho-so?ho-so=" + root;
        n.status = "published";
        n.createdBy = actor;
        n.createdAt = contexts.now();
        n.publishedAt = contexts.now();
        intakeRepository.save(n);
        intakeRepository.flush();
        var recipient = new IntakeRecipient();
        recipient.notificationId = n.id;
        recipient.userId = ((Number) owner).longValue();
        recipient.createdAt = contexts.now();
        intakeRepository.save(recipient);
    }

    public ApplicationDetail history(Identity actor, long root) {
        contexts.reads.scoped(actor, root);
        boolean student = actor.studentId() != null;
        var outcomes = intakeRepository.findUngVienPhienBanQdForReviewContinuationHistory(root)
            .stream()
            .filter(row -> !student || row.get("publishedAt") != null)
            .map(IntakeMapping::wire)
            .toList();
        var links = intakeRepository.findLuotXetTiepForReviewContinuationHistory(root)
            .stream()
            .map(IntakeMapping::wire)
            .toList();
        var body = map("applicationId", root, "outcomes", outcomes, "items", links);
        return new ApplicationDetail(body, contexts.codec.tag("DR-history", body));
    }

}
