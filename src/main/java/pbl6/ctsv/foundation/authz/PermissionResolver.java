package pbl6.ctsv.foundation.authz;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.EffectivePermissionView;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.AccessMode;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRolePresence;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicScope;

/** Pure Java multi-role UNION permission resolver shared by runtime guards and bootstrap. */
public final class PermissionResolver {

    public static final String ADMIN_ROLE_CODE = "admin_ctsv";
    public static final String DIRECT_ASSIGNMENT = "GAN_TRUC_TIEP";
    public static final String DYNAMIC_ASSIGNMENT = "SUY_DIEN_DONG";

    public enum GrantModuleCode {
        CTSV,
        MGHP,
        HOC_BONG,
        SHCN,
        DRL;

        public static GrantModuleCode fromSubsystem(SubsystemCode subsystem) {
            if (subsystem == null) {
                throw new IllegalArgumentException("Subsystem is required");
            }
            return switch (subsystem) {
                case MGHP -> MGHP;
                case HOC_BONG -> HOC_BONG;
                case SHCN -> SHCN;
                case DRL -> DRL;
            };
        }

        public static GrantModuleCode fromCode(String code) {
            if (code == null) {
                return null;
            }
            for (var value : values()) {
                if (value.name().equals(code)) {
                    return value;
                }
            }
            return null;
        }
    }

    public record RoleMeta(
            long id,
            String roleCode,
            String assignmentType,
            String defaultScope,
            boolean protectedRole,
            boolean active) {}

    public record PermissionMeta(
            long id,
            String permissionCode,
            String ownerModuleCode,
            boolean readOnly,
            boolean protectedPermission,
            boolean active) {}

    public record CeilingEntry(String permissionCode, String requiredScope, boolean mandatory) {}

    public record RoleModuleKey(String roleCode, GrantModuleCode moduleCode) {}

    public record PermissionCatalog(
            long catalogVersion,
            Instant loadedAt,
            Map<String, RoleMeta> roles,
            Map<String, PermissionMeta> permissions,
            Map<RoleModuleKey, Map<String, CeilingEntry>> ceilings,
            Map<RoleModuleKey, Set<String>> templates) {

        public PermissionCatalog {
            roles = roles == null ? Map.of() : Map.copyOf(roles);
            permissions = permissions == null ? Map.of() : Map.copyOf(permissions);
            var copiedCeilings = new LinkedHashMap<RoleModuleKey, Map<String, CeilingEntry>>();
            if (ceilings != null) {
                ceilings.forEach((k, v) -> copiedCeilings.put(k, Map.copyOf(v)));
            }
            ceilings = Map.copyOf(copiedCeilings);
            var copiedTemplates = new LinkedHashMap<RoleModuleKey, Set<String>>();
            if (templates != null) {
                templates.forEach((k, v) -> copiedTemplates.put(k, Set.copyOf(v)));
            }
            templates = Map.copyOf(copiedTemplates);
        }
    }

    public record DirectGrant(
            long grantId,
            String roleCode,
            GrantModuleCode moduleCode,
            Set<String> deniedPermissionCodes) {

        public DirectGrant {
            deniedPermissionCodes = deniedPermissionCodes == null ? Set.of() : Set.copyOf(deniedPermissionCodes);
        }
    }

    public record DirectGrantSnapshot(List<DirectGrant> activeGrants, boolean hasEndedOrRevokedGrant) {
        public DirectGrantSnapshot {
            activeGrants = activeGrants == null ? List.of() : List.copyOf(activeGrants);
        }
    }

    public record RoleAccessView(String roleCode, AccessMode mode) {}

    public record AreaAccessView(AccessMode mode, List<RoleAccessView> roleAccess, Set<String> navPermissions) {
        public AreaAccessView {
            roleAccess = roleAccess == null ? List.of() : List.copyOf(roleAccess);
            navPermissions = navPermissions == null || navPermissions.isEmpty()
                    ? Set.of()
                    : Collections.unmodifiableSet(new TreeSet<>(navPermissions));
        }
    }

    public EffectivePermissionView resolvePlatformPermissions(PermissionCatalog catalog, List<DirectGrant> activeGrants) {
        if (catalog == null || activeGrants == null || activeGrants.isEmpty()) {
            return new EffectivePermissionView(Set.of());
        }
        var adminGrants = activeGrants.stream()
                .filter(g -> g.moduleCode() == GrantModuleCode.CTSV && ADMIN_ROLE_CODE.equals(g.roleCode()))
                .toList();
        return resolveDirectPermissions(catalog, GrantModuleCode.CTSV, adminGrants);
    }

    public EffectivePermissionView resolveDirectPermissions(
            PermissionCatalog catalog, GrantModuleCode moduleCode, List<DirectGrant> activeGrants) {
        if (catalog == null || moduleCode == null || activeGrants == null || activeGrants.isEmpty()) {
            return new EffectivePermissionView(Set.of());
        }
        var effective = new TreeSet<String>();
        for (var grant : activeGrants) {
            if (grant.moduleCode() != moduleCode) {
                continue;
            }
            effective.addAll(resolveSingleDirectGrant(catalog, grant));
        }
        return new EffectivePermissionView(effective);
    }

    public AuthorizationDecision checkDirect(
            PermissionCatalog catalog,
            GrantModuleCode moduleCode,
            DirectGrantSnapshot snapshot,
            String permissionCode) {
        if (catalog == null || moduleCode == null || permissionCode == null || "*".equals(permissionCode)) {
            return AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED);
        }
        var perm = catalog.permissions().get(permissionCode);
        if (perm == null) {
            return AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED);
        }
        if (!perm.active()) {
            return AuthorizationDecision.deny(DenialReason.FEATURE_DISABLED_BY_KILLSWITCH);
        }

        var matchingGrants = snapshot == null
                ? List.<DirectGrant>of()
                : snapshot.activeGrants().stream().filter(g -> g.moduleCode() == moduleCode).toList();
        boolean hasHistory = snapshot != null && snapshot.hasEndedOrRevokedGrant();

        if (matchingGrants.isEmpty()) {
            return AuthorizationDecision.deny(
                    hasHistory ? DenialReason.PERMISSION_REVOKED_OR_CHANGED : DenialReason.PERMISSION_DENIED);
        }

        var effective = resolveDirectPermissions(catalog, moduleCode, matchingGrants);
        if (effective.has(permissionCode)) {
            return AuthorizationDecision.allow();
        }

        boolean anyActiveRoleHasInCeiling = false;
        boolean anyKilledRoleHasInCeiling = false;
        for (var grant : matchingGrants) {
            var role = catalog.roles().get(grant.roleCode());
            if (role == null || !DIRECT_ASSIGNMENT.equals(role.assignmentType())) {
                continue;
            }
            var ceiling = catalog.ceilings().getOrDefault(new RoleModuleKey(grant.roleCode(), moduleCode), Map.of());
            boolean inCeiling = ceiling.containsKey(permissionCode);
            if (role.active()) {
                if (inCeiling) {
                    anyActiveRoleHasInCeiling = true;
                }
            } else if (inCeiling) {
                anyKilledRoleHasInCeiling = true;
            }
        }

        if (anyKilledRoleHasInCeiling && !anyActiveRoleHasInCeiling) {
            return AuthorizationDecision.deny(DenialReason.FEATURE_DISABLED_BY_KILLSWITCH);
        }
        if (anyActiveRoleHasInCeiling || hasHistory) {
            return AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED);
        }
        return AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED);
    }

    public EffectivePermissionView resolveDynamicRolePermissions(
            PermissionCatalog catalog, DynamicRoleCode roleCode, SubsystemCode subsystem, boolean historyOnly) {
        if (catalog == null || roleCode == null || subsystem == null) {
            return new EffectivePermissionView(Set.of());
        }
        var role = catalog.roles().get(roleCode.roleCode());
        if (role == null || !role.active() || !DYNAMIC_ASSIGNMENT.equals(role.assignmentType())) {
            return new EffectivePermissionView(Set.of());
        }
        var key = new RoleModuleKey(roleCode.roleCode(), GrantModuleCode.fromSubsystem(subsystem));
        var ceiling = catalog.ceilings().getOrDefault(key, Map.of());
        var template = catalog.templates().getOrDefault(key, Set.of());
        var effective = new TreeSet<String>();
        for (var permCode : template) {
            if (!ceiling.containsKey(permCode)) {
                continue;
            }
            var perm = catalog.permissions().get(permCode);
            if (perm == null || !perm.active()) {
                continue;
            }
            if (historyOnly && !perm.readOnly()) {
                continue;
            }
            effective.add(permCode);
        }
        return new EffectivePermissionView(effective);
    }

    public AuthorizationDecision checkDynamic(
            PermissionCatalog catalog, DynamicRoleCode roleCode, SubsystemCode subsystem, String permissionCode) {
        if (catalog == null || roleCode == null || subsystem == null || permissionCode == null || "*".equals(permissionCode)) {
            return AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED);
        }
        var perm = catalog.permissions().get(permissionCode);
        if (perm == null) {
            return AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED);
        }
        if (!perm.active()) {
            return AuthorizationDecision.deny(DenialReason.FEATURE_DISABLED_BY_KILLSWITCH);
        }
        var role = catalog.roles().get(roleCode.roleCode());
        if (role == null || !DYNAMIC_ASSIGNMENT.equals(role.assignmentType())) {
            return AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED);
        }
        if (!role.active()) {
            return AuthorizationDecision.deny(DenialReason.FEATURE_DISABLED_BY_KILLSWITCH);
        }
        var key = new RoleModuleKey(roleCode.roleCode(), GrantModuleCode.fromSubsystem(subsystem));
        var ceiling = catalog.ceilings().getOrDefault(key, Map.of());
        if (!ceiling.containsKey(permissionCode)) {
            return AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED);
        }
        var template = catalog.templates().getOrDefault(key, Set.of());
        if (template.contains(permissionCode)) {
            return AuthorizationDecision.allow();
        }
        return AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED);
    }

    public Map<DynamicScope, AreaAccessView> resolveContextualAreas(
            PermissionCatalog catalog, SubsystemCode subsystem, List<DynamicRolePresence> presences) {
        if (catalog == null || subsystem == null || presences == null || presences.isEmpty()) {
            return Map.of();
        }
        if (presences.size() > DynamicRoleCode.values().length) {
            throw new IllegalArgumentException("Contributor returned more than 4 dynamic role presences");
        }
        var seenRoles = EnumSet.noneOf(DynamicRoleCode.class);
        var grouped = new EnumMap<DynamicScope, List<DynamicRolePresence>>(DynamicScope.class);
        for (var presence : presences) {
            if (presence == null || presence.roleCode() == null || presence.scope() == null || presence.mode() == null) {
                throw new IllegalArgumentException("Null fields in DynamicRolePresence");
            }
            if (presence.scope() != presence.roleCode().requiredScope()) {
                throw new IllegalArgumentException(
                        "DynamicRolePresence scope mismatch: " + presence.roleCode() + " cannot appear in " + presence.scope());
            }
            if (!seenRoles.add(presence.roleCode())) {
                throw new IllegalArgumentException("Duplicate DynamicRoleCode from contributor: " + presence.roleCode());
            }
            grouped.computeIfAbsent(presence.scope(), ignored -> new ArrayList<>()).add(presence);
        }

        var result = new LinkedHashMap<DynamicScope, AreaAccessView>();
        for (var entry : grouped.entrySet()) {
            var navPermissions = new TreeSet<String>();
            var roleAccess = new ArrayList<RoleAccessView>();
            boolean hasActiveRole = false;

            for (var presence : entry.getValue()) {
                boolean historyOnly = presence.mode() == AccessMode.HISTORY_ONLY;
                var roleView = resolveDynamicRolePermissions(catalog, presence.roleCode(), subsystem, historyOnly);
                if (roleView.isEmpty()) {
                    continue;
                }
                navPermissions.addAll(roleView.permissions());
                roleAccess.add(new RoleAccessView(presence.roleCode().roleCode(), presence.mode()));
                if (!historyOnly) {
                    hasActiveRole = true;
                }
            }

            if (!navPermissions.isEmpty()) {
                result.put(
                        entry.getKey(),
                        new AreaAccessView(
                                hasActiveRole ? AccessMode.ACTIVE : AccessMode.HISTORY_ONLY,
                                roleAccess,
                                navPermissions));
            }
        }
        return Collections.unmodifiableMap(result);
    }

    public boolean isPermissionActive(PermissionCatalog catalog, String permissionCode) {
        if (catalog == null || permissionCode == null || "*".equals(permissionCode)) {
            return false;
        }
        var perm = catalog.permissions().get(permissionCode);
        return perm != null && perm.active();
    }

    public boolean isRoleActive(PermissionCatalog catalog, DynamicRoleCode roleCode) {
        if (catalog == null || roleCode == null) {
            return false;
        }
        var role = catalog.roles().get(roleCode.roleCode());
        return role != null && role.active();
    }

    private Set<String> resolveSingleDirectGrant(PermissionCatalog catalog, DirectGrant grant) {
        var role = catalog.roles().get(grant.roleCode());
        if (role == null || !role.active() || !DIRECT_ASSIGNMENT.equals(role.assignmentType())) {
            return Set.of();
        }
        var key = new RoleModuleKey(grant.roleCode(), grant.moduleCode());
        var ceiling = catalog.ceilings().getOrDefault(key, Map.of());
        var template = catalog.templates().getOrDefault(key, Set.of());
        var result = new TreeSet<String>();
        for (var permCode : template) {
            if (!ceiling.containsKey(permCode)) {
                continue;
            }
            var perm = catalog.permissions().get(permCode);
            if (perm == null || !perm.active()) {
                continue;
            }
            if (!perm.protectedPermission() && grant.deniedPermissionCodes().contains(permCode)) {
                continue;
            }
            result.add(permCode);
        }
        return result;
    }
}
