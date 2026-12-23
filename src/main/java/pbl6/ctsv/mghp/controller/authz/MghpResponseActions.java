package pbl6.ctsv.mghp.controller.authz;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;
import pbl6.ctsv.mghp.service.authz.MghpAuthorization;

@ControllerAdvice(basePackages = "pbl6.ctsv.mghp")
@ConditionalOnProperty(name = "ctsv.foundation.enabled", havingValue = "true")
public final class MghpResponseActions implements ResponseBodyAdvice<Object> {

    private final MghpAuthorization authorization;

    public MghpResponseActions(MghpAuthorization authorization) {
        this.authorization = authorization;
    }

    private static final Map<String, String> FLAGS = Map.of("canPublish", "mghp.decision.publish", "canPrepare",
            "mghp.signing.prepare", "evaluationAllowed", "mghp.record.review", "onlineReviewAllowed",
            "mghp.record.review", "withdrawAllowed", "mghp.self.interact");

    private static final Map<String, String> FLAG_ACTIONS = Map.of("canPublish", "publish", "canPrepare", "prepare",
            "evaluationAllowed", "evaluate", "onlineReviewAllowed", "review_online", "withdrawAllowed", "withdraw");

    private static final Map<String, String> ACTIONS = Map.ofEntries(Map.entry("sign", "mghp.signing.sign"),
            Map.entry("prepare", "mghp.signing.prepare"), Map.entry("publish", "mghp.decision.publish"),
            Map.entry("evaluate", "mghp.record.review"), Map.entry("review_online", "mghp.record.review"),
            Map.entry("request_supplement", "mghp.record.review"), Map.entry("withdraw", "mghp.self.interact"),
            Map.entry("start", "ctsv.signing.support"), Map.entry("finish", "ctsv.signing.support"),
            Map.entry("add_note", "ctsv.signing.support"), Map.entry("copy", "ctsv.signing.support"),
            Map.entry("check", "ctsv.signing.support"), Map.entry("renew", "ctsv.signing.support"),
            Map.entry("check_renewal", "ctsv.signing.support"));

    public static Map<String, Object> project(Map<String, Object> body, Set<String> permissions) {
        var out = new LinkedHashMap<>(body);
        var actions = new TreeSet<String>();
        boolean hasActions = body.containsKey("allowedActions");
        if (body.get("allowedActions") instanceof Collection<?> existing)
            for (var action : existing)
                if (action instanceof String name && ACTIONS.containsKey(name)
                        && permissions.contains(ACTIONS.get(name)))
                    actions.add(name);
        for (var flag : FLAGS.entrySet())
            if (body.containsKey(flag.getKey())) {
                hasActions = true;
                boolean allowed = Boolean.TRUE.equals(body.get(flag.getKey())) && permissions.contains(flag.getValue());
                out.put(flag.getKey(), allowed);
                if (allowed) {
                    actions.add(FLAG_ACTIONS.get(flag.getKey()));
                    if ("onlineReviewAllowed".equals(flag.getKey()))
                        actions.add("request_supplement");
                }
            }
        if (hasActions)
            out.put("allowedActions", List.copyOf(actions));
        return out;
    }

    @Override
    public boolean supports(MethodParameter type, Class<? extends HttpMessageConverter<?>> converter) {
        return !type.getContainingClass().getSimpleName().equals("RoundArchiveController");
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter type, MediaType media,
            Class<? extends HttpMessageConverter<?>> converter, ServerHttpRequest request,
            ServerHttpResponse response) {
        if (!(body instanceof Map<?, ?>) && !(body instanceof List<?>))
            return body;
        if (!(request instanceof ServletServerHttpRequest servlet))
            return body;
        var identity = FoundationAuthzRequestContext.currentIdentity(servlet.getServletRequest());
        var area = servlet.getServletRequest().getAttribute(MghpAuthorizationInterceptor.AUTHORIZED_AREA);
        if (identity.isEmpty() || !(area instanceof String scope))
            return body;
        return current(body, authorization.responsePermissions(identity.get(), scope));
    }

    @SuppressWarnings("unchecked")
    private Object current(Object value, Set<String> permissions) {
        if (value instanceof List<?> rows)
            return rows.stream().map(row -> current(row, permissions)).toList();
        if (!(value instanceof Map<?, ?> map))
            return value;
        var out = project((Map<String, Object>) map, permissions);
        // Only live rows/document views. Historical snapshots and previous submissions
        // are left untouched.
        for (var key : List.of("items", "document"))
            if (out.containsKey(key))
                out.put(key, current(out.get(key), permissions));
        return out;
    }

}
