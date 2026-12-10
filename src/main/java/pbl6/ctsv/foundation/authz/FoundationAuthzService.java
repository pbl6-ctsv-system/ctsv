package pbl6.ctsv.foundation.authz;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRolePresence;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicScope;
import pbl6.ctsv.foundation.authz.PermissionResolver.AreaAccessView;
import pbl6.ctsv.foundation.authz.PermissionResolver.DirectGrant;
import pbl6.ctsv.foundation.authz.PermissionResolver.DirectGrantSnapshot;
import pbl6.ctsv.foundation.authz.PermissionResolver.GrantModuleCode;
import pbl6.ctsv.foundation.authz.PermissionResolver.PermissionCatalog;

/** Runtime implementation of FoundationAuthzPort backed by RAM catalog + canonical grant reader. */
public final class FoundationAuthzService implements FoundationAuthzPort {

    interface DirectGrantSource {
        DirectGrantSnapshot readDirectGrants(long userId, GrantModuleCode moduleCode);

        List<DirectGrant> readAllActiveDirectGrants(long userId);
    }

    private final PermissionCatalogCache catalogCache;
    private final DirectGrantSource grantSource;
    private final PermissionResolver resolver;

    public FoundationAuthzService(
            PermissionCatalogCache catalogCache,
            AuthzGrantReader grantReader,
            PermissionResolver resolver) {
        this(
                catalogCache,
                adaptGrantReader(Objects.requireNonNull(grantReader, "grantReader is required")),
                resolver);
    }

    FoundationAuthzService(
            PermissionCatalogCache catalogCache,
            DirectGrantSource grantSource,
            PermissionResolver resolver) {
        this.catalogCache = Objects.requireNonNull(catalogCache, "catalogCache is required");
        this.grantSource = Objects.requireNonNull(grantSource, "grantSource is required");
        this.resolver = Objects.requireNonNull(resolver, "resolver is required");
    }

    private static DirectGrantSource adaptGrantReader(AuthzGrantReader grantReader) {
        return new DirectGrantSource() {
            @Override
            public DirectGrantSnapshot readDirectGrants(long userId, GrantModuleCode moduleCode) {
                return grantReader.readDirectGrants(userId, moduleCode);
            }

            @Override
            public List<DirectGrant> readAllActiveDirectGrants(long userId) {
                return grantReader.readAllActiveDirectGrants(userId);
            }
        };
    }

    @Override
    public EffectivePermissionView resolveManagementPermissions(long userId, SubsystemCode subsystem) {
        var catalog = catalogCache.currentSnapshot();
        var moduleCode = GrantModuleCode.fromSubsystem(subsystem);
        var grants = grantSource.readDirectGrants(userId, moduleCode);
        return resolver.resolveDirectPermissions(catalog, moduleCode, grants.activeGrants());
    }

    @Override
    public AuthorizationDecision checkManagement(long userId, SubsystemCode subsystem, String permissionCode) {
        var catalog = catalogCache.currentSnapshot();
        var moduleCode = GrantModuleCode.fromSubsystem(subsystem);
        var grants = grantSource.readDirectGrants(userId, moduleCode);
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
    @Override
    public AuthorizationDecision checkPlatformPermission(long userId, String permissionCode) {
        var catalog = catalogCache.currentSnapshot();
        var grants = grantSource.readDirectGrants(userId, GrantModuleCode.CTSV);
        return resolver.checkDirect(catalog, GrantModuleCode.CTSV, grants, permissionCode);
    }

    /** Bootstrap projection of platformPermissions + managementPermissions across all subsystems in 1 SQL seek. */
    public DirectBootstrapProjection resolveDirectBootstrap(long userId) {
        var resolved = resolveDirectBootstrapWithCatalog(userId);
        return new DirectBootstrapProjection(
                resolved.catalog().catalogVersion(),
                resolved.platformPermissions(),
                resolved.managementPermissions());
    }

    /** Single-snapshot bootstrap projection shared across direct permissions and all SPI contextual areas. */
    DirectBootstrapResult resolveDirectBootstrapWithCatalog(long userId) {
        var catalog = catalogCache.currentSnapshot();
        var allActiveGrants = grantSource.readAllActiveDirectGrants(userId);
        var platform = resolver.resolvePlatformPermissions(catalog, allActiveGrants).permissions();
        var management = new EnumMap<SubsystemCode, Set<String>>(SubsystemCode.class);
        for (var subsystem : SubsystemCode.values()) {
            var moduleCode = GrantModuleCode.fromSubsystem(subsystem);
            var resolved = resolver.resolveDirectPermissions(catalog, moduleCode, allActiveGrants);
            if (!resolved.isEmpty()) {
                management.put(subsystem, resolved.permissions());
            }
        }
        return new DirectBootstrapResult(catalog, platform, Collections.unmodifiableMap(management));
    }

    /** Bootstrap projection of contextual areas from one subsystem contributor using the shared RAM catalog. */
    public Map<DynamicScope, AreaAccessView> resolveContextualAreas(
            SubsystemCode subsystem, List<DynamicRolePresence> presences) {
        return resolveContextualAreas(catalogCache.currentSnapshot(), subsystem, presences);
    }

    Map<DynamicScope, AreaAccessView> resolveContextualAreas(
            PermissionCatalog catalog, SubsystemCode subsystem, List<DynamicRolePresence> presences) {
        return resolver.resolveContextualAreas(catalog, subsystem, presences);
    }

    public record DirectBootstrapProjection(
            long catalogVersion,
            Set<String> platformPermissions,
            Map<SubsystemCode, Set<String>> managementPermissions) {}

    record DirectBootstrapResult(
            PermissionCatalog catalog,
            Set<String> platformPermissions,
            Map<SubsystemCode, Set<String>> managementPermissions) {}
}
