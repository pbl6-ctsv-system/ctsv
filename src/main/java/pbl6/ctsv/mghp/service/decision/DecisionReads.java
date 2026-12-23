package pbl6.ctsv.mghp.service.decision;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;
import pbl6.ctsv.mghp.entity.decision.DecisionCandidate;
import pbl6.ctsv.mghp.entity.decision.DecisionGrantedPeriod;
import pbl6.ctsv.mghp.entity.decision.DecisionLine;
import pbl6.ctsv.mghp.entity.decision.DecisionMinutes;
import pbl6.ctsv.mghp.entity.decision.DecisionRoot;
import pbl6.ctsv.mghp.entity.decision.DecisionVersion;
import pbl6.ctsv.mghp.mapper.intake.IntakeMapping;
import pbl6.ctsv.mghp.repository.decision.DecisionRepository;

import static pbl6.ctsv.mghp.mapper.intake.IntakeMapping.map;

@Component
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class DecisionReads {

    public final DecisionRepository decisionRepository;

    public final ObjectMapper json;

    public DecisionReads(DecisionRepository decisionRepository, ObjectMapper json) {
        this.decisionRepository = decisionRepository;

        this.json = json;
    }

    public String hash(Object value) {
        try {
            return HexFormat.of()
                .formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(json.writeValueAsBytes(canonical(json.valueToTree(value)))));
        }
        catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public JsonNode canonical(JsonNode n) {
        if (n.isObject()) {
            var out = json.createObjectNode();
            var names = new TreeSet<String>();
            n.fieldNames().forEachRemaining(names::add);
            names.forEach(k -> out.set(k, canonical(n.get(k))));
            return out;
        }
        if (n.isArray()) {
            var out = json.createArrayNode();
            n.forEach(x -> out.add(canonical(x)));
            return out;
        }
        return n;
    }

    public ApplicationDetail detail(Object value, byte[] fence) {
        @SuppressWarnings("unchecked")
        var body = (Map<String, Object>) value;
        return new ApplicationDetail(body,
                "\"" + hash(List.of("P10/json", Base64.getEncoder().encodeToString(fence), body)) + "\"");
    }

    public Map<String, Object> header(DecisionVersion v) {
        return map("id", v.id, "decisionId", v.rootId, "revision", v.revision, "status", v.status, "stage", v.stage,
                "previousVersionId", v.previousId, "code", v.code, "number", v.number, "date", v.date, "issuingUnitId",
                v.unitId, "datasetSha256", v.hash, "sourceSha256", v.sourceHash, "reviewClosedAt", v.reviewClosedAt,
                "createdAt", v.createdAt, "createdBy", v.actor, "lockedAt", v.lockedAt, "lockedBy", v.lockedBy,
                "reason", v.reason, "lineCount", v.lineCount);
    }

    public Map<String, Object> candidate(DecisionCandidate c) {
        var m = map("id", c.id, "evaluationId", c.evaluationId, "processId", c.processId, "studentId", c.studentId, "semesterId", c.semesterId,
                "scopeCode", c.scope, "rate", c.rate.toPlainString(), "eligiblePeriodId", c.periodId, "from", c.from,
                "to", c.to, "selection", c.selection, "reasonCode", c.reasonCode, "reason", c.reason);
        m.putAll(IntakeMapping.wire(decisionRepository.findDanhGiaDieuKienForDecisionCandidate(c.evaluationId)));
        return m;
    }

    public Map<String, Object> period(DecisionGrantedPeriod p) {
        return map("id", p.id, "candidateId", p.candidateId, "from", p.from, "to", p.to, "rate",
                p.rate.toPlainString());
    }

    public Map<String, Object> line(DecisionLine l) {
        var m = map("id", l.id, "studentId", l.studentId, "processId", l.processId, "semesterId", l.semesterId,
                "scopeCode", l.scope, "policyVersionId", l.policyVersionId, "evaluationId", l.evaluationId,
                "submissionId", l.submissionId, "candidateId", l.candidateId, "studentCode", l.studentCode, "fullName",
                l.fullName, "classCode", l.classCode, "policyName", l.policyName, "rate", l.rate.toPlainString(),
                "operation", l.operation, "sha256", l.hash);
        m.put("periods",
                decisionRepository.children(DecisionGrantedPeriod.class, "lineId", l.id)
                    .stream()
                    .map(this::period)
                    .toList());
        return m;
    }

    public Map<String, Object> minutes(DecisionVersion v) {
        var rows = decisionRepository.children(DecisionMinutes.class, "versionId", v.id);
        if (rows.isEmpty())
            return null;
        var m = rows.getFirst();
        return map("id", m.id, "code", m.code, "reference", m.reference, "meetingAt", m.meetingAt, "place", m.place,
                "datasetSha256", m.hash, "etag", detail(map("id", m.id, "hash", m.hash), m.fence).tag());
    }

    public List<Map<String, Object>> documents(long version) {
        return decisionRepository.findLienKetPhienBanVanBanForDecisionDocuments(version, version)
            .stream()
            .map(IntakeMapping::wire)
            .toList();
    }

    public ApplicationDetail version(long id) {
        var v = decisionRepository.find(DecisionVersion.class, id);
        var b = header(v);
        b.put("candidates", candidatePage(id, 0, 20));
        b.put("lines", linePage(id, 0, 20));
        b.put("minutes", minutes(v));
        b.put("documents", documents(id));
        return detail(b, v.fence);
    }

    public ApplicationDetail root(long id) {
        var root = decisionRepository.find(DecisionRoot.class, id);
        var b = map("id", root.id, "roundId", root.roundId, "type", root.type, "createdAt", root.createdAt);
        b.put("head", header(decisionRepository.versions(id).getFirst()));
        return detail(b, root.fence);
    }

    public ApplicationDetail history(long root, int page, int size) {
        var rr = decisionRepository.find(DecisionRoot.class, root);
        var vs = decisionRepository.versions(root).stream().map(v -> {
            var m = header(v);
            m.put("minutes", minutes(v));
            m.put("documents", documents(v.id));
            return m;
        }).toList();
        return detail(map("decisionId", root, "versions", page(vs, page, size)), rr.fence);
    }

    public Map<String, Object> candidatePage(long id, int page, int size) {
        return envelope(decisionRepository.pageChildren(DecisionCandidate.class, "versionId", id, page, size)
            .stream()
            .map(this::candidate)
            .toList(), decisionRepository.countChildren(DecisionCandidate.class, "versionId", id), page, size);
    }

    public Map<String, Object> linePage(long id, int page, int size) {
        return envelope(decisionRepository.pageChildren(DecisionLine.class, "versionId", id, page, size)
            .stream()
            .map(this::line)
            .toList(), decisionRepository.countChildren(DecisionLine.class, "versionId", id), page, size);
    }

    public ApplicationDetail children(long version, boolean candidates, int page, int size) {
        var v = decisionRepository.find(DecisionVersion.class, version);
        return detail(candidates ? candidatePage(version, page, size) : linePage(version, page, size), v.fence);
    }

    public static Map<String, Object> envelope(List<?> items, long total, int page, int size) {
        var m = map("items", items, "page", page, "size", size, "hasMore", (long) page * size + items.size() < total);
        m.put("totalElements", total);
        return m;
    }

    public static Map<String, Object> page(List<?> all, int page, int size) {
        long from = (long) page * size;
        int start = (int) Math.min(from, all.size()), end = Math.min(start + size, all.size());
        return envelope(all.subList(start, end), all.size(), page, size);
    }

    public ApplicationDetail list(Long round, int page, int size) {
        var items = decisionRepository.roots(round, page, size).stream().map(x -> {
            var m = header(decisionRepository.versions(x.id).getFirst());
            m.put("roundId", x.roundId.toString());
            return m;
        }).toList();
        long total = decisionRepository.countRoots(round);
        return detail(envelope(items, total, page, size), new byte[0]);
    }

}
