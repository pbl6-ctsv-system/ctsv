package pbl6.ctsv.foundation.sync;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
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
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.FieldError;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.ActorSession;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminHttp;
import pbl6.ctsv.foundation.sync.SyncResourceRegistry.Scope;

@RestController
@RequestMapping(SyncAdminController.BASE)
@ConditionalOnProperty(name = {"ctsv.foundation.enabled", "ctsv.auth.enabled"}, havingValue = "true")
public final class SyncAdminController {

    static final String BASE = "/api/ctsv/nen-tang/quan-tri/dong-bo";
    static final String DISPATCH = BASE + "/goi";
    static final String RETRY = DISPATCH + "/{groupId}/chay-lai";
    private static final int MAX_BODY_BYTES = 1024 * 1024;
    private static final Set<String> FILTERS = Set.of("resource", "status", "groupId", "page", "size");
    private static final Set<String> RUN_STATES = Set.of("RUNNING", "SUCCESS", "FAILED", "INTERRUPTED");

    private static final Logger LOG = LoggerFactory.getLogger(SyncAdminController.class);
    private final SyncAdminService service;
    private final AuthzAdminHttp http;

    record DispatchInput(Scope scope, List<String> resources, String reason) {}

    record RunsFilter(String resource, String status, UUID groupId, int page, int size) {}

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
        return service.detail(precheckedActor(request), parseGroupId(groupId));
    }

    @GetMapping("/luot")
    public SyncAdminDtos.History history(HttpServletRequest request) {
        return service.history(precheckedActor(request), parseRunsFilter(request.getParameterMap()));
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
            throw invalid("Idempotency-Key", "Cần đúng một Idempotency-Key.");
        }
        var key = http.requireIdempotencyKey(headers.getFirst());
        String body = readBody(request);
        var result = groupId == null
                ? service.dispatch(actor, key, parseDispatch(http, body))
                : service.retry(actor, key, parseGroupId(groupId), parseRetryReason(http, body));
        return http.toResponse(ctx, result);
    }

    // Match Foundation's JSON limit even for chunked requests. Read only after the live permission check.
    static String readBody(HttpServletRequest request) {
        try {
            byte[] bytes = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
            if (bytes.length > MAX_BODY_BYTES) {
                throw new AuthzException(413, "PAYLOAD_TOO_LARGE", "NONE",
                        "Nội dung quá lớn", "Nội dung yêu cầu đồng bộ vượt quá 1 MiB.");
            }
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (IOException ex) {
            throw invalid("body", "Không đọc được nội dung JSON UTF-8 hợp lệ.");
        }
    }

    static DispatchInput parseDispatch(AuthzAdminHttp http, String body) {
        var json = http.parseStrictObject(body, Set.of("scope", "resources", "reason"));
        String reason = parseReason(http, http.requireTextField(json, "reason"));
        Scope scope = switch (http.requireTextField(json, "scope")) {
            case "ALL" -> Scope.ALL;
            case "CUSTOM" -> Scope.CUSTOM;
            default -> throw invalid("scope", "Phạm vi phải là ALL hoặc CUSTOM.");
        };
        var values = http.parseStringListField(json, "resources", scope == Scope.CUSTOM);
        for (int i = 0; i < values.size(); i++) {
            if (!values.get(i).equals(json.get("resources").get(i).textValue())) {
                throw invalid("resources", "Mã tài nguyên không được chứa khoảng trắng.");
            }
        }
        try {
            var ordered = SyncResourceRegistry.resolveScope(scope, values);
            return new DispatchInput(scope, scope == Scope.ALL ? List.of() : ordered, reason);
        } catch (SyncErrors.SyncException ex) {
            throw invalid("resources", ex.getMessage());
        }
    }

    static String parseRetryReason(AuthzAdminHttp http, String body) {
        var object = http.parseStrictObject(body, Set.of("reason"));
        return parseReason(http, http.requireTextField(object, "reason"));
    }

    private static String parseReason(AuthzAdminHttp http, String raw) {
        if (raw.indexOf('\0') >= 0) {
            throw invalid("reason", "Lý do không được chứa ký tự NUL.");
        }
        return http.requireReason(raw);
    }

    static UUID parseGroupId(String raw) {
        if (raw != null && raw.matches("[0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}")) {
            return UUID.fromString(raw);
        }
        throw invalid("groupId", "Mã nhóm phải là UUID hợp lệ.");
    }

    static RunsFilter parseRunsFilter(Map<String, String[]> query) {
        query.forEach((key, values) -> {
            if (!FILTERS.contains(key) || values.length != 1 || values[0].isBlank()) {
                throw invalid("query", "Tham số lọc không hợp lệ, bị trống hoặc lặp lại.");
            }
        });
        String resource = paramValue(query, "resource");
        String state = paramValue(query, "status");
        String id = paramValue(query, "groupId");
        if (resource != null && !SyncResourceRegistry.contains(resource)) {
            throw invalid("resource", "Mã tài nguyên không hợp lệ.");
        }
        if (state != null && !RUN_STATES.contains(state)) {
            throw invalid("status", "Trạng thái lượt không hợp lệ.");
        }
        return new RunsFilter(resource, state, id == null ? null : parseGroupId(id),
                parseNumber(query, "page", 0, 0, Integer.MAX_VALUE),
                parseNumber(query, "size", AuthzAdminHttp.DEFAULT_PAGE_SIZE, 1, AuthzAdminHttp.MAX_PAGE_SIZE));
    }

    private static String paramValue(Map<String, String[]> query, String key) {
        return query.containsKey(key) ? query.get(key)[0] : null;
    }

    private static int parseNumber(Map<String, String[]> query, String key, int fallback, int min, int max) {
        String raw = paramValue(query, key);
        if (raw == null) {
            return fallback;
        }
        long parsed = raw.matches("[0-9]{1,10}") ? Long.parseLong(raw) : -1;
        if (parsed < min || parsed > max) {
            throw invalid(key, "Tham số phân trang nằm ngoài phạm vi cho phép.");
        }
        return (int) parsed;
    }

    static AuthzException invalid(String field, String detail) {
        return AuthzException.validation(detail, List.of(new FieldError(field, detail, "VALIDATION_ERROR")));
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
            problem = ex.httpStatus() == 400 ? invalid("body", ex.getMessage())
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
