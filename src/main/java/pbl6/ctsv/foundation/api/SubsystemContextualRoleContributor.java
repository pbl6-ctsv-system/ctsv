package pbl6.ctsv.foundation.api;

import java.util.List;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;

/** Outbound SPI implemented by each CTSV subsystem (1 bean per subsystem). */
public interface SubsystemContextualRoleContributor {

    SubsystemCode subsystem();

    /**
     * Returns at most 4 dynamic role presences (1 per DynamicRoleCode).
     * Foundation applies kill-switch, Role Ceiling, template, and HISTORY_ONLY readOnly projection.
     */
    List<DynamicRolePresence> findDynamicRoles(UserIdentity identity);

    enum DynamicRoleCode {
        SINH_VIEN("sinh_vien", DynamicScope.CA_NHAN),
        LOP_TRUONG("lop_truong", DynamicScope.LOP),
        GVCN("gvcn", DynamicScope.LOP),
        KHOA("khoa", DynamicScope.DON_VI);

        private final String roleCode;
        private final DynamicScope requiredScope;

        DynamicRoleCode(String roleCode, DynamicScope requiredScope) {
            this.roleCode = roleCode;
            this.requiredScope = requiredScope;
        }

        public String roleCode() {
            return roleCode;
        }

        public DynamicScope requiredScope() {
            return requiredScope;
        }
    }

    enum DynamicScope {
        CA_NHAN("ca-nhan"),
        LOP("lop"),
        DON_VI("don-vi");

        private final String urlSlug;

        DynamicScope(String urlSlug) {
            this.urlSlug = urlSlug;
        }

        public String urlSlug() {
            return urlSlug;
        }
    }

    enum AccessMode {
        ACTIVE,
        HISTORY_ONLY
    }

    record DynamicRolePresence(DynamicScope scope, DynamicRoleCode roleCode, AccessMode mode) {}
}
