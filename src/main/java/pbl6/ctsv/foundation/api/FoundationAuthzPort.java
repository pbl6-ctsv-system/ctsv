package pbl6.ctsv.foundation.api;

import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode;

/** Public runtime authorization port consumed by CTSV subsystems without direct L1B DB/entity access. */
public interface FoundationAuthzPort {

    /** QUAN_LY area: 1 index seek for active canonical grants + per-grant DENY combined with RAM catalog. */
    EffectivePermissionView resolveManagementPermissions(long userId, SubsystemCode subsystem);

    AuthorizationDecision checkManagement(long userId, SubsystemCode subsystem, String permissionCode);

    /** Dynamic areas (after L2 confirms ownership/assignment): pure RAM catalog lookup (0 SQL). */
    EffectivePermissionView resolveDynamicRolePermissions(DynamicRoleCode role, SubsystemCode subsystem);

    AuthorizationDecision checkDynamic(DynamicRoleCode role, SubsystemCode subsystem, String permissionCode);

    /** Live check for CTSV platform permissions (e.g. ctsv.roles.manage, ctsv.sync.manage) on canonical admin_ctsv grant. */
    AuthorizationDecision checkPlatformPermission(long userId, String permissionCode);

    /** Fast kill-switch probes at runtime step 2 (0 SQL, pure RAM catalog). */
    boolean isPermissionActive(String permissionCode);

    boolean isRoleActive(DynamicRoleCode role);

    enum SubsystemCode {
        MGHP("mghp"),
        HOC_BONG("hoc-bong"),
        SHCN("shcn"),
        DRL("drl");

        private final String urlSlug;

        SubsystemCode(String urlSlug) {
            this.urlSlug = urlSlug;
        }

        public String urlSlug() {
            return urlSlug;
        }

        public static SubsystemCode fromUrlSlug(String slug) {
            if (slug == null) {
                return null;
            }
            for (var code : values()) {
                if (code.urlSlug.equals(slug)) {
                    return code;
                }
            }
            return null;
        }
    }

    /** Authenticated L1A identity passed to SPI contributors and subsystem endpoints. */
    record UserIdentity(long userId, Long studentId, Long staffId) {}

    /** Immutable effective permission set with deterministic sorted iteration order. */
    record EffectivePermissionView(Set<String> permissions) {
        public EffectivePermissionView {
            permissions = permissions == null || permissions.isEmpty()
                    ? Set.of()
                    : Collections.unmodifiableSet(new TreeSet<>(permissions));
        }

        public boolean has(String permissionCode) {
            return permissionCode != null && permissions.contains(permissionCode);
        }

        public boolean isEmpty() {
            return permissions.isEmpty();
        }
    }

    enum DenialReason {
        NONE,
        FEATURE_DISABLED_BY_KILLSWITCH,
        PERMISSION_REVOKED_OR_CHANGED,
        PERMISSION_DENIED
    }

    /** Result of a single permission check with wire errorCode and authzAction hints. */
    record AuthorizationDecision(boolean allowed, DenialReason reason, String errorCode, String authzAction) {
        public static AuthorizationDecision allow() {
            return new AuthorizationDecision(true, DenialReason.NONE, null, "NONE");
        }

        public static AuthorizationDecision deny(DenialReason reason) {
            return switch (reason) {
                case FEATURE_DISABLED_BY_KILLSWITCH -> new AuthorizationDecision(
                        false, reason, "FEATURE_DISABLED_BY_KILLSWITCH", "RELOAD_CAPABILITIES");
                case PERMISSION_REVOKED_OR_CHANGED -> new AuthorizationDecision(
                        false, reason, "PERMISSION_REVOKED_OR_CHANGED", "RELOAD_CAPABILITIES");
                case PERMISSION_DENIED, NONE -> new AuthorizationDecision(
                        false, DenialReason.PERMISSION_DENIED, "PERMISSION_DENIED", "NONE");
            };
        }
    }
}
