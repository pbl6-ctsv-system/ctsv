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

    /** Saved roster and assignment views only. True when the manager representation is permitted. */
    public static boolean requireSavedReader(FoundationAuthzPort access, long actor) {
        var manage = access.checkManagement(actor, DRL, MANAGE);
        if (manage != null && manage.allowed()) return true;
        var read = access.checkManagement(actor, DRL, "drl.round.read");
        var approve = access.checkManagement(actor, DRL, "drl.round.approve");
        if (read != null && read.allowed() && approve != null && approve.allowed()) return false;
        throw denied(manage, read != null && read.allowed() ? null : read,
                approve != null && approve.allowed() ? null : approve);
    }

    public static void requireManage(FoundationAuthzPort access, long actor) {
        AuthorizationDecision decision = access.checkManagement(actor, DRL, MANAGE);
        if (!decision.allowed()) {
            throw DrlProblem.forbidden(decision);
        }
    }
}
