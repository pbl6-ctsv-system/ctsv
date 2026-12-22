package pbl6.ctsv.mghp.authz;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode;

/**
 * MGHP consumes the team's public authorization port, never its grants/tables/role templates.
 * Object ownership, round visibility, state and CAS remain the caller's business responsibility.
 */
@Component
@ConditionalOnProperty(name = "ctsv.foundation.enabled", havingValue = "true")
public final class MghpAuthorization {
    private final FoundationAuthzPort port;

    public MghpAuthorization(FoundationAuthzPort port) {
        this.port = Objects.requireNonNull(port);
    }

    /** Live request check; no module-level grant/permission cache or role-name fallback. */
    public void requireManagement(long userId, String permission) {
        require(port.checkManagement(userId, SubsystemCode.MGHP, permission));
    }

    public boolean canManagement(long userId,String permission) {
        var decision=port.checkManagement(userId,SubsystemCode.MGHP,permission);
        if(decision==null)throw new Failure(503,"DEPENDENCY_UNAVAILABLE","NONE");
        return decision.allowed();
    }

    /** One response projection lookup, reused for every row rather than an SQL query per button. */
    java.util.Set<String> responsePermissions(UserIdentity actor,String area){
        if("PLATFORM".equals(area)){var d=port.checkPlatformPermission(actor.userId(),"ctsv.signing.support");if(d==null)throw new Failure(503,"DEPENDENCY_UNAVAILABLE","NONE");return d.allowed()?java.util.Set.of("ctsv.signing.support"):java.util.Set.of();}
        var view="PERSONAL".equals(area)?port.resolveDynamicRolePermissions(DynamicRoleCode.SINH_VIEN,SubsystemCode.MGHP):port.resolveManagementPermissions(actor.userId(),SubsystemCode.MGHP);
        if(view==null)throw new Failure(503,"DEPENDENCY_UNAVAILABLE","NONE");return view.permissions();
    }

    /** Platform Admin support is separate from all MGHP business capabilities. */
    public void requirePlatform(long userId, String permission) {
        require(port.checkPlatformPermission(userId, permission));
    }

    /** Dynamic step 1/2, before seeking the record. No object existence information is exposed. */
    public void requirePersonalIdentity(UserIdentity identity, String permission) {
        if (identity == null || identity.studentId() == null) {
            throw denied(DenialReason.PERMISSION_DENIED);
        }
        if (!port.isPermissionActive(permission) || !port.isRoleActive(DynamicRoleCode.SINH_VIEN)) {
            throw denied(DenialReason.FEATURE_DISABLED_BY_KILLSWITCH);
        }
    }

    /** Dynamic step 4. Detail handlers must first verify ownership and non-draft visibility. */
    public void requirePersonalPermission(UserIdentity identity, String permission) {
        requirePersonalIdentity(identity, permission);
        require(port.checkDynamic(DynamicRoleCode.SINH_VIEN, SubsystemCode.MGHP, permission));
    }

    /** Caller supplies only business-eligible actions; permission can remove, never add, an action. */
    public List<String> managementActions(long userId, Map<String, String> businessActions) {
        var effective = port.resolveManagementPermissions(userId, SubsystemCode.MGHP);
        return businessActions.entrySet().stream().filter(entry -> effective.has(entry.getValue()))
                .map(Map.Entry::getKey).sorted().toList();
    }

    private static void require(AuthorizationDecision decision) {
        if (decision == null) throw new Failure(503, "DEPENDENCY_UNAVAILABLE", "NONE");
        if (!decision.allowed()) throw new Failure(403, decision.errorCode(), decision.authzAction());
    }

    private static Failure denied(DenialReason reason) {
        var decision = AuthorizationDecision.deny(reason);
        return new Failure(403, decision.errorCode(), decision.authzAction());
    }

    /** Transport adapters preserve these wire fields; no dependency on Foundation's internal advice. */
    public static final class Failure extends RuntimeException {
        private final int status;
        private final String code;
        private final String authzAction;

        public Failure(int status, String code, String authzAction) {
            super(code);
            this.status = status;
            this.code = code;
            this.authzAction = authzAction;
        }

        public int status() { return status; }
        public String code() { return code; }
        public String authzAction() { return authzAction; }
    }
}
