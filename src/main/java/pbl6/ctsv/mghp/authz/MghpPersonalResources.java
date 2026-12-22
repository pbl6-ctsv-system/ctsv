package pbl6.ctsv.mghp.authz;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.method.HandlerMethod;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;

/** Module-owned object seek and ownership/lifecycle checks, separate from Foundation's permissions. */
@FunctionalInterface
public interface MghpPersonalResources {
    ResourceAccess requireOwnership(HttpServletRequest request, UserIdentity identity, HandlerMethod handler);

    /** History status is about the target operation's source, not every semester/root of the user. */
    record ResourceAccess(boolean readOnly) {}
}
