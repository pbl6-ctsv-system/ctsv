package pbl6.ctsv.drl.support;

import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;

import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;

/** Shared management-scope authorization guard for DRL endpoints and services. */
public final class DrlAccess {
    public static final String MANAGE = "drl.round.manage";

    private DrlAccess() {}

    public static void requireManage(FoundationAuthzPort access, long actor) {
        AuthorizationDecision decision = access.checkManagement(actor, DRL, MANAGE);
        if (!decision.allowed()) {
            throw DrlProblem.forbidden(decision);
        }
    }
}
