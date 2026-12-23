package pbl6.ctsv.mghp.HandlerException;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import pbl6.ctsv.auth.AuthFailure;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.mghp.controller.reports.ApplicationExportController;
import pbl6.ctsv.mghp.controller.reports.ReportsController;

@RestControllerAdvice(assignableTypes = { ReportsController.class, ApplicationExportController.class })
public class ReportsErrors {

    @ExceptionHandler(ReportsProblem.class)
    public ResponseEntity<?> report(ReportsProblem e, HttpServletRequest r) {
        return response(e.status, e.getMessage(), e.field, r);
    }

    @ExceptionHandler(AuthFailure.class)
    public ResponseEntity<?> auth(AuthFailure e, HttpServletRequest r) {
        return response(e.status(), e.code(), "request", r);
    }

    @ExceptionHandler(FoundationAccess.Failure.class)
    public ResponseEntity<?> scope(FoundationAccess.Failure e, HttpServletRequest r) {
        return response(e.status(), e.code(), e.field(), r);
    }

    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<?> accept(HttpServletRequest r) {
        return response(406, "NOT_ACCEPTABLE", "Accept", r);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<?> error(Exception e, HttpServletRequest r) {
        LoggerFactory.getLogger(ReportsErrors.class).warn("MGHP report read failed: {}", e.getClass().getSimpleName());
        boolean unavailable = e instanceof CannotCreateTransactionException;
        for (Throwable cause = e; cause != null; cause = cause.getCause())
            if (cause instanceof SQLException sql && (sql.getErrorCode() == 1205 || sql.getErrorCode() == 1222
                    || sql.getSQLState() != null && sql.getSQLState().startsWith("08")))
                unavailable = true;
        return response(unavailable ? 503 : 500, unavailable ? "DEPENDENCY_UNAVAILABLE" : "INTERNAL_ERROR", "request",
                r);
    }

    private ResponseEntity<?> response(int status, String code, String field, HttpServletRequest r) {
        var p = ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(status), switch (status) {
            case 400 -> "Bộ lọc báo cáo chưa hợp lệ.";
            case 403 -> "Bạn không có quyền xem báo cáo này.";
            case 404 -> "Không có đợt xét phù hợp trong phạm vi được xem.";
            case 409 -> "Số liệu đã thay đổi. Hãy đọc lại báo cáo.";
            default -> "Chưa đọc được báo cáo. Vui lòng thử lại.";
        });
        p.setInstance(URI.create(r.getRequestURI()));
        p.setProperty("code", code);
        p.setProperty("errorCode", status == 404 && "NOT_FOUND".equals(code) ? "RESOURCE_NOT_FOUND" : code);
        p.setProperty("authzAction", status == 401 ? "RELOGIN" : "NONE");
        p.setProperty("timestamp", Instant.now().toString());
        p.setType(URI.create("https://ctsv.dut.udn.vn/errors/" + code.toLowerCase(Locale.ROOT).replace('_', '-')));
        p.setProperty("traceId", UUID.randomUUID().toString());
        if (status == 400)
            p.setProperty("errors",
                    List.of(Map.of("field", field, "code", code, "message", "Kiểm tra lại giá trị bộ lọc.")));
        return ResponseEntity.status(status)
            .cacheControl(CacheControl.noStore())
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .body(p);
    }

}
