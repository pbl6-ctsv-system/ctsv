package pbl6.ctsv.hocbong.access;

import java.util.Set;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode;

/** Permission STUB for tests of unrelated business rules. AUTHZ tests inject their own decisions. */
public final class HocBongAuthzFixture {
    private HocBongAuthzFixture() {}
    public static FoundationAuthzPort port(){return port(user->true);}
    /** Business MVC fixture bridge only, not evidence of real AUTHZ integration. */
    public static FoundationAuthzPort fromMockedGrant(pbl6.ctsv.foundation.api.FoundationRoleAccess roles){return port(user->roles.findActiveGlobalRole(user,"HOC_BONG","cv_ctsv").isPresent());}
    public static FoundationAuthzPort port(java.util.function.LongPredicate granted){return new FoundationAuthzPort(){
        private final Set<String> allowed=Set.of(QuyenHocBong.READ,QuyenHocBong.CONFIG,QuyenHocBong.MANAGE,QuyenHocBong.UPLOAD);
        public EffectivePermissionView resolveManagementPermissions(long user,SubsystemCode module){return new EffectivePermissionView(module==SubsystemCode.HOC_BONG&&granted.test(user)?allowed:Set.of());}
        public AuthorizationDecision checkManagement(long user,SubsystemCode module,String code){return module==SubsystemCode.HOC_BONG&&granted.test(user)&&allowed.contains(code)?AuthorizationDecision.allow():AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED);}
        public EffectivePermissionView resolveDynamicRolePermissions(DynamicRoleCode role,SubsystemCode module){return new EffectivePermissionView(Set.of());}
        public AuthorizationDecision checkDynamic(DynamicRoleCode role,SubsystemCode module,String code){return AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED);}
        public AuthorizationDecision checkPlatformPermission(long user,String code){return AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED);}
        public boolean isPermissionActive(String code){return allowed.contains(code);}
        public boolean isRoleActive(DynamicRoleCode role){return false;}
    };}
}
