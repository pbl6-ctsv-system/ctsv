package pbl6.ctsv.shcn.shared.signing;

import java.util.Set;
import java.util.UUID;
import org.springframework.core.env.Environment;
import pbl6.ctsv.shared.ca.CaDutClient;

/**
 * Deployment-owned shared SHCN CA configuration, available for future BGH signing.
 * In TEST mode, uses the configured CA test certificate email without granting local CTSV permissions.
 */
public final class PhanCongSigningOptions {
    public record SignerProfile(String hoTen,String email) {}
    public record ResolvedPlan(String mode, long providerId, UUID categoryId, String signerEmail, String signerDisplayName) {}
    public record PreparedPlan(String mode,long providerId,UUID categoryId) {}

    private final Environment env;

    public PhanCongSigningOptions(Environment env) {
        this.env = env;
    }

    /** Deputy approval prepares an unassigned BGH step; the actual signer's certificate is resolved later. */
    public PreparedPlan resolvePreparation() {
        try {
            if(!"true".equalsIgnoreCase(env.getProperty("ctsv.shcn.signing.enabled","").strip()))throw new IllegalArgumentException();
            String mode=required("mode").toUpperCase(java.util.Locale.ROOT);
            long provider=Long.parseLong(required("provider-id"));
            if(!Set.of("TEST","PRODUCTION").contains(mode)||provider<1)throw new IllegalArgumentException();
            return new PreparedPlan(mode,provider,UUID.fromString(required("category-id")));
        } catch(RuntimeException e) {
            throw new ShcnSigningFailure(503,"SIGNING_CONFIGURATION_REQUIRED");
        }
    }

    public ResolvedPlan resolve(SignerProfile actorProfile) {
        String enabled = env.getProperty("ctsv.shcn.signing.enabled");
        if (!"true".equalsIgnoreCase(enabled == null ? "" : enabled.strip())) {
            throw new ShcnSigningFailure(503, "SIGNING_CONFIGURATION_REQUIRED");
        }
        String mode = required("mode").toUpperCase(java.util.Locale.ROOT);
        if (!Set.of("TEST", "PRODUCTION").contains(mode)) {
            throw new ShcnSigningFailure(503, "SIGNING_CONFIGURATION_REQUIRED");
        }
        try {
            long providerId = Long.parseLong(required("provider-id"));
            if (providerId < 1) throw new IllegalArgumentException("provider-id");
            UUID categoryId = UUID.fromString(required("category-id"));
            String rawEmail = "TEST".equals(mode)
                    ? required("test-signer-email")
                    : (actorProfile == null ? null : actorProfile.email());
            if (rawEmail == null || rawEmail.isBlank()) {
                throw new ShcnSigningFailure(503, "SIGNING_CONFIGURATION_REQUIRED");
            }
            String email = CaDutClient.email(rawEmail.strip());
            String displayName = actorProfile != null && actorProfile.hoTen() != null && !actorProfile.hoTen().isBlank()
                    ? actorProfile.hoTen().strip()
                    : email;
            return new ResolvedPlan(mode, providerId, categoryId, email, displayName);
        } catch (ShcnSigningFailure e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ShcnSigningFailure(503, "SIGNING_CONFIGURATION_REQUIRED");
        }
    }

    private String required(String key) {
        String value = env.getProperty("ctsv.shcn.signing." + key);
        if (value == null || value.isBlank()) {
            throw new ShcnSigningFailure(503, "SIGNING_CONFIGURATION_REQUIRED");
        }
        return value.strip();
    }
}
