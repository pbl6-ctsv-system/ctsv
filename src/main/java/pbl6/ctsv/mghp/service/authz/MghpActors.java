package pbl6.ctsv.mghp.service.authz;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess.Identity;
import pbl6.ctsv.mghp.HandlerException.AuthorizationFailure;

@Component
@ConditionalOnProperty(name = "ctsv.foundation.enabled", havingValue = "true")
public class MghpActors {

    private final MghpActorContext context;

    public MghpActors(MghpActorContext context) {
        this.context = context;
    }

    public Identity actor(AuthAccess.Principal principal) {
        var i = context.identity();
        String area = context.area();
        if ("PERSONAL".equals(area) && i.studentId() == null)
            throw denied();
        return new Identity(i.userId(), "PERSONAL".equals(area) ? i.studentId() : null, principal);
    }

    public Identity management(AuthAccess.Principal principal) {
        if (!isManagement())
            throw denied();
        return actor(principal);
    }

    public Identity personal(AuthAccess.Principal principal) {
        if (!"PERSONAL".equals(context.area()))
            throw denied();
        return actor(principal);
    }

    public boolean isManagement() {
        return "MANAGEMENT".equals(context.area());
    }

    private static AuthorizationFailure unauthenticated() {
        return new AuthorizationFailure(401, "UNAUTHENTICATED", "RELOGIN");
    }

    private static AuthorizationFailure denied() {
        return new AuthorizationFailure(403, "PERMISSION_DENIED", "NONE");
    }

}
