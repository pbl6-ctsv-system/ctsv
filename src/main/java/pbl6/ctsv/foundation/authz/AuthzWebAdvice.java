package pbl6.ctsv.foundation.authz;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.MethodParameter;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;

/** Centralized RFC 7807 ProblemDetail errors and X-Authz-Revision header emission for AUTHZ routes. */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE + 100)
@ConditionalOnProperty(name = "ctsv.foundation.enabled", havingValue = "true")
public final class AuthzWebAdvice implements ResponseBodyAdvice<Object> {

    public static final String HEADER_REVISION = "X-Authz-Revision";
    public static final String CACHE_CONTROL_PRIVATE_NO_STORE = "no-store, private";
    private static final String ERROR_TYPE_PREFIX = "https://ctsv.dut.udn.vn/errors/";

    private final Supplier<PermissionCatalogCache> catalogCacheSupplier;

    @Autowired
    public AuthzWebAdvice(ObjectProvider<PermissionCatalogCache> catalogCacheProvider) {
        this.catalogCacheSupplier = catalogCacheProvider::getIfAvailable;
    }

    public AuthzWebAdvice(PermissionCatalogCache catalogCache) {
        this.catalogCacheSupplier = () -> catalogCache;
    }

    public record FieldError(String field, String message, String code) {}

    /** Unified runtime authorization exception carrying exact HTTP status, errorCode, and authzAction. */
    public static final class AuthzException extends RuntimeException {
        private final int status;
        private final String errorCode;
        private final String authzAction;
        private final String title;
        private final String detail;
        private final List<FieldError> errors;

        public AuthzException(int status, String errorCode, String authzAction, String title, String detail) {
            this(status, errorCode, authzAction, title, detail, List.of());
        }

        public AuthzException(
                int status,
                String errorCode,
                String authzAction,
                String title,
                String detail,
                List<FieldError> errors) {
            super(errorCode + ": " + detail);
            this.status = status;
            this.errorCode = errorCode;
            this.authzAction = authzAction == null ? "NONE" : authzAction;
            this.title = title;
            this.detail = detail;
            this.errors = errors == null ? List.of() : List.copyOf(errors);
        }

        public int status() {
            return status;
        }

        public String errorCode() {
            return errorCode;
        }

        public String authzAction() {
            return authzAction;
        }

        public String title() {
            return title;
        }

        public String detail() {
            return detail;
        }

        public List<FieldError> errors() {
            return errors;
        }

        public static AuthzException unavailable() {
            return new AuthzException(
                    503,
                    "DEPENDENCY_UNAVAILABLE",
                    "NONE",
                    "Dịch vụ tạm gián đoạn",
                    "Hệ thống phân quyền tạm thời không sẵn sàng. Vui lòng thử lại sau.");
        }

        public static AuthzException fromDecision(AuthorizationDecision decision) {
            if (decision == null || decision.allowed()) {
                throw new IllegalArgumentException("Expected a denied AuthorizationDecision");
            }
            return switch (decision.reason()) {
                case FEATURE_DISABLED_BY_KILLSWITCH -> new AuthzException(
                        403,
                        "FEATURE_DISABLED_BY_KILLSWITCH",
                        "RELOAD_CAPABILITIES",
                        "Chức năng tạm khóa",
                        "Chức năng hoặc vai trò này hiện đang tạm tắt.");
                case PERMISSION_REVOKED_OR_CHANGED -> new AuthzException(
                        403,
                        "PERMISSION_REVOKED_OR_CHANGED",
                        "RELOAD_CAPABILITIES",
                        "Quyền truy cập đã thay đổi",
                        "Quyền của bạn trên phân hệ này vừa được cập nhật hoặc thu hồi.");
                case PERMISSION_DENIED, NONE -> new AuthzException(
                        403,
                        "PERMISSION_DENIED",
                        "NONE",
                        "Không có quyền truy cập",
                        "Bạn không có quyền thực hiện thao tác này.");
            };
        }

        public static AuthzException selfLockout() {
            return new AuthzException(
                    409,
                    "SELF_LOCKOUT_FORBIDDEN",
                    "NONE",
                    "Không thể tự khóa quyền quản trị",
                    "Bạn không thể tự thu hồi hoặc tự khóa quyền quản trị của chính mình.");
        }

        public static AuthzException lastAdminProtected() {
            return new AuthzException(
                    409,
                    "LAST_ADMIN_PROTECTED",
                    "NONE",
                    "Cần giữ lại ít nhất một quản trị viên",
                    "Hệ thống phải còn ít nhất một quản trị viên hoạt động hợp lệ.");
        }

        public static AuthzException conflict(String errorCode, String title, String detail) {
            return new AuthzException(409, errorCode, "NONE", title, detail);
        }

        public static AuthzException unprocessable(String errorCode, String title, String detail, List<FieldError> errors) {
            return new AuthzException(422, errorCode, "NONE", title, detail, errors);
        }

        public static AuthzException validation(String detail, List<FieldError> errors) {
            return new AuthzException(400, "VALIDATION_ERROR", "NONE", "Dữ liệu không hợp lệ", detail, errors);
        }
    }

    /** Per-request authenticated context populated by AuthzEntryFilter and read with 0 extra SQL. */
    public static final class AuthzRequestContext {
        public static final String REQUEST_ATTRIBUTE = AuthzRequestContext.class.getName();

        private final AuthAccess.Principal principal;
        private final UserIdentity identity;
        private final String fullName;
        private final List<String> authFunctions;
        private final long initialCatalogVersion;
        private final AtomicLong userAuthzVersion;

        public AuthzRequestContext(
                AuthAccess.Principal principal,
                UserIdentity identity,
                List<String> authFunctions,
                long catalogVersion,
                long userAuthzVersion) {
            this(principal,identity,authFunctions,catalogVersion,userAuthzVersion,null);
        }

        public AuthzRequestContext(
                AuthAccess.Principal principal, UserIdentity identity, List<String> authFunctions,
                long catalogVersion, long userAuthzVersion, String fullName) {
            this.principal = principal;
            this.identity = identity;
            this.fullName = fullName;
            this.authFunctions = authFunctions == null ? List.of() : List.copyOf(authFunctions);
            this.initialCatalogVersion = catalogVersion;
            this.userAuthzVersion = new AtomicLong(userAuthzVersion);
        }

        public AuthAccess.Principal principal() {
            return principal;
        }

        public UserIdentity identity() {
            return identity;
        }

        public String fullName() { return fullName; }

        public List<String> authFunctions() {
            return authFunctions;
        }

        public long initialCatalogVersion() {
            return initialCatalogVersion;
        }

        public long userAuthzVersion() {
            return userAuthzVersion.get();
        }

        public void updateUserAuthzVersion(long newVersion) {
            userAuthzVersion.accumulateAndGet(newVersion, Math::max);
        }

        public static void bind(HttpServletRequest request, AuthzRequestContext context) {
            Objects.requireNonNull(request, "request is required");
            Objects.requireNonNull(context, "context is required");
            request.setAttribute(REQUEST_ATTRIBUTE, context);
            if (context.identity() != null) {
                FoundationAuthzRequestContext.bindIdentity(request, context.identity(), context.principal().accountId());
            }
        }

        public static AuthzRequestContext from(HttpServletRequest request) {
            if (request == null) {
                return null;
            }
            Object attr = request.getAttribute(REQUEST_ATTRIBUTE);
            return attr instanceof AuthzRequestContext ctx ? ctx : null;
        }
    }

    @ExceptionHandler(AuthzException.class)
    public ResponseEntity<ProblemDetail> handleAuthzException(
            AuthzException ex, HttpServletRequest request, HttpServletResponse response) {
        return buildProblemResponse(ex, request, response, catalogCacheSupplier);
    }

    static ResponseEntity<ProblemDetail> buildProblemResponse(
            AuthzException ex,
            HttpServletRequest request,
            HttpServletResponse response,
            Supplier<PermissionCatalogCache> catalogCacheSupplier) {
        var problem = toProblemDetail(ex, request.getRequestURI());
        var headers = new HttpHeaders();
        headers.set(HttpHeaders.CACHE_CONTROL, CACHE_CONTROL_PRIVATE_NO_STORE);
        appendVaryAuthorization(response);
        var ctx = AuthzRequestContext.from(request);
        if (ctx != null) {
            headers.set(HEADER_REVISION, formatRevision(ctx, catalogCacheSupplier));
        }
        return ResponseEntity.status(ex.status())
                .headers(headers)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(
            Object body,
            MethodParameter returnType,
            MediaType selectedContentType,
            Class<? extends HttpMessageConverter<?>> selectedConverterType,
            ServerHttpRequest request,
            ServerHttpResponse response) {
        if (request instanceof ServletServerHttpRequest servletRequest) {
            var ctx = AuthzRequestContext.from(servletRequest.getServletRequest());
            if (ctx != null) {
                var headers = response.getHeaders();
                headers.set(HttpHeaders.CACHE_CONTROL, CACHE_CONTROL_PRIVATE_NO_STORE);
                appendVaryAuthorization(headers);
                headers.set(HEADER_REVISION, formatRevision(ctx));
            }
        }
        return body;
    }

    static void appendVaryAuthorization(HttpServletResponse response) {
        var existing = new ArrayList<String>();
        boolean hasAuth = false;
        for (String header : response.getHeaders(HttpHeaders.VARY)) {
            for (String token : header.split(",")) {
                String trimmed = token.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                if (HttpHeaders.AUTHORIZATION.equalsIgnoreCase(trimmed)) {
                    hasAuth = true;
                }
                existing.add(trimmed);
            }
        }
        if (!hasAuth) {
            existing.add(HttpHeaders.AUTHORIZATION);
        }
        response.setHeader(HttpHeaders.VARY, String.join(", ", existing));
    }

    static void appendVaryAuthorization(HttpHeaders headers) {
        var vary = new ArrayList<>(headers.getVary());
        boolean hasAuth = vary.stream().anyMatch(HttpHeaders.AUTHORIZATION::equalsIgnoreCase);
        if (!hasAuth) {
            vary.add(HttpHeaders.AUTHORIZATION);
            headers.setVary(vary);
        }
    }

    public static Map<String, Object> toProblemMap(AuthzException ex, String requestUri) {
        var problem = toProblemDetail(ex, requestUri);
        var body = new LinkedHashMap<String, Object>();
        body.put("type", problem.getType().toString());
        body.put("title", problem.getTitle());
        body.put("status", problem.getStatus());
        body.put("detail", problem.getDetail());
        body.put("instance", problem.getInstance().toString());
        if (problem.getProperties() != null) {
            body.putAll(problem.getProperties());
        }
        return body;
    }

    public static ProblemDetail toProblemDetail(AuthzException ex, String requestUri) {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.valueOf(ex.status()), ex.detail());
        problem.setType(URI.create(ERROR_TYPE_PREFIX + toKebab(ex.errorCode())));
        problem.setTitle(ex.title());
        problem.setInstance(safeInstanceUri(requestUri));
        problem.setProperty("errorCode", ex.errorCode());
        problem.setProperty("authzAction", ex.authzAction());
        problem.setProperty("traceId", "tr-" + UUID.randomUUID().toString().substring(0, 8));
        problem.setProperty("timestamp", Instant.now().truncatedTo(ChronoUnit.SECONDS).toString());
        if (!ex.errors().isEmpty() && (ex.status() == 400 || ex.status() == 422)) {
            problem.setProperty("errors", ex.errors());
        }
        return problem;
    }

    private String formatRevision(AuthzRequestContext ctx) {
        return formatRevision(ctx, catalogCacheSupplier);
    }

    private static String formatRevision(
            AuthzRequestContext ctx, Supplier<PermissionCatalogCache> catalogCacheSupplier) {
        var catalogCache = catalogCacheSupplier == null ? null : catalogCacheSupplier.get();
        long catalogVersion = catalogCache != null
                ? catalogCache.cachedVersionOr(ctx.initialCatalogVersion())
                : ctx.initialCatalogVersion();
        return "c" + catalogVersion + "-u" + ctx.userAuthzVersion();
    }

    private static String toKebab(String errorCode) {
        if (errorCode == null || errorCode.isBlank()) {
            return "internal-error";
        }
        return errorCode.toLowerCase(Locale.ROOT).replace('_', '-');
    }

    private static URI safeInstanceUri(String uri) {
        if (uri == null || uri.isBlank()) {
            return URI.create("/");
        }
        int queryIdx = uri.indexOf('?');
        String path = queryIdx >= 0 ? uri.substring(0, queryIdx) : uri;
        try {
            return URI.create(path);
        } catch (IllegalArgumentException ex) {
            return URI.create("/");
        }
    }
}
