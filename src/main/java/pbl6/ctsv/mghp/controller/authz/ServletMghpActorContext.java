package pbl6.ctsv.mghp.controller.authz;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;
import pbl6.ctsv.mghp.HandlerException.AuthorizationFailure;
import pbl6.ctsv.mghp.service.authz.MghpActorContext;

@Component
@ConditionalOnProperty(name = "ctsv.foundation.enabled", havingValue = "true")
public class ServletMghpActorContext implements MghpActorContext {

    public UserIdentity identity() {
        return FoundationAuthzRequestContext.currentIdentity(request())
            .orElseThrow(() -> new AuthorizationFailure(401, "UNAUTHENTICATED", "RELOGIN"));
    }

    public String area() {
        Object value = request().getAttribute(MghpAuthorizationInterceptor.AUTHORIZED_AREA);
        if (value instanceof String area && Set.of("MANAGEMENT", "PERSONAL", "PLATFORM").contains(area))
            return area;
        throw new AuthorizationFailure(403, "PERMISSION_DENIED", "NONE");
    }

    private HttpServletRequest request() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes)
            return attributes.getRequest();
        throw new AuthorizationFailure(401, "UNAUTHENTICATED", "RELOGIN");
    }

}
