package pbl6.ctsv.foundation.sync;

import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.util.Locale;
import java.util.Set;

/** Structured SYNC_* exceptions, resource status classification, and secret-safe error sanitization. */
public final class SyncErrors {

    private static final int MAX_CODE_LENGTH = 64;
    private static final int MAX_DETAIL_LENGTH = 500;

    private static final Set<String> ACTION_REQUIRED_CODES = Set.of(
            "SOURCE_EPOCH_CHANGED",
            "SOURCE_LINEAGE_INVALID",
            "FULL_SYNC_REQUIRED",
            "BASELINE_CONFIRMATION_REQUIRED",
            "BASELINE_CONFIRMATION_SCOPE_CHANGED",
            "NORMALIZATION_FAILED",
            "PARENT_MISSING",
            "INVALID_SERVICE_KEY",
            "SERVICE_FORBIDDEN",
            "EXPORT_LIMIT_EXCEEDED",
            "INVALID_REQUEST",
            "SYNC_SOURCE_NOT_OPEN");

    private static final Set<String> TRANSIENT_CODES = Set.of(
            "SOURCE_UNAVAILABLE",
            "EXPORT_CAPACITY_EXCEEDED",
            "EXPORT_EXPIRED",
            "INTERRUPTED",
            "STALE_WORKER",
            "SYNC_NOT_READY",
            "SYNC_BUSY",
            "SYNC_SCOPE_OVERLAP",
            "SYNC_READER_BUSY",
            "SYNC_PROVIDER_UNAVAILABLE",
            "PARENT_FAILED");

    private SyncErrors() {}

    public enum ResourceStatus {
        SOURCE_UNOPENED,
        UNINITIALIZED,
        RUNNING,
        READY,
        TRANSIENT_ERROR,
        ACTION_REQUIRED
    }

    public record Classified(String code, String detail, ResourceStatus status) {}

    public static final class SyncException extends RuntimeException {
        private final int httpStatus;
        private final String errorCode;

        public SyncException(int httpStatus, String errorCode, String detail) {
            super(sanitizeDetail(detail));
            this.httpStatus = httpStatus;
            this.errorCode = sanitizeCode(errorCode);
        }

        public SyncException(int httpStatus, String errorCode, String detail, Throwable cause) {
            super(sanitizeDetail(detail), cause);
            this.httpStatus = httpStatus;
            this.errorCode = sanitizeCode(errorCode);
        }

        public int httpStatus() {
            return httpStatus;
        }

        public String errorCode() {
            return errorCode;
        }
    }

    public static SyncException validation(String detail) {
        return new SyncException(400, "VALIDATION_ERROR", detail);
    }

    public static SyncException notFound(String detail) {
        return new SyncException(404, "RESOURCE_NOT_FOUND", detail);
    }

    public static SyncException scopeOverlap(String detail) {
        return new SyncException(409, "SYNC_SCOPE_OVERLAP", detail);
    }

    public static SyncException parentNotReady(String detail) {
        return new SyncException(409, "SYNC_PARENT_NOT_READY", detail);
    }

    public static SyncException groupNotRetryable(String detail) {
        return new SyncException(409, "SYNC_GROUP_NOT_RETRYABLE", detail);
    }

    public static SyncException sourceNotOpen(String detail) {
        return new SyncException(409, "SYNC_SOURCE_NOT_OPEN", detail);
    }

    public static SyncException readerBusy(String detail) {
        return new SyncException(409, "SYNC_READER_BUSY", detail);
    }

    public static SyncException syncInProgress(String detail) {
        return new SyncException(503, "SYNC_IN_PROGRESS", detail);
    }

    public static SyncException baselineRequired(String detail) {
        return new SyncException(503, "SYNC_BASELINE_REQUIRED", detail);
    }

    public static SyncException dataInconsistent(String detail) {
        return new SyncException(503, "SYNC_DATA_INCONSISTENT", detail);
    }

    public static SyncException epochMismatch(String detail) {
        return new SyncException(503, "SYNC_EPOCH_MISMATCH", detail);
    }

    public static SyncException providerUnavailable(String detail, Throwable cause) {
        return new SyncException(503, "SYNC_PROVIDER_UNAVAILABLE", detail, cause);
    }

    /** The resource lease has already handled this attempt, even when its audit transaction failed. */
    static final class AttemptFailure extends IllegalStateException {
        AttemptFailure(String message, Throwable cause) {
            super(message, cause);
        }
    }

    public static Classified classify(Throwable error) {
        if (error instanceof AttemptFailure handled) {
            return classify(handled.getCause());
        }
        if (error == null) {
            return new Classified(
                    "SYNC_PROVIDER_UNAVAILABLE",
                    defaultDetail("SYNC_PROVIDER_UNAVAILABLE"),
                    ResourceStatus.TRANSIENT_ERROR);
        }
        if (error instanceof SyncException sync) {
            return classifyCode(sync.errorCode(), sync.getMessage());
        }
        if (error instanceof CtHttpClient.RemoteFailure remote) {
            String code = remote.code != null && !remote.code.isBlank()
                    ? remote.code
                    : "SOURCE_UNAVAILABLE";
            return classifyCode(code, null);
        }
        if (error instanceof InterruptedException || hasCause(error, InterruptedException.class)) {
            return classifyCode("INTERRUPTED", null);
        }
        if (error instanceof IllegalArgumentException
                || hasCause(error, SQLIntegrityConstraintViolationException.class)) {
            return classifyCode("NORMALIZATION_FAILED", null);
        }
        if (error instanceof SQLException || hasCause(error, SQLException.class)) {
            return classifyCode("SYNC_PROVIDER_UNAVAILABLE", null);
        }
        String message = error.getMessage();
        if (message != null) {
            if ("Sync interrupted".equals(message) || "SIS request interrupted".equals(message)) {
                return classifyCode("INTERRUPTED", null);
            }
            if (message.startsWith("FK_MAPPING_REQUIRED")) {
                return classifyCode("PARENT_MISSING", null);
            }
            if (message.contains("AMBIGUOUS_SOURCE_MAPPING")) {
                return classifyCode("NORMALIZATION_FAILED", null);
            }
            String token = message.trim();
            if (ACTION_REQUIRED_CODES.contains(token) || TRANSIENT_CODES.contains(token)) {
                return classifyCode(token, null);
            }
        }
        return classifyCode("SYNC_PROVIDER_UNAVAILABLE", null);
    }

    public static Classified classifyCode(String rawCode, String safeDetailOverride) {
        String code = sanitizeCode(rawCode);
        ResourceStatus status = statusForErrorCode(code);
        String detail = safeDetailOverride != null && !safeDetailOverride.isBlank()
                ? sanitizeDetail(safeDetailOverride)
                : defaultDetail(code);
        return new Classified(code, detail, status);
    }

    public static ResourceStatus statusForErrorCode(String rawCode) {
        String code = sanitizeCode(rawCode);
        if (ACTION_REQUIRED_CODES.contains(code)) {
            return ResourceStatus.ACTION_REQUIRED;
        }
        if (TRANSIENT_CODES.contains(code)) {
            return ResourceStatus.TRANSIENT_ERROR;
        }
        return ResourceStatus.ACTION_REQUIRED;
    }

    public static String defaultDetail(String code) {
        return switch (sanitizeCode(code)) {
            case "SOURCE_EPOCH_CHANGED" ->
                    "Thế hệ dữ liệu nguồn Đào tạo (source_epoch) đã thay đổi; cần kiểm tra và xác nhận lại baseline.";
            case "SOURCE_LINEAGE_INVALID" ->
                    "Mốc phiên bản nguồn Đào tạo không hợp lệ so với checkpoint đã lưu.";
            case "FULL_SYNC_REQUIRED" ->
                    "Nguồn Đào tạo yêu cầu đồng bộ toàn bộ tài nguyên thay cho đồng bộ tăng dần.";
            case "BASELINE_CONFIRMATION_REQUIRED", "BASELINE_CONFIRMATION_SCOPE_CHANGED" ->
                    "Bảng đích đã có dữ liệu ánh xạ nhưng chưa có checkpoint hoàn tất; cần xác nhận baseline.";
            case "NORMALIZATION_FAILED" ->
                    "Dữ liệu từ nguồn Đào tạo vi phạm schema, kiểu dữ liệu hoặc chuẩn hóa phía CTSV.";
            case "PARENT_MISSING" ->
                    "Thiếu bản ghi cha sạch cùng thế hệ nguồn khi ánh xạ khóa ngoại.";
            case "PARENT_FAILED" ->
                    "Bỏ qua do tài nguyên cha phụ thuộc trong cùng nhóm đồng bộ thất bại.";
            case "EXPORT_CAPACITY_EXCEEDED" ->
                    "Nguồn Đào tạo tạm hết dung lượng xuất; có thể chạy lại sau.";
            case "EXPORT_EXPIRED" ->
                    "Phiên xuất dữ liệu từ nguồn Đào tạo đã hết hạn trước khi đọc xong; có thể chạy lại.";
            case "SOURCE_UNAVAILABLE", "SYNC_NOT_READY" ->
                    "Nguồn Đào tạo tạm thời không sẵn sàng hoặc bị gián đoạn kết nối.";
            case "INTERRUPTED" ->
                    "Lượt đồng bộ bị gián đoạn giữa chừng; cần chạy lại để phục hồi.";
            case "STALE_WORKER" ->
                    "Worker đồng bộ mất khóa sở hữu hoặc đã bị thay thế bởi phiên mới.";
            case "SYNC_BUSY", "SYNC_SCOPE_OVERLAP" ->
                    "Tài nguyên đang có lượt hoặc nhóm đồng bộ khác hoạt động.";
            case "SYNC_READER_BUSY" ->
                    "Đường đọc nhất quán đang giữ cổng đọc vượt quá thời gian chờ cấu hình.";
            case "INVALID_SERVICE_KEY", "SERVICE_FORBIDDEN" ->
                    "Thông tin xác thực hoặc phạm vi cấp phép gọi API nguồn Đào tạo không hợp lệ.";
            case "EXPORT_LIMIT_EXCEEDED" ->
                    "Số bản ghi nguồn vượt ngưỡng xuất cấu hình; cần rà soát hạn mức.";
            default -> "Đồng bộ gặp lỗi kỹ thuật; kiểm tra nhật ký vận hành để xử lý.";
        };
    }

    /** Legacy ledger rows may contain provider text even in a field intended for a code. */
    static String publicCode(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String code = sanitizeCode(raw);
        return ACTION_REQUIRED_CODES.contains(code) || TRANSIENT_CODES.contains(code)
                ? code : "SYNC_PROVIDER_UNAVAILABLE";
    }

    public static String sanitizeCode(String rawCode) {
        if (rawCode == null || rawCode.isBlank()) {
            return "SYNC_PROVIDER_UNAVAILABLE";
        }
        String upper = rawCode.trim().toUpperCase(Locale.ROOT);
        if (!upper.matches("[A-Z0-9_]{1,64}")) {
            return "SYNC_PROVIDER_UNAVAILABLE";
        }
        return upper.length() <= MAX_CODE_LENGTH ? upper : upper.substring(0, MAX_CODE_LENGTH);
    }

    public static String sanitizeDetail(String detail) {
        if (detail == null || detail.isBlank()) {
            return defaultDetail("SYNC_PROVIDER_UNAVAILABLE");
        }
        String cleaned = detail.replace('\0', ' ').replace('\r', ' ').replace('\n', ' ').trim();
        return cleaned.length() <= MAX_DETAIL_LENGTH ? cleaned : cleaned.substring(0, MAX_DETAIL_LENGTH);
    }

    private static boolean hasCause(Throwable error, Class<? extends Throwable> type) {
        Throwable cursor = error;
        while (cursor != null) {
            if (type.isInstance(cursor)) {
                return true;
            }
            cursor = cursor.getCause();
        }
        return false;
    }
}
