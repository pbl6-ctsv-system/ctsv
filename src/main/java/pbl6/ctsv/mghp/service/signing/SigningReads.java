package pbl6.ctsv.mghp.service.signing;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;
import pbl6.ctsv.mghp.dto.round.RoundSearch;
import pbl6.ctsv.mghp.entity.signing.SigningRequest;
import pbl6.ctsv.mghp.entity.signing.SigningStep;
import pbl6.ctsv.mghp.repository.signing.SigningRepository;
import pbl6.ctsv.mghp.repository.signing.SigningSupportRepository;
import pbl6.ctsv.mghp.service.decision.DecisionReads;
import pbl6.ctsv.mghp.validator.signing.SigningFailurePolicy;
import pbl6.ctsv.mghp.validator.signing.SigningSupportRules;
import pbl6.ctsv.shared.files.ManagedFiles;

import static pbl6.ctsv.mghp.mapper.intake.IntakeMapping.map;

@Component
@ConditionalOnProperty(name = "ctsv.mghp.signing.enabled", havingValue = "true")
public class SigningReads {

    public final SigningSupportRepository support;

    public final SigningRepository signingRepository;

    public final SigningAccess access;

    public final SigningDocuments docs;

    public final ManagedFiles files;

    public final DecisionReads hashing;

    public SigningReads(SigningRepository signingRepository, SigningAccess access, SigningDocuments docs,
            ManagedFiles files, DecisionReads hashing, SigningSupportRepository support) {
        this.support = support;
        this.signingRepository = signingRepository;
        this.access = access;
        this.docs = docs;
        this.files = files;
        this.hashing = hashing;
    }

    public Map<String, Object> file(long id) {
        var f = files.describe(id);
        return map("id", f.id(), "fileName", f.name(), "contentType", "application/pdf", "size", "" + f.size(),
                "sha256", f.sha256(), "state", f.ready() ? "ready" : "pending");
    }

    public SigningStep current(SigningRequest q) {
        return signingRepository.steps(q.id)
            .stream()
            .filter(s -> !"completed".equals(s.state))
            .findFirst()
            .orElse(null);
    }

    public boolean mayAct(SigningRequest q, SigningStep step, long user) {
        return step != null && Objects.equals(step.userId, user) && access.canSignStep(user, step.role)
                && "waiting".equals(step.state) && Set.of("prepared", "waiting_next").contains(q.state)
                && "current".equals(signingRepository.link(q.versionId).state)
                && signingRepository.minutesCompleted(signingRepository.link(q.versionId))
                && signingRepository.authorized(step);
    }

    public ApplicationDetail request(long id, long user) {
        var q = signingRepository.find(SigningRequest.class, id);
        access.requireRead(user, q.versionId);
        var current = current(q);
        var actions = new ArrayList<String>();
        if (mayAct(q, current, user))
            actions.add("sign");

        var steps = signingRepository.steps(id).stream().map(s -> {
            var out = signingRepository.output(s.id);
            return map("id", s.id, "order", s.order, "role", s.role, "status",
                    SigningSupportRules.publicStatus(s.state), "signerName", s.name, "signerEmail", s.email,
                    "outputFile", out == null ? null : file(out.file()), "receiptId",
                    out == null ? null : out.receipt(), "signedAt", out == null ? null : out.at(), "reason", s.reason,
                    "verificationLevel", out == null ? "not_verified" : "cryptographic_verified");
        }).toList();
        var b = map("id", q.id, "code", q.code, "documentVersionId", q.versionId, "status",
                SigningSupportRules.publicStatus(q.state), "phase",
                Set.of("failed", "unknown").contains(q.state) ? "support" : signingRepository.phase(q.id), "mode",
                q.mode, "provider", "CA_DUT", "startedAt", q.startedAt, "completedAt", q.completedAt, "supportMessage",
                Set.of("failed", "unknown").contains(q.state) ? support.publicMessage(q.id) : null, "document",
                docs.view(q.versionId, user).body(), "inputFile", file(signingRepository.input(q)), "currentStep",
                current == null ? null : current.order, "steps", steps, "allowedActions", actions, "history",
                signingRepository.history(q.versionId));
        b.putAll(signingRepository.context(q.versionId));
        return new ApplicationDetail(b,
                "\"" + hashing.hash(List.of("P11/request", Base64.getEncoder().encodeToString(q.fence), b)) + "\"");
    }

    public ApplicationDetail list(long user, String status, boolean mine, int page, int size, String view) {
        return list(user, status, mine, page, size, view, RoundSearch.ALL);
    }

    public ApplicationDetail list(long user, String status, boolean mine, int page, int size, String view,
            RoundSearch filter) {
        access.permissions.requireManagement(user, "mghp.signing.read");
        boolean cv = access.permissions.canManagement(user, "mghp.signing.all.read"), pp = true, pht = true;
        var items = signingRepository.visibleRows(user, cv, pp, pht, mine, status, page, size, view, filter)
            .stream()
            .map(row -> {
                var item = new LinkedHashMap<>(row);
                item.put("status", SigningSupportRules.publicStatus((String) item.get("status")));
                if ("needs_support".equals(item.get("status")))
                    item.put("supportMessage", SigningFailurePolicy.SUPPORT);
                item.put("inputFile",
                        map("id", item.remove("inputFileId"), "fileName", item.remove("inputFileName"), "size",
                                item.remove("inputFileSize"), "sha256", item.remove("inputFileHash"), "contentType",
                                "application/pdf", "state", "ready"));
                boolean capable = item.get("waitingForRole") instanceof String stepRole
                        && access.canSignStep(user, stepRole);
                item.put("allowedActions",
                        ((Number) item.remove("canSign")).intValue() == 1 && capable ? List.of("sign") : List.of());
                try {
                    var json = new ObjectMapper();
                    var progressJson = (String) item.remove("progressJson");
                    // A PDF without a signing request has no step rows yet.
                    var progress = progressJson == null ? json.createArrayNode() : json.readTree(progressJson);
                    for (var step : progress)
                        if (step.isObject())
                            ((ObjectNode) step).put("status",
                                    SigningSupportRules.publicStatus(step.path("status").asText()));
                    item.put("progress", progress);
                }
                catch (JsonProcessingException e) {
                    throw new IllegalStateException(e);
                }
                return item;
            })
            .toList();
        long total = signingRepository.visibleCount(user, cv, pp, pht, mine, status, view, filter);
        var b = map("items", items, "page", page, "size", size, "totalElements", total, "hasMore",
                (long) page * size + items.size() < total);
        return new ApplicationDetail(b, "\"" + hashing.hash(List.of("P11/list", user, b)) + "\"");
    }

}
