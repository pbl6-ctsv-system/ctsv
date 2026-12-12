package pbl6.ctsv.foundation.sync;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.ActorSession;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminHttp;

@RestController
@RequestMapping(SyncAdminHttp.BASE)
@ConditionalOnProperty(name = {"ctsv.foundation.enabled", "ctsv.auth.enabled"}, havingValue = "true")
public final class SyncAdminController {
    private static final Logger LOG = LoggerFactory.getLogger(SyncAdminController.class);
    private final SyncAdminService service;
    private final AuthzAdminHttp http;

    SyncAdminController(SyncAdminService service, AuthzAdminHttp http) {
        this.service = service;
        this.http = http;
    }

    @GetMapping("/tong-quan")
    public SyncAdminDtos.Overview overview(HttpServletRequest request) {
        return service.overview(actor(request));
    }

    @GetMapping("/goi/{groupId}")
    public SyncAdminDtos.Detail detail(HttpServletRequest request, @PathVariable String groupId) {
        return service.detail(precheckedActor(request), SyncAdminHttp.groupId(groupId));
    }

    @GetMapping("/luot")
    public SyncAdminDtos.History history(HttpServletRequest request) {
        return service.history(precheckedActor(request), SyncAdminHttp.runs(request.getParameterMap()));
    }

    @PostMapping("/goi")
    public ResponseEntity<SyncAdminDtos.Accepted> dispatch(HttpServletRequest request) {
        return submit(request, null);
    }

    @PostMapping("/goi/{groupId}/chay-lai")
    public ResponseEntity<SyncAdminDtos.Accepted> retry(HttpServletRequest request, @PathVariable String groupId) {
        return submit(request, groupId);
    }

    private ActorSession actor(HttpServletRequest request) {
        return ActorSession.from(http.requireContext(request));
    }

    private ActorSession precheckedActor(HttpServletRequest request) {
        var session = actor(request);
        service.precheck(session);
        return session;
    }

    private ResponseEntity<SyncAdminDtos.Accepted> submit(HttpServletRequest request, String groupId) {
        var ctx = http.requireContext(request);
        var actor = ActorSession.from(ctx);
        service.precheck(actor);
        String contentType = request.getContentType();
        try {
            if (contentType == null || !MediaType.APPLICATION_JSON.includes(MediaType.parseMediaType(contentType))) {
                throw unsupportedType();
            }
        } catch (InvalidMediaTypeException invalid) {
            throw unsupportedType();
        }
        var headers = Collections.list(request.getHeaders("Idempotency-Key"));
        if (headers.size() != 1) {
            throw SyncAdminHttp.invalid("Idempotency-Key", "Cần đúng một Idempotency-Key.");
        }
        var key = http.requireIdempotencyKey(headers.getFirst());
        String body = SyncAdminHttp.readBody(request);
        var result = groupId == null
                ? service.dispatch(actor, key, SyncAdminHttp.dispatch(http, body))
                : service.retry(actor, key, SyncAdminHttp.groupId(groupId), SyncAdminHttp.retryReason(http, body));
        return http.toResponse(ctx, result);
    }

    private static AuthzException unsupportedType() {
        return new AuthzException(415, "UNSUPPORTED_MEDIA_TYPE", "NONE",
                "Định dạng nội dung không hỗ trợ", "Yêu cầu đồng bộ cần dùng application/json.");
    }

    @ExceptionHandler(IllegalStateException.class)
    ResponseEntity<ProblemDetail> invalidState(IllegalStateException failure, HttpServletRequest request) {
        var problem = new AuthzException(500, "INTERNAL_ERROR", "NONE",
                "Lỗi hệ thống", "Không thể xử lý yêu cầu đồng bộ.");
        var body = AuthzWebAdvice.toProblemDetail(problem, request.getRequestURI());
        LOG.error("SYNC request failed traceId={} cause={}", body.getProperties().get("traceId"),
                failure.getClass().getSimpleName());
        return ResponseEntity.internalServerError().contentType(MediaType.APPLICATION_PROBLEM_JSON).body(body);
    }

    @ExceptionHandler({SyncErrors.SyncException.class, DataAccessException.class, TransactionException.class})
    ResponseEntity<ProblemDetail> syncFailure(RuntimeException failure, HttpServletRequest request) {
        AuthzException problem;
        if (failure instanceof SyncErrors.SyncException ex && ex.httpStatus() != 503) {
            problem = ex.httpStatus() == 400 ? SyncAdminHttp.invalid("body", ex.getMessage())
                    : new AuthzException(ex.httpStatus(), ex.errorCode(), "NONE",
                            "Không thể thực hiện yêu cầu đồng bộ",
                            ex.httpStatus() == 404 ? "Không tìm thấy nhóm đồng bộ." : ex.getMessage());
        } else {
            problem = new AuthzException(503, "SYNC_PROVIDER_UNAVAILABLE", "NONE",
                    "Đồng bộ tạm thời gián đoạn", "Dịch vụ đồng bộ đang bận hoặc tạm thời không khả dụng.");
        }
        return problemResponse(problem, request);
    }

    private static ResponseEntity<ProblemDetail> problemResponse(AuthzException problem, HttpServletRequest request) {
        return ResponseEntity.status(problem.status()).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(AuthzWebAdvice.toProblemDetail(problem, request.getRequestURI()));
    }
}
