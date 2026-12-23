package pbl6.ctsv.mghp.controller.authz;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.method.HandlerMethod;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.mghp.dto.authz.ResourceAccess;

@FunctionalInterface
public interface MghpPersonalResources {

    public ResourceAccess requireOwnership(HttpServletRequest request, UserIdentity identity, HandlerMethod handler);

    /**
     * History status is about the target operation's source, not every semester/root of
     * the user.
     */

}
