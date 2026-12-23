package pbl6.ctsv.mghp.service.policy;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import pbl6.ctsv.auth.AuthAccess.Principal;
import pbl6.ctsv.mghp.HandlerException.ConfigFailure;
import pbl6.ctsv.mghp.dto.policy.ConfigurationView;
import pbl6.ctsv.mghp.dto.round.VersionPrecondition;
import pbl6.ctsv.mghp.validator.intake.ConfigRules;

@Service
@ConditionalOnProperty(name = "ctsv.mghp.configuration.enabled", havingValue = "true")
public class PolicyCatalogUseCases {

    private final ConfigurationAccess access;

    private final PolicyCatalogService catalog;

    public PolicyCatalogUseCases(ConfigurationAccess access, PolicyCatalogService catalog) {
        this.access = access;
        this.catalog = catalog;
    }

    public ConfigurationView createRoot(Principal principal, JsonNode input) {
        return access.manager(principal, true, user -> catalog.createRoot(input, user));
    }

    public ConfigurationView root(Principal principal, String policyId) {
        return access.manager(principal, false, user -> catalog.root(policyId(policyId)));
    }

    public ConfigurationView updateRoot(Principal principal, String policyId, JsonNode input,
            VersionPrecondition version) {
        return access.manager(principal, true,
                user -> catalog.updateRoot(policyId(policyId), input, version.value(), user));
    }

    public void deleteRoot(Principal principal, String policyId, VersionPrecondition version) {
        access.manager(principal, true, user -> {
            catalog.deleteRoot(policyId(policyId), version.value(), user);
            return null;
        });
    }

    public ConfigurationView retireRoot(Principal principal, String policyId, VersionPrecondition version) {
        return access.manager(principal, true, user -> catalog.retireRoot(policyId(policyId), version.value(), user));
    }

    public ConfigurationView version(Principal principal, String policyId, String rawNumber) {
        return access.manager(principal, false, user -> catalog.version(policyId(policyId), versionNumber(rawNumber)));
    }

    public ConfigurationView updateVersion(Principal principal, String policyId, String rawNumber, JsonNode input,
            VersionPrecondition version) {
        return access.manager(principal, true, user -> catalog.updateVersion(policyId(policyId),
                versionNumber(rawNumber), input, version.value(), user));
    }

    public void deleteVersion(Principal principal, String policyId, String rawNumber, VersionPrecondition version) {
        access.manager(principal, true, user -> {
            catalog.deleteVersion(policyId(policyId), versionNumber(rawNumber), version.value(), user);
            return null;
        });
    }

    public ConfigurationView retireVersion(Principal principal, String policyId, String rawNumber,
            VersionPrecondition version) {
        return access.manager(principal, true,
                user -> catalog.retireVersion(policyId(policyId), versionNumber(rawNumber), version.value(), user));
    }

    private long policyId(String value) {
        try {
            return ConfigRules.id(value);
        }
        catch (ConfigFailure failure) {
            throw ConfigFailure.invalid("idChinhSach");
        }
    }

    private int versionNumber(String value) {
        long number;
        try {
            number = ConfigRules.id(value);
        }
        catch (ConfigFailure failure) {
            throw ConfigFailure.invalid("version");
        }
        if (number > Integer.MAX_VALUE)
            throw ConfigFailure.invalid("version");
        return (int) number;
    }

}
