package pbl6.ctsv.shcn.xemlich.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthFailure;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort;
import pbl6.ctsv.shcn.xemlich.exception.XemLichFailure;

@RestControllerAdvice(assignableTypes = XemLichController.class)
public class XemLichErrors {
    @ExceptionHandler(XemLichFailure.class)
    ResponseEntity<ProblemDetail> failure(XemLichFailure e, HttpServletRequest r) {
        return problem(e.status(), e.code(), e.field(), r);
    }

    @ExceptionHandler(AuthFailure.class)
    ResponseEntity<ProblemDetail> auth(AuthFailure e, HttpServletRequest r) {
        return problem(e.status(), e.code(), null, r);
    }

    @ExceptionHandler(FoundationAccess.Failure.class)
    ResponseEntity<ProblemDetail> foundation(FoundationAccess.Failure e, HttpServletRequest r) {
        return problem(e.status(), e.code(), e.field(), r);
    }

    @ExceptionHandler(ShcnParticipantRolePort.Failure.class)
    ResponseEntity<ProblemDetail> dependency(ShcnParticipantRolePort.Failure e, HttpServletRequest r) {
        return problem(e.status(), e.code(), null, r);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> unexpected(Exception e, HttpServletRequest r) {
        for (Throwable c = e; c != null; c = c.getCause())
            if (c instanceof java.sql.SQLException sql
                    && (sql.getErrorCode() == 1205 || sql.getErrorCode() == 1222
                            || sql.getSQLState() != null && sql.getSQLState().startsWith("08")))
                return problem(503, "DEPENDENCY_UNAVAILABLE", null, r);
        return problem(500, "INTERNAL_ERROR", null, r);
    }

    private ResponseEntity<ProblemDetail> problem(int status, String code, String field, HttpServletRequest r) {
        var p = ProblemDetail.forStatusAndDetail(HttpStatus.valueOf(status),
                HttpStatus.valueOf(status).getReasonPhrase());
        p.setType(URI.create("about:blank"));
        p.setInstance(URI.create(r.getRequestURI()));
        p.setProperty("code", code);
        p.setProperty("traceId", UUID.randomUUID().toString());
        if (status == 400)
            p.setProperty("errors", List.of(Map.of("field", field == null ? "request" : field, "code",
                    "INVALID", "message", "Dữ liệu không hợp lệ.")));
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store").body(p);
    }
}
