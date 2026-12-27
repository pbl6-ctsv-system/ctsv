package pbl6.ctsv.foundation.authz;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.server.PathContainer;
import org.springframework.http.server.RequestPath;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.cors.CorsUtils;
import org.springframework.web.filter.OncePerRequestFilter;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.auth.AuthFailure;
import pbl6.ctsv.auth.AuthIdentityReadPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzRequestContext;

/**
 * Scoped Entry Filter for new AUTHZ routes (Bootstrap, /nen-tang/quan-tri/**, and 4-area subsystem APIs).
 * Runs after CorsFilter; verifies L0 live state + ctsv.access + L1A dang_hoat_dong = 1 + RAM catalog readiness.
 * Never holds DB locks across controller execution and never writes X-Authz-Revision after doFilter.
 */
public final class AuthzEntryFilter extends OncePerRequestFilter {

    static final List<String> AREA_SLUGS = List.of("ca-nhan", "lop", "don-vi", "quan-ly");

    @FunctionalInterface
    public interface IdentityLoader {
        LoadedEntry load(AuthAccess.Principal principal);
    }

    public record LoadedEntry(
            AuthIdentityReadPort.AccountAuthState authState,
            AuthzGrantReader.L1IdentityRecord l1Identity) {}

    private enum TokenExtractionStatus {
        OK,
        MISSING,
        MALFORMED
    }

    private record TokenExtraction(TokenExtractionStatus status, String token) {}

    private final AuthAccess authAccess;
    private final IdentityLoader identityLoader;
    private final PermissionCatalogCache catalogCache;
    private final ObjectMapper objectMapper;

    public AuthzEntryFilter(
            AuthAccess authAccess,
            AuthIdentityReadPort authReadPort,
            AuthzGrantReader grantReader,
            PermissionCatalogCache catalogCache,
            PlatformTransactionManager transactionManager,
            ObjectMapper objectMapper) {
        this(authAccess, buildTransactionalLoader(authReadPort, grantReader, transactionManager), catalogCache, objectMapper);
    }

    public AuthzEntryFilter(
            AuthAccess authAccess,
            IdentityLoader identityLoader,
            PermissionCatalogCache catalogCache,
            ObjectMapper objectMapper) {
        this.authAccess = authAccess;
        this.identityLoader = identityLoader;
        this.catalogCache = catalogCache;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (CorsUtils.isPreFlightRequest(request)) {
            return true;
        }
        return !isProtectedAuthzPath(request.getRequestURI(), request.getContextPath());
    }

    /**
     * Parses path segments identically to Spring MVC 6.2 PathPatternParser (decoding percent-encoding and stripping
     * matrix/semicolon parameters per segment) so crafted paths like /drl/%71uan-ly or /quan-tri;x=1 cannot bypass.
     */
    static boolean isProtectedAuthzPath(String requestUri, String contextPath) {
        if (requestUri == null || requestUri.isEmpty()) {
            return false;
        }
        List<String> segments;
        try {
            var path = RequestPath.parse(requestUri, contextPath == null ? "" : contextPath).pathWithinApplication();
            segments = new ArrayList<>();
            for (var element : path.elements()) {
                if (element instanceof PathContainer.PathSegment segment) {
                    String value = segment.valueToMatch();
                    if (!value.isEmpty()) {
                        segments.add(value);
                    }
                }
            }
        } catch (IllegalArgumentException ex) {
            // Fail closed if malformed percent-encoding targets the /api/ctsv/ namespace.
            return requestUri.contains("/api/ctsv/");
        }

        if (segments.size() < 4 || !"api".equals(segments.get(0)) || !"ctsv".equals(segments.get(1))) {
            return false;
        }
        String moduleSlug = segments.get(2);
        String secondSegment = segments.get(3);
        if ("nen-tang".equals(moduleSlug)) {
            if ("quan-tri".equals(secondSegment)) {
                return true;
            }
            return segments.size() == 5 && "toi".equals(secondSegment) && "quyen-han".equals(segments.get(4));
        }
        if ("drl".equals(moduleSlug) && "van-ban".equals(secondSegment)) {
            return true;
        }
        return SubsystemCode.fromUrlSlug(moduleSlug) != null && AREA_SLUGS.contains(secondSegment);
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        response.setHeader(HttpHeaders.CACHE_CONTROL, AuthzWebAdvice.CACHE_CONTROL_PRIVATE_NO_STORE);
        AuthzWebAdvice.appendVaryAuthorization(response);

        var extracted = extractBearerToken(request);
        if (extracted.status() == TokenExtractionStatus.MISSING) {
            writeError(
                    request,
                    response,
                    new AuthzException(
                            401,
                            "TOKEN_MISSING",
                            "RELOGIN",
                            "Chưa đăng nhập",
                            "Thiếu thông tin xác thực Bearer token."));
            return;
        }
        if (extracted.status() == TokenExtractionStatus.MALFORMED) {
            writeError(
                    request,
                    response,
                    new AuthzException(
                            401,
                            "UNAUTHENTICATED",
                            "RELOGIN",
                            "Xác thực không hợp lệ",
                            "Header xác thực không đúng định dạng Bearer."));
            return;
        }

        AuthAccess.Principal principal;
        try {
            principal = authAccess.verifyAccessToken(extracted.token());
        } catch (AuthFailure ex) {
            if ("TOKEN_EXPIRED".equals(ex.code())) {
                writeError(
                        request,
                        response,
                        new AuthzException(
                                401,
                                "TOKEN_EXPIRED",
                                "RELOGIN",
                                "Phiên đăng nhập đã hết hạn",
                                "Token truy cập đã hết hạn. Vui lòng làm mới phiên hoặc đăng nhập lại."));
            } else {
                writeError(
                        request,
                        response,
                        new AuthzException(
                                401,
                                "UNAUTHENTICATED",
                                "RELOGIN",
                                "Xác thực không hợp lệ",
                                "Token truy cập không hợp lệ."));
            }
            return;
        }

        LoadedEntry loaded;
        long catalogVersion;
        try {
            loaded = identityLoader.load(principal);
            if (loaded == null || loaded.authState() == null
                    || !loaded.authState().active()
                    || loaded.authState().tokenVersion() != principal.tokenVersion()) {
                writeError(
                        request,
                        response,
                        new AuthzException(
                                401,
                                "TOKEN_REVOKED",
                                "RELOGIN",
                                "Phiên đăng nhập đã bị thu hồi",
                                "Phiên làm việc hiện tại không còn hiệu lực. Vui lòng đăng nhập lại."));
                return;
            }
            if (!loaded.authState().ctsvAccess()) {
                writeError(
                        request,
                        response,
                        new AuthzException(
                                403,
                                "CTSV_ACCESS_DENIED",
                                "NONE",
                                "Chưa có quyền truy cập CTSV",
                                "Tài khoản chưa được cấp quyền cổng truy cập hệ thống CTSV."));
                return;
            }
            var l1 = loaded.l1Identity();
            if (l1 == null || l1.deleted()) {
                writeError(
                        request,
                        response,
                        new AuthzException(
                                403,
                                "PERMISSION_DENIED",
                                "NONE",
                                "Không có quyền truy cập",
                                "Tài khoản chưa có hồ sơ định danh CTSV hợp lệ."));
                return;
            }
            if (!l1.active()) {
                writeError(
                        request,
                        response,
                        new AuthzException(
                                403,
                                "ACCOUNT_DISABLED",
                                "RELOGIN",
                                "Tài khoản đã bị khóa",
                                "Tài khoản CTSV của bạn hiện đang bị vô hiệu hóa."));
                return;
            }
            catalogVersion = catalogCache.currentSnapshot().catalogVersion();
        } catch (AuthzException ex) {
            writeError(request, response, ex);
            return;
        } catch (DataAccessException | TransactionException ex) {
            writeError(request, response, AuthzException.unavailable());
            return;
        }

        var context = new AuthzRequestContext(
                principal,
                loaded.l1Identity().toUserIdentity(),
                loaded.authState().functions(),
                catalogVersion,
                loaded.l1Identity().authzVersion(),
                loaded.l1Identity().fullName());
        AuthzRequestContext.bind(request, context);
        filterChain.doFilter(request, response);
    }

    private void writeError(HttpServletRequest request, HttpServletResponse response, AuthzException ex)
            throws IOException {
        var problem = AuthzWebAdvice.toProblemMap(ex, request.getRequestURI());
        response.setStatus(ex.status());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setHeader(HttpHeaders.CACHE_CONTROL, AuthzWebAdvice.CACHE_CONTROL_PRIVATE_NO_STORE);
        AuthzWebAdvice.appendVaryAuthorization(response);
        objectMapper.writeValue(response.getWriter(), problem);
    }

    private static TokenExtraction extractBearerToken(HttpServletRequest request) {
        var headers = Collections.list(request.getHeaders(HttpHeaders.AUTHORIZATION));
        if (headers.isEmpty()) {
            return new TokenExtraction(TokenExtractionStatus.MISSING, null);
        }
        if (headers.size() != 1) {
            return new TokenExtraction(TokenExtractionStatus.MALFORMED, null);
        }
        String raw = headers.getFirst();
        if (raw == null || raw.isBlank()) {
            return new TokenExtraction(TokenExtractionStatus.MISSING, null);
        }
        if (!raw.startsWith("Bearer ")) {
            return new TokenExtraction(TokenExtractionStatus.MALFORMED, null);
        }
        String token = raw.substring(7);
        if (token.isBlank()) {
            return new TokenExtraction(TokenExtractionStatus.MALFORMED, null);
        }
        return new TokenExtraction(TokenExtractionStatus.OK, token);
    }

    private static IdentityLoader buildTransactionalLoader(
            AuthIdentityReadPort authReadPort,
            AuthzGrantReader grantReader,
            PlatformTransactionManager transactionManager) {
        var readTx = new TransactionTemplate(transactionManager);
        readTx.setReadOnly(true);
        readTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        readTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        return principal -> readTx.execute(status -> {
            var authState = authReadPort.findAccountStateInCurrentTx(principal.accountId(), false).orElse(null);
            if (authState == null || !authState.active()
                    || authState.tokenVersion() != principal.tokenVersion()
                    || !authState.ctsvAccess()) {
                return new LoadedEntry(authState, null);
            }
            var l1 = grantReader.findVerifiedIdentity(principal.issuer(), principal.accountId()).orElse(null);
            return new LoadedEntry(authState, l1);
        });
    }
}
