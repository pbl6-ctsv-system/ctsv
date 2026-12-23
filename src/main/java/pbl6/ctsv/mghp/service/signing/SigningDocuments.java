package pbl6.ctsv.mghp.service.signing;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;
import pbl6.ctsv.mghp.entity.decision.DecisionMinutes;
import pbl6.ctsv.mghp.entity.decision.DecisionVersion;
import pbl6.ctsv.mghp.entity.signing.SigningDocument;
import pbl6.ctsv.mghp.entity.signing.SigningDocumentVersion;
import pbl6.ctsv.mghp.entity.signing.SigningLink;
import pbl6.ctsv.mghp.repository.decision.DecisionRepository;
import pbl6.ctsv.mghp.repository.signing.SigningRepository;
import pbl6.ctsv.mghp.service.decision.DecisionReads;
import pbl6.ctsv.mghp.service.intake.MghpFiles;
import pbl6.ctsv.mghp.service.round.IntakeConfiguration;
import pbl6.ctsv.mghp.validator.signing.SigningRules;
import pbl6.ctsv.mghp.validator.signing.SigningSupportRules;
import pbl6.ctsv.shared.files.ManagedFiles;

import static pbl6.ctsv.mghp.mapper.intake.IntakeMapping.map;
import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.signing.enabled", havingValue = "true")
public class SigningDocuments {

    public final SigningRepository signingRepository;

    public final DecisionRepository decisions;

    public final DecisionReads decisionReads;

    public final SigningAccess access;

    public final IntakeConfiguration config;

    public final ManagedFiles files;

    public final Clock clock;

    public SigningDocuments(SigningRepository signingRepository, DecisionRepository decisions,
            DecisionReads decisionReads, SigningAccess access, IntakeConfiguration config, ManagedFiles files,
            Clock clock) {
        this.signingRepository = signingRepository;
        this.decisions = decisions;
        this.decisionReads = decisionReads;
        this.access = access;
        this.config = config;
        this.files = files;
        this.clock = clock;
    }

    public OffsetDateTime now() {
        return clock.instant().atOffset(ZoneOffset.UTC);
    }

    public static void tag(String supplied, String expected) {
        if (supplied == null)
            throw new IntakeProblem(428, "PRECONDITION_REQUIRED", "If-Match");
        if (!supplied.equals(expected))
            throw new IntakeProblem(412, "VERSION_CONFLICT", "If-Match");
    }

    public ApplicationDetail bind(AuthAccess.Principal principal, boolean minutes, long businessId, JsonNode body,
            String supplied) {
        var actor = access.specialist(principal);
        shape(body, List.of("fileId", "title", "evidence"));
        long fileId = id(body.get("fileId"), "fileId");
        String title = text(body.get("title"), "title", 512, true),
                reason = text(body.get("evidence"), "evidence", 16000, true);
        config.lockWrites();
        DecisionMinutes bb = minutes ? decisions.find(DecisionMinutes.class, businessId) : null;
        var source = decisions.find(DecisionVersion.class, minutes ? bb.versionId : businessId);
        decisions.lockRoot(source.rootId);
        decisions.refresh(source);
        if (minutes)
            decisions.refresh(bb);
        String currentTag = minutes ? decisionReads.detail(map("id", bb.id, "hash", bb.hash), bb.fence).tag()
                : decisionReads.version(source.id).tag();
        tag(supplied, currentTag);
        files.requireBindingScope(MghpFiles.SCOPE, fileId);
        var scoped = files.describeScoped(fileId);
        if (scoped.scope() != null && scoped.scope().startsWith("module:") && !MghpFiles.SCOPE.equals(scoped.scope()))
            throw IntakeProblem.missing();
        var f = scoped.file();
        SigningRules.bindable(source.status, source.hash, minutes ? bb.hash : source.hash,
                f.ready() && f.size() <= 10_000_000 && Objects.equals(f.owner(), actor.userId()));
        var links = signingRepository.links(minutes, businessId);
        SigningDocument document;
        if (!links.isEmpty()) {
            var previous = signingRepository.find(SigningDocumentVersion.class, links.getFirst().versionId);
            var req = signingRepository.request(previous.id);
            SigningRules.replaceable(req == null ? null : req.state);
            if (previous.fileId == fileId && title.equals(previous.title))
                return view(previous.id, actor.userId());
            links.getFirst().state = "superseded";
            document = signingRepository.find(SigningDocument.class, previous.documentId);
        }
        else {
            document = new SigningDocument();
            document.code = UUID.randomUUID();
            document.module = "MGHP";
            document.type = minutes ? "bien_ban" : "quyet_dinh";
            document.title = title;
            document.actor = actor.userId();
            document.createdAt = now();
            signingRepository.save(document);
        }
        var v = new SigningDocumentVersion();
        v.documentId = document.id;
        v.revision = links.size() + 1;
        v.title = title;
        v.fileId = fileId;
        v.businessReference = (minutes ? "BB:" : "QD:") + businessId;
        v.businessRevision = source.revision;
        v.dataset = source.hash;
        v.state = "locked";
        v.lockedBy = actor.userId();
        v.lockedAt = now();
        v.actor = actor.userId();
        v.createdAt = now();
        signingRepository.save(v);
        var link = new SigningLink();
        link.type = document.type;
        link.minutesId = minutes ? businessId : null;
        link.decisionVersionId = minutes ? null : businessId;
        link.versionId = v.id;
        link.state = "current";
        link.createdAt = now();
        signingRepository.save(link);
        signingRepository.audit(actor.userId(), "SIGNING_DOCUMENT_BIND", v.id, reason);
        // Advance only the technical fence: the P10 dataset/revision stays immutable.
        signingRepository.touchSource(minutes, businessId);
        return view(v.id, actor.userId());
    }

    public ApplicationDetail read(AuthAccess.Principal principal, long id) {
        var i = access.actor(principal);
        return view(id, i.userId());
    }

    public ApplicationDetail view(long id, long user) {
        var v = signingRepository.find(SigningDocumentVersion.class, id);
        access.requireRead(user, id);
        var f = files.describe(v.fileId);
        var request = signingRepository.request(id);
        var b = map("id", v.id, "documentId", v.documentId, "version", v.revision, "title", v.title, "datasetSha256",
                v.dataset, "createdAt", v.createdAt, "signingRequestId", request == null ? null : request.id,
                "signingStatus", request == null ? null : SigningSupportRules.publicStatus(request.state), "file",
                map("id", f.id(), "fileName", f.name(), "contentType", "application/pdf", "size", "" + f.size(),
                        "sha256", f.sha256(), "state", f.ready() ? "ready" : "pending"));
        b.put("documentType", signingRepository.find(SigningDocument.class, v.documentId).type);
        boolean current = "current".equals(signingRepository.link(id).state);
        b.put("isCurrent", current);
        b.put("canPrepare", current && request == null && access.permissions.canManagement(user, "mghp.signing.prepare")
                && signingRepository.minutesCompleted(signingRepository.link(id)));
        return new ApplicationDetail(b, "\"" + decisionReads.hash(List.of("P11/document", b)) + "\"");
    }

}
