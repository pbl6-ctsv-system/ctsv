package pbl6.ctsv.mghp.service.round;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import pbl6.ctsv.auth.AuthAccess.Principal;
import pbl6.ctsv.mghp.HandlerException.ConfigFailure;
import pbl6.ctsv.mghp.dto.policy.ConfigurationView;
import pbl6.ctsv.mghp.dto.round.RoundSearch;
import pbl6.ctsv.mghp.dto.round.VersionPrecondition;
import pbl6.ctsv.mghp.service.policy.ConfigurationAccess;
import pbl6.ctsv.mghp.service.policy.PolicyCatalogService;
import pbl6.ctsv.mghp.service.policy.PolicyService;
import pbl6.ctsv.mghp.validator.intake.ConfigRules;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.configuration.enabled", havingValue = "true")
public class ConfigurationUseCases {

    private final ConfigurationAccess access;

    private final PolicyCatalogService catalog;

    private final PolicyService policies;

    private final RoundService rounds;

    private final RoundTimelineService timeline;

    public ConfigurationUseCases(ConfigurationAccess access, PolicyCatalogService catalog, PolicyService policies,
            RoundService rounds, RoundTimelineService timeline) {
        this.access = access;
        this.catalog = catalog;
        this.policies = policies;
        this.rounds = rounds;
        this.timeline = timeline;
    }

    public Object catalogList(Principal p) {
        return access.manager(p, false, u -> catalog.list());
    }

    public Object catalogVersions(Principal p, String policy) {
        return access.manager(p, false, u -> catalog.versions(id("idChinhSach", policy)));
    }

    public ConfigurationView policiesDetail(Principal p, String version) {
        return access.manager(p, false, u -> policies.detail(id("idPhienBan", version)));
    }

    public ConfigurationView catalogCreateVersion(Principal p, String policy, JsonNode input,
            VersionPrecondition version) {
        return access.manager(p, true,
                u -> catalog.createVersion(id("idChinhSach", policy), input, version.value(), u));
    }

    public ConfigurationView retired(Principal p) {
        return access.manager(p, true, u -> {
            throw new ConfigFailure(410, "POLICY_WORKFLOW_RETIRED");
        });
    }

    public Object roundList(Principal p, RoundSearch filter, int[] page) {
        return access.reader(p, (manager, user) -> rounds.list(manager, filter, page));
    }

    public record RoundRead(ConfigurationView view, boolean management) {
    }

    public RoundRead roundDetail(Principal p, String round) {
        return access.reader(p,
                (manager, user) -> new RoundRead(rounds.detail(id("idDotXet", round), manager), manager));
    }

    public ConfigurationView roundsCreate(Principal p, JsonNode input) {
        return access.manager(p, true, u -> rounds.create(input, u));
    }

    public ConfigurationView roundsUpdate(Principal p, String round, JsonNode input, VersionPrecondition version) {
        return access.manager(p, true, u -> rounds.update(id("idDotXet", round), input, version.value(), u));
    }

    public ConfigurationView roundsTransition(Principal p, String round, String action, VersionPrecondition version,
            String reason) {
        return access.manager(p, true,
                u -> rounds.transition(id("idDotXet", round), action, version.value(), reason, u));
    }

    public ConfigurationView timelineUpdate(Principal p, String round, JsonNode input, VersionPrecondition version) {
        return access.manager(p, true, u -> timeline.update(id("idDotXet", round), input, version.value(), u));
    }

    public ConfigurationView timelineExtend(Principal p, String round, JsonNode input, VersionPrecondition version) {
        return access.manager(p, true, u -> timeline.extend(id("idDotXet", round), input, version.value(), u));
    }

    public ConfigurationView reviewContext(Principal p, String round, long semester) {
        return access.manager(p, true, u -> {
            long id = id("idDotXet", round);
            timeline.scope(id, semester);
            return timeline.preflight(id);
        });
    }

    public ConfigurationView closeReview(Principal p, String round, long semester, String reason,
            VersionPrecondition version) {
        return access.manager(p, true, u -> {
            long id = id("idDotXet", round);
            timeline.scope(id, semester);
            return timeline.close(id, reason, version.value(), u);
        });
    }

    public Object timelineHistory(Principal p, String round, int[] page) {
        return access.manager(p, false, u -> timeline.history(id("idDotXet", round), page));
    }

    public Object timelineProgress(Principal p, String round) {
        return access.manager(p, false, u -> timeline.progress(id("idDotXet", round)));
    }

    public ConfigurationView timelineOnlinePreflight(Principal p, String round, long semester) {
        return access.manager(p, true, u -> timeline.onlinePreflight(id("idDotXet", round), semester));
    }

    public ConfigurationView timelineCloseOnline(Principal p, String round, long semester, String reason,
            VersionPrecondition version) {
        return access.manager(p, true,
                u -> timeline.closeOnline(id("idDotXet", round), semester, reason, version.value(), u));
    }

    private long id(String field, String value) {
        try {
            return ConfigRules.id(value);
        }
        catch (ConfigFailure failure) {
            throw ConfigFailure.invalid(field);
        }
    }

}
