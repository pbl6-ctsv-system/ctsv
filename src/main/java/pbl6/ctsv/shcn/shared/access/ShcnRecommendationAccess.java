package pbl6.ctsv.shcn.shared.access;

import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.SHCN;

/** One live management decision for recommendations, navigation and completed faculty reports. */
public final class ShcnRecommendationAccess {
    public static final String MANAGE = "shcn.kienNghi.manage";
    private final FoundationAuthzPort authz;

    public ShcnRecommendationAccess(FoundationAuthzPort authz) {
        this.authz = authz;
    }

    public AuthorizationDecision check(long userId) {
        return authz.checkManagement(userId, SHCN, MANAGE);
    }

    public boolean allowed(long userId) {
        return check(userId).allowed();
    }
}
