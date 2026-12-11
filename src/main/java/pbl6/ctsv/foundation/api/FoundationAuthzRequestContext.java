package pbl6.ctsv.foundation.api;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Objects;
import java.util.Optional;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;

/**
 * Public request-attribute accessor exposing the authenticated CTSV {@link UserIdentity}
 * populated by Foundation's entry filter so external modules (SYNC, DRL, etc.) do not
 * import internal {@code pbl6.ctsv.foundation.authz.*} classes.
 */
public final class FoundationAuthzRequestContext {

    public static final String IDENTITY_ATTRIBUTE = FoundationAuthzRequestContext.class.getName() + ".IDENTITY";

    private FoundationAuthzRequestContext() {}

    public static void bindIdentity(HttpServletRequest request, UserIdentity identity) {
        Objects.requireNonNull(request, "request is required");
        Objects.requireNonNull(identity, "identity is required");
        request.setAttribute(IDENTITY_ATTRIBUTE, identity);
    }

    public static Optional<UserIdentity> currentIdentity(HttpServletRequest request) {
        if (request == null) {
            return Optional.empty();
        }
        Object attr = request.getAttribute(IDENTITY_ATTRIBUTE);
        if (attr instanceof UserIdentity identity) {
            return Optional.of(identity);
        }
        return Optional.empty();
    }

    public static UserIdentity requireIdentity(HttpServletRequest request) {
        return currentIdentity(request)
                .orElseThrow(() -> new IllegalStateException("Authenticated CTSV UserIdentity is missing from request"));
    }
}
