package pbl6.ctsv.foundation.authz;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRolePresence;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicScope;
import pbl6.ctsv.foundation.authz.PermissionResolver.AreaAccessView;
import pbl6.ctsv.foundation.authz.PermissionResolver.GrantModuleCode;

/** Runtime implementation of FoundationAuthzPort backed by RAM catalog + canonical grant reader. */
public final class FoundationAuthzService implements FoundationAuthzPort {

    private final PermissionCatalogCache catalogCache;
    private final AuthzGrantReader grantReader;
    private final PermissionResolver resolver;

    public FoundationAuthzService(
            PermissionCatalogCache catalogCache,
            AuthzGrantReader grantReader,
            PermissionResolver resolver) {
        this.catalogCache = catalogCache;
        this.grantReader = grantReader;
        this.resolver = resolver;
    }

    @Override
    public EffectivePermissionView resolveManagementPermissions(long userId, SubsystemCode subsystem) {
        var catalog = catalogCache.currentSnapshot();
        var moduleCode = GrantModuleCode.fromSubsystem(subsystem);
        var grants = grantReader.readDirectGrants(userId, moduleCode);
        return resolver.resolveDirectPermissions(catalog, moduleCode, grants.activeGrants());
    }

    @Override
    public AuthorizationDecision checkManagement(long userId, SubsystemCode subsystem, String permissionCode) {
        var catalog = catalogCache.currentSnapshot();
        var moduleCode = GrantModuleCode.fromSubsystem(subsystem);
        var grants = grantReader.readDirectGrants(userId, moduleCode);
        return resolver.checkDirect(catalog, moduleCode, grants, permissionCode);
    }

    @Override
    public EffectivePermissionView resolveDynamicRolePermissions(DynamicRoleCode role, SubsystemCode subsystem) {
        var catalog = catalogCache.currentSnapshot();
        return resolver.resolveDynamicRolePermissions(catalog, role, subsystem, false);
    }

    @Override
    public AuthorizationDecision checkDynamic(DynamicRoleCode role, SubsystemCode subsystem, String permissionCode) {
        var catalog = catalogCache.currentSnapshot();
        return resolver.checkDynamic(catalog, role, subsystem, permissionCode);
    }

    @Override
    public boolean isPermissionActive(String permissionCode) {
        var catalog = catalogCache.currentSnapshot();
        return resolver.isPermissionActive(catalog, permissionCode);
    }

    @Override
    public boolean isRoleActive(DynamicRoleCode role) {
        var catalog = catalogCache.currentSnapshot();
        return resolver.isRoleActive(catalog, role);
    }

    /** Live check for CTSV platform permissions (e.g. ctsv.roles.manage, ctsv.sync.manage) on canonical admin_ctsv grant. */
    public AuthorizationDecision checkPlatformPermission(long userId, String permissionCode) {
        var catalog = catalogCache.currentSnapshot();
        var grants = grantReader.readDirectGrants(userId, GrantModuleCode.CTSV);
        return resolver.checkDirect(catalog, GrantModuleCode.CTSV, grants, permissionCode);
    }

    /** Bootstrap projection of platformPermissions + managementPermissions across all subsystems in 1 SQL seek. */
    public DirectBootstrapProjection resolveDirectBootstrap(long userId) {
        var catalog = catalogCache.currentSnapshot();
        var allActiveGrants = grantReader.readAllActiveDirectGrants(userId);
        var platform = resolver.resolvePlatformPermissions(catalog, allActiveGrants).permissions();
        var management = new EnumMap<SubsystemCode, Set<String>>(SubsystemCode.class);
        for (var subsystem : SubsystemCode.values()) {
            var moduleCode = GrantModuleCode.fromSubsystem(subsystem);
            var resolved = resolver.resolveDirectPermissions(catalog, moduleCode, allActiveGrants);
            if (!resolved.isEmpty()) {
                management.put(subsystem, resolved.permissions());
            }
        }
        return new DirectBootstrapProjection(catalog.catalogVersion(), platform, Map.copyOf(management));
    }

    /** Bootstrap projection of contextual areas from one subsystem contributor using the shared RAM catalog. */
    public Map<DynamicScope, AreaAccessView> resolveContextualAreas(
            SubsystemCode subsystem, List<DynamicRolePresence> presences) {
        var catalog = catalogCache.currentSnapshot();
        return resolver.resolveContextualAreas(catalog, subsystem, presences);
    }

    public record DirectBootstrapProjection(
            long catalogVersion,
            Set<String> platformPermissions,
            Map<SubsystemCode, Set<String>> managementPermissions) {}
}
