package pbl6.ctsv.mghp.controller.authz;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.mghp.dto.authz.OwnershipRequest;
import pbl6.ctsv.mghp.dto.authz.ResourceAccess;
import pbl6.ctsv.mghp.service.authz.MghpPersonalResourceChecks;

@Component
@ConditionalOnProperty(name = "ctsv.foundation.enabled", havingValue = "true")
public class MghpPersonalResourceHttp implements MghpPersonalResources {

    private final MghpPersonalResourceChecks checks;

    public MghpPersonalResourceHttp(MghpPersonalResourceChecks checks) {
        this.checks = checks;
    }

    public ResourceAccess requireOwnership(HttpServletRequest request, UserIdentity actor, HandlerMethod handler) {
        Object variables = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        String key = ClassUtils.getUserClass(handler.getBeanType()).getSimpleName() + "."
                + handler.getMethod().getName();
        // Servlet parameter lookup can consume multipart bodies before the streaming PDF parser.
        String round = "ApplicationController.form".equals(key) ? request.getParameter("dot_xet_id") : null;
        return checks.requireOwnership(new OwnershipRequest(key, variables instanceof Map<?, ?> map ? map : null,
                round), actor);
    }

}
