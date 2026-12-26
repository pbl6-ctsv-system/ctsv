package pbl6.ctsv.hocbong.web;

import pbl6.ctsv.hocbong.exception.HocBongFailure;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionTimedOutException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import pbl6.ctsv.auth.AuthFailure;
import pbl6.ctsv.foundation.api.FoundationAccess;

@RestControllerAdvice(basePackages="pbl6.ctsv.hocbong")
@ConditionalOnProperty(name = "ctsv.foundation.enabled", havingValue = "true")
public class HocBongErrors {
    @ExceptionHandler(pbl6.ctsv.shared.files.FileProblem.class)
    public ResponseEntity<ProblemDetail> file(pbl6.ctsv.shared.files.FileProblem failure,HttpServletRequest request){
        return problem(failure.status(),failure.getMessage(),"file",request,HttpHeaders.EMPTY);
    }
    @ExceptionHandler(HocBongFailure.class)
    public ResponseEntity<ProblemDetail> dotXet(HocBongFailure failure, HttpServletRequest request) {
        var response=problem(failure.status(), failure.code(), failure.field(), request, HttpHeaders.EMPTY);
        response.getBody().setProperty("authzAction",failure.authzAction());
        return response;
    }

    @ExceptionHandler(AuthFailure.class)
    public ResponseEntity<ProblemDetail> auth(AuthFailure failure, HttpServletRequest request) {
        return problem(failure.status(), failure.code(), "request", request, HttpHeaders.EMPTY);
    }

    @ExceptionHandler(FoundationAccess.Failure.class)
    public ResponseEntity<ProblemDetail> foundation(FoundationAccess.Failure failure, HttpServletRequest request) {
        return problem(failure.status(), failure.code(), failure.field(), request, HttpHeaders.EMPTY);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> other(Exception failure, HttpServletRequest request) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (unavailable(cause)) {
                return problem(503, "DEPENDENCY_UNAVAILABLE", "request", request, HttpHeaders.EMPTY);
            }
            if (cause instanceof SQLException sql && (sql.getErrorCode() == 2601 || sql.getErrorCode() == 2627)) {
                String conflict = uniqueConflict(sql.getMessage());
                if (conflict != null) {
                    return problem(409, conflict, "request", request, HttpHeaders.EMPTY);
                }
            }
            if (cause instanceof SQLException sql && sql.getErrorCode() == 51950) {
                return problem(409, "RULE_VERSION_IN_USE", "request", request, HttpHeaders.EMPTY);
            }
            if (cause instanceof SQLException sql && sql.getErrorCode() == 51951) {
                return problem(409,"RULE_INHERITANCE_INVALID","parentVersionId",request,HttpHeaders.EMPTY);
            }
            if (cause instanceof SQLException sql && sql.getErrorCode() == 51952) {
                return problem(409,"RULE_HAS_DESCENDANTS","request",request,HttpHeaders.EMPTY);
            }
            if(cause instanceof SQLException sql&&sql.getErrorCode()==51976)return problem(409,"RESULT_INTEGRITY_FAILED","request",request,HttpHeaders.EMPTY);
            if(cause instanceof SQLException sql&&sql.getErrorCode()==51977)return problem(409,"PREPARED_DATA_CHANGED","request",request,HttpHeaders.EMPTY);
            if(cause instanceof SQLException sql&&sql.getErrorCode()==51984)return problem(409,"PREPARED_DATA_CHANGED","request",request,HttpHeaders.EMPTY);
            if(cause instanceof SQLException sql&&sql.getErrorCode()==51985)return problem(409,"RESULT_INTEGRITY_FAILED","request",request,HttpHeaders.EMPTY);
            if(cause instanceof SQLException sql&&sql.getErrorCode()==51996)return problem(409,"RESULT_INTEGRITY_FAILED","request",request,HttpHeaders.EMPTY);
            if(cause instanceof SQLException sql&&sql.getErrorCode()==51997){
                String message=sql.getMessage()==null?"":sql.getMessage();
                String code=message.contains("DOCUMENT_REQUIRED")?"DOCUMENT_REQUIRED":message.contains("SOURCE_CHANGED")||message.contains("MEMBERSHIP_CHANGED")||message.contains("FUND_CHANGED")?"PREPARED_DATA_CHANGED":"REVIEW_STATE_CONFLICT";
                return problem(409,code,"request",request,HttpHeaders.EMPTY);
            }
            if(cause instanceof SQLException sql&&sql.getErrorCode()==52132)
                return problem(409,"FORM_IMMUTABLE","request",request,HttpHeaders.EMPTY);
            if(cause instanceof SQLException sql&&sql.getErrorCode()==52133)
                return problem(409,"NOTICE_INTEGRITY_FAILED","request",request,HttpHeaders.EMPTY);
            if(cause instanceof SQLException sql&&sql.getErrorCode()==52134)
                return problem(409,"APPLICATION_INTEGRITY_FAILED","request",request,HttpHeaders.EMPTY);
            if(cause instanceof SQLException sql&&sql.getErrorCode()==52135)
                return problem(409,"APPLICATION_INTEGRITY_FAILED","request",request,HttpHeaders.EMPTY);
            if(cause instanceof SQLException sql&&sql.getErrorCode()==52136)
                return problem(409,"REVIEW_INTEGRITY_FAILED","request",request,HttpHeaders.EMPTY);
            // Older scope triggers also use 51962; only the fund CAS marker represents a stale ETag.
            if (cause instanceof SQLException sql && sql.getErrorCode() == 51962
                    && sql.getMessage()!=null && sql.getMessage().contains("FUND_VERSION_CONFLICT")) {
                return problem(412,"VERSION_CONFLICT","request",request,HttpHeaders.EMPTY);
            }
        }
        return problem(500, "INTERNAL_ERROR", "request", request, HttpHeaders.EMPTY);
    }

    private static boolean unavailable(Throwable cause) {
        if (cause instanceof SQLTimeoutException || cause instanceof QueryTimeoutException
                || cause instanceof DataAccessResourceFailureException
                || cause instanceof PessimisticLockingFailureException
                || cause instanceof CannotCreateTransactionException || cause instanceof TransactionTimedOutException
                || cause instanceof jakarta.persistence.QueryTimeoutException
                || cause instanceof jakarta.persistence.PessimisticLockException
                || cause instanceof jakarta.persistence.LockTimeoutException) {
            return true;
        }
        if (cause instanceof SQLException sql) {
            String state = sql.getSQLState();
            return sql.getErrorCode() == 1205 || sql.getErrorCode() == 1222
                    || state != null && (state.startsWith("08") || state.equals("40001")
                        || state.equals("HYT00") || state.equals("HYT01") || state.equals("S1T00"));
        }
        return false;
    }

    private static String uniqueConflict(String message) {
        if (message == null) {
            return null;
        }
        String constraint = message.toLowerCase(Locale.ROOT);
        if(constraint.contains("uq_hbtt_supplement_pending"))return "SUPPLEMENT_PENDING";
        if(constraint.contains("uq_hbtt_provisional_version"))return "REVIEW_STATE_CONFLICT";
        if(constraint.contains("uq_hbtt_submission_request"))return "SUPPLEMENT_CLOSED";
        if(constraint.contains("uq_hbtt_application_student")||constraint.contains("uq_hbtt_application_code"))return "APPLICATION_EXISTS";
        if(constraint.contains("uq_hb_final_effective_student_semester"))return "RESULT_ALREADY_EFFECTIVE";
        if(constraint.contains("uq_hb_review_pending")||constraint.contains("uq_hb_review_confirmed"))return "REVIEW_STATE_CONFLICT";
        if(constraint.contains("uq_kkht_rule_bootstrap"))return "RULE_ROOT_ALREADY_EXISTS";
        if (constraint.contains("uq_kkht_dot_xet_hoc_ky_so_dot") || constraint.contains("uq_kkht_round_foundation_number")) {
            return "ROUND_EXISTS";
        }
        if (constraint.contains("uq_hb_anh_xa_ky_nguon_context")
                || constraint.contains("uq_hb_hoc_ky_nam_hoc_thu_tu_ky")) {
            return "SEMESTER_MAPPING_CONFLICT";
        }
        return null;
    }

    private static ResponseEntity<ProblemDetail> problem(int status, String code, String field,
            HttpServletRequest request, HttpHeaders headers) {
        var httpStatus = HttpStatus.valueOf(status);
        var problem = ProblemDetail.forStatusAndDetail(httpStatus, httpStatus.getReasonPhrase());
        problem.setType(URI.create("about:blank"));
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("code", code);
        problem.setProperty("errorCode",code);
        problem.setProperty("authzAction",status==401?"RELOGIN":"NONE");
        problem.setProperty("timestamp",java.time.Instant.now().toString());
        if(request.getAttribute(HocBongLegacyRouteFilter.LEGACY_ATTRIBUTE)==null&&request.getRequestURI().startsWith(HocBongHttp.MANAGEMENT_BASE+"/"))problem.setType(URI.create("https://ctsv.dut.udn.vn/errors/"+code.toLowerCase(java.util.Locale.ROOT).replace('_','-')));
        problem.setProperty("traceId", UUID.randomUUID().toString());
        if (status == 400) {
            problem.setProperty("errors", List.of(Map.of(
                    "field", field == null ? "request" : field,
                    "code", code, "message", "Dữ liệu không hợp lệ")));
        }
        return ResponseEntity.status(httpStatus).headers(headers).cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }

    // Dispatcher method mismatches have no selected controller, so scope this advice by path.
    @RestControllerAdvice
    @ConditionalOnProperty(name = "ctsv.foundation.enabled", havingValue = "true")
    public static class MethodErrors {
        @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
        ResponseEntity<ProblemDetail> methodNotAllowed(HttpRequestMethodNotSupportedException failure,
                HttpServletRequest request) throws HttpRequestMethodNotSupportedException {
            String path = request.getRequestURI().substring(request.getContextPath().length());
            if (!path.startsWith(HocBongHttp.BASE + "/")) {
                throw failure;
            }
            return problem(405, "METHOD_NOT_ALLOWED", "request", request, failure.getHeaders());
        }
    }
}
