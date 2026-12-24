package pbl6.ctsv.drl.authz;

import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;

import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;

/** Shared management-scope authorization guard for DRL endpoints and services. */
public final class DrlAccess {
    public static final String MANAGE = "drl.round.manage";

    private DrlAccess() {}

    /** Preserve Foundation's reload hint when every eligible permission was denied. */
    public static DrlProblem denied(AuthorizationDecision... decisions) {
        for (var decision : decisions) {
            if (decision != null && decision.reason() != DenialReason.PERMISSION_DENIED) {
                return DrlProblem.forbidden(decision);
            }
        }
        return DrlProblem.forbidden(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
    }

    public static void requireManage(FoundationAuthzPort access, long actor) {
        AuthorizationDecision decision = access.checkManagement(actor, DRL, MANAGE);
        if (!decision.allowed()) {
            throw DrlProblem.forbidden(decision);
        }
    }
}
