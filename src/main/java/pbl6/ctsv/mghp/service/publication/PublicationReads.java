package pbl6.ctsv.mghp.service.publication;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;
import pbl6.ctsv.mghp.entity.decision.DecisionRoot;
import pbl6.ctsv.mghp.entity.decision.DecisionVersion;
import pbl6.ctsv.mghp.entity.publication.Publication;
import pbl6.ctsv.mghp.mapper.intake.IntakeMapping;
import pbl6.ctsv.mghp.repository.decision.DecisionRepository;
import pbl6.ctsv.mghp.repository.publication.PublicationRepository;
import pbl6.ctsv.mghp.service.decision.DecisionReads;
import pbl6.ctsv.mghp.validator.policy.PolicyDisplayCodes;
import pbl6.ctsv.mghp.validator.publication.PublicationRules;

import static pbl6.ctsv.mghp.mapper.intake.IntakeMapping.*;

@Component
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class PublicationReads {

    public final PublicationRepository publicationRepository;

    public final DecisionRepository decisions;

    public final DecisionReads decisionReads;

    public PublicationReads(PublicationRepository publicationRepository, DecisionRepository decisions,
            DecisionReads decisionReads) {
        this.publicationRepository = publicationRepository;
        this.decisions = decisions;
        this.decisionReads = decisionReads;
    }

    public Map<String, Object> publication(Publication p) {
        return p == null ? null : map("id", p.id, "code", p.code, "decisionVersionId", p.versionId, "publishedAt",
                p.publishedAt, "datasetSha256", p.hash, "publicNote", p.note);
    }

    public List<String> blockers(DecisionVersion v, List<PublicationRules.DocumentProof> docs) {
        var b = new ArrayList<String>();
        if (!"locked".equals(v.status) || v.lockedAt == null
                || !decisions.versions(v.rootId).getFirst().id.equals(v.id))
            b.add("Quyết định chưa được chốt hoặc không phải phiên bản hiện hành.");
        if (v.lineCount == null || v.lineCount < 1)
            b.add("Danh sách quyết định chưa có kết quả hưởng để công bố.");
        String hold = publicationRepository.blockReason(v.id);
        if (hold != null && !hold.isBlank())
            b.add("Bộ văn bản đang bị chặn công bố: " + hold);
        for (String type : List.of("bien_ban", "quyet_dinh")) {
            var rows = docs.stream().filter(d -> type.equals(d.type())).toList();
            if (rows.size() != 1 || !PublicationRules.ready(rows.getFirst(), v.hash))
                b.add((type.equals("bien_ban") ? "Biên bản" : "Quyết định")
                        + " chưa đủ hai chữ ký và bằng chứng PDF hợp lệ đúng bộ đã lưu CTSV.");
        }
        return b;
    }

    public ApplicationDetail context(long id) {
        var v = decisions.find(DecisionVersion.class, id);
        var root = decisions.find(DecisionRoot.class, v.rootId);
        var proofs = publicationRepository.proofs(id);
        var pub = publicationRepository.publication(id);
        var blockers = blockers(v, proofs);
        var round = publicationRepository.findDotXetForPublicationContext(root.roundId);
        var documents = proofs.stream().map(d -> {
            var out = new ArrayList<Map<String, Object>>();
            for (var step : d.steps())
                out.add(map("order", step.order(), "role", step.role(), "userId", step.user(), "fileId", step.file(),
                        "verified", step.verified() && step.fileReady()));
            Long file = d.steps().isEmpty() ? null : d.steps().getLast().file();
            var metadata = file == null || file == 0 ? null
                    : publicationRepository.findTepDinhKemForPublicationContext(file)
                        .stream()
                        .map(IntakeMapping::wire)
                        .findFirst()
                        .orElse(null);
            return map("documentVersionId", d.version(), "documentType", d.type(), "status", d.state(), "ready",
                    PublicationRules.ready(d, v.hash), "file", metadata, "steps", out);
        }).toList();
        var b = map("decision", decisionReads.header(v), "round", wire(round), "documents", documents, "blockers",
                blockers, "canPublish", pub == null && blockers.isEmpty(), "code", "MGHP-CB-" + id, "publication",
                publication(pub), "portalStatus",
                pub == null ? "not_published" : publicationRepository.portalStatus(pub), "publishedCount",
                pub == null ? 0 : publicationRepository.results(pub.id).size(), "accountingHandoff",
                "deferred_by_owner");
        return new ApplicationDetail(b, "\""
                + decisionReads.hash(List.of("P12/context", Base64.getEncoder().encodeToString(v.fence), b)) + "\"");
    }

    public Object list(long semester, Long round, String status, int page, int size) {
        validateRound(semester, round);
        if (!Set.of("all", "ready", "blocked", "published").contains(status))
            throw IntakeProblem.invalid("status");
        var heads = publicationRepository.findPhienBanQdForPublicationList(semester, round, round);
        var items = new ArrayList<Map<String, Object>>();
        for (var head : heads) {
            var c = context(((Number) head.get("id")).longValue()).body();
            boolean published = c.get("publication") != null, ready = Boolean.TRUE.equals(c.get("canPublish"));
            if (!status.equals("all") && !(status.equals("published") && published || status.equals("ready") && ready
                    || status.equals("blocked") && !published && !ready))
                continue;
            items.add(c);
        }
        return DecisionReads.page(items, page, size);
    }

    public void validateRound(long semester, Long round) {
        if (publicationRepository.findHocKyForPublicationValidateRound(semester).isEmpty())
            throw IntakeProblem.invalid("semesterId");
        if (round != null && publicationRepository.findDotXetForPublicationValidateRound(round, semester).isEmpty())
            throw IntakeProblem.invalid("roundId");
    }

    public Object published(long semester, Long round, String operation, String policy, int page, int size) {
        validateRound(semester, round);
        if (!Set.of("all", "granted", "adjusted", "revoked").contains(operation))
            throw IntakeProblem.invalid("operation");
        if (!PolicyDisplayCodes.valid(policy))
            throw IntakeProblem.invalid("policyCode");
        var rows = publicationRepository.findPublishedResults(semester, round)
            .stream()
            .map(this::result)
            .filter(x -> operation.equals("all") || operation.equals(x.get("operation")))
            .filter(x -> policy == null || policy.equals(x.get("policyCode"))
                    || policy.equals("UNMAPPED") && x.get("policyCode") == null)
            .toList();
        return DecisionReads.page(rows, page, size);
    }

    public static String operation(Object value) {
        return switch (Objects.toString(value, "")) {
            case "apply" -> "granted";
            case "adjust" -> "adjusted";
            case "revoke" -> "revoked";
            default -> Objects.toString(value, null);
        };
    }

    public Map<String, Object> result(Map<String, Object> row) {
        var out = wire(row);
        out.remove("lineId");
        out.put("current", row.get("currentFlag"));
        out.remove("currentFlag");
        out.put("operation", operation(row.get("operation")));
        out.put("rate", row.get("rate") == null ? null : row.get("rate").toString());
        out.put("year", out.remove("yearName"));
        out.put("periods", publicPeriods(((Number) row.get("lineId")).longValue(), (String) row.get("policyCode")));
        return out;
    }

    public List<Map<String, Object>> publicPeriods(long line, String policy) {
        return publicationRepository.findKhoangHuongForPublicationPublicPeriods(line)
            .stream()
            .map(p -> map("from", p.get("dateFrom"), "to", p.get("dateTo"), "rate", p.get("rate").toString(),
                    "policyCode", policy))
            .toList();
    }

}
