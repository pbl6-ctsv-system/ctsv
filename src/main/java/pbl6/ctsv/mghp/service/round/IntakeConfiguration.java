package pbl6.ctsv.mghp.service.round;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.mghp.HandlerException.ConfigFailure;
import pbl6.ctsv.mghp.entity.round.MghpDotXet;
import pbl6.ctsv.mghp.repository.configuration.ConfigurationRepository;
import pbl6.ctsv.mghp.repository.configuration.RoundCompletion;
import pbl6.ctsv.mghp.validator.round.RoundRules;

@Component
@ConditionalOnProperty(name = "ctsv.mghp.configuration.enabled", havingValue = "true")
public final class IntakeConfiguration {

    private final ConfigurationRepository repository;

    public IntakeConfiguration(ConfigurationRepository repository) {
        this.repository = repository;
    }

    public void lock(long roundId) {
        lockWrites();
        repository.fence("mghp_dot_xet", roundId);
    }

    /**
     * First MGHP lock after authorization, before operation/root/chain locks in every
     * affected writer.
     */
    public void lockWrites() {
        try {
            repository.serializeWrites();
        }
        catch (ConfigFailure failure) {
            throw new FoundationAccess.Failure(failure.status, failure.code, failure.field);
        }
    }

    public void requireReviewOpen(long receivingRoundId) {
        var round = repository.find(MghpDotXet.class, receivingRoundId);
        if (round.getThoiDiemDongXet() != null || "completed".equals(round.getTrangThai()))
            throw new FoundationAccess.Failure(409, "ROUND_STATE_CONFLICT", "receivingRoundId");
    }

    /**
     * Intake and supplement writers freeze earlier than hard-copy evaluation. Caller
     * holds lockWrites().
     */
    public void requireIntakeOpen(long receivingRoundId) {
        requireReviewOpen(receivingRoundId);
        var round = repository.find(MghpDotXet.class, receivingRoundId);
        if (round.getThoiDiemChotOnline() != null || "completed".equals(round.getTrangThai()))
            throw new FoundationAccess.Failure(409, "INTAKE_STAGE_CLOSED", "receivingRoundId");
    }

    public void requireHardCopyOpen(long receivingRoundId) {
        requireReviewOpen(receivingRoundId);
        var round = repository.find(MghpDotXet.class, receivingRoundId);
        if (round.getThoiDiemChotOnline() == null || !"closed".equals(round.getTrangThai()))
            throw new FoundationAccess.Failure(409, "ONLINE_NOT_SEALED", "receivingRoundId");
    }

    public Map<String, Object> publicRound(long roundId) {
        return repository.roundView(roundId, false);
    }

    public boolean completePublishedRound(long publicationId, Instant actual) {
        return new RoundCompletion(repository).complete(publicationId, actual);
    }

    public Map<String, Object> policy(long id) {
        return repository.policyView(id);
    }

    public String policyCode(long id) {
        return repository.policyCode(id);
    }

    public String policyDisplayCode(long id) {
        return repository.policyDisplayCode(id);
    }

    public boolean receives(Map<String, Object> round, Instant received) {
        return RoundRules.receives((String) round.get("status"), instant(round.get("opensAt")),
                instant(round.get("submissionDeadline")), received);
    }

    private static Instant instant(Object value) {
        return value == null ? null : Instant.parse(value.toString());
    }

    public Map<String, Object> publicPolicy(long id) {
        var source = policy(id);
        var result = select(source, "id", "policyId", "version", "name", "rate", "scopeCode", "effectiveFrom",
                "effectiveUntil");
        result.put("criteria", list(source, "criteria").stream()
            .map(c -> select(c, "id", "code", "name", "required", "conditional", "applicabilityGuidance", "order"))
            .toList());
        result.put("documentGroups", list(source, "documentGroups").stream().map(g -> {
            var group = new LinkedHashMap<>(g);
            group.put("documents", list(g, "documents").stream().map(d -> {
                var doc = new LinkedHashMap<>(d);
                doc.remove("reviewGuidance");
                return doc;
            }).toList());
            return group;
        }).toList());
        return result;
    }

    @SuppressWarnings("unchecked")
    public static List<Map<String, Object>> list(Map<String, Object> row, String field) {
        return (List<Map<String, Object>>) row.get(field);
    }

    private static Map<String, Object> select(Map<String, Object> row, String... keys) {
        var view = new LinkedHashMap<String, Object>();
        for (var key : keys)
            view.put(key, row.get(key));
        return view;
    }

}
