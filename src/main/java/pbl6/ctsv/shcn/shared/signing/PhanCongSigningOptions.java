package pbl6.ctsv.shcn.shared.signing;

import java.util.Set;
import java.util.UUID;
import org.springframework.core.env.Environment;
import pbl6.ctsv.shared.ca.CaDutClient;

/**
 * Deployment-owned shared SHCN CA configuration, available for future BGH signing.
 * Use the CTSV profile by default. Explicit test aliases do not grant account permissions.
 */
public final class PhanCongSigningOptions {
    public record SignerProfile(String hoTen, String email) {
    }

    public record ResolvedPlan(String mode, long providerId, UUID categoryId, String signerEmail,
            String signerDisplayName) {
    }

    public record PreparedPlan(String mode, long providerId, UUID categoryId) {
    }

    private final Environment env;

    public PhanCongSigningOptions(Environment env) {
        this.env = env;
    }

    /** Deputy approval prepares an unassigned BGH step; the actual signer's certificate is resolved later. */
    public PreparedPlan resolvePreparation() {
        try {
            if (!"true".equalsIgnoreCase(env.getProperty("ctsv.shcn.signing.enabled", "").strip()))
                throw new IllegalArgumentException();
            String mode = required("mode").toUpperCase(java.util.Locale.ROOT);
            long provider = Long.parseLong(required("provider-id"));
            if (!Set.of("TEST", "PRODUCTION").contains(mode) || provider < 1)
                throw new IllegalArgumentException();
            return new PreparedPlan(mode, provider, UUID.fromString(required("category-id")));
        } catch (RuntimeException e) {
            throw new ShcnSigningFailure(503, "SIGNING_CONFIGURATION_REQUIRED");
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
            if (providerId < 1)
                throw new IllegalArgumentException("provider-id");
            UUID categoryId = UUID.fromString(required("category-id"));
            String rawEmail = "TEST".equals(mode) && env.containsProperty("ctsv.shcn.signing.test-signer-email") ? required("test-signer-email")
                    : (actorProfile == null ? null : actorProfile.email());
            if (rawEmail == null || rawEmail.isBlank()) {
                throw new ShcnSigningFailure(503, "SIGNING_CONFIGURATION_REQUIRED");
            }
            String email = CaDutClient.email(rawEmail.strip());
            String displayName = actorProfile != null && actorProfile.hoTen() != null
                    && !actorProfile.hoTen().isBlank() ? actorProfile.hoTen().strip() : email;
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

    /** Two-step callers validate the entire pair before creating either signing step. */
    public java.util.List<ResolvedPlan> resolveSteps(SignerProfile first, SignerProfile second) {
        var plans = java.util.List.of(resolveStep(1, first), resolveStep(2, second));
        if (plans.get(0).signerEmail().equals(plans.get(1).signerEmail()))
            throw new ShcnSigningFailure(503, "SIGNING_CONFIGURATION_REQUIRED");
        return plans;
    }

    /** Stateless: never retain the first actor on a shared configuration bean. */
    public ResolvedPlan resolveStep(int stepOrder, SignerProfile actorProfile) {
        if (stepOrder != 1 && stepOrder != 2)
            throw new ShcnSigningFailure(503, "SIGNING_CONFIGURATION_REQUIRED");
        var prepared = resolvePreparation();
        if ("PRODUCTION".equals(prepared.mode()) || !hasTestPair()) {
            if (actorProfile == null || actorProfile.email() == null || actorProfile.email().isBlank())
                throw new ShcnSigningFailure(503, "SIGNING_CONFIGURATION_REQUIRED");
            try {
                String email = CaDutClient.email(actorProfile.email().strip());
                String name = actorProfile.hoTen();
                return new ResolvedPlan(prepared.mode(), prepared.providerId(), prepared.categoryId(), email,
                        name == null || name.isBlank() ? email : name.strip());
            } catch (RuntimeException invalid) {
                throw new ShcnSigningFailure(503, "SIGNING_CONFIGURATION_REQUIRED");
            }
        }
        validateDistinctTestSigners();
        String email = testStepEmail(stepOrder);
        String name = actorProfile != null && actorProfile.hoTen() != null && !actorProfile.hoTen().isBlank()
                ? actorProfile.hoTen().strip()
                : email;
        return new ResolvedPlan(prepared.mode(), prepared.providerId(), prepared.categoryId(), email, name);
    }

    private boolean hasTestPair() {
        return env.containsProperty("ctsv.shcn.signing.test-first-signer-email")
                || env.containsProperty("ctsv.shcn.signing.test-second-signer-email");
    }

    public void validateDistinctTestSigners() {
        if (!"TEST".equals(resolvePreparation().mode()) || !hasTestPair())
            return;
        if (testStepEmail(1).equals(testStepEmail(2)))
            throw new ShcnSigningFailure(503, "SIGNING_CONFIGURATION_REQUIRED");
    }

    private String testStepEmail(int stepOrder) {
        String key = stepOrder == 1 ? "test-first-signer-email" : "test-second-signer-email";
        try {
            String value = env.getProperty("ctsv.shcn.signing." + key);
            if (value == null || value.isBlank())
                throw new IllegalArgumentException();
            return CaDutClient.email(value.strip());
        } catch (RuntimeException failure) {
            throw new ShcnSigningFailure(503, "SIGNING_CONFIGURATION_REQUIRED");
        }
    }
}
