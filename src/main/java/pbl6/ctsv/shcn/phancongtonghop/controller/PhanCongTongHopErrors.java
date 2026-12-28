package pbl6.ctsv.shcn.phancongtonghop.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.sql.SQLException;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthFailure;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shared.files.FileProblem;
import pbl6.ctsv.shcn.shared.signing.ShcnSigningFailure;
import pbl6.ctsv.shcn.phancongtonghop.exception.PhanCongTongHopFailure;

@RestControllerAdvice(assignableTypes = PhanCongTongHopController.class)
public class PhanCongTongHopErrors {
    @ExceptionHandler(PhanCongTongHopFailure.class)
    ResponseEntity<ProblemDetail> known(PhanCongTongHopFailure e, HttpServletRequest r) {
        var result = problem(e.status(), e.code(), r);
        e.details().forEach(result.getBody()::setProperty);
        return result;
    }

    @ExceptionHandler(AuthFailure.class)
    ResponseEntity<ProblemDetail> auth(AuthFailure e, HttpServletRequest r) {
        return problem(e.status(), e.code(), r);
    }

    @ExceptionHandler(FoundationAccess.Failure.class)
    ResponseEntity<ProblemDetail> foundation(FoundationAccess.Failure e, HttpServletRequest r) {
        return problem(e.status(), e.code(), r);
    }

    @ExceptionHandler(ShcnSigningFailure.class)
    ResponseEntity<ProblemDetail> signing(ShcnSigningFailure e, HttpServletRequest r) {
        return problem(e.status(), e.code(), r);
    }

    @ExceptionHandler(FileProblem.class)
    ResponseEntity<ProblemDetail> file(FileProblem e, HttpServletRequest r) {
        return problem(e.status(), e.getMessage(), r);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> unexpected(Exception e, HttpServletRequest r) {
        for (Throwable c = e; c != null; c = c.getCause())
            if (c instanceof SQLException sql) {
                if (sql.getErrorCode() == 1205 || sql.getErrorCode() == 1222
                        || sql.getSQLState() != null && sql.getSQLState().startsWith("08"))
                    return problem(503, "DEPENDENCY_UNAVAILABLE", r);
                String message = Objects.toString(sql.getMessage(), "");
                if (sql.getErrorCode() == 2601 || sql.getErrorCode() == 2627) {
                    if (message.contains("uq_shcn_pc_tong_hop_dang_xu_ly"))
                        return problem(409, "SHCN_DA_CO_BAN_DANG_XU_LY", r);
                    if (message.contains("uq_shcn_pc_tong_hop_nhap"))
                        return problem(409, "SHCN_DA_CO_BAN_NHAP", r);
                    if (message.contains("uq_shcn_pc_tong_hop_phien_ban"))
                        return problem(409, "VERSION_CONFLICT", r);
                }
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
                    List.of(new PhanCongTongHopFailure.FieldError("request", code, "Dữ liệu không hợp lệ.")));
        return ResponseEntity.status(status).header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .contentType(MediaType.APPLICATION_PROBLEM_JSON).body(p);
    }
}
