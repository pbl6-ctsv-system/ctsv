package pbl6.ctsv.mghp.service.evidence;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import pbl6.ctsv.foundation.api.FoundationAccess.Identity;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;
import pbl6.ctsv.mghp.entity.evidence.EvidenceContentItem;
import pbl6.ctsv.mghp.entity.evidence.EvidenceContentRevision;
import pbl6.ctsv.mghp.entity.evidence.EvidenceContext;
import pbl6.ctsv.mghp.entity.evidence.EvidenceDuty;
import pbl6.ctsv.mghp.entity.intake.IntakeApplication;
import pbl6.ctsv.mghp.entity.intake.IntakeDocument;
import pbl6.ctsv.mghp.entity.intake.IntakeNotification;
import pbl6.ctsv.mghp.entity.intake.IntakeRecipient;
import pbl6.ctsv.mghp.entity.intake.IntakeSupplement;
import pbl6.ctsv.mghp.entity.intake.IntakeSupplementItem;
import pbl6.ctsv.mghp.mapper.intake.IntakeMapping;
import pbl6.ctsv.mghp.repository.evidence.EvidenceLifecycleRepository;
import pbl6.ctsv.mghp.repository.intake.IntakeRepository;
import pbl6.ctsv.mghp.service.intake.ApplicationReads;
import pbl6.ctsv.mghp.service.intake.SupplementService;
import pbl6.ctsv.mghp.validator.evidence.EvidenceLifecycleRules;
import pbl6.ctsv.mghp.validator.intake.SupplementRules;

import static pbl6.ctsv.mghp.HandlerException.IntakeProblem.*;
import static pbl6.ctsv.mghp.mapper.intake.IntakeMapping.*;
import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class EvidenceRequestService {

    public record Accepted(ApplicationDetail detail, boolean replay) {
    }

    public final EvidenceContextService contexts;

    public final EvidenceLifecycleRepository evidenceLifecycleRepository;

    public final IntakeRepository intakeRepository;

    public EvidenceRequestService(EvidenceContextService contexts) {
        this.contexts = contexts;
        this.evidenceLifecycleRepository = contexts.evidenceLifecycleRepository;
        this.intakeRepository = contexts.intakeRepository;
    }

    public IntakeSupplement scoped(Identity actor, long id) {
        var s = intakeRepository.find(IntakeSupplement.class, id);
        if (s == null || s.evidenceContextId == null)
            throw missing();
        contexts.context(actor, s.evidenceContextId);
        return s;
    }

    public IntakeSupplement writable(Identity actor, long id, String tag) {
        contexts.config.lockWrites();
        var read = scoped(actor, id);
        var context = evidenceLifecycleRepository.lockContext(read.evidenceContextId);
        var s = intakeRepository.supplement(id);
        ApplicationReads.matchTag(view(s).tag(), tag);
        contexts.requireMutable(context);
        return s;
    }

    public ApplicationDetail get(Identity actor, long id) {
        return view(scoped(actor, id));
    }

    public List<IntakeSupplementItem> items(IntakeSupplement s) {
        return intakeRepository.children(IntakeSupplementItem.class, "supplementId", s.id, "id");
    }

    public Map<String, Object> itemBody(IntakeSupplementItem x) {
        var d = evidenceLifecycleRepository.find(EvidenceDuty.class, x.evidenceDutyId);
        var docs = new ArrayList<Map<String, Object>>();
        if (x.responseDocumentId != null) {
            var doc = intakeRepository.find(IntakeDocument.class, x.responseDocumentId);
            docs.add(map("id", doc.id, "fileId", intakeRepository.fileId(doc), "issuedOn", doc.issuedOn, "expiresOn",
                    doc.expiresOn, "issuer", doc.issuer, "documentNumber", doc.documentNumber, "sourceDocumentId",
                    doc.sourceDocumentId));
        }
        var confirmations = evidenceLifecycleRepository.findXacNhanMinhChungForEvidenceRequestItemBody(x.id)
            .stream()
            .map(IntakeMapping::wire)
            .toList();
        var checks = x.responseDocumentId == null ? List.of()
                : evidenceLifecycleRepository.findKetQuaKiemTraGiayToForEvidenceRequestItemBody(x.responseDocumentId)
                    .stream()
                    .map(IntakeMapping::wire)
                    .toList();
        return map("id", x.id, "duty", contexts.dutyBody(d), "receiptMode", x.receiptMode, "responseDocumentId",
                x.responseDocumentId, "reviewResult", x.result, "reviewedAt", x.reviewedAt, "documents", docs, "checks",
                checks, "confirmations", confirmations);
    }

    public ApplicationDetail view(IntakeSupplement s) {
        var context = evidenceLifecycleRepository.find(EvidenceContext.class, s.evidenceContextId);
        var root = intakeRepository.find(IntakeApplication.class, s.applicationId);
        var revisions = evidenceLifecycleRepository.revisions(s.id)
            .stream()
            .map(v -> map("id", v.id, "number", v.number, "reason", v.reason, "deadline", v.deadline, "roundAtIssue",
                    v.roundId, "issuedAt", v.at, "items",
                    evidenceLifecycleRepository.findMucPhienBanBoSungForEvidenceRequestView(v.id)
                        .stream()
                        .map(IntakeMapping::wire)
                        .toList()))
            .toList();
        var body = map("id", s.id, "contextId", s.evidenceContextId, "application", summary(root), "semesterId",
                s.evidenceSemesterId, "roundId", context.roundId, "student",
                wire(evidenceLifecycleRepository.findSinhVienForEvidenceRequestView(root.studentId)), "semester",
                wire(evidenceLifecycleRepository.findHocKyForEvidenceRequestView(s.evidenceSemesterId)), "status",
                s.status, "reason", s.reason, "deadline", s.deadline, "respondedAt", s.respondedAt, "closedAt",
                s.closedAt, "outcome", s.closureOutcome, "revisionId", s.contentRevisionId, "items",
                items(s).stream().map(this::itemBody).toList(), "revisions", revisions, "history",
                contexts.history(context.id), "overdue",
                Set.of("open", "expired").contains(s.status)
                        && contexts.clock.instant().isAfter(s.deadline.toInstant()),
                "canRespond",
                !evidenceLifecycleRepository.sealed(context) && EvidenceLifecycleRules.canRespond(s.status,
                        s.deadline.toInstant(), contexts.clock.instant()),
                "canEdit",
                !evidenceLifecycleRepository.sealed(context) && "open".equals(s.status)
                        && !contexts.clock.instant().isAfter(s.deadline.toInstant()),
                "sourceSealed", evidenceLifecycleRepository.sealed(context));
        return new ApplicationDetail(body, contexts.codec.tag("EL-request:" + s.id,
                Map.of("fence", HexFormat.of().formatHex(s.fence), "body", body)));
    }

    public List<Long> dutyIds(JsonNode n) {
        var ids = array(n.get("dutyIds"), "dutyIds", true).stream().map(v -> id(v, "dutyIds")).toList();
        if (ids.size() > 100 || new HashSet<>(ids).size() != ids.size())
            throw invalid("dutyIds");
        return ids;
    }

    public OffsetDateTime deadline(JsonNode n) {
        try {
            var v = Instant.parse(text(n.get("deadline"), "deadline", 64, true));
            if (!v.isAfter(contexts.clock.instant()) || v.getNano() % 100 != 0)
                throw invalid("deadline");
            return v.atOffset(ZoneOffset.UTC);
        }
        catch (DateTimeException e) {
            throw invalid("deadline");
        }
    }

    public Accepted create(Identity actor, long contextId, JsonNode n, String tag) {
        shape(n, List.of("operationId", "reason", "deadline", "dutyIds"));
        var op = operation(n.get("operationId"));
        contexts.config.lockWrites();
        intakeRepository.lockOperation(op);
        var context = contexts.context(actor, contextId);
        var previous = evidenceLifecycleRepository.findYeuCauBoSungForEvidenceRequestCreate(op.toString());
        if (!previous.isEmpty()) {
            var s = scoped(actor, ((Number) previous.getFirst().get("id")).longValue());
            var first = evidenceLifecycleRepository.revisions(s.id).getFirst();
            var old = evidenceLifecycleRepository.findMucPhienBanBoSungForEvidenceRequestCreate(first.id)
                .stream()
                .map(v -> ((Number) v.get("id")).longValue())
                .collect(Collectors.toSet());
            if (!s.evidenceContextId.equals(contextId) || !first.reason.equals(SupplementService.reason(n))
                    || !first.deadline.toInstant().equals(Instant.parse(n.path("deadline").asText()))
                    || !old.equals(new HashSet<>(dutyIds(n))))
                throw conflict("SUBMISSION_KEY_CONFLICT");
            return new Accepted(view(s), true);
        }
        context = contexts.writable(actor, contextId, tag);
        var ids = dutyIds(n);
        var due = deadline(n);
        var reason = SupplementService.reason(n);
        var root = intakeRepository.root(context.rootId);
        if (!evidenceLifecycleRepository.findYeuCauBoSungForEvidenceRequestCreate2(root.id).isEmpty())
            throw conflict("SUPPLEMENT_ACTIVE_EXISTS");
        var s = new IntakeSupplement();
        s.applicationId = root.id;
        s.baseVersionId = intakeRepository.versions(root.id).getFirst().id;
        s.evidenceContextId = context.id;
        s.evidenceSemesterId = context.semesterId;
        s.receivingRoundId = context.roundId;
        s.updateType = "periodic_update";
        s.status = "open";
        s.dispatchId = op;
        s.reason = reason;
        s.deadline = due;
        s.requestedBy = actor.userId();
        s.requestedAt = contexts.now();
        s.number = ((Number) evidenceLifecycleRepository.findYeuCauBoSungForEvidenceRequestCreate3(root.id).get("n"))
            .intValue();
        intakeRepository.save(s);
        revision(context, s, ids, actor, reason, due);
        context.status = "processing";
        evidenceLifecycleRepository.touch(context);
        evidenceLifecycleRepository.refresh(s);
        return new Accepted(view(s), false);
    }

    public ApplicationDetail edit(Identity actor, long id, JsonNode n, String tag) {
        shape(n, List.of("reason", "deadline", "dutyIds"));
        var s = writable(actor, id, tag);
        var context = evidenceLifecycleRepository.find(EvidenceContext.class, s.evidenceContextId);
        if (!"open".equals(s.status) || s.respondedAt != null
                || contexts.clock.instant().isAfter(s.deadline.toInstant()))
            throw conflict("SUPPLEMENT_CONTENT_LOCKED");
        var ids = dutyIds(n);
        if (!ids.containsAll(items(s).stream().map(x -> x.evidenceDutyId).toList()))
            throw invalid("dutyIds");
        revision(context, s, ids, actor, SupplementService.reason(n), deadline(n));
        evidenceLifecycleRepository.touch(s);
        return view(s);
    }

    public void revision(EvidenceContext context, IntakeSupplement s, List<Long> ids, Identity actor, String reason,
            OffsetDateTime due) {
        var rev = new EvidenceContentRevision();
        rev.requestId = s.id;
        rev.number = evidenceLifecycleRepository.revisions(s.id).size() + 1;
        rev.reason = reason;
        rev.deadline = due;
        rev.actorId = actor.userId();
        rev.at = contexts.now();
        rev.roundId = context.roundId;
        evidenceLifecycleRepository.save(rev);
        var existing = items(s);
        for (long id : ids) {
            var d = evidenceLifecycleRepository.find(EvidenceDuty.class, id);
            if (!d.contextId.equals(context.id))
                throw missing();
            if ("satisfied".equals(d.status))
                throw conflict("EVIDENCE_ALREADY_PLANNED");
            var content = new EvidenceContentItem();
            content.revisionId = rev.id;
            content.dutyId = d.id;
            content.rules = d.rules;
            content.reason = d.reason;
            evidenceLifecycleRepository.save(content);
            var x = existing.stream().filter(v -> v.evidenceDutyId.equals(d.id)).findFirst().orElse(null);
            if (x == null) {
                x = new IntakeSupplementItem();
                x.supplementId = s.id;
                x.evidenceDutyId = d.id;
                x.requirementId = d.requirementId;
                x.semesterId = context.semesterId;
                x.type = "document";
                x.reason = d.reason;
                intakeRepository.save(x);
            }
            x.contentItemId = content.id;
            d.status = "waiting";
        }
        var old = s.deadline;
        s.contentRevisionId = rev.id;
        s.reason = reason;
        s.deadline = due;
        evidenceLifecycleRepository.flush();
        contexts.audit(context, s, null, actor, "EL_REQUEST_REVISION", reason, old, due, rev.id);
        notify(context, s, actor, rev.id, "Yêu cầu cập nhật minh chứng");
    }

    public ApplicationDetail extend(Identity actor, long id, JsonNode n, String tag) {
        shape(n, List.of("deadline", "reason", "exceptional"));
        var s = writable(actor, id, tag);
        var context = evidenceLifecycleRepository.find(EvidenceContext.class, s.evidenceContextId);
        Boolean exception = bool(n.get("exceptional"), "exceptional");
        if (exception == null)
            throw invalid("exceptional");
        if (!EvidenceLifecycleRules.canExtend(s.status, s.deadline.toInstant(), contexts.clock.instant(), exception,
                evidenceLifecycleRepository.sealed(context)))
            throw conflict("SUPPLEMENT_EXCEPTION_NOT_ALLOWED");
        var due = deadline(n);
        if (!due.isAfter(s.deadline))
            throw invalid("deadline");
        var reason = SupplementService.reason(n);
        var old = s.deadline;
        revision(context, s, items(s).stream().map(x -> x.evidenceDutyId).toList(), actor, s.reason, due);
        s.status = "open";
        evidenceLifecycleRepository.touch(s);
        contexts.audit(context, s, null, actor, exception ? "EL_EXCEPTION_EXTEND" : "EL_EXTEND", reason, old, due,
                s.contentRevisionId);
        return view(s);
    }

    public ApplicationDetail close(Identity actor, long id, JsonNode n, String tag, boolean cancel) {
        shape(n, List.of("reason"));
        var s = writable(actor, id, tag);
        var context = evidenceLifecycleRepository.find(EvidenceContext.class, s.evidenceContextId);
        String outcome = cancel ? "cancelled" : EvidenceLifecycleRules.outcome(s.status, s.deadline.toInstant(),
                contexts.clock.instant(), items(s).stream().map(x -> x.result).toList());
        if (!SupplementRules.ACTIVE.contains(s.status))
            throw conflict("SUPPLEMENT_STATE_CONFLICT");
        for (var x : items(s)) {
            var d = evidenceLifecycleRepository.find(EvidenceDuty.class, x.evidenceDutyId);
            if (cancel) {
                if (!EvidenceLifecycleRules.FINAL_RESULTS.contains(Objects.toString(x.result, "")))
                    d.status = "needed";
            }
            else if ("no_response".equals(outcome)) {
                x.result = "unsatisfied";
                x.reviewerId = actor.userId();
                x.reviewedAt = contexts.now();
                d.status = "unsatisfied";
            }
        }
        s.closureOutcome = outcome;
        s.status = cancel ? "cancelled" : "completed";
        s.closedAt = contexts.now();
        evidenceLifecycleRepository.refresh(s);
        context.status = evidenceLifecycleRepository.duties(context.id)
            .stream()
            .allMatch(d -> Set.of("satisfied", "unsatisfied").contains(d.status)) ? "resolved" : "planning";
        evidenceLifecycleRepository.touch(context);
        contexts.audit(context, s, null, actor, cancel ? "EL_CANCEL" : "EL_COMPLETE", SupplementService.reason(n), null,
                null, s.contentRevisionId);
        notify(context, s, actor, s.contentRevisionId, "Đã xử lý yêu cầu cập nhật minh chứng");
        return view(s);
    }

    public void notify(EvidenceContext context, IntakeSupplement s, Identity actor, long revision, String title) {
        var root = intakeRepository.find(IntakeApplication.class, context.rootId);
        var owner = evidenceLifecycleRepository.findSinhVienForEvidenceRequestNotify(root.studentId).get("owner");
        if (!(owner instanceof Long user))
            throw conflict("IDENTITY_MAPPING_REQUIRED");
        var n = new IntakeNotification();
        n.module = "MGHP";
        n.title = title;
        n.content = title + " · " + root.code + " · phiên bản "
                + evidenceLifecycleRepository.find(EvidenceContentRevision.class, revision).number;
        n.category = "mghp";
        n.objectType = "mghp_yeu_cau_bo_sung";
        n.objectId = s.id.toString();
        n.actionUrl = "/mghp/minh-chung?yeu-cau=" + s.id + "&phien-ban=" + revision;
        n.deadline = s.deadline;
        n.status = "published";
        n.publishedAt = contexts.now();
        n.createdAt = contexts.now();
        n.createdBy = actor.userId();
        intakeRepository.save(n);
        var recipient = new IntakeRecipient();
        recipient.notificationId = n.id;
        recipient.userId = user;
        recipient.createdAt = contexts.now();
        intakeRepository.save(recipient);
    }

}
