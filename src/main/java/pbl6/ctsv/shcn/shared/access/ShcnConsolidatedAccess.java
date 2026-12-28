package pbl6.ctsv.shcn.shared.access;

import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.shcn.phancongtonghop.reference.PhanCongTongHopReferencePort.*;
import pbl6.ctsv.shcn.phancongtonghop.exception.PhanCongTongHopFailure;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.SHCN;

public final class ShcnConsolidatedAccess {
    private final FoundationAuthzPort authz;
    private final ShcnManagementAccess checks;

    public ShcnConsolidatedAccess(FoundationAuthzPort authz) {
        this.authz = authz;
        this.checks = new ShcnManagementAccess(authz);
    }

    public Actor actor(FoundationAccess.Identity who) {
        var view = authz.resolveManagementPermissions(who.userId(), SHCN);
        boolean manage = view.has("shcn.phanCongTongHop.manage"),
                confirm = view.has("shcn.phanCongTongHop.confirm"),
                sign = view.has("shcn.phanCongTongHop.sign");
        return new Actor(who.userId(), who.principal().accountId().toString(), manage || confirm || sign,
                manage, manage, confirm, sign);
    }

    public Actor require(FoundationAccess.Identity who, Quyen operation) {
        String[] codes = switch (operation) {
        case READ -> new String[] { "shcn.phanCongTongHop.manage", "shcn.phanCongTongHop.confirm",
                "shcn.phanCongTongHop.sign" };
        case PREPARE, SUBMIT -> new String[] { "shcn.phanCongTongHop.manage" };
        case CONFIRM -> new String[] { "shcn.phanCongTongHop.confirm" };
        case SIGN -> new String[] { "shcn.phanCongTongHop.sign" };
        };
        var decision = checks.check(who.userId(), codes);
        if (!decision.allowed())
            throw PhanCongTongHopFailure.authorization(decision);
        var actor = actor(who);
        boolean stillAllowed = switch (operation) {
        case READ -> actor.read();
        case PREPARE -> actor.prepare();
        case SUBMIT -> actor.submit();
        case CONFIRM -> actor.confirm();
        case SIGN -> actor.sign();
        };
        if (!stillAllowed)
            throw PhanCongTongHopFailure.authorization(FoundationAuthzPort.AuthorizationDecision
                    .deny(FoundationAuthzPort.DenialReason.PERMISSION_REVOKED_OR_CHANGED));
        return actor;
    }
}
