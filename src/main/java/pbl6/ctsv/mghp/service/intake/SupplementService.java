package pbl6.ctsv.mghp.service.intake;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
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
import pbl6.ctsv.mghp.entity.intake.IntakeApplication;
import pbl6.ctsv.mghp.entity.intake.IntakeApplicationEvent;
import pbl6.ctsv.mghp.entity.intake.IntakeDocument;
import pbl6.ctsv.mghp.entity.intake.IntakeSubmission;
import pbl6.ctsv.mghp.entity.intake.IntakeSupplement;
import pbl6.ctsv.mghp.entity.intake.IntakeSupplementItem;
import pbl6.ctsv.mghp.repository.intake.IntakeRepository;
import pbl6.ctsv.mghp.service.round.IntakeConfiguration;
import pbl6.ctsv.mghp.validator.intake.ApplicationDispositionRules;
import pbl6.ctsv.mghp.validator.intake.SupplementRules;

import static pbl6.ctsv.mghp.HandlerException.IntakeProblem.*;
import static pbl6.ctsv.mghp.mapper.intake.IntakeMapping.*;
import static pbl6.ctsv.mghp.service.intake.ApplicationReads.matchTag;
import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class SupplementService {

    private static final Set<String> UPDATES = Set.of("initial_supplement", "periodic_update", "information_change",
            "legal_refresh");

    private static final Set<String> REVIEW_RESULTS = Set.of("satisfied", "unsatisfied", "needs_verification",
            "not_applicable");

    private static final Set<String> INITIAL_ROOTS = Set.of("submitted", "processing", "supplementing",
            "supplement_responded");

    private final IntakeRepository intakeRepository;

    private final ApplicationReads reads;

    private final ApplicationService submissions;

    private final IntakeConfiguration configuration;

    private final InboxService inbox;

    private final ObjectMapper json;

    public SupplementService(IntakeRepository intakeRepository, ApplicationReads reads, ApplicationService submissions,
            IntakeConfiguration configuration, InboxService inbox, ObjectMapper json) {
        this.intakeRepository = intakeRepository;
        this.reads = reads;
        this.submissions = submissions;
        this.configuration = configuration;
        this.inbox = inbox;
        this.json = json;
    }

    private record Locked(IntakeApplication root, IntakeSupplement round) {
    }

    public ApplicationDetail get(Identity actor, boolean staff, long id, boolean context) {
        var locked = lock(actor, staff, id);
        return context ? context(locked, staff) : view(locked.round, staff);
    }

    public ApplicationDetail create(Identity actor, long rootId, JsonNode input, String tag, Instant received) {
        configuration.lockWrites();
        if (input != null && input.isObject() && input.size() == 2 && input.has("reason") && input.has("deadline")) {
            long receiving = (Long) intakeRepository.findHoSoForSupplementCreate(rootId).get("dot_xet_id");
            configuration.lock(receiving);
            var root = intakeRepository.root(rootId);
            reads.match(root, tag);
            var versions = intakeRepository.versions(rootId);
            if (versions.isEmpty())
                throw conflict("SUPPLEMENT_NOT_ALLOWED");
            var simple = json.createObjectNode();
            simple.put("sourceVersionId", versions.getFirst().id.toString());
            simple.put("receivingRoundId", Long.toString(receiving));
            simple.putNull("benefitId");
            simple.put("updateType", "initial_supplement");
            simple.set("reason", input.get("reason"));
            simple.set("deadline", input.get("deadline"));
            var item = simple.putArray("items").addObject();
            item.put("type", "general");
            item.set("reason", input.get("reason"));
            for (var field : List.of("requirementId", "documentId", "semesterId", "evaluationId", "declarationField"))
                item.putNull(field);
            input = simple;
        }
        shape(input, List.of("sourceVersionId", "receivingRoundId", "benefitId", "updateType", "reason", "deadline",
                "items"));
        long versionId = id(input.get("sourceVersionId"), "sourceVersionId");
        long receiving = id(input.get("receivingRoundId"), "receivingRoundId");
        Long benefitId = nullableId(input, "benefitId");
        String updateType = choice(input, "updateType", UPDATES);
        if (!"initial_supplement".equals(updateType))
            throw new IntakeProblem(410, "EVIDENCE_UPDATE_WORKFLOW_MOVED", "request");
        String reason = reason(input);
        OffsetDateTime deadline = deadline(input, received);
        var round = receivingRound(receiving, "SUPPLEMENT_NOT_ALLOWED");
        var root = intakeRepository.root(rootId);
        reads.match(root, tag);
        var former = intakeRepository.children(IntakeSupplement.class, "applicationId", rootId, "number desc");
        var versions = intakeRepository.versions(rootId);
        boolean initial = "initial_supplement".equals(updateType);
        if (versions.isEmpty() || !Objects.equals(versions.getFirst().id, versionId)
                || former.stream().anyMatch(s -> s.status == null || SupplementRules.ACTIVE.contains(s.status))
                || "withdrawn".equals(root.status) || "rejected".equals(root.status)
                || instant(round.get("opensAt")) == null
                || deadline.toInstant().isBefore(instant(round.get("opensAt"))))
            throw conflict("SUPPLEMENT_NOT_ALLOWED");
        if (initial) {
            if (benefitId != null || !root.roundId.equals(receiving) || root.status == null
                    || !INITIAL_ROOTS.contains(root.status) || intakeRepository.confirmed(root))
                throw conflict("SUPPLEMENT_NOT_ALLOWED");
        }
        else if (benefitId == null || root.roundId.equals(receiving) || !matchesBenefit(root, benefitId)
                || IntakeConfiguration.list(round, "policyVersions")
                    .stream()
                    .noneMatch(row -> Objects.equals(
                            configuration.policy(Long.parseLong(row.get("policyVersionId").toString())).get("policyId"),
                            root.policyId.toString()))) {
            throw conflict("SUPPLEMENT_NOT_ALLOWED");
        }
        var items = array(input.get("items"), "items", true).stream()
            .map(n -> item(root, versions.getFirst(), n))
            .toList();
        var now = received.atOffset(ZoneOffset.UTC);
        var supplement = new IntakeSupplement();
        supplement.applicationId = root.id;
        supplement.baseVersionId = versionId;
        supplement.receivingRoundId = receiving;
        supplement.benefitId = benefitId;
        supplement.updateType = updateType;
        supplement.status = "open";
        supplement.number = former.isEmpty() ? 1 : Math.addExact(former.getFirst().number, 1);
        supplement.reason = reason;
        supplement.deadline = deadline;
        supplement.requestedBy = actor.userId();
        supplement.requestedAt = now;
        intakeRepository.save(supplement);
        for (var item : items) {
            item.supplementId = supplement.id;
            intakeRepository.save(item);
        }
        intakeRepository.change(root, initial ? "supplementing" : root.status, now, null);
        audit(root, supplement, null, actor, "request_supplement", null, "open", reason, now, null, deadline);
        var recipient = intakeRepository.findSinhVienForSupplementCreate(root.studentId).get("nguoi_dung_id");
        if (recipient instanceof Long user)
            inbox.publish(root, actor.userId(), user, "Có yêu cầu bổ sung hồ sơ", now, supplement);
        return view(supplement, true);
    }

    public Object extend(Identity actor, long id, JsonNode input, String tag, Instant received) {
        configuration.lockWrites();
        shape(input, List.of("deadline", "reason"));
        var newDeadline = deadline(input, received);
        var reason = reason(input);
        var locked = lock(actor, true, id);
        var row = locked.round;
        requireLegacy(row);
        configuration.requireIntakeOpen(row.receivingRoundId == null ? locked.root.roundId : row.receivingRoundId);
        matchTag(view(row, true).tag(), tag);
        var old = row.deadline;
        var previous = row.status;
        if (previous == null || !SupplementRules.ACTIVE.contains(previous) || old == null || !newDeadline.isAfter(old))
            throw conflict("SUPPLEMENT_STATE_CONFLICT");
        String state = "expired".equals(previous) ? "open" : previous;
        intakeRepository.changeSupplement(row, state, newDeadline, row.respondedAt, row.closedAt);
        audit(locked.root, row, null, actor, "extend_supplement", previous, state, reason,
                received.atOffset(ZoneOffset.UTC), old, newDeadline);
        return view(row, true).body();
    }

    public ApplicationService.Accepted respond(Identity actor, long id, JsonNode input, String tag, Instant received) {
        configuration.lockWrites();
        shape(input, input.has("sourceReference") ? ApplicationService.FIELDS : ApplicationService.LEGACY_FIELDS);
        long roundId = id(input.get("roundId"), "roundId");
        Long process = input.has("sourceReference") ? null : nullableId(input, "studyProcessId");
        long policyVersion = id(input.get("policyVersionId"), "policyVersionId");
        var operation = operation(input.get("operationId"));
        var hash = submissions.hash("supplement:" + id, input);
        var target = intakeRepository.findYeuCauBoSungForSupplementRespond(id, actor.studentId());
        if (target.isEmpty())
            throw missing();
        intakeRepository.lockOperation(operation);
        var replay = intakeRepository.replay(operation);
        if (replay != null) {
            if (!Objects.equals(replay.supplementId, id) || !hash.equals(replay.hash))
                throw conflict("SUBMISSION_KEY_CONFLICT");
            return new ApplicationService.Accepted(reads.scoped(actor, replay.applicationId), replay, true);
        }
        if (!Objects.equals(target.getFirst().get("dot_tiep_nhan_id"), roundId))
            throw conflict("APPLICATION_IDENTITY_CONFLICT");
        var currentRound = receivingRound(roundId, "SUBMISSION_NOT_ALLOWED");
        var locked = lock(actor, false, id);
        var row = locked.round;
        requireLegacy(row);
        var root = locked.root;
        matchTag(context(locked, false).tag(), tag);
        if (!SupplementRules.acceptsResponse(row.status, (String) currentRound.get("status"),
                instant(currentRound.get("opensAt")), row.deadline == null ? null : row.deadline.toInstant(), received)
                || "withdrawn".equals(root.status) || "rejected".equals(root.status) || row.updateType == null)
            throw conflict("SUBMISSION_NOT_ALLOWED");
        if (!input.has("sourceReference") && !Objects.equals(root.processId, process))
            throw conflict("APPLICATION_IDENTITY_CONFLICT");
        process = root.processId;
        boolean initial = "initial_supplement".equals(row.updateType);
        if (initial) {
            if (!root.policyVersionId.equals(policyVersion))
                throw conflict("APPLICATION_IDENTITY_CONFLICT");
        }
        else {
            if (IntakeConfiguration.list(currentRound, "policyVersions")
                .stream()
                .noneMatch(p -> Long.toString(policyVersion).equals(p.get("policyVersionId"))))
                throw conflict("SUBMISSION_NOT_ALLOWED");
            if (!root.policyId.toString().equals(configuration.policy(policyVersion).get("policyId")))
                throw conflict("APPLICATION_IDENTITY_CONFLICT");
        }
        var result = submissions.persistSubmission(actor, root, roundId, process, policyVersion, input, operation, hash,
                received, row);
        var now = received.atOffset(ZoneOffset.UTC);
        intakeRepository.change(root,
                "initial_supplement".equals(row.updateType) ? "supplement_responded" : root.status, now, null);
        intakeRepository.changeSupplement(row, "responded", row.deadline, now, null);
        audit(root, row, result.version(), actor, "respond_supplement", "open", "responded", null, now, null, null);
        return result;
    }

    public Object review(Identity actor, long itemId, JsonNode input, String tag, Instant received) {
        configuration.lockWrites();
        shape(input, List.of("responseDocumentId", "result", "reason"));
        var reason = reason(input);
        var documentId = nullableId(input, "responseDocumentId");
        String result = choice(input, "result", REVIEW_RESULTS);
        long supplementId = (Long) intakeRepository.findNoiDungBoSungForSupplementReview(itemId)
            .get("yeu_cau_bo_sung_id");
        var locked = lock(actor, true, supplementId);
        var row = locked.round;
        requireLegacy(row);
        configuration.requireIntakeOpen(row.receivingRoundId == null ? locked.root.roundId : row.receivingRoundId);
        matchTag(view(row, true).tag(), tag);
        if (!"responded".equals(row.status))
            throw conflict("SUPPLEMENT_STATE_CONFLICT");
        var item = intakeRepository.find(IntakeSupplementItem.class, itemId);
        if (documentId != null) {
            var document = intakeRepository.find(IntakeDocument.class, documentId);
            var reply = response(row);
            if (document == null || reply == null || !reply.id.equals(document.versionId) || item.requirementId == null
                    || !item.requirementId.equals(document.requirementId))
                throw conflict("SUPPLEMENT_STATE_CONFLICT");
        }
        var now = received.atOffset(ZoneOffset.UTC);
        item.responseDocumentId = documentId;
        item.result = result;
        item.reviewerId = actor.userId();
        item.reviewedAt = now;
        intakeRepository.changeSupplement(row, row.status, row.deadline, row.respondedAt, row.closedAt);
        audit(locked.root, row, null, actor, "review_supplement_item:" + item.id, null, result, reason, now, null,
                null);
        return view(row, true).body();
    }

    public ApplicationDetail close(Identity actor, long id, String reason, String tag, boolean complete,
            Instant received) {
        configuration.lockWrites();
        var locked = lock(actor, true, id);
        var row = locked.round;
        requireLegacy(row);
        configuration.requireIntakeOpen(row.receivingRoundId == null ? locked.root.roundId : row.receivingRoundId);
        matchTag(view(row, true).tag(), tag);
        String previous = row.status;
        if (!complete && "cancelled".equals(previous))
            return view(row, true);
        if (complete) {
            if (!SupplementRules.ready(previous, items(row).stream().map(i -> i.result).toList()))
                throw conflict("SUPPLEMENT_NOT_READY");
        }
        else if (previous == null || !SupplementRules.ACTIVE.contains(previous)) {
            throw conflict("SUPPLEMENT_STATE_CONFLICT");
        }
        String state = complete ? "completed" : "cancelled";
        var now = received.atOffset(ZoneOffset.UTC);
        if (Set.of("supplementing", "supplement_responded")
            .contains(locked.root.status == null ? "" : locked.root.status))
            intakeRepository.change(locked.root, "processing", now, null);
        intakeRepository.changeSupplement(row, state, row.deadline, row.respondedAt, now);
        audit(locked.root, row, null, actor, complete ? "complete_supplement" : "cancel_supplement", previous, state,
                reason, now, null, null);
        return view(row, true);
    }

    private Locked lock(Identity actor, boolean staff, long id) {
        long rootId = (Long) intakeRepository.findYeuCauBoSungForSupplementLock(id).get("ho_so_id");
        var root = staff ? intakeRepository.root(rootId) : reads.scoped(actor, rootId);
        return new Locked(root, intakeRepository.supplement(id));
    }

    private static void requireLegacy(IntakeSupplement row) {
        if (row.evidenceContextId != null)
            throw conflict("EVIDENCE_WORKFLOW_REQUIRED");
    }

    private Map<String, Object> receivingRound(long id, String code) {
        if (!intakeRepository.existsDotXetForSupplementReceivingRound(id))
            throw conflict(code);
        configuration.lock(id);
        configuration.requireIntakeOpen(id);
        var round = configuration.publicRound(id);
        if (!"open".equals(round.get("status")) && !"closed".equals(round.get("status")))
            throw conflict(code);
        return round;
    }

    private boolean matchesBenefit(IntakeApplication root, long benefitId) {
        return intakeRepository.existsQuyenHuongForSupplementMatchesBenefit(benefitId, root.studentId, root.processId,
                root.policyId, root.id);
    }

    private IntakeSupplementItem item(IntakeApplication root, IntakeSubmission base, JsonNode input) {
        shape(input, List.of("requirementId", "documentId", "semesterId", "evaluationId", "declarationField", "type",
                "reason"));
        var item = new IntakeSupplementItem();
        item.requirementId = nullableId(input, "requirementId");
        item.documentId = nullableId(input, "documentId");
        item.semesterId = nullableId(input, "semesterId");
        item.evaluationId = nullableId(input, "evaluationId");
        item.declarationField = text(input.get("declarationField"), "declarationField", 128, false);
        item.type = choice(input, "type", Set.of("document", "declaration", "semester", "evaluation", "general"));
        item.reason = reason(input);
        if (switch (item.type) {
            case "document" -> item.requirementId == null;
            case "declaration" -> item.declarationField == null;
            case "semester" -> item.semesterId == null;
            case "general" -> !ApplicationDispositionRules.generalTarget(item.requirementId, item.documentId,
                    item.semesterId, item.evaluationId, item.declarationField);
            default -> item.evaluationId == null;
        })
            throw invalid("items");
        if (item.declarationField != null && !CLAIMS.contains(item.declarationField))
            throw invalid("declarationField");
        var basePolicy = base.policyVersionId == null ? root.policyVersionId : base.policyVersionId;
        if (item.requirementId != null && IntakeConfiguration.list(configuration.policy(basePolicy), "documentGroups")
            .stream()
            .flatMap(group -> IntakeConfiguration.list(group, "documents").stream())
            .noneMatch(doc -> item.requirementId.toString().equals(doc.get("id"))))
            throw conflict("SUPPLEMENT_NOT_ALLOWED");
        if (item.documentId != null
                && !intakeRepository.existsGiayToHoSoForSupplementItem(item.documentId, base.id, item.requirementId))
            throw conflict("SUPPLEMENT_NOT_ALLOWED");
        if (item.semesterId != null && !intakeRepository.existsHocKyForSupplementItem(item.semesterId))
            throw invalid("semesterId");
        if (item.evaluationId != null && !intakeRepository.existsDanhGiaDieuKienForSupplementItem(item.evaluationId,
                root.studentId, root.processId, root.id, root.id))
            throw conflict("SUPPLEMENT_NOT_ALLOWED");
        return item;
    }

    private List<IntakeSupplementItem> items(IntakeSupplement row) {
        return intakeRepository.children(IntakeSupplementItem.class, "supplementId", row.id, "id");
    }

    private IntakeSubmission response(IntakeSupplement row) {
        return intakeRepository.children(IntakeSubmission.class, "supplementId", row.id, "id")
            .stream()
            .findFirst()
            .orElse(null);
    }

    private ApplicationDetail view(IntakeSupplement round, boolean staff) {
        var body = map("id", round.id, "applicationId", round.applicationId, "sourceVersionId", round.baseVersionId,
                "receivingRoundId", round.receivingRoundId, "benefitId", round.benefitId, "roundNumber", round.number,
                "status", round.status, "reason", round.reason, "deadline", round.deadline, "respondedAt",
                round.respondedAt, "closedAt", round.closedAt, "items",
                items(round).stream()
                    .map(i -> map("id", i.id, "requirementId", i.requirementId, "documentId", i.documentId,
                            "semesterId", i.semesterId, "evaluationId", i.evaluationId, "declarationField",
                            i.declarationField, "type", i.type, "reason", i.reason, "responseDocumentId",
                            i.responseDocumentId, "reviewResult", i.result, "reviewedAt", i.reviewedAt))
                    .toList());
        return new ApplicationDetail(body, tag("BS07", staff, round, null, body));
    }

    private ApplicationDetail context(Locked locked, boolean staff) {
        var row = locked.round;
        var latest = response(row);
        var body = map("application", summary(locked.root), "supplement", view(row, staff).body(), "baseDeclaration",
                reads.declaration(locked.root, row.baseVersionId), "baseDocuments", reads.documents(row.baseVersionId),
                "latestResponse", latest == null ? null : acknowledgement(locked.root, latest));
        return new ApplicationDetail(body, tag("BS03-R", staff, row, locked.root, body));
    }

    private String tag(String kind, boolean staff, IntakeSupplement row, IntakeApplication root, Object body) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            digest.update((kind + "|" + row.id + "|" + staff + "|application/json|").getBytes(StandardCharsets.UTF_8));
            digest.update(row.fence);
            if (root != null)
                digest.update(root.fence);
            return "\"" + Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(digest.digest(json.writeValueAsBytes(body))) + "\"";
        }
        catch (IOException | NoSuchAlgorithmException failure) {
            throw new IllegalStateException("Cannot create supplement ETag", failure);
        }
    }

    private void audit(IntakeApplication root, IntakeSupplement row, IntakeSubmission version, Identity actor,
            String action, String previous, String state, String reason, OffsetDateTime now, OffsetDateTime oldDeadline,
            OffsetDateTime newDeadline) {
        var audit = new IntakeApplicationEvent();
        audit.applicationId = root.id;
        audit.supplementId = row.id;
        audit.versionId = version == null ? null : version.id;
        audit.actorId = actor.userId();
        audit.actorType = "user";
        audit.action = action;
        audit.previous = previous;
        audit.current = state;
        audit.reason = reason;
        audit.createdAt = now;
        audit.requestId = version == null ? UUID.randomUUID() : version.operationId;
        audit.oldDeadline = oldDeadline;
        audit.newDeadline = newDeadline;
        intakeRepository.save(audit);
    }

    public static String reason(JsonNode n) {
        return text(n.get("reason"), "reason", 4000, true);
    }

    public static String choice(JsonNode input, String key, Set<String> allowed) {
        String value = text(input.get(key), key, 128, true);
        if (!allowed.contains(value))
            throw invalid(key);
        return value;
    }

    private static OffsetDateTime deadline(JsonNode input, Instant received) {
        try {
            var instant = Instant.parse(text(input.get("deadline"), "deadline", 64, true));
            if (!instant.isAfter(received) || instant.getNano() % 100 != 0)
                throw invalid("deadline");
            return instant.atOffset(ZoneOffset.UTC);
        }
        catch (DateTimeException failure) {
            throw invalid("deadline");
        }
    }

    private static Instant instant(Object value) {
        return value == null ? null : Instant.parse(value.toString());
    }

}
