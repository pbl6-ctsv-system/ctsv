package pbl6.ctsv.shcn.shared.access;

import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.SHCN;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason.PERMISSION_DENIED;
import pbl6.ctsv.shcn.thongbaodot.reference.ThongBaoDotReferencePort.Actor;
import pbl6.ctsv.shcn.thongbaodot.exception.ThongBaoDotFailure;

/** Canonical notice authority shared by HTTP, accepted signing work and file visibility. */
public final class ShcnNoticeAccess {
    public static final String MANAGE = "shcn.thongBaoDot.manage";
    public static final String APPROVE = "shcn.thongBaoDot.approveSign";
    public enum Action { READ, MANAGE, APPROVE }
    private final FoundationAuthzPort authz;

    public ShcnNoticeAccess(FoundationAuthzPort authz) { this.authz = authz; }

    public Actor require(FoundationAccess.Identity identity, Action action) {
        var manage = authz.checkManagement(identity.userId(), SHCN, MANAGE);
        var approve = authz.checkManagement(identity.userId(), SHCN, APPROVE);
        var denial = action == Action.MANAGE ? manage : action == Action.APPROVE ? approve
                : manage.reason() == PERMISSION_DENIED ? approve : manage;
        boolean allowed = switch (action) {
            case READ -> manage.allowed() || approve.allowed();
            case MANAGE -> manage.allowed();
            case APPROVE -> approve.allowed();
        };
        if (!allowed) throw ThongBaoDotFailure.authorization(denial);
        return new Actor(identity.userId(), identity.principal().accountId().toString(),
                true, manage.allowed(), manage.allowed(), false, approve.allowed());
    }

    public Actor allowed(FoundationAccess.Identity identity) {
        var view = authz.resolveManagementPermissions(identity.userId(), SHCN);
        boolean manage = view.has(MANAGE), approve = view.has(APPROVE);
        return new Actor(identity.userId(), identity.principal().accountId().toString(),
                manage || approve, manage, manage, false, approve);
    }

    public void requireVisible(Actor actor, String roundState, String noticeState) {
        if (!actor.prepare() && (!ShcnDotAccess.isReviewState(roundState) || "NHAP".equals(noticeState)))
            throw new ThongBaoDotFailure(404, "NOT_FOUND");
    }
}
