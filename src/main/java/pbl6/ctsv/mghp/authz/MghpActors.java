package pbl6.ctsv.mghp.authz;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess.Identity;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;

/** Converts the trusted entry identity to existing MGHP business DTOs after the functional gate.
 * A user with staff and student identities acts in the URL area, never in an inferred role.
 * No grant lookup, legacy role, permission cache or fallback to another area.
 */
@Component
@ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class MghpActors {
    public Identity actor(AuthAccess.Principal principal) {
        var r=request();var i=FoundationAuthzRequestContext.currentIdentity(r).orElseThrow(MghpActors::unauthenticated);
        String area=area(r);
        if("PERSONAL".equals(area)&&i.studentId()==null)throw denied();
        return new Identity(i.userId(),"PERSONAL".equals(area)?i.studentId():null,principal);
    }
    public Identity management(AuthAccess.Principal principal){if(!isManagement())throw denied();return actor(principal);}
    public Identity personal(AuthAccess.Principal principal){if(!"PERSONAL".equals(area(request())))throw denied();return actor(principal);}
    public boolean isManagement(){return "MANAGEMENT".equals(area(request()));}
    private static HttpServletRequest request(){if(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a)return a.getRequest();throw unauthenticated();}
    private static String area(HttpServletRequest r){var value=r.getAttribute(MghpAuthorizationInterceptor.AUTHORIZED_AREA);if(value instanceof String s&&java.util.Set.of("MANAGEMENT","PERSONAL","PLATFORM").contains(s))return s;throw denied();}
    private static MghpAuthorization.Failure unauthenticated(){return new MghpAuthorization.Failure(401,"UNAUTHENTICATED","RELOGIN");}
    private static MghpAuthorization.Failure denied(){return new MghpAuthorization.Failure(403,"PERMISSION_DENIED","NONE");}
}
