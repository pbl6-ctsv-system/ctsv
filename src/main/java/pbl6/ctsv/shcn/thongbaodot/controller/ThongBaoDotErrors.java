package pbl6.ctsv.shcn.thongbaodot.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthFailure;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shared.files.FileProblem;
import pbl6.ctsv.shcn.shared.signing.ShcnSigningFailure;
import pbl6.ctsv.shcn.dotsinhhoat.exception.DotFailure;
import pbl6.ctsv.shcn.thongbaodot.exception.ThongBaoDotFailure;

@RestControllerAdvice(assignableTypes = ThongBaoDotController.class)
public class ThongBaoDotErrors {
    @ExceptionHandler(ThongBaoDotFailure.class)
    ResponseEntity<ProblemDetail> failure(ThongBaoDotFailure e, HttpServletRequest r) {
        var result = problem(e.status(), e.code(), r);
        if (e.authzAction() != null)
            result.getBody().setProperty("authzAction", e.authzAction());
        return result;
    }

    @ExceptionHandler(AuthFailure.class)
    ResponseEntity<ProblemDetail> auth(AuthFailure e, HttpServletRequest r) {
        return problem(e.status(), e.code(), r);
    }

    @ExceptionHandler(FoundationAccess.Failure.class)
    ResponseEntity<ProblemDetail> access(FoundationAccess.Failure e, HttpServletRequest r) {
        return problem(e.status(), e.code(), r);
    }

    @ExceptionHandler(DotFailure.class)
    ResponseEntity<ProblemDetail> dot(DotFailure e, HttpServletRequest r) {
        return problem(e.status(), e.code(), r);
    }

    @ExceptionHandler(FileProblem.class)
    ResponseEntity<ProblemDetail> file(FileProblem e, HttpServletRequest r) {
        return problem(e.status(), e.getMessage(), r);
    }

    @ExceptionHandler(ShcnSigningFailure.class)
    ResponseEntity<ProblemDetail> signing(ShcnSigningFailure e, HttpServletRequest r) {
        return problem(e.status(), e.code(), r);
    }

    @ExceptionHandler(org.springframework.web.multipart.MaxUploadSizeExceededException.class)
    ResponseEntity<ProblemDetail> size(Exception e, HttpServletRequest r) {
        return problem(413, "SHCN_PDF_VUOT_DUNG_LUONG", r);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> unexpected(Exception e, HttpServletRequest r) {
        for (Throwable c = e; c != null; c = c.getCause())
            if (c instanceof java.sql.SQLException sql) {
                if (sql.getErrorCode() == 2601 || sql.getErrorCode() == 2627)
                    return problem(409, "VERSION_CONFLICT", r);
                if (sql.getErrorCode() == 1205 || sql.getErrorCode() == 1222
                        || sql.getSQLState() != null && sql.getSQLState().startsWith("08"))
                    return problem(503, "DEPENDENCY_UNAVAILABLE", r);
            }
        return problem(500, "INTERNAL_ERROR", r);
    }

    private ResponseEntity<ProblemDetail> problem(int status, String code, HttpServletRequest r) {
        var p = ProblemDetail.forStatusAndDetail(HttpStatus.valueOf(status),
                HttpStatus.valueOf(status).getReasonPhrase());
        p.setType(URI.create("about:blank"));
        p.setInstance(URI.create(r.getRequestURI()));
        p.setProperty("code", code);
        p.setProperty("traceId", UUID.randomUUID().toString());
        if (status == 400)
            p.setProperty("errors",
                    List.of(Map.of("field", "request", "code", code, "message", "Dữ liệu không hợp lệ.")));
        return ResponseEntity.status(status).header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .contentType(MediaType.APPLICATION_PROBLEM_JSON).body(p);
    }
}
