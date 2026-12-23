package pbl6.ctsv.mghp.service.evidence;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import pbl6.ctsv.foundation.api.FoundationAccess.Identity;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.entity.evidence.EvidenceDuty;
import pbl6.ctsv.mghp.entity.intake.IntakeApplication;
import pbl6.ctsv.mghp.entity.intake.IntakeDocument;
import pbl6.ctsv.mghp.entity.intake.IntakeEvidenceLink;
import pbl6.ctsv.mghp.entity.intake.IntakeRelatedPerson;
import pbl6.ctsv.mghp.entity.intake.IntakeSemesterRequest;
import pbl6.ctsv.mghp.entity.intake.IntakeSubmission;
import pbl6.ctsv.mghp.repository.evidence.EvidenceLifecycleRepository;
import pbl6.ctsv.mghp.repository.intake.IntakeRepository;
import pbl6.ctsv.mghp.service.intake.ApplicationReads;
import pbl6.ctsv.mghp.service.intake.SupplementService;
import pbl6.ctsv.mghp.validator.evidence.EvidenceLifecycleRules;

import static pbl6.ctsv.mghp.HandlerException.IntakeProblem.*;
import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class EvidenceResponseWriter {

    public final EvidenceRequestService requests;

    public final EvidenceContextService contexts;

    public final EvidenceLifecycleRepository evidenceLifecycleRepository;

    public final IntakeRepository intakeRepository;

    public EvidenceResponseWriter(EvidenceRequestService requests) {
        this.requests = requests;
        this.contexts = requests.contexts;
        this.evidenceLifecycleRepository = requests.evidenceLifecycleRepository;
        this.intakeRepository = requests.intakeRepository;
    }

    public EvidenceRequestService.Accepted respond(Identity actor, long requestId, JsonNode n, String tag) {
        if (actor.studentId() == null)
            throw new IntakeProblem(403, "FORBIDDEN", "request");
        shape(n, List.of("operationId", "revisionId", "items"));
        var operation = operation(n.get("operationId"));
        contexts.config.lockWrites();
        intakeRepository.lockOperation(operation);
        var s = requests.scoped(actor, requestId);
        var context = evidenceLifecycleRepository.lockContext(s.evidenceContextId);
        s = intakeRepository.supplement(s.id);
        var existing = intakeRepository.replay(operation);
        String hash = contexts.codec.hash(n);
        if (existing != null) {
            if (!Objects.equals(existing.supplementId, s.id) || !hash.equals(existing.hash))
                throw conflict("SUBMISSION_KEY_CONFLICT");
            return new EvidenceRequestService.Accepted(requests.view(s), true);
        }
        ApplicationReads.matchTag(requests.view(s).tag(), tag);
        contexts.requireMutable(context);
        if (!EvidenceLifecycleRules.canRespond(s.status, s.deadline.toInstant(), contexts.clock.instant()))
            throw conflict("SUPPLEMENT_DEADLINE_PASSED");
        if (!s.contentRevisionId.equals(id(n.get("revisionId"), "revisionId")))
            throw conflict("SUPPLEMENT_CONTENT_LOCKED");
        var root = intakeRepository.root(s.applicationId);
        var entries = array(n.get("items"), "items", true);
        var items = requests.items(s);
        if (entries.size() != items.size())
            throw invalid("items");
        var byId = new LinkedHashMap<Long, JsonNode>();
        for (var entry : entries) {
            shape(entry, List.of("itemId", "mode", "fileId", "sourceDocumentId", "documentNumber", "issuer", "issuedOn",
                    "expiresOn"));
            if (byId.put(id(entry.get("itemId"), "itemId"), entry) != null)
                throw invalid("itemId");
        }
        if (!byId.keySet().equals(new HashSet<>(items.stream().map(x -> x.id).toList())))
            throw invalid("items");
        var base = intakeRepository.find(IntakeSubmission.class, s.baseVersionId);
        var v = copy(base);
        // A paper-only response reuses the explicitly identified source observation;
        // the later semester evaluation captures its own current/semester facts.
        v.trainingSourceJson = base.trainingSourceJson;
        v.applicationId = root.id;
        v.revision = intakeRepository.versions(root.id).getFirst().revision + 1;
        v.operationId = operation;
        v.hash = hash;
        v.actorId = actor.userId();
        v.submittedAt = contexts.now();
        v.createdAt = contexts.now();
        v.type = "periodic_update";
        v.roundId = context.roundId;
        v.supplementId = s.id;
        v.benefitId = s.benefitId;
        v.policyVersionId = context.policyVersionId;
        v.evidenceContextId = context.id;
        v.contentRevisionId = s.contentRevisionId;
        intakeRepository.save(v);
        var people = new HashMap<Long, Long>();
        for (var p : intakeRepository.children(IntakeRelatedPerson.class, "versionId", base.id, "id")) {
            var q = new IntakeRelatedPerson();
            q.versionId = v.id;
            q.relation = p.relation;
            q.fullName = p.fullName;
            q.citizenId = p.citizenId;
            q.ethnicityId = p.ethnicityId;
            q.permanentAddress = p.permanentAddress;
            q.localityCode = p.localityCode;
            q.workplaceUnitId = p.workplaceUnitId;
            q.workplaceName = p.workplaceName;
            q.workplaceGroup = p.workplaceGroup;
            q.employmentStatus = p.employmentStatus;
            q.statusFrom = p.statusFrom;
            q.statusUntil = p.statusUntil;
            q.matchingStaffCode = p.matchingStaffCode;
            intakeRepository.save(q);
            people.put(p.id, q.id);
        }
        var replacing = new HashSet<Long>();
        items.forEach(x -> replacing.add(x.requirementId));
        for (var old : intakeRepository.children(IntakeDocument.class, "versionId", base.id, "id"))
            if (!replacing.contains(old.requirementId)) {
                var d = copyDocument(old);
                d.versionId = v.id;
                d.sourceDocumentId = old.id;
                d.personId = old.personId == null ? null : people.get(old.personId);
                save(d, intakeRepository.fileId(old), actor, root);
            }
        for (var x : items) {
            var entry = byId.get(x.id);
            var duty = evidenceLifecycleRepository.find(EvidenceDuty.class, x.evidenceDutyId);
            String mode = SupplementService.choice(entry, "mode", Set.of("provided", "reused", "missing"));
            x.receiptMode = mode;
            duty.status = "verification";
            if (mode.equals("missing")) {
                for (var field : List.of("fileId", "sourceDocumentId", "documentNumber", "issuer", "issuedOn",
                        "expiresOn"))
                    if (!entry.get(field).isNull())
                        throw invalid(field);
                continue;
            }
            var d = new IntakeDocument();
            long file;
            if (mode.equals("reused")) {
                if (!entry.get("fileId").isNull())
                    throw invalid("fileId");
                long source = id(entry.get("sourceDocumentId"), "sourceDocumentId");
                var old = intakeRepository.find(IntakeDocument.class, source);
                if (old == null
                        || !intakeRepository.find(IntakeSubmission.class, old.versionId).applicationId.equals(root.id))
                    throw missing();
                if (!old.requirementId.equals(duty.requirementId)
                        && !evidenceLifecycleRepository.documentType(old.id, duty.typeId))
                    throw invalid("sourceDocumentId");
                contexts.requirePeriodicSource(context, duty, old.id);
                d = copyDocument(old);
                d.sourceDocumentId = source;
                d.personId = old.personId == null ? null : people.get(old.personId);
                file = intakeRepository.fileId(old);
                x.sourceDocumentId = source;
                var confirmation = evidenceLifecycleRepository.confirmations(root.id, duty.typeId, duty.subject)
                    .stream()
                    .filter(a -> a.documentId.equals(source) && a.result.equals("satisfied"))
                    .findFirst()
                    .orElse(null);
                x.sourceConfirmationId = confirmation == null ? null : confirmation.id;
            }
            else {
                if (!entry.get("sourceDocumentId").isNull())
                    throw invalid("sourceDocumentId");
                file = id(entry.get("fileId"), "fileId");
                d.documentNumber = text(entry.get("documentNumber"), "documentNumber", 128, false);
                d.issuer = text(entry.get("issuer"), "issuer", 512, false);
                d.issuedOn = date(entry.get("issuedOn"), "issuedOn", false);
                d.expiresOn = date(entry.get("expiresOn"), "expiresOn", false);
                if (d.issuedOn != null && d.expiresOn != null && d.issuedOn.isAfter(d.expiresOn))
                    throw invalid("expiresOn");
            }
            d.versionId = v.id;
            d.requirementId = duty.requirementId;
            d.evidenceTypeId = duty.typeId;
            d.evidenceSubject = duty.subject;
            save(d, file, actor, root);
            x.responseDocumentId = d.id;
        }
        var term = new IntakeSemesterRequest();
        term.versionId = v.id;
        term.semesterId = context.semesterId;
        term.policyVersionId = context.policyVersionId;
        intakeRepository.save(term);
        // Persist all one-time receipts before the request transition; SQL guards verify
        // the whole set.
        evidenceLifecycleRepository.flush();
        s.respondedAt = contexts.now();
        s.status = "responded";
        evidenceLifecycleRepository.touch(s);
        evidenceLifecycleRepository.touch(context);
        contexts.audit(context, s, null, actor, "EL_RESPONSE",
                "Sinh viên đã gửi một phản hồi chính thức; giấy thiếu được ghi nhận riêng.", null, null,
                s.contentRevisionId);
        return new EvidenceRequestService.Accepted(requests.view(s), false);
    }

    public void save(IntakeDocument d, long file, Identity actor, IntakeApplication root) {
        d.hash = intakeRepository.fileHash(actor.userId(), file, root);
        d.actorId = actor.userId();
        d.submittedAt = contexts.now();
        d.createdAt = contexts.now();
        intakeRepository.save(d);
        var l = new IntakeEvidenceLink();
        l.documentId = d.id;
        l.fileId = file;
        intakeRepository.save(l);
    }

    public static IntakeDocument copyDocument(IntakeDocument p) {
        var d = new IntakeDocument();
        d.requirementId = p.requirementId;
        d.code = p.code;
        d.documentNumber = p.documentNumber;
        d.issuer = p.issuer;
        d.issuedOn = p.issuedOn;
        d.expiresOn = p.expiresOn;
        d.evidenceTypeId = p.evidenceTypeId;
        d.evidenceSubject = p.evidenceSubject;
        return d;
    }

    public static IntakeSubmission copy(IntakeSubmission p) {
        var v = new IntakeSubmission();
        v.fullName = p.fullName;
        v.citizenId = p.citizenId;
        v.birthDate = p.birthDate;
        v.birthPlace = p.birthPlace;
        v.gender = p.gender;
        v.ethnicityId = p.ethnicityId;
        v.ethnicityName = p.ethnicityName;
        v.classId = p.classId;
        v.classCode = p.classCode;
        v.studentCode = p.studentCode;
        v.cohortId = p.cohortId;
        v.cohortCode = p.cohortCode;
        v.managementUnitId = p.managementUnitId;
        v.managementUnitName = p.managementUnitName;
        v.permanentAddress = p.permanentAddress;
        v.phoneNumber = p.phoneNumber;
        v.comparisonStatus = p.comparisonStatus;
        v.sourceAt = p.sourceAt;
        v.firstDegree = p.firstDegree;
        v.alreadyBenefitedAtSameLevel = p.alreadyBenefitedAtSameLevel;
        v.salariedWhileStudying = p.salariedWhileStudying;
        v.declarationConfirmed = p.declarationConfirmed;
        return v;
    }

}
