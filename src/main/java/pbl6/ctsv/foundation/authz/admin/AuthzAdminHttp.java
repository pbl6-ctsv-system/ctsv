package pbl6.ctsv.foundation.authz.admin;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzRequestContext;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.FieldError;
import pbl6.ctsv.foundation.authz.PermissionResolver.GrantModuleCode;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.AdminResult;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.OffsetPage;
import pbl6.ctsv.shared.ca.CaDutClient;
import pbl6.ctsv.shared.ca.CaFailure;

/**
 * Pure, stateless HTTP/JSON/ETag/input-validation helpers shared by AUTHZ admin endpoints (0 JDBC).
 */
public final class AuthzAdminHttp {

    private static final String ADMIN_PATH = "/api/ctsv/nen-tang/quan-tri";
    public static final String BASE_PATH = ADMIN_PATH + "/phan-quyen";
    static final String GRANTS_ROUTE = "/cap-quyen";
    static final String IDENTITIES_ROUTE = "/nguoi-dung";
    static final String GRANTS_PATH = BASE_PATH + GRANTS_ROUTE;
    static final String IDENTITIES_PATH = BASE_PATH + IDENTITIES_ROUTE;

    static final String USERS_PATH = ADMIN_PATH + "/nguoi-dung";
    static final String ACCOUNTS_ROUTE = "/tai-khoan";
    static final String BATCH_ROUTE = "/hang-loat";
    static final String ACCOUNTS_PATH = USERS_PATH + ACCOUNTS_ROUTE;
    static final String BATCH_PATH = USERS_PATH + BATCH_ROUTE;

    public static final int DEFAULT_PAGE_SIZE = 20;
    public static final int MAX_PAGE_SIZE = 100;
    public static final int MAX_UNACTIVATED_PAGE = 500;
    public static final int MIN_REASON_LENGTH = 5;
    public static final int MAX_REASON_LENGTH = 500;
    public static final int MAX_FULL_NAME_LENGTH = 512;
    public static final int MAX_EMAIL_LENGTH = 254;
    public static final Duration MAX_AUDIT_WINDOW = Duration.ofDays(90);

    private static final Instant MIN_SQL_DATETIMEOFFSET = Instant.parse("0001-01-01T00:00:00Z");
    private static final Instant MAX_SQL_DATETIMEOFFSET = Instant.parse("9999-12-31T23:59:59.9999999Z");
    private static final Pattern STRONG_ETAG_PATTERN = Pattern.compile("^\"[^\"\\s,]+\"$");
    private static final Pattern UUID_V4_LOWERCASE = Pattern.compile(
            "^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$");

    public record AuditWindow(Instant from, Instant to) {}

    private final ObjectMapper canonicalMapper;
    private final ObjectMapper strictReader;

    public AuthzAdminHttp(ObjectMapper objectMapper) {
        var base = objectMapper != null ? objectMapper : new ObjectMapper();
        this.canonicalMapper = JsonMapper.builder()
                .addModule(new JavaTimeModule())
                .configure(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY, true)
                .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true)
                .configure(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS, false)
                .build();
        this.strictReader = base.copy()
                .registerModule(new JavaTimeModule())
                .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    public AuthzRequestContext requireContext(HttpServletRequest request) {
        var ctx = AuthzRequestContext.from(request);
        if (ctx == null) {
            throw new AuthzException(
                    401,
                    "UNAUTHENTICATED",
                    "RELOGIN",
                    "Xác thực không hợp lệ",
                    "Thiếu ngữ cảnh xác thực hợp lệ.");
        }
        return ctx;
    }

    public <T> ResponseEntity<T> toResponse(AuthzRequestContext ctx, AdminResult<T> result) {
        if (result.updatedActorAuthzVersion() != null) {
            ctx.updateUserAuthzVersion(result.updatedActorAuthzVersion());
        }
        var headers = new HttpHeaders();
        if (result.etag() != null) {
            headers.set(HttpHeaders.ETAG, result.etag());
        }
        if (result.location() != null) {
            headers.set(HttpHeaders.LOCATION, result.location());
        }
        if (result.idempotencyReplayed() != null) {
            headers.set("Idempotency-Replayed", Boolean.toString(result.idempotencyReplayed()));
        }
        return ResponseEntity.status(result.status()).headers(headers).body(result.body());
    }

    /** Computes strong quoted SHA-256 Base64URL ETag bound to a distinct domain tag and representation snapshot. */
    public String computeStrongEtag(String domain, Object representation) {
        String material = (domain == null ? "" : domain) + "|" + toCanonicalJson(representation);
        byte[] digest = sha256(material.getBytes(StandardCharsets.UTF_8));
        return "\"" + Base64.getUrlEncoder().withoutPadding().encodeToString(digest) + "\"";
    }

    /** Validates strong If-Match syntax: missing -> 428; wildcard '*', weak 'W/', or malformed -> 400. */
    public String requireStrongIfMatch(String headerValue) {
        if (headerValue == null || headerValue.isBlank()) {
            throw new AuthzException(
                    428,
                    "PRECONDITION_REQUIRED",
                    "NONE",
                    "Thiếu điều kiện phiên bản",
                    "Thao tác cập nhật bắt buộc gửi header If-Match với ETag hiện hành.");
        }
        String trimmed = headerValue.trim();
        if ("*".equals(trimmed)
                || trimmed.startsWith("W/")
                || trimmed.startsWith("w/")
                || !STRONG_ETAG_PATTERN.matcher(trimmed).matches()) {
            throw new AuthzException(
                    400,
                    "INVALID_PRECONDITION_HEADER",
                    "NONE",
                    "Header If-Match không hợp lệ",
                    "If-Match phải là một strong ETag hợp lệ (không chấp nhận '*' hoặc weak ETag W/).");
        }
        return trimmed;
    }

    public void verifyIfMatch(String headerValue, String currentEtag) {
        String expected = requireStrongIfMatch(headerValue);
        if (currentEtag == null
                || !MessageDigest.isEqual(
                        expected.getBytes(StandardCharsets.UTF_8),
                        currentEtag.getBytes(StandardCharsets.UTF_8))) {
            throw etagMismatch();
        }
    }

    public static AuthzException etagMismatch() {
        return new AuthzException(
                412,
                "ETAG_MISMATCH",
                "NONE",
                "Phiên bản dữ liệu đã thay đổi",
                "Dữ liệu đã được cập nhật bởi thao tác khác. Vui lòng tải lại bản mới nhất.");
    }

    public static AuthzException notFound(String detail) {
        return new AuthzException(404, "RESOURCE_NOT_FOUND", "NONE", "Không tìm thấy tài nguyên", detail);
    }

    public String requireReason(String rawReason) {
        if (rawReason == null) {
            throw AuthzException.validation(
                    "Lý do thao tác là bắt buộc.",
                    List.of(new FieldError("reason", "Vui lòng nhập lý do từ 5 đến 500 ký tự.", "VALIDATION_ERROR")));
        }
        String trimmed = rawReason.trim();
        if (trimmed.length() < MIN_REASON_LENGTH || trimmed.length() > MAX_REASON_LENGTH || trimmed.indexOf('\0') >= 0) {
            throw AuthzException.validation(
                    "Lý do thao tác phải dài từ 5 đến 500 ký tự sau khi bỏ khoảng trắng đầu cuối.",
                    List.of(new FieldError("reason", "Lý do phải từ 5 đến 500 ký tự.", "VALIDATION_ERROR")));
        }
        return trimmed;
    }

    UUID requireBatchRequestId(String key) {
        if (!UUID_V4_LOWERCASE.matcher(key).matches()) {
            throw UserAdminDtos.invalid("requestId");
        }
        return UUID.fromString(key);
    }

    public UUID requireIdempotencyKey(String headerValue) {
        if (headerValue == null || !UUID_V4_LOWERCASE.matcher(headerValue.trim()).matches()) {
            throw AuthzException.validation(
                    "Header Idempotency-Key bắt buộc là UUID v4 chữ thường.",
                    List.of(new FieldError(
                            "Idempotency-Key",
                            "Idempotency-Key phải đúng định dạng UUID v4 chữ thường.",
                            "VALIDATION_ERROR")));
        }
        return UUID.fromString(headerValue.trim());
    }

    public String computeRequestFingerprint(
            String method,
            String pathTemplate,
            Map<String, String> actualPathIds,
            Map<String, String> queryParams,
            Object normalizedBody) {
        var envelope = new LinkedHashMap<String, Object>();
        envelope.put("method", method == null ? "" : method.toUpperCase());
        envelope.put("pathTemplate", pathTemplate == null ? "" : pathTemplate);
        envelope.put("pathIds", actualPathIds == null ? Map.of() : new TreeMap<>(actualPathIds));
        envelope.put("query", queryParams == null ? Map.of() : new TreeMap<>(queryParams));
        envelope.put("body", normalizedBody);
        byte[] digest = sha256(toCanonicalJson(envelope).getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(digest);
    }

    public ObjectNode parseStrictObject(String rawJson, Set<String> allowedFields) {
        if (rawJson == null || rawJson.isBlank()) {
            throw AuthzException.validation(
                    "Nội dung yêu cầu JSON không được rỗng.",
                    List.of(new FieldError("body", "Thiếu dữ liệu JSON hợp lệ.", "VALIDATION_ERROR")));
        }
        JsonNode root;
        try {
            root = strictReader.readTree(rawJson);
        } catch (JsonProcessingException ex) {
            throw AuthzException.validation(
                    "Dữ liệu JSON không hợp lệ hoặc có trường trùng lặp.",
                    List.of(new FieldError("body", "Cú pháp JSON không hợp lệ.", "VALIDATION_ERROR")));
        }
        if (root == null || !root.isObject()) {
            throw AuthzException.validation(
                    "Nội dung yêu cầu phải là một JSON object.",
                    List.of(new FieldError("body", "Yêu cầu phải là JSON object.", "VALIDATION_ERROR")));
        }
        var objectNode = (ObjectNode) root;
        var unknownErrors = new ArrayList<FieldError>();
        objectNode.fieldNames().forEachRemaining(field -> {
            if (!allowedFields.contains(field)) {
                unknownErrors.add(new FieldError(field, "Trường không được hỗ trợ.", "VALIDATION_ERROR"));
            }
        });
        if (!unknownErrors.isEmpty()) {
            throw AuthzException.validation("Yêu cầu chứa trường không hợp lệ.", unknownErrors);
        }
        return objectNode;
    }

    public String requireFullName(String rawName) {
        if (rawName == null) {
            throw AuthzException.validation(
                    "Họ tên là bắt buộc.",
                    List.of(new FieldError("fullName", "Họ tên không được để trống.", "VALIDATION_ERROR")));
        }
        String trimmed = rawName.trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_FULL_NAME_LENGTH || trimmed.indexOf('\0') >= 0) {
            throw AuthzException.validation(
                    "Họ tên không hợp lệ.",
                    List.of(new FieldError("fullName", "Họ tên phải dài từ 1 đến 512 ký tự.", "VALIDATION_ERROR")));
        }
        return trimmed;
    }

    public String requireNormalizedEmail(String rawEmail) {
        if (rawEmail == null) {
            return null;
        }
        String trimmed = rawEmail.trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_EMAIL_LENGTH) {
            throw AuthzException.validation(
                    "Email không hợp lệ.",
                    List.of(new FieldError("email", "Địa chỉ email không đúng định dạng hoặc vượt quá 254 ký tự.", "VALIDATION_ERROR")));
        }
        try {
            return CaDutClient.email(trimmed);
        } catch (CaFailure ex) {
            throw AuthzException.validation(
                    "Địa chỉ email không đúng quy chuẩn ký số CTSV.",
                    List.of(new FieldError("email", "Địa chỉ email không đúng định dạng.", "VALIDATION_ERROR")));
        }
    }

    public long parsePositiveId(String raw, String fieldName) {
        if (raw == null || raw.isBlank()) {
            throw AuthzException.validation(
                    "Thiếu mã định danh " + fieldName + ".",
                    List.of(new FieldError(fieldName, "Mã định danh là bắt buộc.", "VALIDATION_ERROR")));
        }
        try {
            long value = Long.parseLong(raw.trim());
            if (value <= 0) {
                throw new NumberFormatException("Non-positive ID");
            }
            return value;
        } catch (NumberFormatException ex) {
            throw AuthzException.validation(
                    "Mã định danh " + fieldName + " không hợp lệ.",
                    List.of(new FieldError(fieldName, "Mã định danh phải là số nguyên dương.", "VALIDATION_ERROR")));
        }
    }

    public UUID parseUuid(String raw, String fieldName) {
        if (raw == null || raw.isBlank()) {
            throw AuthzException.validation(
                    "Thiếu UUID " + fieldName + ".",
                    List.of(new FieldError(fieldName, "Giá trị UUID là bắt buộc.", "VALIDATION_ERROR")));
        }
        try {
            var id = UUID.fromString(raw.trim());
            if (!id.toString().equalsIgnoreCase(raw.trim())) {
                throw new IllegalArgumentException();
            }
            return id;
        } catch (IllegalArgumentException ex) {
            throw AuthzException.validation(
                    "Giá trị " + fieldName + " không đúng định dạng UUID.",
                    List.of(new FieldError(fieldName, "Định dạng UUID không hợp lệ.", "VALIDATION_ERROR")));
        }
    }

    public Instant parseInstant(String raw, String fieldName) {
        if (raw == null || raw.isBlank()) {
            throw AuthzException.validation(
                    "Thiếu mốc thời gian " + fieldName + ".",
                    List.of(new FieldError(fieldName, "Mốc thời gian ISO-8601 UTC là bắt buộc.", "VALIDATION_ERROR")));
        }
        Instant parsed;
        try {
            parsed = Instant.parse(raw.trim());
        } catch (DateTimeParseException ex) {
            try {
                parsed = OffsetDateTime.parse(raw.trim()).toInstant();
            } catch (DateTimeParseException ex2) {
                throw AuthzException.validation(
                        "Mốc thời gian " + fieldName + " không đúng chuẩn ISO-8601 UTC.",
                        List.of(new FieldError(fieldName, "Định dạng thời gian không hợp lệ.", "VALIDATION_ERROR")));
            }
        }
        if (parsed.isBefore(MIN_SQL_DATETIMEOFFSET) || parsed.isAfter(MAX_SQL_DATETIMEOFFSET)) {
            throw AuthzException.validation(
                    "Mốc thời gian " + fieldName + " vượt ngoài phạm vi hỗ trợ (0001-01-01 đến 9999-12-31).",
                    List.of(new FieldError(fieldName, "Mốc thời gian vượt ngoài dải 0001..9999.", "VALIDATION_ERROR")));
        }
        return parsed;
    }

    public Integer parseOptionalIntParam(String raw, String fieldName) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ex) {
            throw AuthzException.validation(
                    "Tham số " + fieldName + " phải là số nguyên.",
                    List.of(new FieldError(fieldName, fieldName + " không phải số nguyên hợp lệ.", "VALIDATION_ERROR")));
        }
    }

    public Boolean parseOptionalBooleanParam(String raw, String fieldName) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.trim().toLowerCase();
        if ("true".equals(normalized)) {
            return Boolean.TRUE;
        }
        if ("false".equals(normalized)) {
            return Boolean.FALSE;
        }
        throw AuthzException.validation(
                "Tham số " + fieldName + " phải là true hoặc false.",
                List.of(new FieldError(fieldName, fieldName + " chỉ nhận true hoặc false.", "VALIDATION_ERROR")));
    }

    public String requireTextField(ObjectNode node, String fieldName) {
        var child = node.get(fieldName);
        if (child == null || !child.isTextual()) {
            throw AuthzException.validation(
                    "Trường " + fieldName + " phải là chuỗi hợp lệ.",
                    List.of(new FieldError(fieldName, "Trường " + fieldName + " là bắt buộc.", "VALIDATION_ERROR")));
        }
        return child.asText();
    }

    public String optionalTextField(ObjectNode node, String fieldName) {
        var child = node.get(fieldName);
        if (child == null || child.isNull()) {
            return null;
        }
        if (!child.isTextual()) {
            throw AuthzException.validation(
                    "Trường " + fieldName + " phải là chuỗi.",
                    List.of(new FieldError(fieldName, "Kiểu dữ liệu không hợp lệ.", "VALIDATION_ERROR")));
        }
        return child.asText();
    }

    public Boolean requireBooleanField(ObjectNode node, String fieldName) {
        var child = node.get(fieldName);
        if (child == null || !child.isBoolean()) {
            throw AuthzException.validation(
                    "Trường " + fieldName + " phải là boolean.",
                    List.of(new FieldError(fieldName, fieldName + " phải là true hoặc false.", "VALIDATION_ERROR")));
        }
        return child.asBoolean();
    }

    public Boolean optionalBooleanField(ObjectNode node, String fieldName) {
        var child = node.get(fieldName);
        if (child == null || child.isNull()) {
            return null;
        }
        if (!child.isBoolean()) {
            throw AuthzException.validation(
                    "Trường " + fieldName + " phải là boolean.",
                    List.of(new FieldError(fieldName, "Kiểu dữ liệu phải là true/false.", "VALIDATION_ERROR")));
        }
        return child.asBoolean();
    }

    public List<String> parseStringListField(ObjectNode node, String fieldName, boolean required) {
        var child = node.get(fieldName);
        if (child == null || child.isNull()) {
            if (required) {
                throw AuthzException.validation(
                        "Thiếu mảng " + fieldName + ".",
                        List.of(new FieldError(fieldName, "Mảng " + fieldName + " là bắt buộc.", "VALIDATION_ERROR")));
            }
            return List.of();
        }
        if (!child.isArray()) {
            throw AuthzException.validation(
                    "Trường " + fieldName + " phải là mảng chuỗi.",
                    List.of(new FieldError(fieldName, "Kiểu dữ liệu phải là mảng chuỗi.", "VALIDATION_ERROR")));
        }
        var items = new ArrayList<String>(child.size());
        for (var element : child) {
            if (element == null || !element.isTextual() || element.asText().isBlank()) {
                throw AuthzException.validation(
                        "Phần tử trong " + fieldName + " phải là chuỗi không rỗng.",
                        List.of(new FieldError(fieldName, "Phần tử mảng không hợp lệ.", "VALIDATION_ERROR")));
            }
            items.add(element.asText().trim());
        }
        return List.copyOf(items);
    }

    public GrantModuleCode parseOptionalModule(String raw, String fieldName) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        var parsed = GrantModuleCode.fromCode(raw.trim());
        if (parsed == null) {
            throw AuthzException.validation(
                    "Mã phân hệ " + fieldName + " không hợp lệ.",
                    List.of(new FieldError(fieldName, "Mã phân hệ không hợp lệ.", "VALIDATION_ERROR")));
        }
        return parsed;
    }

    public GrantModuleCode requireGrantModule(String raw, boolean unprocessable) {
        var parsed = GrantModuleCode.fromCode(raw == null ? null : raw.trim());
        if (parsed == null) {
            if (unprocessable) {
                throw AuthzException.unprocessable(
                        "SCOPE_CEILING_VIOLATION",
                        "Phân hệ không hợp lệ",
                        "Mã phân hệ không thuộc danh mục phân hệ được hỗ trợ.",
                        List.of(new FieldError("moduleCode", "Phân hệ không hợp lệ.", "SCOPE_CEILING_VIOLATION")));
            }
            throw AuthzException.validation(
                    "Mã phân hệ moduleCode không hợp lệ.",
                    List.of(new FieldError("moduleCode", "Mã phân hệ không hợp lệ.", "VALIDATION_ERROR")));
        }
        return parsed;
    }

    public List<String> normalizePermissionCodes(List<String> raw, String fieldName) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        var sorted = new TreeSet<String>();
        for (String code : raw) {
            if (code == null || code.isBlank()) {
                throw AuthzException.validation(
                        "Danh sách mã quyền chứa phần tử rỗng.",
                        List.of(new FieldError(fieldName, "Mã quyền không được rỗng.", "VALIDATION_ERROR")));
            }
            sorted.add(code.trim());
        }
        return List.copyOf(sorted);
    }

    /** Escapes literal LIKE characters and appends trailing '%' for prefix search (no leading wildcard). */
    public String escapeLikePrefix(String keyword) {
        if (keyword == null) {
            return null;
        }
        String trimmed = keyword.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed
                .replace("~", "~~")
                .replace("%", "~%")
                .replace("_", "~_")
                .replace("[", "~[")
                + "%";
    }

    public int parsePage(Integer page) {
        if (page == null) {
            return 0;
        }
        if (page < 0) {
            throw AuthzException.validation(
                    "Chỉ số trang không được âm.",
                    List.of(new FieldError("page", "page phải lớn hơn hoặc bằng 0.", "VALIDATION_ERROR")));
        }
        return page;
    }

    public int parseSize(Integer size) {
        if (size == null) {
            return DEFAULT_PAGE_SIZE;
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw AuthzException.validation(
                    "Kích thước trang phải trong khoảng 1..100.",
                    List.of(new FieldError("size", "size phải nằm trong khoảng 1 đến 100.", "VALIDATION_ERROR")));
        }
        return size;
    }

    public OffsetPage toOffsetPage(int page, int size, long totalElements) {
        int totalPages = totalElements == 0 ? 0 : (int) ((totalElements + size - 1) / size);
        return new OffsetPage(page, size, totalElements, totalPages);
    }

    /**
     * Resolves a mandatory bounded audit query window (<= 90 days) even when from or to is omitted,
     * preventing full-table scans on dbo.nhat_ky_phan_quyen.
     */
    public AuditWindow resolveAuditWindow(Instant from, Instant to, Instant now) {
        Instant effectiveTo = to != null ? to : now;
        Instant effectiveFrom = from != null ? from : effectiveTo.minus(MAX_AUDIT_WINDOW);
        if (effectiveFrom.isAfter(effectiveTo)) {
            throw AuthzException.validation(
                    "Thời điểm bắt đầu phải nhỏ hơn hoặc bằng thời điểm kết thúc.",
                    List.of(new FieldError("from", "from phải nhỏ hơn hoặc bằng to.", "VALIDATION_ERROR")));
        }
        if (Duration.between(effectiveFrom, effectiveTo).compareTo(MAX_AUDIT_WINDOW) > 0) {
            throw AuthzException.validation(
                    "Khoảng tra cứu nhật ký tối đa 90 ngày mỗi lượt.",
                    List.of(new FieldError("to", "Khoảng thời gian tra cứu không vượt quá 90 ngày.", "VALIDATION_ERROR")));
        }
        return new AuditWindow(effectiveFrom, effectiveTo);
    }

    String toCanonicalJson(Object value) {
        try {
            return canonicalMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize canonical JSON", ex);
        }
    }

    JsonNode valueToCanonicalTree(Object value) {
        return canonicalMapper.valueToTree(value);
    }

    <T> T readStrictValue(String rawJson, Class<T> type) throws JsonProcessingException {
        return strictReader.readValue(rawJson, type);
    }

    <T> T treeToStrictValue(JsonNode node, Class<T> type) throws JsonProcessingException {
        return strictReader.treeToValue(node, type);
    }

    private static byte[] sha256(byte[] input) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(input);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
