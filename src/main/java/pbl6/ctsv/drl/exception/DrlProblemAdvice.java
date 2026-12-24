package pbl6.ctsv.drl.exception;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.ReadUnavailable;

/**
 * Scoped RFC 7807 error advice for {@code pbl6.ctsv.drl} controllers only.
 * Ordered after Foundation's {@code AuthzWebAdvice} ({@code HIGHEST_PRECEDENCE + 100}) so
 * Foundation {@code AuthzException} responses keep their exact status and {@code errorCode}.
 */
@RestControllerAdvice(basePackages = "pbl6.ctsv.drl")
@Order(Ordered.HIGHEST_PRECEDENCE + 200)
public final class DrlProblemAdvice {

    private static final Logger LOG = LoggerFactory.getLogger(DrlProblemAdvice.class);
    private static final String TYPE_PREFIX = "https://ctsv.dut.udn.vn/errors/";

    @ExceptionHandler(DrlProblem.class)
    ResponseEntity<ProblemDetail> handle(DrlProblem failure, HttpServletRequest request,
                                         HttpServletResponse response) {
        return respond(failure, request, response);
    }

    @ExceptionHandler(ReadUnavailable.class)
    ResponseEntity<ProblemDetail> syncUnavailable(ReadUnavailable failure, HttpServletRequest request,
                                                  HttpServletResponse response) {
        return respond(DrlProblem.syncUnavailable(failure), request, response);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ProblemDetail> payloadTooLarge(MaxUploadSizeExceededException failure, HttpServletRequest request,
                                                  HttpServletResponse response) {
        return respond(DrlProblem.payloadTooLarge("Tờ trình vượt quá 10 MB."), request, response);
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    ResponseEntity<ProblemDetail> databaseFailure(RuntimeException failure, HttpServletRequest request,
                                                  HttpServletResponse response) {
        return respond(DrlProblem.internalError(failure), request, response);
    }

    @ExceptionHandler({IOException.class, RuntimeException.class})
    ResponseEntity<ProblemDetail> unexpectedFailure(Exception failure, HttpServletRequest request,
                                                    HttpServletResponse response) throws Exception {
        if (failure instanceof AsyncRequestNotUsableException) {
            throw failure;
        }
        return respond(DrlProblem.internalError(failure), request, response);
    }

    private static ResponseEntity<ProblemDetail> respond(DrlProblem failure, HttpServletRequest request,
                                                         HttpServletResponse response) {
        var fields = buildFields(failure, request);
        var body = ProblemDetail.forStatusAndDetail(failure.status(), failure.getMessage());
        body.setType(URI.create((String) fields.get("type")));
        body.setTitle((String) fields.get("title"));
        body.setInstance(URI.create((String) fields.get("instance")));
        body.setProperty("errorCode", fields.get("errorCode"));
        body.setProperty("authzAction", fields.get("authzAction"));
        body.setProperty("traceId", fields.get("traceId"));
        body.setProperty("timestamp", fields.get("timestamp"));
        body.setProperty("errors", fields.get("errors"));

        ensureVaryAuthorization(response);
        return ResponseEntity.status(failure.status())
                .header(HttpHeaders.CACHE_CONTROL, "no-store, private")
                .headers(headers -> {
                    if (failure.replayed() != null) headers.set("Idempotency-Replayed", failure.replayed().toString());
                })
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(body);
    }

    static Map<String, Object> buildFields(DrlProblem failure, HttpServletRequest request) {
        String traceId = "tr-" + UUID.randomUUID();
        if (failure.status() == HttpStatus.INTERNAL_SERVER_ERROR) {
            Throwable cause = failure.getCause();
            LOG.error("DRL request failed traceId={} cause={}", traceId,
                    cause == null ? "none" : cause.getClass().getSimpleName());
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", TYPE_PREFIX + failure.errorCode().toLowerCase(Locale.ROOT).replace('_', '-'));
        body.put("title", failure.title());
        body.put("status", failure.status().value());
        body.put("detail", failure.getMessage());
        body.put("instance", instancePath(request).toString());
        body.put("errorCode", failure.errorCode());
        body.put("authzAction", failure.authzAction());
        body.put("traceId", traceId);
        body.put("timestamp", Instant.now().truncatedTo(ChronoUnit.SECONDS).toString());
        body.put("errors", failure.errors());
        return body;
    }

    static void ensureVaryAuthorization(HttpServletResponse response) {
        boolean variesByAuthorization = response.getHeaders(HttpHeaders.VARY).stream()
                .flatMap(value -> Arrays.stream(value.split(",")))
                .map(String::trim)
                .anyMatch(HttpHeaders.AUTHORIZATION::equalsIgnoreCase);
        if (!variesByAuthorization) {
            response.addHeader(HttpHeaders.VARY, HttpHeaders.AUTHORIZATION);
        }
    }

    static boolean isDrlPath(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String context = request.getContextPath();
        String path = context != null && !context.isEmpty() && uri.startsWith(context)
                ? uri.substring(context.length()) : uri;
        return path.startsWith("/api/ctsv/drl/") || path.equals("/api/ctsv/drl");
    }

    private static URI instancePath(HttpServletRequest request) {
        try {
            return URI.create(request.getRequestURI());
        } catch (IllegalArgumentException ex) {
            return URI.create("/");
        }
    }
}
