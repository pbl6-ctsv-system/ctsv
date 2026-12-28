package pbl6.ctsv.shcn.kiennghi.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthFailure;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.dotsinhhoat.exception.DotFailure;
import pbl6.ctsv.shcn.kiennghi.exception.KienNghiFailure;

@RestControllerAdvice(assignableTypes = KienNghiController.class)
public class KienNghiErrors {
    @ExceptionHandler(KienNghiFailure.class)
    ResponseEntity<ProblemDetail> failure(KienNghiFailure e, HttpServletRequest r) {
        var response = problem(e.status(), e.code(), e.field(), r);
        if (e.authzAction() != null)
            response.getBody().setProperty("authzAction", e.authzAction());
        return response;
    }

    @ExceptionHandler(AuthFailure.class)
    ResponseEntity<ProblemDetail> auth(AuthFailure e, HttpServletRequest r) {
        return problem(e.status(), e.code(), null, r);
    }

    @ExceptionHandler(FoundationAccess.Failure.class)
    ResponseEntity<ProblemDetail> identity(FoundationAccess.Failure e, HttpServletRequest r) {
        return problem(e.status(), e.code(), e.field(), r);
    }

    @ExceptionHandler(DotFailure.class)
    ResponseEntity<ProblemDetail> request(DotFailure e, HttpServletRequest r) {
        return problem(e.status(), e.code(), e.errors().isEmpty() ? null : e.errors().getFirst().field(), r);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> unexpected(Exception e, HttpServletRequest r) {
        for (Throwable cause = e; cause != null; cause = cause.getCause())
            if (cause instanceof java.sql.SQLException sql) {
                int code = sql.getErrorCode();
                if (code == 1205 || code == 2601 || code == 2627)
                    return problem(409, "VERSION_CONFLICT", null, r);
                if (code >= 52113 && code <= 52116)
                    return problem(409, "SHCN_KHONG_THE_GOP_KIEN_NGHI", null, r);
                if (code == 1222 || sql.getSQLState() != null && sql.getSQLState().startsWith("08"))
                    return problem(503, "DEPENDENCY_UNAVAILABLE", null, r);
            }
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
