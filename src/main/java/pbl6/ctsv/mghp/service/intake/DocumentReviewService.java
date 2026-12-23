package pbl6.ctsv.mghp.service.intake;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import pbl6.ctsv.foundation.api.FoundationAccess.Identity;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.entity.intake.IntakeApplicationEvent;
import pbl6.ctsv.mghp.entity.intake.IntakeComparison;
import pbl6.ctsv.mghp.entity.intake.IntakeDocument;
import pbl6.ctsv.mghp.entity.intake.IntakeDocumentCheck;
import pbl6.ctsv.mghp.entity.intake.IntakeSubmission;
import pbl6.ctsv.mghp.mapper.intake.IntakeMapping;
import pbl6.ctsv.mghp.repository.intake.IntakeRepository;
import pbl6.ctsv.mghp.repository.intake.OnlineChecklistRepository;
import pbl6.ctsv.mghp.service.round.IntakeConfiguration;

import static pbl6.ctsv.mghp.HandlerException.IntakeProblem.*;
import static pbl6.ctsv.mghp.mapper.intake.IntakeMapping.*;
import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class DocumentReviewService {

    private static final Set<String> KINDS = Set.of("form", "content", "validity", "subject");

    private static final Set<String> RESULTS = Set.of("pass", "fail", "needs_verification", "not_applicable");

    private final IntakeRepository intakeRepository;

    private final ApplicationReads reads;

    private final IntakeConfiguration configuration;

    private final OnlineChecklistRepository checklists;

    public DocumentReviewService(IntakeRepository intakeRepository, ApplicationReads reads,
            IntakeConfiguration configuration, OnlineChecklistRepository checklists) {
        this.intakeRepository = intakeRepository;
        this.reads = reads;
        this.configuration = configuration;
        this.checklists = checklists;
    }

    public Object context(long id) {
        var root = intakeRepository.root(id);
        var versions = intakeRepository.versions(id).stream().filter(v -> v.evidenceContextId == null).toList();
        var comparisons = versions.stream()
            .findFirst()
            .stream()
            .flatMap(v -> intakeRepository.children(IntakeComparison.class, "versionId", v.id, "id").stream())
            .filter(c -> CLAIMS.contains(c.field))
            .map(c -> map("field", c.field, "declaredValue", c.claimed, "sourceValue", c.source, "status", c.result,
                    "observedAt", c.observedAt))
            .toList();
        var documents = versions.stream()
            .flatMap(v -> intakeRepository.children(IntakeDocument.class, "versionId", v.id, "id").stream())
            .map(d -> map("id", d.id, "submissionId", d.versionId, "requirementId", d.requirementId, "fileId",
                    intakeRepository.fileId(d), "documentNumber", d.documentNumber, "issuer", d.issuer, "issuedOn",
                    d.issuedOn, "expiresOn", d.expiresOn, "checks",
                    intakeRepository.children(IntakeDocumentCheck.class, "documentId", d.id, "id")
                        .stream()
                        .map(DocumentReviewService::view)
                        .toList()))
            .toList();
        var evaluations = intakeRepository.findDanhGiaDieuKienForDocumentReviewContext(id, id)
            .stream()
            .map(IntakeMapping::wire)
            .toList();
        return map("applicationId", root.id, "submittedVersions",
                versions.stream().map(IntakeMapping::version).toList(), "comparisons", comparisons, "documents",
                documents, "evaluations", evaluations, "onlineChecklist",
                checklists.context(root, versions.isEmpty() ? null : versions.getFirst()), "onlineChecklistHistory",
                checklists.history(root.id, versions.stream().map(v -> v.id).toList()));
    }

    public Object check(Identity actor, long id, JsonNode input, String tag, boolean hardCopy, Instant received) {
        configuration.lockWrites();
        var row = new IntakeDocumentCheck();
        if (hardCopy) {
            shape(input, List.of("received", "note"));
            if (!input.get("received").isBoolean())
                throw invalid("received");
            row.kind = "hard_copy";
            row.result = input.get("received").asBoolean() ? "received" : "not_received";
            row.note = text(input.get("note"), "note", 4000, false);
        }
        else {
            shape(input, List.of("kind", "result", "note", "replacesCheckId"));
            row.kind = SupplementService.choice(input, "kind", KINDS);
            row.result = SupplementService.choice(input, "result", RESULTS);
            row.note = text(input.get("note"), "note", 4000, !"pass".equals(row.result));
            row.previousId = nullableId(input, "replacesCheckId");
        }
        long rootId = (Long) intakeRepository.findGiayToHoSoForDocumentReviewCheck(id).get("ho_so_id");
        var root = intakeRepository.root(rootId);
        reads.match(root, tag);
        if (intakeRepository.terminalReview(rootId))
            throw conflict("DOCUMENT_VERSION_CONFLICT");
        if (hardCopy && !"approved".equals(root.status))
            throw conflict("DOCUMENT_VERSION_CONFLICT");
        var document = intakeRepository.find(IntakeDocument.class, id);
        if (intakeRepository.find(IntakeSubmission.class, document.versionId).evidenceContextId != null)
            throw conflict("EVIDENCE_WORKFLOW_REQUIRED");
        var current = intakeRepository.versions(rootId)
            .stream()
            .filter(v -> v.evidenceContextId == null)
            .findFirst()
            .orElseThrow(IntakeProblem::missing);
        long receiving = current.roundId == null ? root.roundId : current.roundId;
        if (hardCopy || "approved".equals(root.status))
            configuration.requireHardCopyOpen(receiving);
        else
            configuration.requireIntakeOpen(receiving);
        if (!document.versionId.equals(current.id)
                || Set.of("withdrawn", "rejected").contains(root.status == null ? "" : root.status))
            throw conflict("DOCUMENT_VERSION_CONFLICT");
        if ("not_applicable".equals(row.result) && !notApplicable(row.kind, document))
            throw invalid("result");
        var previous = intakeRepository.children(IntakeDocumentCheck.class, "documentId", id, "id desc")
            .stream()
            .filter(c -> row.kind.equals(c.kind))
            .findFirst()
            .orElse(null);
        if (hardCopy && previous != null)
            row.previousId = previous.id;
        if (row.previousId != null && (previous == null || !row.previousId.equals(previous.id)))
            throw conflict("DOCUMENT_VERSION_CONFLICT");
        row.documentId = document.id;
        row.actorId = actor.userId();
        row.checkedAt = received.atOffset(ZoneOffset.UTC);
        intakeRepository.save(row);
        intakeRepository.change(root, root.status, row.checkedAt, null);
        var event = new IntakeApplicationEvent();
        event.applicationId = root.id;
        event.versionId = current.id;
        event.actorId = actor.userId();
        event.actorType = "user";
        event.action = "document_check:" + row.id;
        event.reason = row.note;
        event.current = root.status;
        event.previous = root.status;
        event.createdAt = row.checkedAt;
        event.requestId = UUID.randomUUID();
        intakeRepository.save(event);
        return view(row);
    }

    private boolean notApplicable(String kind, IntakeDocument document) {
        if (!"validity".equals(kind) || document.expiresOn != null)
            return false;
        var requirement = intakeRepository.findGiayToBatBuocForDocumentReviewNotApplicable(document.requirementId);
        return requirement.get("tuoi_toi_da_giay_to_theo_ngay") == null;
    }

    private static Object view(IntakeDocumentCheck row) {
        return map("id", row.id, "documentId", row.documentId, "kind", row.kind, "result", row.result, "note", row.note,
                "previousCheckId", row.previousId, "checkedAt", row.checkedAt);
    }

}
