package pbl6.ctsv.drl.exception;

import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import com.fasterxml.jackson.annotation.JsonInclude;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.ReadUnavailable;

/** Domain-neutral problem representation and verified SQL error translator for DRL. */
public final class DrlProblem extends RuntimeException {
    private static final Logger LOG = LoggerFactory.getLogger(DrlProblem.class);
    private static final String NO_AUTHZ_ACTION = "NONE";
    private static final String SQL_SERVER_EXCEPTION = "com.microsoft.sqlserver.jdbc.SQLServerException";

    public record FieldIssue(String field, boolean missing, String message) {}

    public record ErrorLocation(String scope, String field, String code, String message,
                                @JsonInclude(JsonInclude.Include.NON_NULL) String ballotId,
                                @JsonInclude(JsonInclude.Include.NON_NULL) String column,
                                @JsonInclude(JsonInclude.Include.NON_NULL) String groupId,
                                @JsonInclude(JsonInclude.Include.NON_NULL) String criterionId) {
        public ErrorLocation(String scope, String field, String code, String message) {
            this(scope, field, code, message, null, null, null, null);
        }
    }

    private final HttpStatus status;
    private final String errorCode;
    private final String authzAction;
    private final String title;
    private final List<ErrorLocation> errors;
    private Boolean replayed;

    public DrlProblem recorded(boolean replayed) {
        this.replayed = replayed;
        return this;
    }

    Boolean replayed() { return replayed; }

    private DrlProblem(HttpStatus status, String errorCode, String authzAction, String title, String detail,
                       List<ErrorLocation> errors, Throwable cause) {
        super(Objects.requireNonNull(detail, "detail"), cause);
        this.status = Objects.requireNonNull(status, "status");
        this.errorCode = Objects.requireNonNull(errorCode, "errorCode");
        this.authzAction = Objects.requireNonNull(authzAction, "authzAction");
        this.title = Objects.requireNonNull(title, "title");
        this.errors = errors == null ? List.of() : List.copyOf(errors);
    }

    public HttpStatus status() {
        return status;
    }

    public String errorCode() {
        return errorCode;
    }

    public String authzAction() {
        return authzAction;
    }

    public String title() {
        return title;
    }

    public List<ErrorLocation> errors() {
        return errors;
    }

    /** Translate an exception only at the boundary of a failed DRL write, after transaction rollback. */
    public static DrlProblem rejectedWrite(RuntimeException failure) {
        return rejectedWrite(failure, false);
    }

    public static DrlProblem rejectedRoundCreate(RuntimeException failure) {
        return rejectedWrite(failure, true);
    }

    private static DrlProblem rejectedWrite(RuntimeException failure, boolean creatingRound) {
        Objects.requireNonNull(failure, "failure");
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (!(cause instanceof SQLException sql)) {
                continue;
            }
            for (SQLException entry = sql; entry != null; entry = entry.getNextException()) {
                if (!SQL_SERVER_EXCEPTION.equals(entry.getClass().getName())) {
                    continue;
                }
                if (duplicateBallot(entry)) {
                    return new DrlProblem(HttpStatus.CONFLICT, "DRL_STUDENT_BALLOT_EXISTS_IN_SEMESTER",
                            NO_AUTHZ_ACTION, "Trạng thái không hợp lệ", "Sinh viên đã có phiếu trong học kỳ này.",
                            List.of(), failure);
                }
                int code = entry.getErrorCode();
                var match = sqlServerProcedure(entry).flatMap(name -> SqlRejection.from(code, name));
                if (match.isPresent()) {
                    return match.get().problem(failure, creatingRound);
                }
            }
        }
        return internalError(failure);
    }

    public static DrlProblem internalError(Throwable failure) {
        return new DrlProblem(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", NO_AUTHZ_ACTION,
                "Lỗi hệ thống", "Không thể thực hiện thao tác.", List.of(), failure);
    }

    /** Preserve the typed status/code from a public dependency without leaking its internal detail. */
    public static DrlProblem publicFailure(int status, String code) {
        return new DrlProblem(HttpStatus.valueOf(status), code, NO_AUTHZ_ACTION, "Không thể thực hiện thao tác",
                "Không thể hoàn tất thao tác. Vui lòng đọc lại trạng thái trước khi thử tiếp.",
                List.of(), null);
    }

    public static DrlProblem notFound() {
        return new DrlProblem(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", NO_AUTHZ_ACTION,
                "Không tìm thấy đối tượng", "Không tìm thấy đối tượng được yêu cầu.", List.of(), null);
    }

    public static DrlProblem invalidField(String field, String message) {
        return invalid("FIELD", field, "VALIDATION_ERROR", message);
    }

    public static DrlProblem scoreRejected(long ballotId, pbl6.ctsv.drl.service.scoring.DrlScoring.Rejected rejected) {
        var errors = rejected.errors().stream().map(issue -> new ErrorLocation(issue.scope().name(), issue.field(),
                issue.code(), issue.message(), Long.toString(ballotId), issue.column().name(),
                issue.groupId(), issue.criterionId())).toList();
        String code = rejected.errors().getFirst().code();
        return new DrlProblem(HttpStatus.BAD_REQUEST, code, NO_AUTHZ_ACTION, "Điểm không hợp lệ",
                "Kiểm tra điểm tại vị trí được nêu.", errors, rejected);
    }

    public static DrlProblem forbiddenState(String code, String detail) {
        return new DrlProblem(HttpStatus.FORBIDDEN, code, NO_AUTHZ_ACTION, "Không thể thực hiện thao tác",
                detail, List.of(), null);
    }

    public static DrlProblem invalidRequest(String message) {
        return invalid("REQUEST", "request", "VALIDATION_ERROR", message);
    }

    public static DrlProblem conflict(String code, String detail) {
        return conflict(code, "Trạng thái không hợp lệ", detail, List.of());
    }

    public static DrlProblem conflict(String code, String title, String detail, List<ErrorLocation> errors) {
        return new DrlProblem(HttpStatus.CONFLICT, code, NO_AUTHZ_ACTION, title, detail, errors, null);
    }

    public static DrlProblem unprocessable(String code, String title, String detail) {
        return unprocessable(code, title, detail, List.of());
    }

    public static DrlProblem unprocessable(String code, String title, String detail, List<ErrorLocation> errors) {
        return new DrlProblem(HttpStatus.UNPROCESSABLE_ENTITY, code, NO_AUTHZ_ACTION, title, detail, errors, null);
    }

    public static DrlProblem reassignmentBlocked(String field, String reason) {
        String detail = "Không thể thay người ở vị trí này do trạng thái ký hồ sơ.";
        return conflict("DRL_REASSIGNMENT_BLOCKED", "Không thể thay người", detail,
                List.of(new ErrorLocation("FIELD", field, reason, detail)));
    }

    public static DrlProblem emptyRound() {
        return unprocessable("DRL_ROUND_EMPTY", "Đợt chưa có sinh viên",
                "Cần thêm ít nhất một sinh viên trước khi mở đợt.");
    }

    public static DrlProblem noChange() {
        return unprocessable("DRL_NO_CHANGE", "Dữ liệu không thay đổi",
                "Các giá trị gửi lên trùng với dữ liệu hiện tại.");
    }

    public static DrlProblem syncUnavailable(ReadUnavailable failure) {
        Objects.requireNonNull(failure, "failure");
        return new DrlProblem(HttpStatus.SERVICE_UNAVAILABLE, failure.errorCode(), NO_AUTHZ_ACTION,
                "Dữ liệu đồng bộ chưa sẵn sàng", "Vui lòng thử lại khi dữ liệu nguồn sẵn sàng.", List.of(), failure);
    }

    public static DrlProblem invalidParent(String field) {
        return invalid("FIELD", field, "DRL_GUIDANCE_PARENT_INVALID",
                "Dòng hướng dẫn phải liên kết với tiêu chí chấm cùng nhóm.");
    }

    public static DrlProblem payloadTooLarge(String detail) {
        return new DrlProblem(HttpStatus.PAYLOAD_TOO_LARGE, "PAYLOAD_TOO_LARGE", NO_AUTHZ_ACTION,
                "Dữ liệu quá lớn", detail, List.of(), null);
    }

    public static DrlProblem unsupportedMediaType() {
        return new DrlProblem(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE", NO_AUTHZ_ACTION,
                "Định dạng không hỗ trợ", "Cần gửi dữ liệu JSON mã hóa UTF-8.", List.of(), null);
    }

    public static DrlProblem notAcceptable() {
        return new DrlProblem(HttpStatus.NOT_ACCEPTABLE, "NOT_ACCEPTABLE", NO_AUTHZ_ACTION,
                "Định dạng phản hồi không hỗ trợ", "Chỉ hỗ trợ định dạng phản hồi JSON.", List.of(), null);
    }

    public static DrlProblem methodNotAllowed() {
        return new DrlProblem(HttpStatus.METHOD_NOT_ALLOWED, "METHOD_NOT_ALLOWED", NO_AUTHZ_ACTION,
                "Phương thức không hỗ trợ", "Phương thức HTTP không được hỗ trợ cho đường dẫn này.", List.of(), null);
    }

    public static DrlProblem invalidRosterAssignments(List<FieldIssue> issues) {
        String code = issues.stream().anyMatch(FieldIssue::missing)
                ? "DRL_ROSTER_ASSIGNMENT_REQUIRED" : "DRL_ROSTER_ASSIGNMENT_INVALID";
        return unprocessable(code, "Phân công chưa hợp lệ", "Kiểm tra phân công cho lớp hoặc Khoa được nêu.",
                issues.stream().map(issue -> new ErrorLocation("FIELD", issue.field(),
                        issue.missing() ? "DRL_ROSTER_ASSIGNMENT_REQUIRED" : "DRL_ROSTER_ASSIGNMENT_INVALID",
                        issue.message())).toList());
    }

    public static DrlProblem keyReused() {
        return conflict("IDEMPOTENCY_KEY_REUSED", "Khóa yêu cầu đã được sử dụng",
                "Khóa này đã được dùng cho nội dung khác.", List.of());
    }

    public static DrlProblem commandInProgress() {
        return conflict("IDEMPOTENCY_IN_PROGRESS", "Yêu cầu đang được xử lý",
                "Vui lòng chờ lệnh trước hoàn tất.", List.of());
    }

    public static DrlProblem forbidden(AuthorizationDecision decision) {
        if (decision == null || decision.allowed()) {
            throw new IllegalArgumentException("Expected a Foundation denial decision");
        }
        String detail = switch (decision.reason()) {
            case FEATURE_DISABLED_BY_KILLSWITCH -> "Chức năng hiện đang tạm tắt.";
            case PERMISSION_REVOKED_OR_CHANGED -> "Quyền thao tác của tài khoản đã thay đổi.";
            default -> "Tài khoản không có quyền thực hiện thao tác này.";
        };
        return new DrlProblem(HttpStatus.FORBIDDEN, decision.errorCode(), decision.authzAction(),
                "Không thể truy cập", detail, List.of(), null);
    }

    public static DrlProblem missingIfMatch() {
        return new DrlProblem(HttpStatus.PRECONDITION_REQUIRED, "PRECONDITION_REQUIRED", NO_AUTHZ_ACTION,
                "Thiếu điều kiện cập nhật", "Cần gửi If-Match của phiên bản đang xem.", List.of(), null);
    }

    public static DrlProblem invalidIfMatch() {
        return invalidHeader("If-Match", "INVALID_PRECONDITION_HEADER", "If-Match phải có đúng một strong ETag.");
    }

    public static DrlProblem staleIfMatch() {
        return new DrlProblem(HttpStatus.PRECONDITION_FAILED, "ETAG_MISMATCH", NO_AUTHZ_ACTION,
                "Phiên bản không khớp", "Hãy tải lại đối tượng trước khi thực hiện thao tác.", List.of(), null);
    }

    public static DrlProblem invalidIdempotencyKey() {
        return invalidHeader("Idempotency-Key", "VALIDATION_ERROR", "Idempotency-Key phải là UUID v4 chữ thường.");
    }

    private static DrlProblem invalid(String scope, String field, String code, String message) {
        return new DrlProblem(HttpStatus.BAD_REQUEST, code, NO_AUTHZ_ACTION, "Dữ liệu không hợp lệ", message,
                List.of(new ErrorLocation(scope, field, code, message)), null);
    }

    private static DrlProblem invalidHeader(String field, String code, String detail) {
        return new DrlProblem(HttpStatus.BAD_REQUEST, code, NO_AUTHZ_ACTION, "Header không hợp lệ", detail,
                List.of(new ErrorLocation("FIELD", field, code, detail)), null);
    }

    // The driver exposes violated key names only in the message, not as procedure metadata.
    private static boolean duplicateBallot(SQLException error) {
        int code = error.getErrorCode();
        if ((code != 2627 && code != 2601) || error.getMessage() == null) {
            return false;
        }
        // Only the first two quoted identifiers matter. The duplicate value may contain arbitrary text.
        String[] parts = error.getMessage().split("'", 5);
        if (parts.length != 5 || !"dbo.RLPhieu".equals(parts[code == 2627 ? 3 : 1])) {
            return false;
        }
        String key = parts[code == 2627 ? 1 : 3];
        return key.equals("UQ_RLPhieu_HocKy_SinhVien") || key.equals("UQ_RLPhieu_SV");
    }

    private static Optional<String> sqlServerProcedure(SQLException failure) {
        Class<?> driverType = failure.getClass();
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

    private enum SqlRejection {
        DRL_ROUND_CHANGE_FORBIDDEN(51701, HttpStatus.CONFLICT,
                "Không thể thay đổi đợt ở trạng thái hiện tại.", "TR_RLDot_PhienBan"),
        DRL_ROUND_RATING_SCALE_INVALID(51702, HttpStatus.CONFLICT,
                "Ngưỡng xếp loại của biểu mẫu không hợp lệ.", "TR_RLDot_PhienBan"),
        DRL_PUBLICATION_NOT_READY(51703, HttpStatus.CONFLICT,
                "Đợt chưa đủ điều kiện công bố.", "TR_RLDot_PhienBan"),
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
        DRL_ADJUSTMENT_STATE_CONFLICT(51720, HttpStatus.CONFLICT,
                "Không thể thay đổi lịch sử điều chỉnh.", "TR_RLDieuChinhDiem_LichSu"),
        DRL_SUPPORTING_DOCUMENT_SCOPE_CONFLICT(51722, HttpStatus.CONFLICT,
                "Tờ trình không hợp lệ hoặc đã dùng cho lớp khác.", "TR_RLDieuChinhDiem_LichSu"),
        DRL_SUPPORTING_DOCUMENT_LOCKED(51724, HttpStatus.CONFLICT,
                "Tờ trình đã liên kết phải được bảo toàn.", "TR_TepDinhKem_DrlToTrinh"),
        DRL_FORM_IMMUTABLE(51725, HttpStatus.CONFLICT,
                "Thao tác không phù hợp với trạng thái niêm phong của biểu mẫu.",
                "TR_RLBieuMau_DaGhim", "TR_RLNhomTieuChi_DaGhim", "TR_RLBieuMauCT_Nhom", "TR_RLXepLoai_DaGhim",
                "TR_RLDot_PhienBan"),
        INVALID_FORM_TREE(51726, HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                "Cây biểu mẫu không hợp lệ.", List.of("RL_TaoBieuMau")),
        DRL_FORM_CODE_EXISTS(51727, HttpStatus.CONFLICT,
                "Mã biểu mẫu đã có phiên bản.", "RL_TaoBieuMau"),
        FORM_SOURCE_NOT_FOUND(51728, HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND",
                "Không tìm thấy phiên bản biểu mẫu nguồn.", List.of("RL_TaoBieuMau")),
        DRL_ROUND_TITLE_EXISTS(51729, HttpStatus.CONFLICT,
                "Tên đợt đã dùng trong học kỳ này.", "TR_RLDot_TenHocKy"),
        DRL_ROUND_DELETE_FORBIDDEN(51730, HttpStatus.CONFLICT,
                "Chỉ xóa đợt đã lập khi danh sách xét đang trống.", "TR_RLDot_BaoVeXoa");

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

        private DrlProblem problem(RuntimeException failure, boolean creatingRound) {
            var locations = creatingRound && this == DRL_ROUND_RATING_SCALE_INVALID
                    ? List.of(new ErrorLocation("FIELD", "formVersionId", publicCode, detail))
                    : errors();
            return new DrlProblem(status, publicCode, NO_AUTHZ_ACTION, title(), detail, locations, failure);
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
                case DRL_ROUND_TITLE_EXISTS ->
                        List.of(new ErrorLocation("FIELD", "title", publicCode, detail));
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
