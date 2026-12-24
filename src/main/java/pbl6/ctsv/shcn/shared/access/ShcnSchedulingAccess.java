package pbl6.ctsv.shcn.shared.access;

import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason.PERMISSION_DENIED;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.SHCN;
import pbl6.ctsv.shcn.lichhop.dto.LichHopDtos.Permissions;
import pbl6.ctsv.shcn.lichhop.exception.LichHopFailure;

/** Live management checks for scheduling and the approval read path. */
public final class ShcnSchedulingAccess {
    public static final String MANAGE = "shcn.lichHop.manage";
    public static final String APPROVE = "shcn.thongBaoDot.approveSign";
    private final FoundationAuthzPort authz;

    public ShcnSchedulingAccess(FoundationAuthzPort authz) { this.authz = authz; }

    public void requireSchedule(long user) {
        var decision = authz.checkManagement(user, SHCN, MANAGE);
        if (!decision.allowed()) throw LichHopFailure.authorization(decision);
    }

    public Permissions require(long user, boolean write) {
        var schedule = authz.checkManagement(user, SHCN, MANAGE);
        if (schedule.allowed()) return new Permissions(true, true);
        if (write) throw LichHopFailure.authorization(schedule);
        var approve = authz.checkManagement(user, SHCN, APPROVE);
        if (approve.allowed()) return new Permissions(true, false);
        AuthorizationDecision denial = schedule.reason() == PERMISSION_DENIED ? approve : schedule;
        throw LichHopFailure.authorization(denial);
    }

    public void requireVisible(Permissions permissions, String state) {
        if (!permissions.schedule() && !ShcnDotAccess.isReviewState(state))
            throw new LichHopFailure(404, "NOT_FOUND");
    }
}
