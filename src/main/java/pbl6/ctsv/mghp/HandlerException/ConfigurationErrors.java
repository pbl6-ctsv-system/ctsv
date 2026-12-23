package pbl6.ctsv.mghp.HandlerException;

import jakarta.persistence.PersistenceException;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.TransactionException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import pbl6.ctsv.auth.AuthFailure;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.mghp.controller.intake.MghpController;
import pbl6.ctsv.mghp.controller.policy.PolicyCatalogController;

@RestControllerAdvice(assignableTypes = { MghpController.class, PolicyCatalogController.class })
public class ConfigurationErrors {

    @ExceptionHandler(ConfigFailure.class)
    public ResponseEntity<?> known(ConfigFailure e, HttpServletRequest r) {
        return error(e.status, e.code, e.field, r);
    }

    @ExceptionHandler(FoundationAccess.Failure.class)
    public ResponseEntity<?> access(FoundationAccess.Failure e, HttpServletRequest r) {
        return error(e.status(), e.code(), e.field(), r);
    }

    @ExceptionHandler(AuthFailure.class)
    public ResponseEntity<?> auth(AuthFailure e, HttpServletRequest r) {
        return error(e.status(), e.code(), "request", r);
    }

    @ExceptionHandler({ DataAccessException.class, TransactionException.class, PersistenceException.class })
    public ResponseEntity<?> sql(RuntimeException e, HttpServletRequest r) {
        boolean down = e instanceof TransactionException;
        for (Throwable t = e; t != null; t = t.getCause())
            if (t instanceof SQLException s) {
                if (s.getErrorCode() == 1205 || s.getErrorCode() == 1222
                        || s.getSQLState() != null && s.getSQLState().startsWith("08"))
                    down = true;
                if (s.getErrorCode() == 2601 || s.getErrorCode() == 2627) {
                    if (s.getMessage().contains("uq_mghp_dot_xet"))
                        return error(409, "ROUND_CODE_CONFLICT", "code", r);
                    if (s.getMessage().contains("uq_mghp_phien_ban_chinh_sach"))
                        return error(409, "POLICY_VERSION_CONFLICT", "version", r);
                    return error(400, "VALIDATION_ERROR", "code", r);
                }
            }
        return error(down ? 503 : 500, down ? "DEPENDENCY_UNAVAILABLE" : "INTERNAL_ERROR", "request", r);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<?> method(Exception e, HttpServletRequest r) {
        return error(405, "METHOD_NOT_ALLOWED", "request", r);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<?> other(Exception e, HttpServletRequest r) {
        return error(500, "INTERNAL_ERROR", "request", r);
    }

    private ResponseEntity<?> error(int status, String code, String field, HttpServletRequest r) {
        var p = ProblemDetail.forStatusAndDetail(HttpStatus.valueOf(status),
                HttpStatus.valueOf(status).getReasonPhrase());
        p.setType(URI.create("about:blank"));
        p.setInstance(URI.create(r.getRequestURI()));
        p.setProperty("code", code);
        p.setProperty("errorCode", status == 404 && "NOT_FOUND".equals(code) ? "RESOURCE_NOT_FOUND" : code);
        p.setProperty("authzAction", status == 401 ? "RELOGIN" : "NONE");
        p.setProperty("timestamp", Instant.now().toString());
        p.setType(URI.create("https://ctsv.dut.udn.vn/errors/" + code.toLowerCase(Locale.ROOT).replace('_', '-')));
        p.setProperty("traceId", UUID.randomUUID().toString());
        if (status == 400)
            p.setProperty("errors", List.of(Map.of("field", field, "code", code, "message", "Dữ liệu không hợp lệ")));
        return ResponseEntity.status(status)
            .cacheControl(CacheControl.noStore())
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .body(p);
    }

}
