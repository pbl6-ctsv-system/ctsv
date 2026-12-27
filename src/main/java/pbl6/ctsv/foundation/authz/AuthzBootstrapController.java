package pbl6.ctsv.foundation.authz;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.AccessMode;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicScope;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzRequestContext;
import pbl6.ctsv.foundation.authz.PermissionResolver.AreaAccessView;

/**
 * Single generic CTSV authorization bootstrap endpoint ({@code GET /api/ctsv/nen-tang/toi/quyen-han}).
 * Calls subsystem SPI contributors sequentially outside any transaction and isolates errors/timeouts
 * into {@code degradedModules[]} without hardcoding any subsystem.
 */
@RestController
@ConditionalOnProperty(name = "ctsv.foundation.enabled", havingValue = "true")
public final class AuthzBootstrapController {

    public static final String BOOTSTRAP_PATH = "/api/ctsv/nen-tang/toi/quyen-han";
    private static final Logger LOG = LoggerFactory.getLogger(AuthzBootstrapController.class);

    private final FoundationAuthzService authzService;
    private final List<SubsystemContextualRoleContributor> contributors;

    public AuthzBootstrapController(
            FoundationAuthzService authzService,
            List<SubsystemContextualRoleContributor> contributors) {
        this.authzService = Objects.requireNonNull(authzService, "authzService is required");
        this.contributors = indexContributors(contributors);
    }

    public record IdentityResponse(String userId, String studentId, String staffId, String fullName) {}

    public record RoleAccessResponse(String roleCode, AccessMode mode) {}

    public record AreaAccessResponse(
            AccessMode mode,
            List<RoleAccessResponse> roleAccess,
            Set<String> navPermissions) {}

    public record BootstrapResponse(
            String authzRevision,
            IdentityResponse identity,
            List<String> authFunctions,
            Set<String> platformPermissions,
            Map<SubsystemCode, Set<String>> managementPermissions,
            Map<SubsystemCode, Map<DynamicScope, AreaAccessResponse>> contextualAreas,
            @JsonInclude(JsonInclude.Include.NON_EMPTY) List<SubsystemCode> degradedModules) {}

    @GetMapping(BOOTSTRAP_PATH)
    public BootstrapResponse bootstrap(HttpServletRequest request) {
        var ctx = AuthzRequestContext.from(request);
        if (ctx == null) {
            throw new AuthzException(
                    401,
                    "UNAUTHENTICATED",
                    "RELOGIN",
                    "Xác thực không hợp lệ",
                    "Thiếu ngữ cảnh xác thực hợp lệ.");
        }

        var identity = ctx.identity();
        FoundationAuthzService.DirectBootstrapResult direct;
        try {
            direct = authzService.resolveDirectBootstrapWithCatalog(identity.userId());
        } catch (DataAccessException | TransactionException ex) {
            LOG.warn(
                    "AUTHZ bootstrap direct-grant lookup failed userId={} cause={}",
                    identity.userId(),
                    ex.getClass().getSimpleName());
            throw AuthzException.unavailable();
        }
        var catalog = direct.catalog();

        var contextualAreas = new LinkedHashMap<SubsystemCode, Map<DynamicScope, AreaAccessResponse>>();
        var degradedModules = new ArrayList<SubsystemCode>();

        for (var contributor : contributors) {
            var subsystem = contributor.subsystem();
            try {
                var presences = contributor.findDynamicRoles(identity);
                if (presences == null) {
                    throw new IllegalStateException("Contributor returned null dynamic role list");
                }
                var resolvedAreas = authzService.resolveContextualAreas(catalog, subsystem, presences);
                if (!resolvedAreas.isEmpty()) {
                    contextualAreas.put(subsystem, toAreaResponseMap(resolvedAreas));
                }
            } catch (RuntimeException ex) {
                String correlationId = UUID.randomUUID().toString();
                LOG.warn(
                        "AUTHZ bootstrap SPI degraded subsystem={} userId={} correlationId={} cause={}",
                        subsystem,
                        identity.userId(),
                        correlationId,
                        ex.getClass().getSimpleName());
                degradedModules.add(subsystem);
            }
        }

        var authFunctions = ctx.authFunctions().stream()
                .filter(Objects::nonNull)
                .filter(f -> "ctsv.access".equals(f) || f.startsWith("auth."))
                .distinct()
                .sorted()
                .toList();

        return new BootstrapResponse(
                "c" + catalog.catalogVersion() + "-u" + ctx.userAuthzVersion(),
                new IdentityResponse(
                        Long.toString(identity.userId()),
                        stringifyId(identity.studentId()),
                        stringifyId(identity.staffId()),
                        ctx.fullName()),
                authFunctions,
                direct.platformPermissions(),
                direct.managementPermissions(),
                Collections.unmodifiableMap(contextualAreas),
                List.copyOf(degradedModules));
    }

    private static List<SubsystemContextualRoleContributor> indexContributors(
            List<SubsystemContextualRoleContributor> contributors) {
        if (contributors == null || contributors.isEmpty()) {
            return List.of();
        }
        var ordered = new EnumMap<SubsystemCode, SubsystemContextualRoleContributor>(SubsystemCode.class);
        for (var contributor : contributors) {
            if (contributor == null || contributor.subsystem() == null) {
                throw new IllegalStateException("SubsystemContextualRoleContributor and its subsystem must not be null");
            }
            var previous = ordered.putIfAbsent(contributor.subsystem(), contributor);
            if (previous != null) {
                throw new IllegalStateException(
                        "Duplicate SubsystemContextualRoleContributor registered for " + contributor.subsystem());
            }
        }
        return List.copyOf(ordered.values());
    }

    private static Map<DynamicScope, AreaAccessResponse> toAreaResponseMap(
            Map<DynamicScope, AreaAccessView> resolvedAreas) {
        var result = new LinkedHashMap<DynamicScope, AreaAccessResponse>();
        for (var scope : DynamicScope.values()) {
            var area = resolvedAreas.get(scope);
            if (area == null) {
                continue;
            }
            var roles = area.roleAccess().stream()
                    .map(r -> new RoleAccessResponse(r.roleCode(), r.mode()))
                    .toList();
            result.put(scope, new AreaAccessResponse(area.mode(), roles, area.navPermissions()));
        }
        return Collections.unmodifiableMap(result);
    }

    private static String stringifyId(Long id) {
        return id == null ? null : Long.toString(id);
    }
}
