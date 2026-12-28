package pbl6.ctsv.shcn.dotsinhhoat.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.sql.SQLException;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthFailure;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.dotsinhhoat.exception.DotFailure;

@RestControllerAdvice(assignableTypes = { DotController.class, MauController.class })
public class DotErrors {
    @ExceptionHandler(DotFailure.class)
    ResponseEntity<ProblemDetail> known(DotFailure e, HttpServletRequest r) {
        var result = problem(e.status(), e.code(), e.errors(), r);
        if (e.authzAction() != null)
            result.getBody().setProperty("authzAction", e.authzAction());
        if (!e.missingClasses().isEmpty())
            result.getBody().setProperty("missingClasses", e.missingClasses());
        return result;
    }

    @ExceptionHandler(AuthFailure.class)
    ResponseEntity<ProblemDetail> auth(AuthFailure e, HttpServletRequest r) {
        return problem(e.status(), e.code(), List.of(), r);
    }

    @ExceptionHandler(FoundationAccess.Failure.class)
    ResponseEntity<ProblemDetail> identity(FoundationAccess.Failure e, HttpServletRequest r) {
        return problem(e.status(), e.code(), List.of(), r);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> unexpected(Exception e, HttpServletRequest r) {
        for (Throwable c = e; c != null; c = c.getCause())
            if (c instanceof SQLException sql) {
                if ((sql.getErrorCode() == 2601 || sql.getErrorCode() == 2627) && sql.getMessage() != null
                        && sql.getMessage().contains("uq_shcn_dot_hoc_ky_dang_mo"))
                    return problem(409, "SHCN_DOT_DANG_MO_DA_TON_TAI", List.of(), r);
                if (sql.getErrorCode() == 1205 || sql.getErrorCode() == 1222
                        || sql.getSQLState() != null && sql.getSQLState().startsWith("08"))
                    return problem(503, "DEPENDENCY_UNAVAILABLE", List.of(), r);
            }
        return problem(500, "INTERNAL_ERROR", List.of(), r);
    }

    private ResponseEntity<ProblemDetail> problem(int status, String code, List<DotFailure.FieldError> errors,
            HttpServletRequest r) {
        String detail = switch (code) {
        case "VALIDATION_ERROR" -> "Kiểm tra thông tin đã nhập.";
        case "VERSION_CONFLICT" -> "Đợt đã được cập nhật. Hãy đọc bản mới để đối chiếu.";
        case "SYSTEM_SECTION_IMMUTABLE" -> "Không được thay đổi hoặc xóa mục cố định của mẫu.";
        case "STATE_CONFLICT" -> "Đợt không còn cho phép sửa thông tin chung.";
        case "TARGET_CONFIG_CONFLICT" -> "Một lớp đang nhận các cấu hình khác nhau. Hãy kiểm tra nhóm đã chọn.";
        case "SOURCE_MAPPING_INCOMPLETE" -> "Chưa đủ ánh xạ dữ liệu nguồn để xác định danh sách sinh viên.";
        case "DEPENDENCY_UNAVAILABLE" -> "Chưa kiểm tra được dữ liệu phụ thuộc.";
        case "PERMISSION_DENIED", "FEATURE_DISABLED_BY_KILLSWITCH", "PERMISSION_REVOKED_OR_CHANGED",
                "FORBIDDEN" ->
            "Bạn chưa được cấp quyền SHCN phù hợp.";
        case "NOT_FOUND" -> "Không tìm thấy đợt SHCN.";
        default -> "Chưa thể hoàn tất yêu cầu.";
        };
        detail = switch (code) {
        case "SHCN_CHUA_CO_PHAN_CONG_HIEU_LUC" -> "Năm học chưa có bản phân công BGH có hiệu lực.";
        case "SHCN_DOT_DANG_MO_DA_TON_TAI" -> "Học kỳ đã có đợt nháp hoặc bị trả lại đang mở.";
        case "SHCN_PHAN_CONG_THIEU_LOP" -> "Chưa đủ phân công GVCN cho các lớp được chọn.";
        case "SHCN_DANG_XEP_LICH" -> "Đợt đang chạy xếp lịch. Hãy đợi hoàn tất.";
        case "SHCN_KHONG_THE_XOA_DOT" -> "Chỉ được xóa đợt nháp.";
        case "PRECONDITION_REQUIRED" -> "Cần phiên bản đợt trước khi xóa.";
        default -> detail;
        };
        var p = ProblemDetail.forStatusAndDetail(HttpStatus.valueOf(status), detail);
        p.setType(URI.create("about:blank"));
        p.setInstance(URI.create(r.getRequestURI()));
        p.setProperty("code", code);
        p.setProperty("traceId", UUID.randomUUID().toString());
        if (status == 400)
            p.setProperty("errors",
                    errors.isEmpty()
                            ? List.of(new DotFailure.FieldError("request", code, "Yêu cầu không hợp lệ."))
                            : errors);
        return ResponseEntity.status(status).header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .contentType(MediaType.APPLICATION_PROBLEM_JSON).body(p);
    }
}
