package pbl6.ctsv.drl.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.ReadUnavailable;

@RestControllerAdvice(basePackages = "pbl6.ctsv.drl")
public final class DrlProblemAdvice {

    private static final Logger LOG = LoggerFactory.getLogger(DrlProblemAdvice.class);
    private static final String TYPE_PREFIX = "https://ctsv.dut.udn.vn/errors/";
    private static final String NO_AUTHZ_ACTION = "NONE";
    private static final String SQL_SERVER_EXCEPTION = "com.microsoft.sqlserver.jdbc.SQLServerException";

    /** Translate an exception only at the boundary of a failed DRL write, after transaction rollback. */
    public static Problem rejectedWrite(RuntimeException failure) {
        Objects.requireNonNull(failure, "failure");
        return findSqlRejection(failure)
                .map(error -> new Problem(error.status, error.publicCode, NO_AUTHZ_ACTION,
                        error.title(), error.detail, error.errors(), failure))
                .orElseGet(() -> internalError(failure));
    }

    private static Problem internalError(RuntimeException failure) {
        return new Problem(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", NO_AUTHZ_ACTION,
                "Lỗi hệ thống", "Không thể thực hiện thao tác.", List.of(), failure);
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    ResponseEntity<ProblemDetail> databaseFailure(RuntimeException failure, HttpServletRequest request,
                                                  HttpServletResponse response) {
        return handle(internalError(failure), request, response);
    }

    public static Problem notFound() {
        return new Problem(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", NO_AUTHZ_ACTION,
                "Không tìm thấy đối tượng", "Không tìm thấy đối tượng được yêu cầu.", List.of(), null);
    }

    public static Problem invalidField(String field, String message) {
        return invalid("FIELD", field, "VALIDATION_ERROR", message);
    }

    public static Problem invalidRequest(String message) {
        return invalid("REQUEST", "request", "VALIDATION_ERROR", message);
    }

    public static Problem roundConflict(String code, String detail) {
        return new Problem(HttpStatus.CONFLICT, code, NO_AUTHZ_ACTION,
                "Trạng thái không hợp lệ", detail, List.of(), null);
    }

    public static Problem reassignmentBlocked(String field, String reason) {
        String detail = "Không thể thay người ở vị trí này do trạng thái ký hồ sơ.";
        return new Problem(HttpStatus.CONFLICT, "DRL_REASSIGNMENT_BLOCKED", NO_AUTHZ_ACTION,
                "Không thể thay người", detail, List.of(new ErrorLocation("FIELD", field, reason, detail)), null);
    }

    public static Problem emptyRound() {
        return new Problem(HttpStatus.UNPROCESSABLE_ENTITY, "DRL_ROUND_EMPTY", NO_AUTHZ_ACTION,
                "Đợt chưa có sinh viên", "Cần thêm ít nhất một sinh viên trước khi mở đợt.", List.of(), null);
    }

    public static Problem noChange() {
        return new Problem(HttpStatus.UNPROCESSABLE_ENTITY, "DRL_NO_CHANGE", NO_AUTHZ_ACTION,
                "Dữ liệu không thay đổi", "Các giá trị gửi lên trùng với dữ liệu hiện tại.", List.of(), null);
    }

    public static Problem syncUnavailable(ReadUnavailable failure) {
        return new Problem(HttpStatus.SERVICE_UNAVAILABLE, failure.errorCode(), NO_AUTHZ_ACTION,
                "Dữ liệu đồng bộ chưa sẵn sàng", "Vui lòng thử lại khi dữ liệu nguồn sẵn sàng.", List.of(), failure);
    }

    public static Problem invalidParent(String field) {
        return invalid("FIELD", field, "DRL_GUIDANCE_PARENT_INVALID",
                "Dòng hướng dẫn phải liên kết với tiêu chí chấm cùng nhóm.");
    }

    private static Problem invalid(String scope, String field, String code, String message) {
        return new Problem(HttpStatus.BAD_REQUEST, code, NO_AUTHZ_ACTION, "Dữ liệu không hợp lệ", message,
                List.of(new ErrorLocation(scope, field, code, message)), null);
    }

    public static Problem payloadTooLarge() {
        return new Problem(HttpStatus.PAYLOAD_TOO_LARGE, "PAYLOAD_TOO_LARGE", NO_AUTHZ_ACTION,
                "Dữ liệu quá lớn", "Biểu mẫu không được vượt quá 1 MiB.", List.of(), null);
    }

    static Problem unsupportedMediaType() {
        return new Problem(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE", NO_AUTHZ_ACTION,
                "Định dạng không hỗ trợ", "Cần gửi dữ liệu JSON mã hóa UTF-8.", List.of(), null);
    }

    static Problem roundPayloadTooLarge() {
        return new Problem(HttpStatus.PAYLOAD_TOO_LARGE, "PAYLOAD_TOO_LARGE", NO_AUTHZ_ACTION,
                "Dữ liệu quá lớn", "Yêu cầu không được vượt quá 16 KiB.", List.of(), null);
    }

    static Problem rosterPayloadTooLarge() {
        return new Problem(HttpStatus.PAYLOAD_TOO_LARGE, "PAYLOAD_TOO_LARGE", NO_AUTHZ_ACTION,
                "Dữ liệu quá lớn", "Yêu cầu danh sách xét không được vượt quá 4 MiB.", List.of(), null);
    }

    public static Problem invalidRosterAssignments(List<FieldIssue> issues) {
        String code = issues.stream().anyMatch(FieldIssue::missing)
                ? "DRL_ROSTER_ASSIGNMENT_REQUIRED" : "DRL_ROSTER_ASSIGNMENT_INVALID";
        return new Problem(HttpStatus.UNPROCESSABLE_ENTITY, code, NO_AUTHZ_ACTION,
                "Phân công chưa hợp lệ", "Kiểm tra phân công cho lớp hoặc Khoa được nêu.",
                issues.stream().map(issue -> new ErrorLocation("FIELD", issue.field(),
                        issue.missing() ? "DRL_ROSTER_ASSIGNMENT_REQUIRED" : "DRL_ROSTER_ASSIGNMENT_INVALID",
                        issue.message())).toList(), null);
    }

    public record FieldIssue(String field, boolean missing, String message) {}

    public static Problem keyReused() {
        return new Problem(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", NO_AUTHZ_ACTION,
                "Khóa yêu cầu đã được sử dụng", "Khóa này đã được dùng cho nội dung khác.", List.of(), null);
    }

    public static Problem commandInProgress() {
        return new Problem(HttpStatus.CONFLICT, "IDEMPOTENCY_IN_PROGRESS", NO_AUTHZ_ACTION,
                "Yêu cầu đang được xử lý", "Vui lòng chờ lệnh trước hoàn tất.", List.of(), null);
    }

    public static Problem forbidden(AuthorizationDecision decision) {
        if (decision.allowed()) {
            throw new IllegalArgumentException("Expected a Foundation denial decision");
        }
        String detail = switch (decision.reason()) {
            case FEATURE_DISABLED_BY_KILLSWITCH -> "Chức năng hiện đang tạm tắt.";
            case PERMISSION_REVOKED_OR_CHANGED -> "Quyền thao tác của tài khoản đã thay đổi.";
            default -> "Tài khoản không có quyền thực hiện thao tác này.";
        };
        return new Problem(HttpStatus.FORBIDDEN, decision.errorCode(), decision.authzAction(),
                "Không thể truy cập", detail, List.of(), null);
    }

    static Problem missingIfMatch() {
        return new Problem(HttpStatus.PRECONDITION_REQUIRED, "PRECONDITION_REQUIRED", NO_AUTHZ_ACTION,
                "Thiếu điều kiện cập nhật", "Cần gửi If-Match của phiên bản đang xem.", List.of(), null);
    }

    static Problem invalidIfMatch() {
        return invalidHeader("If-Match", "INVALID_PRECONDITION_HEADER", "If-Match phải có đúng một strong ETag.");
    }

    public static Problem staleIfMatch() {
        return new Problem(HttpStatus.PRECONDITION_FAILED, "ETAG_MISMATCH", NO_AUTHZ_ACTION,
                "Phiên bản không khớp", "Hãy tải lại đối tượng trước khi thực hiện thao tác.", List.of(), null);
    }

    static Problem invalidIdempotencyKey() {
        return invalidHeader("Idempotency-Key", "VALIDATION_ERROR", "Idempotency-Key phải là UUID v4 chữ thường.");
    }

    private static Problem invalidHeader(String field, String code, String detail) {
        return new Problem(HttpStatus.BAD_REQUEST, code, NO_AUTHZ_ACTION, "Header không hợp lệ", detail,
                List.of(new ErrorLocation("FIELD", field, code, detail)), null);
    }

    @ExceptionHandler(Problem.class)
    ResponseEntity<ProblemDetail> handle(Problem failure, HttpServletRequest request, HttpServletResponse response) {
        var body = ProblemDetail.forStatusAndDetail(failure.status, failure.getMessage());
        body.setType(URI.create(TYPE_PREFIX + failure.errorCode.toLowerCase(Locale.ROOT).replace('_', '-')));
        body.setTitle(failure.title);
        body.setInstance(instancePath(request));
        body.setProperty("errorCode", failure.errorCode);
        body.setProperty("authzAction", failure.authzAction);
        String traceId = "tr-" + UUID.randomUUID();
        body.setProperty("traceId", traceId);
        body.setProperty("timestamp", Instant.now().truncatedTo(ChronoUnit.SECONDS).toString());
        body.setProperty("errors", failure.errors);
        if (failure.status == HttpStatus.INTERNAL_SERVER_ERROR) {
            LOG.error("DRL request failed traceId={} cause={}", traceId,
                    failure.getCause().getClass().getSimpleName());
        }

        boolean variesByAuthorization = response.getHeaders(HttpHeaders.VARY).stream()
                .flatMap(value -> Arrays.stream(value.split(",")))
                .map(String::trim)
                .anyMatch(HttpHeaders.AUTHORIZATION::equalsIgnoreCase);
        if (!variesByAuthorization) {
            response.addHeader(HttpHeaders.VARY, HttpHeaders.AUTHORIZATION);
        }
        return ResponseEntity.status(failure.status)
                .header(HttpHeaders.CACHE_CONTROL, "no-store, private")
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(body);
    }

    private static URI instancePath(HttpServletRequest request) {
        try {
            return URI.create(request.getRequestURI());
        } catch (IllegalArgumentException ex) {
            return URI.create("/");
        }
    }

    private static Optional<SqlRejection> findSqlRejection(RuntimeException failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql) {
                for (SQLException entry = sql; entry != null; entry = entry.getNextException()) {
                    var procedure = sqlServerProcedure(entry);
                    if (procedure.isEmpty()) {
                        continue;
                    }
                    var match = SqlRejection.from(entry.getErrorCode(), procedure.get());
                    if (match.isPresent()) {
                        return match;
                    }
                }
            }
        }
        return Optional.empty();
    }

    private static Optional<String> sqlServerProcedure(SQLException failure) {
        Class<?> driverType = failure.getClass();
        if (!SQL_SERVER_EXCEPTION.equals(driverType.getName())) {
            return Optional.empty();
        }
        // The driver is runtime-scoped. Read its structured metadata without interpreting the error message.
        try {
            Object metadata = driverType.getMethod("getSQLServerError").invoke(failure);
            if (metadata == null) {
                return Optional.empty();
            }
            Object name = metadata.getClass().getMethod("getProcedureName").invoke(metadata);
            return name instanceof String procedure ? Optional.of(procedure) : Optional.empty();
        } catch (ReflectiveOperationException failureToReadMetadata) {
            LOG.warn("DRL SQL Server procedure metadata unavailable ({})",
                    failureToReadMetadata.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    public static final class Problem extends RuntimeException {
        private final HttpStatus status;
        private final String errorCode;
        private final String authzAction;
        private final String title;
        private final List<ErrorLocation> errors;

        private Problem(HttpStatus status, String errorCode, String authzAction, String title, String detail,
                        List<ErrorLocation> errors, Throwable cause) {
            super(detail, cause);
            this.status = status;
            this.errorCode = errorCode;
            this.authzAction = authzAction;
            this.title = title;
            this.errors = errors;
        }
    }

    private record ErrorLocation(String scope, String field, String code, String message) {}

    private enum SqlRejection {
        DRL_ROUND_CHANGE_FORBIDDEN(51701, HttpStatus.CONFLICT,
                "Không thể thay đổi đợt ở trạng thái hiện tại.", "TR_RLDot_PhienBan"),
        DRL_ROUND_RATING_SCALE_INVALID(51702, HttpStatus.CONFLICT,
                "Ngưỡng xếp loại của biểu mẫu không hợp lệ.", "TR_RLDot_PhienBan"),
        DRL_PUBLICATION_NOT_READY(51703, HttpStatus.CONFLICT,
                "Đợt chưa đủ điều kiện công bố.", "TR_RLDot_PhienBan"),
        DRL_FORM_IMMUTABLE(51704, HttpStatus.CONFLICT,
                "Không thể sửa phiên bản biểu mẫu đã được bảo vệ.",
                "TR_RLBieuMau_DaGhim", "TR_RLNhomTieuChi_DaGhim", "TR_RLBieuMauCT_Nhom", "TR_RLXepLoai_DaGhim"),
        DRL_GUIDANCE_PARENT_INVALID(51705, HttpStatus.BAD_REQUEST,
                "Dòng hướng dẫn phải liên kết với tiêu chí chấm cùng nhóm.", "TR_RLBieuMauCT_Nhom", "RL_TaoBieuMau"),
        DRL_FACULTY_SCOPE_LOCKED(51706, HttpStatus.CONFLICT,
                "Không thể thay đổi phạm vi của Khoa đã có lớp.", "TR_RLKhoaDot_PhamVi"),
        DRL_CLASS_SCOPE_LOCKED(51707, HttpStatus.CONFLICT,
                "Không thể thay đổi phạm vi của lớp đã có phiếu.", "TR_RLLopDot_PhamVi"),
        DRL_CLASS_ALREADY_IN_ROUND(51708, HttpStatus.CONFLICT,
                "Lớp đã có trong đợt đánh giá.", "TR_RLLopDot_PhamVi"),
        DRL_PUBLISHED_ROSTER_LOCKED(51709, HttpStatus.CONFLICT,
                "Danh sách xét của đợt đã công bố được giữ nguyên.",
                "TR_RLKhoaDot_PhamVi", "TR_RLLopDot_PhamVi", "TR_RLPhieu_PhamVi"),
        DRL_BALLOT_CHANGE_FORBIDDEN(51710, HttpStatus.CONFLICT,
                "Không thể thay đổi thông tin đã cố định trên phiếu.", "TR_RLPhieu_PhamVi"),
        DRL_STUDENT_BALLOT_EXISTS_IN_SEMESTER(51711, HttpStatus.CONFLICT,
                "Sinh viên đã có phiếu trong học kỳ này.", "TR_RLPhieu_PhamVi"),
        DRL_SCORES_CLOSED(51712, HttpStatus.CONFLICT,
                "Điểm đã khóa.", "TR_RLPhieuDiemCT_Diem"),
        DRL_INDIVIDUAL_SCORE_CONFIRMED(51713, HttpStatus.CONFLICT,
                "Không thể sửa điểm cá nhân đã xác nhận.", "TR_RLPhieuDiemCT_Diem"),
        DRL_SCORE_DETAIL_INVALID(51714, HttpStatus.BAD_REQUEST,
                "Có điểm không hợp lệ theo tiêu chí chấm.", "TR_RLPhieuDiemCT_Diem"),
        DRL_SCORE_TOTAL_EXCEEDED(51715, HttpStatus.BAD_REQUEST,
                "Tổng điểm vượt giới hạn của nhóm hoặc phiếu.", "TR_RLPhieuDiemCT_Diem"),
        DRL_DOSSIER_STATE_CONFLICT(51716, HttpStatus.CONFLICT,
                "Trạng thái hồ sơ không cho phép thao tác này.",
                "TR_RLLopDot_HoSo", "TR_RLHopLop_HoSo", "TR_RLPhieu_HoSo", "TR_RLVanBanKy_HoSo"),
        DRL_STUDENT_NOT_CONFIRMED(51717, HttpStatus.CONFLICT,
                "Sinh viên chưa xác nhận tự đánh giá.", "TR_RLPhieuDiemCT_Diem"),
        DRL_CLASS_RESULT_LOCKED(51718, HttpStatus.CONFLICT,
                "Mốc lớp hoặc dữ liệu đã chốt không cho phép thao tác.",
                "TR_RLLopDot_ChotLop", "TR_RLPhieu_HanVaChotLop"),
        DRL_PERSONAL_DEADLINE_CONFLICT(51719, HttpStatus.CONFLICT,
                "Lịch chung hoặc hạn cá nhân không cho phép thao tác.",
                "TR_RLDot_BaoVeLich", "TR_RLLopDot_ChotLop", "TR_RLPhieu_HanVaChotLop"),
        SEALED_FORM_CONFLICT(51725, HttpStatus.CONFLICT, "DRL_FORM_IMMUTABLE",
                "Thao tác không phù hợp với trạng thái niêm phong của biểu mẫu.", List.of(
                        "TR_RLBieuMau_DaGhim", "TR_RLNhomTieuChi_DaGhim", "TR_RLBieuMauCT_Nhom", "TR_RLXepLoai_DaGhim",
                        "TR_RLDot_PhienBan")),
        INVALID_FORM_TREE(51726, HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                "Cây biểu mẫu không hợp lệ.", List.of("RL_TaoBieuMau")),
        DRL_FORM_CODE_EXISTS(51727, HttpStatus.CONFLICT,
                "Mã biểu mẫu đã có phiên bản.", "RL_TaoBieuMau"),
        FORM_SOURCE_NOT_FOUND(51728, HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND",
                "Không tìm thấy phiên bản biểu mẫu nguồn.", List.of("RL_TaoBieuMau"));

        private final int sqlCode;
        private final HttpStatus status;
        private final String publicCode;
        private final String detail;
        private final List<String> sources;

        SqlRejection(int sqlCode, HttpStatus status, String detail, String... sources) {
            this(sqlCode, status, null, detail, List.of(sources));
        }

        SqlRejection(int sqlCode, HttpStatus status, String publicCode, String detail, List<String> sources) {
            this.sqlCode = sqlCode;
            this.status = status;
            this.publicCode = publicCode == null ? name() : publicCode;
            this.detail = detail;
            this.sources = sources;
        }

        private String title() {
            return switch (status) {
                case BAD_REQUEST -> "Dữ liệu không hợp lệ";
                case NOT_FOUND -> "Không tìm thấy đối tượng";
                default -> "Trạng thái không hợp lệ";
            };
        }

        private List<ErrorLocation> errors() {
            return switch (this) {
                case DRL_GUIDANCE_PARENT_INVALID, INVALID_FORM_TREE ->
                        List.of(new ErrorLocation("REQUEST", "request", publicCode, detail));
                case DRL_SCORE_DETAIL_INVALID, DRL_SCORE_TOTAL_EXCEEDED ->
                        List.of(new ErrorLocation("FIELD", "scores", publicCode, detail));
                default -> List.of();
            };
        }

        private static Optional<SqlRejection> from(int code, String procedure) {
            return Arrays.stream(values())
                    .filter(error -> error.sqlCode == code && error.matchesSource(procedure))
                    .findFirst();
        }

        private boolean matchesSource(String procedure) {
            return sources.stream().anyMatch(source ->
                    source.equalsIgnoreCase(procedure) || ("dbo." + source).equalsIgnoreCase(procedure));
        }
    }
}
