package pbl6.ctsv.shcn.shared.access;

import java.util.Set;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.EffectivePermissionView;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.SHCN;
import pbl6.ctsv.shcn.dotsinhhoat.exception.DotFailure;

/** Global permissions for the round workspace. Each child workflow checks its own operations. */
public final class ShcnDotAccess {
    private static final String MANAGE = "shcn.dot.manage";
    private static final String CONSOLIDATE = "shcn.phanCongTongHop.manage";
    private static final Set<String> SIGNED = Set.of("DA_DUYET_KY", "DA_PHAT_HANH");
    private static final Set<String> SUBMITTED = Set.of("CHO_PHO_PHONG_DUYET_KY", "BI_TRA_LAI", "DA_DUYET_KY",
            "DA_PHAT_HANH");
    private static final Set<String> ALL = Set.of("NHAP", "CHO_PHO_PHONG_DUYET_KY", "BI_TRA_LAI", "DA_DUYET_KY",
            "DA_PHAT_HANH");
    private final FoundationAuthzPort authz;

    public ShcnDotAccess(FoundationAuthzPort authz) {
        this.authz = authz;
    }

    public static boolean isReviewState(String state) {
        return SUBMITTED.contains(state);
    }

    public record Rights(boolean prepare, boolean schedule, boolean notice, boolean approve, boolean publish) {
        public Set<String> states() {
            if (prepare || schedule || notice)
                return ALL;
            if (approve)
                return SUBMITTED;
            return publish ? SIGNED : Set.of();
        }

        public boolean canSeeSchedule(String state) {
            return schedule || (approve && isReviewState(state));
        }

        public boolean canSeeNotice(String state) {
            return notice || (approve && SUBMITTED.contains(state));
        }

        public boolean canSeePublication(String state) {
            return publish && SIGNED.contains(state);
        }
    }

    private static Rights rights(EffectivePermissionView view) {
        return new Rights(view.has(MANAGE), view.has("shcn.lichHop.manage"),
                view.has("shcn.thongBaoDot.manage"), view.has("shcn.thongBaoDot.approveSign"),
                view.has("shcn.dot.publish"));
    }

    public static boolean canOpen(EffectivePermissionView view) {
        return !rights(view).states().isEmpty();
    }

    public Rights requireRead(long user) {
        var result = rights(authz.resolveManagementPermissions(user, SHCN));
        if (result.states().isEmpty())
            return requireManage(user);
        return result;
    }

    public Rights requireManage(long user) {
        var decision = authz.checkManagement(user, SHCN, MANAGE);
        if (!decision.allowed())
            throw DotFailure.authorization(decision);
        return new Rights(true, false, false, false, false);
    }

    /** A save returns the full configuration. Recheck its scope before exposing it. */
    public Rights requireSavedRound(long user) {
        var result = rights(authz.resolveManagementPermissions(user, SHCN));
        return result.prepare() ? result : requireManage(user);
    }

    public Rights requireSemester(long user) {
        var view = authz.resolveManagementPermissions(user, SHCN);
        if (!view.has(CONSOLIDATE) && !view.has(MANAGE))
            return requireManage(user);
        return rights(view);
    }
}
