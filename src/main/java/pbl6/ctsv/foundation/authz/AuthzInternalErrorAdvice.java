package pbl6.ctsv.foundation.authz;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;

/**
 * Scoped fallback error advice for {@code pbl6.ctsv.foundation.authz} controllers only.
 * Preserves Spring MVC 4xx/disconnect semantics while ensuring unexpected server failures
 * return RFC 7807 ProblemDetail 500 INTERNAL_ERROR with X-Authz-Revision/no-store headers
 * and traceId-correlated server logs without leaking stack traces, SQL, or secrets.
 */
@RestControllerAdvice(basePackages = "pbl6.ctsv.foundation.authz")
@Order(Ordered.HIGHEST_PRECEDENCE + 200)
@ConditionalOnProperty(name = "ctsv.foundation.enabled", havingValue = "true")
public final class AuthzInternalErrorAdvice {

    private static final Logger LOG = LoggerFactory.getLogger(AuthzInternalErrorAdvice.class);

    private final Supplier<PermissionCatalogCache> catalogCacheSupplier;

    @Autowired
    public AuthzInternalErrorAdvice(ObjectProvider<PermissionCatalogCache> catalogCacheProvider) {
        this.catalogCacheSupplier = catalogCacheProvider::getIfAvailable;
    }

    public AuthzInternalErrorAdvice(PermissionCatalogCache catalogCache) {
        this.catalogCacheSupplier = () -> catalogCache;
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpectedException(
            Exception ex, HttpServletRequest request, HttpServletResponse response) throws Exception {
        if (ex instanceof AuthzException authzEx) {
            return AuthzWebAdvice.buildProblemResponse(authzEx, request, response, catalogCacheSupplier);
        }
        if (ex instanceof AsyncRequestNotUsableException || ex instanceof HttpMediaTypeNotAcceptableException) {
            throw ex;
        }
        if (ex instanceof HttpMediaTypeNotSupportedException) {
            var unsupported = new AuthzException(
                    415,
                    "UNSUPPORTED_MEDIA_TYPE",
                    "NONE",
                    "Định dạng nội dung không hỗ trợ",
                    "Yêu cầu sử dụng Content-Type không được hỗ trợ.");
            return AuthzWebAdvice.buildProblemResponse(unsupported, request, response, catalogCacheSupplier);
        }
        if (ex instanceof HttpMessageNotReadableException
                || ex instanceof TypeMismatchException
                || ex instanceof ServletRequestBindingException) {
            var badRequest = new AuthzException(
                    400,
                    "VALIDATION_ERROR",
                    "NONE",
                    "Dữ liệu không hợp lệ",
                    "Nội dung hoặc tham số yêu cầu không hợp lệ.");
            return AuthzWebAdvice.buildProblemResponse(badRequest, request, response, catalogCacheSupplier);
        }
        if (ex instanceof ErrorResponse) {
            throw ex;
        }

        var internalError = new AuthzException(
                500,
                "INTERNAL_ERROR",
                "NONE",
                "Lỗi hệ thống",
                "Đã xảy ra lỗi khi xử lý yêu cầu.");
        var entity = AuthzWebAdvice.buildProblemResponse(internalError, request, response, catalogCacheSupplier);
        Object traceId = entity.getBody() != null && entity.getBody().getProperties() != null
                ? entity.getBody().getProperties().get("traceId")
                : "unknown";
        LOG.error(
                "AUTHZ unexpected error traceId={} method={} path={} cause={}",
                traceId,
                sanitizeLogToken(request == null ? null : request.getMethod()),
                sanitizePath(request == null ? null : request.getRequestURI()),
                ex.getClass().getSimpleName());
        return entity;
    }

    private static String sanitizePath(String uri) {
        if (uri == null || uri.isBlank()) {
            return "/";
        }
        int queryIdx = uri.indexOf('?');
        String raw = queryIdx >= 0 ? uri.substring(0, queryIdx) : uri;
        return sanitizeLogToken(raw);
    }

    private static String sanitizeLogToken(String value) {
        if (value == null || value.isBlank()) {
            return "-";
        }
        return value.replace('\r', '_').replace('\n', '_').replace('\t', '_');
    }
}
