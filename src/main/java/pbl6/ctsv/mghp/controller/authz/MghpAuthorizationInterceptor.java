package pbl6.ctsv.mghp.controller.authz;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.http.server.PathContainer;
import org.springframework.http.server.RequestPath;
import org.springframework.util.ClassUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;
import pbl6.ctsv.mghp.HandlerException.AuthorizationFailure;
import pbl6.ctsv.mghp.service.authz.MghpAuthorization;
import pbl6.ctsv.mghp.validator.authz.MghpEndpointPolicy;

public final class MghpAuthorizationInterceptor implements HandlerInterceptor {

    public static final String AUTHORIZED_AREA = MghpAuthorizationInterceptor.class.getName() + ".AREA";

    private final MghpAuthorization authorization;

    private final MghpPersonalResources personalResources;

    public MghpAuthorizationInterceptor(MghpAuthorization authorization, MghpPersonalResources personalResources) {
        this.authorization = authorization;
        this.personalResources = personalResources;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod method))
            return true;
        var identity = FoundationAuthzRequestContext.currentIdentity(request)
            .orElseThrow(() -> new AuthorizationFailure(401, "UNAUTHENTICATED", "RELOGIN"));
        if (request.getHeader("X-Active-Role") != null)
            throw new AuthorizationFailure(400, "VALIDATION_ERROR", "NONE");
        var type = ClassUtils.getUserClass(method.getBeanType());
        var rule = MghpEndpointPolicy.find(type.getSimpleName(), method.getMethod().getName())
            .orElseThrow(MghpAuthorizationInterceptor::forbidden);
        var area = area(request);
        if (rule.platformPermission() != null) {
            if (area != Area.PLATFORM)
                throw forbidden();
            authorization.requirePlatform(identity.userId(), rule.platformPermission());
        }
        else if (area == Area.MANAGEMENT) {
            requireAnyManagement(identity.userId(), rule.managementPermissions());
        }
        else if (area == Area.PERSONAL && rule.personalPermission() != null) {
            authorization.requirePersonalIdentity(identity, rule.personalPermission());
            var target = personalResources.requireOwnership(request, identity, method);
            if (target == null)
                throw new AuthorizationFailure(503, "DEPENDENCY_UNAVAILABLE", "NONE");
            authorization.requirePersonalPermission(identity, rule.personalPermission());
            if (target.readOnly() && !Set.of("GET", "HEAD", "OPTIONS").contains(request.getMethod()))
                throw new AuthorizationFailure(403, "ROUND_READ_ONLY", "NONE");
        }
        else {
            throw forbidden();
        }
        request.setAttribute(AUTHORIZED_AREA, area.name());
        return true;
    }

    private void requireAnyManagement(long user, Set<String> permissions) {
        if (permissions.isEmpty())
            throw forbidden();
        AuthorizationFailure denied = null;
        for (var permission : permissions.stream().sorted().toList()) {
            try {
                authorization.requireManagement(user, permission);
                return;
            }
            catch (AuthorizationFailure failure) {
                if (failure.status() != 403)
                    throw failure;
                if (denied == null || "RELOAD_CAPABILITIES".equals(failure.authzAction()))
                    denied = failure;
            }
        }
        throw denied == null ? forbidden() : denied;
    }

    private enum Area {

        MANAGEMENT, PERSONAL, PLATFORM, NONE

    }

    /**
     * Same segment parser as the team entry filter: decode once and strip matrix
     * parameters.
     */
    private static Area area(HttpServletRequest request) {
        var segments = new ArrayList<String>();
        try {
            for (var element : RequestPath.parse(request.getRequestURI(), request.getContextPath())
                .pathWithinApplication()
                .elements())
                if (element instanceof PathContainer.PathSegment segment && !segment.valueToMatch().isEmpty())
                    segments.add(segment.valueToMatch());
        }
        catch (IllegalArgumentException invalid) {
            throw new AuthorizationFailure(400, "VALIDATION_ERROR", "NONE");
        }
        if (segments.size() >= 4 && segments.subList(0, 3).equals(List.of("api", "ctsv", "mghp"))) {
            if ("quan-ly".equals(segments.get(3)))
                return Area.MANAGEMENT;
            if ("ca-nhan".equals(segments.get(3)))
                return Area.PERSONAL;
        }
        if (segments.size() >= 6
                && segments.subList(0, 6).equals(List.of("api", "ctsv", "nen-tang", "quan-tri", "ky-so", "mghp")))
            return Area.PLATFORM;
        return Area.NONE;
    }

    private static AuthorizationFailure forbidden() {
        return new AuthorizationFailure(403, "PERMISSION_DENIED", "NONE");
    }

}
