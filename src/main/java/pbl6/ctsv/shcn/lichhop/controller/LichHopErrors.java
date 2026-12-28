package pbl6.ctsv.shcn.lichhop.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.sql.SQLException;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthFailure;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.dotsinhhoat.exception.DotFailure;
import pbl6.ctsv.shcn.lichhop.exception.LichHopFailure;
import pbl6.ctsv.shcn.lichhop.port.SchedulingDataFailure;

@RestControllerAdvice(assignableTypes = LichHopController.class)
public class LichHopErrors {
    @ExceptionHandler(LichHopFailure.class)
    ResponseEntity<ProblemDetail> known(LichHopFailure failure, HttpServletRequest request) {
        var result = problem(failure.status(), failure.code(), request);
        if (failure.authzAction() != null)
            result.getBody().setProperty("authzAction", failure.authzAction());
        if (failure.status() == 400)
            result.getBody().setProperty("errors", failure.errors());
        if (!failure.conflicts().isEmpty())
            result.getBody().setProperty("conflicts", failure.conflicts());
        return result;
    }

    @ExceptionHandler(DotFailure.class)
    ResponseEntity<ProblemDetail> round(DotFailure failure, HttpServletRequest request) {
        return problem(failure.status(), failure.code(), request);
    }

    @ExceptionHandler(AuthFailure.class)
    ResponseEntity<ProblemDetail> auth(AuthFailure failure, HttpServletRequest request) {
        return problem(failure.status(), failure.code(), request);
    }

    @ExceptionHandler(FoundationAccess.Failure.class)
    ResponseEntity<ProblemDetail> identity(FoundationAccess.Failure failure, HttpServletRequest request) {
        return problem(failure.status(), failure.code(), request);
    }

    @ExceptionHandler(SchedulingDataFailure.class)
    ResponseEntity<ProblemDetail> readiness(SchedulingDataFailure failure, HttpServletRequest request) {
        return problem("SHCN_THIEU_DU_LIEU_LOP_HOC_PHAN".equals(failure.code()) ? 409 : 503,
                "SHCN_THIEU_DU_LIEU_LOP_HOC_PHAN".equals(failure.code()) ? failure.code()
                        : "DEPENDENCY_UNAVAILABLE",
                request);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> unexpected(Exception failure, HttpServletRequest request) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause())
            if (cause instanceof SQLException sql) {
                if (sql.getErrorCode() == 1205 || sql.getErrorCode() == 1222
                        || sql.getSQLState() != null && sql.getSQLState().startsWith("08"))
                    return problem(503, "DEPENDENCY_UNAVAILABLE", request);
            }
        return problem(500, "INTERNAL_ERROR", request);
    }

    private ResponseEntity<ProblemDetail> problem(int status, String code, HttpServletRequest request) {
        String detail = switch (code) {
        case "VALIDATION_ERROR" -> "Kiểm tra ngày, khoảng tiết và thông tin đã nhập.";
        case "PERMISSION_DENIED", "PERMISSION_REVOKED_OR_CHANGED", "FEATURE_DISABLED_BY_KILLSWITCH",
                "FORBIDDEN" ->
            "Bạn chưa được cấp quyền xếp lịch SHCN phù hợp.";
        case "NOT_FOUND" -> "Không tìm thấy đợt hoặc lịch họp trong đợt này.";
        case "VERSION_CONFLICT" -> "Lịch đã được cập nhật. Hãy đọc bản mới để đối chiếu.";
        case "STATE_CONFLICT" -> "Đợt không còn cho phép thay đổi lịch.";
        case "SHCN_DANG_XEP_LICH" -> "Đang có tiến trình xếp lịch. Hãy đợi hoàn tất rồi đọc lại.";
        case "SHCN_KHONG_CO_LOP_LOI" -> "Không có lớp lỗi hoặc chưa xếp phù hợp để chạy.";
        case "SHCN_THIEU_DU_LIEU_LOP_HOC_PHAN" ->
            "Chưa nạp dữ liệu lớp học phần của học kỳ. Cần chuẩn bị TKB trước khi xếp lịch.";
        case "SHCN_TRUNG_LICH_GVCN" -> "GVCN đã bận lịch giảng dạy hoặc SHCN trong khoảng tiết này.";
        case "SHCN_PHONG_KHONG_KHA_DUNG" -> "Phòng không hoạt động, đã bận hoặc đang bị khóa.";
        case "DEPENDENCY_UNAVAILABLE" -> "Chưa kiểm tra được dữ liệu nguồn hoặc cơ sở dữ liệu.";
        default -> "Chưa thể hoàn tất yêu cầu.";
        };
        var body = ProblemDetail.forStatusAndDetail(HttpStatus.valueOf(status), detail);
        body.setType(URI.create("about:blank"));
        body.setInstance(URI.create(request.getRequestURI()));
        body.setProperty("code", code);
        body.setProperty("traceId", UUID.randomUUID().toString());
        return ResponseEntity.status(status).header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .contentType(MediaType.APPLICATION_PROBLEM_JSON).body(body);
    }
}
