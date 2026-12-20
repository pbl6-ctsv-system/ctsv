package pbl6.ctsv.drl.service.round;

import java.util.List;
import pbl6.ctsv.drl.authz.DrlAccess;
import pbl6.ctsv.drl.dto.round.DrlRoundReadPermissions;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;

import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;

public final class DrlRoundAccess {
    private static final String READ = "drl.round.read";
    private static final String MANAGE = DrlAccess.MANAGE;
    private static final String REVIEW = "drl.record.review";
    private static final String ADJUST = "drl.record.adjust";
    private static final String APPROVE = "drl.round.approve";
    private static final List<String> READ_GRANTS = List.of(READ, MANAGE, REVIEW, ADJUST, APPROVE);

    private DrlRoundAccess() {}

    static void requireUnchanged(FoundationAuthzPort access, long actor, DrlRoundReadPermissions before) {
        if (!before.equals(readPermissions(access, actor))) {
            throw DrlProblem.forbidden(AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED));
        }
    }

    public static DrlRoundReadPermissions readPermissions(FoundationAuthzPort access, long actor) {
        var grants = access.resolveManagementPermissions(actor, DRL);
        boolean manage = grants.has(MANAGE);
        var result = new DrlRoundReadPermissions(grants.has(READ) || manage, manage,
                grants.has(REVIEW) || grants.has(ADJUST), grants.has(APPROVE));
        if (result.full() || result.review() || result.approve()) {
            return result;
        }

        // Preserve Foundation's denial/action hints when there is no effective read route.
        DenialReason reason = DenialReason.PERMISSION_DENIED;
        for (String permission : READ_GRANTS) {
            AuthorizationDecision decision = access.checkManagement(actor, DRL, permission);
            if (decision.reason() == DenialReason.PERMISSION_REVOKED_OR_CHANGED) {
                reason = DenialReason.PERMISSION_REVOKED_OR_CHANGED;
                break;
            } else if (decision.reason() == DenialReason.FEATURE_DISABLED_BY_KILLSWITCH
                    && reason == DenialReason.PERMISSION_DENIED) {
                reason = DenialReason.FEATURE_DISABLED_BY_KILLSWITCH;
            }
        }
        throw DrlProblem.forbidden(AuthorizationDecision.deny(reason));
    }
}
