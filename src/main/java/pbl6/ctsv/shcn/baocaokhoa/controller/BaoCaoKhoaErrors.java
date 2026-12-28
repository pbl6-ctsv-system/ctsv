package pbl6.ctsv.shcn.baocaokhoa.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthFailure;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.baocaokhoa.exception.BaoCaoKhoaFailure;
import pbl6.ctsv.shcn.bienbanlop.exception.BienBanLopFailure;
import pbl6.ctsv.shcn.dotsinhhoat.exception.DotFailure;
import pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort;
import pbl6.ctsv.shcn.xemlich.exception.XemLichFailure;

@RestControllerAdvice(assignableTypes = { BaoCaoKhoaController.class, BaoCaoKhoaSigningController.class })
public class BaoCaoKhoaErrors {
    @ExceptionHandler(BaoCaoKhoaFailure.class)
    ResponseEntity<ProblemDetail> failure(BaoCaoKhoaFailure e, HttpServletRequest r) {
        var response = problem(e.status(), e.code(), e.field(), r);
        if (e.progress() != null) {
            response.getBody().setProperty("tienDo", e.progress());
            response.getBody().setProperty("lopChuaHoanTat", e.progress().lopChuaHoanTat());
        }
        return response;
    }

    @ExceptionHandler(pbl6.ctsv.shcn.shared.signing.ShcnSigningFailure.class)
    ResponseEntity<ProblemDetail> signing(pbl6.ctsv.shcn.shared.signing.ShcnSigningFailure e,
            HttpServletRequest r) {
        return problem(e.status(), e.code(), null, r);
    }

    @ExceptionHandler(pbl6.ctsv.shared.files.FileProblem.class)
    ResponseEntity<ProblemDetail> files(pbl6.ctsv.shared.files.FileProblem e, HttpServletRequest r) {
        return problem(e.status(), e.getMessage(), null, r);
    }

    @ExceptionHandler(pbl6.ctsv.shared.ca.CaFailure.class)
    ResponseEntity<ProblemDetail> ca(pbl6.ctsv.shared.ca.CaFailure e, HttpServletRequest r) {
        return problem(503, e.code(), null, r);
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

    @ExceptionHandler(BienBanLopFailure.class)
    ResponseEntity<ProblemDetail> minutes(BienBanLopFailure e, HttpServletRequest r) {
        return problem(e.status(), e.code(), e.field(), r);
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
        for (Throwable cause = e; cause != null; cause = cause.getCause())
            if (cause instanceof java.sql.SQLException sql) {
                int code = sql.getErrorCode();
                if (code == 2601 || code == 2627 || code == 1205)
                    return problem(409, "VERSION_CONFLICT", null, r);
                if (code >= 52109 && code <= 52112 || code == 52115)
                    return problem(409, "SHCN_BAO_CAO_KHOA_DA_KHOA", null, r);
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
