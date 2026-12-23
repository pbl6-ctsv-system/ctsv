package pbl6.ctsv.mghp.service.signing;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.mghp.service.authz.MghpActors;
import pbl6.ctsv.mghp.service.authz.MghpAuthorization;

@Component
@ConditionalOnProperty(name = "ctsv.mghp.signing.enabled", havingValue = "true")
public class SigningSupportAccess {

    public final FoundationAccess foundation;

    public final MghpActors actors;

    public final MghpAuthorization permissions;

    public final AuthAccess auth;

    public SigningSupportAccess(FoundationAccess foundation, MghpActors actors, MghpAuthorization permissions,
            AuthAccess auth) {
        this.foundation = foundation;
        this.actors = actors;
        this.permissions = permissions;
        this.auth = auth;
    }

    public FoundationAccess.Identity require(AuthAccess.Principal principal) {
        var i = actors.actor(principal);
        permissions.requirePlatform(i.userId(), "ctsv.signing.support");
        return i;
    }

    /**
     * Only after an Admin confirmation has been durably reserved. Logout does not retract
     * it.
     */
    public FoundationAccess.Identity accepted(AuthAccess.Principal principal) {
        auth.requireAcceptedWorkAccess(principal, principal.accountId());
        var i = foundation.identify(principal, false);
        permissions.requirePlatform(i.userId(), "ctsv.signing.support");
        return i;
    }

}
