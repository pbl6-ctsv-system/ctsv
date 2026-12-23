package pbl6.ctsv.mghp.HandlerException;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import pbl6.ctsv.auth.AuthFailure;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.mghp.controller.backpay.BackpayController;
import pbl6.ctsv.mghp.controller.decision.DecisionController;
import pbl6.ctsv.mghp.controller.evaluation.BenefitController;
import pbl6.ctsv.mghp.controller.evaluation.EvaluationController;
import pbl6.ctsv.mghp.controller.evidence.EvidenceLifecycleController;
import pbl6.ctsv.mghp.controller.intake.ApplicationController;
import pbl6.ctsv.mghp.controller.intake.MghpFileController;
import pbl6.ctsv.mghp.controller.intake.OnlineChecklistController;
import pbl6.ctsv.mghp.controller.intake.ReviewContinuationController;
import pbl6.ctsv.mghp.controller.publication.PortalController;
import pbl6.ctsv.mghp.controller.publication.PublicationController;
import pbl6.ctsv.mghp.controller.round.RoundArchiveController;
import pbl6.ctsv.mghp.controller.round.RoundFilterController;
import pbl6.ctsv.mghp.controller.signing.SigningCertificateController;
import pbl6.ctsv.mghp.controller.signing.SigningController;
import pbl6.ctsv.mghp.controller.signing.SigningSupportController;
import pbl6.ctsv.shared.files.FileProblem;

@RestControllerAdvice(
        assignableTypes = { MghpFileController.class, BackpayController.class, ReviewContinuationController.class,
                EvidenceLifecycleController.class, ApplicationController.class, OnlineChecklistController.class,
                EvaluationController.class, BenefitController.class, DecisionController.class, SigningController.class,
                SigningSupportController.class, SigningCertificateController.class, PublicationController.class,
                PortalController.class, RoundFilterController.class, RoundArchiveController.class })
public class IntakeErrors {

    @ExceptionHandler(FileProblem.class)
    public ResponseEntity<?> file(FileProblem error, HttpServletRequest req) {
        return response(error.status(), error.getMessage(), "fileId", req);
    }

    @ExceptionHandler(IntakeProblem.class)
    public ResponseEntity<?> problem(IntakeProblem error, HttpServletRequest req) {
        return response(error.status, error.getMessage(), error.field, req);
    }

    @ExceptionHandler(FoundationAccess.Failure.class)
    public ResponseEntity<?> scope(FoundationAccess.Failure error, HttpServletRequest req) {
        return response(error.status(), error.code(), error.field(), req);
    }

    @ExceptionHandler(AuthFailure.class)
    public ResponseEntity<?> auth(AuthFailure error, HttpServletRequest req) {
        return response(error.status(), error.code(), "request", req);
    }

    @ExceptionHandler(pbl6.ctsv.foundation.api.FoundationSyncReadPort.ReadUnavailable.class)
    public ResponseEntity<?> trainingSourceUnavailable(pbl6.ctsv.foundation.api.FoundationSyncReadPort.ReadUnavailable error,
            HttpServletRequest request) {
        return response(error.httpStatus(), error.errorCode(), "trainingSource", request);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<?> internal(Exception error, HttpServletRequest req) {
        var location = Arrays.stream(error.getStackTrace())
            .filter(frame -> frame.getClassName().startsWith("pbl6.ctsv."))
            .findFirst()
            .map(StackTraceElement::toString)
            .orElse("framework");
        LoggerFactory.getLogger(IntakeErrors.class)
            .warn("Intake request failed ({}) at {}", error.getClass().getSimpleName(), location);
        int status = 500;
        String code = "INTERNAL_ERROR";
        if (error instanceof CannotCreateTransactionException) {
            status = 503;
            code = "DEPENDENCY_UNAVAILABLE";
        }
        for (Throwable t = error; t != null; t = t.getCause())
            if (t instanceof SQLException e) {
                if (e.getErrorCode() >= 51160 && e.getErrorCode() <= 51175) {
                    status = 409;
                    code = switch (e.getErrorCode()) {
                        case 51164 -> "APPLICATION_EXISTS";
                        case 51167 -> "BENEFIT_PROGRAM_CONFLICT";
                        case 51168, 51173 -> "PUBLICATION_CONFLICT";
                        default -> "EVALUATION_SOURCE_CONFLICT";
                    };
                }
                if (e.getErrorCode() == 1205 || e.getErrorCode() == 1222
                        || e.getSQLState() != null && e.getSQLState().startsWith("08")) {
                    status = 503;
                    code = "DEPENDENCY_UNAVAILABLE";
                }
            }
        return response(status, code, "request", req);
    }

    private ResponseEntity<?> response(int status, String code, String field, HttpServletRequest req) {
        var http = HttpStatus.valueOf(status);
        var p = ProblemDetail.forStatusAndDetail(http, http.getReasonPhrase());
        p.setInstance(URI.create(req.getRequestURI()));
        p.setProperty("code", code);
        p.setProperty("errorCode", status == 404 && "NOT_FOUND".equals(code) ? "RESOURCE_NOT_FOUND" : code);
        p.setProperty("authzAction", status == 401 ? "RELOGIN" : "NONE");
        p.setProperty("timestamp", Instant.now().toString());
        p.setType(URI.create("https://ctsv.dut.udn.vn/errors/" + code.toLowerCase(Locale.ROOT).replace('_', '-')));
        p.setProperty("traceId", UUID.randomUUID().toString());
        if (status == 400)
            p.setProperty("errors", List.of(Map.of("field", field == null ? "request" : field, "code", code, "message",
                    http.getReasonPhrase())));
        return ResponseEntity.status(http)
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .cacheControl(CacheControl.noStore())
            .body(p);
    }

}
