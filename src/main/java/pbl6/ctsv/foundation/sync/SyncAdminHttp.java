package pbl6.ctsv.foundation.sync;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.FieldError;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminHttp;
import pbl6.ctsv.foundation.sync.SyncResourceRegistry.Scope;

final class SyncAdminHttp {
    static final String BASE = "/api/ctsv/nen-tang/quan-tri/dong-bo";
    static final String DISPATCH = BASE + "/goi";
    static final String RETRY = DISPATCH + "/{groupId}/chay-lai";
    private static final int MAX_BODY_BYTES = 1024 * 1024;
    private static final Set<String> FILTERS = Set.of("resource", "status", "groupId", "page", "size");
    private static final Set<String> RUN_STATES = Set.of("RUNNING", "SUCCESS", "FAILED", "INTERRUPTED");

    private SyncAdminHttp() {}

    record DispatchInput(Scope scope, List<String> resources, String reason) {}
    record RunsFilter(String resource, String status, UUID groupId, int page, int size) {}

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

    static DispatchInput dispatch(AuthzAdminHttp http, String body) {
        var json = http.parseStrictObject(body, Set.of("scope", "resources", "reason"));
        String reason = reason(http, http.requireTextField(json, "reason"));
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

    static String retryReason(AuthzAdminHttp http, String body) {
        var object = http.parseStrictObject(body, Set.of("reason"));
        return reason(http, http.requireTextField(object, "reason"));
    }

    private static String reason(AuthzAdminHttp http, String raw) {
        if (raw.indexOf('\0') >= 0) {
            throw invalid("reason", "Lý do không được chứa ký tự NUL.");
        }
        return http.requireReason(raw);
    }

    static UUID groupId(String raw) {
        if (raw != null && raw.matches("[0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}")) {
            return UUID.fromString(raw);
        }
        throw invalid("groupId", "Mã nhóm phải là UUID hợp lệ.");
    }

    static RunsFilter runs(Map<String, String[]> query) {
        query.forEach((key, values) -> {
            if (!FILTERS.contains(key) || values.length != 1 || values[0].isBlank()) {
                throw invalid("query", "Tham số lọc không hợp lệ, bị trống hoặc lặp lại.");
            }
        });
        String resource = value(query, "resource");
        String state = value(query, "status");
        String id = value(query, "groupId");
        if (resource != null && !SyncResourceRegistry.contains(resource)) {
            throw invalid("resource", "Mã tài nguyên không hợp lệ.");
        }
        if (state != null && !RUN_STATES.contains(state)) {
            throw invalid("status", "Trạng thái lượt không hợp lệ.");
        }
        return new RunsFilter(resource, state, id == null ? null : groupId(id),
                number(query, "page", 0, 0, Integer.MAX_VALUE),
                number(query, "size", AuthzAdminHttp.DEFAULT_PAGE_SIZE, 1, AuthzAdminHttp.MAX_PAGE_SIZE));
    }

    private static String value(Map<String, String[]> query, String key) {
        return query.containsKey(key) ? query.get(key)[0] : null;
    }

    private static int number(Map<String, String[]> query, String key, int fallback, int min, int max) {
        String raw = value(query, key);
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
}
