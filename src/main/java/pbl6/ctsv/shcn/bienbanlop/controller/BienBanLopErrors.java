package pbl6.ctsv.shcn.bienbanlop.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthFailure;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.bienbanlop.exception.BienBanLopFailure;
import pbl6.ctsv.shcn.dotsinhhoat.exception.DotFailure;
import pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort;
import pbl6.ctsv.shcn.xemlich.exception.XemLichFailure;
import pbl6.ctsv.shcn.shared.signing.ShcnSigningFailure;
import pbl6.ctsv.shared.files.FileProblem;

@RestControllerAdvice(assignableTypes = { BienBanLopController.class, BienBanSigningController.class })
public class BienBanLopErrors {
    @ExceptionHandler(ShcnSigningFailure.class)
    ResponseEntity<ProblemDetail> signing(ShcnSigningFailure e, HttpServletRequest r) {
        return problem(e.status(), e.code(), null, r);
    }

    @ExceptionHandler(FileProblem.class)
    ResponseEntity<ProblemDetail> file(FileProblem e, HttpServletRequest r) {
        return problem(e.status(), e.getMessage(), null, r);
    }

    @ExceptionHandler(BienBanLopFailure.class)
    ResponseEntity<ProblemDetail> failure(BienBanLopFailure e, HttpServletRequest r) {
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
    ResponseEntity<ProblemDetail> roles(ShcnParticipantRolePort.Failure e, HttpServletRequest r) {
        return problem(e.status(), e.code(), null, r);
    }

    @ExceptionHandler(XemLichFailure.class)
    ResponseEntity<ProblemDetail> participants(XemLichFailure e, HttpServletRequest r) {
        return problem(e.status(), e.code(), e.field(), r);
    }

    @ExceptionHandler(DotFailure.class)
    ResponseEntity<ProblemDetail> request(DotFailure e, HttpServletRequest r) {
        return problem(e.status(), e.code(), e.errors().isEmpty() ? null : e.errors().getFirst().field(), r);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> unexpected(Exception e, HttpServletRequest r) {
        for (Throwable c = e; c != null; c = c.getCause())
            if (c instanceof java.sql.SQLException sql) {
                int code = sql.getErrorCode();
                if (code == 2601 || code == 2627 || code == 1205)
                    return problem(409, "VERSION_CONFLICT", null, r);
                if (code == 52105 || code == 52108 || code == 52114)
                    return problem(409, "SHCN_BIEN_BAN_DA_KHOA", null, r);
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
