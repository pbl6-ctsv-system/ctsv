package pbl6.ctsv.mghp.HandlerException;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(basePackages = "pbl6.ctsv.mghp")
@Order(Ordered.HIGHEST_PRECEDENCE)
public final class MghpAuthorizationErrors {

    @ExceptionHandler(AuthorizationFailure.class)
    public ResponseEntity<ProblemDetail> failure(AuthorizationFailure error, HttpServletRequest request) {
        var status = HttpStatus.valueOf(error.status());
        String detail = switch (error.code()) {
            case "RESOURCE_NOT_FOUND" -> "Không tìm thấy dữ liệu trong phạm vi bạn được xem.";
            case "ROUND_READ_ONLY" -> "Dữ liệu này chỉ được xem lại; không thể thay đổi ở bước hiện tại.";
            case "DEPENDENCY_UNAVAILABLE" -> "Chưa kiểm tra được quyền truy cập. Vui lòng thử lại sau.";
            case "UNAUTHENTICATED" -> "Vui lòng đăng nhập để tiếp tục.";
            case "VALIDATION_ERROR" -> "Thông tin yêu cầu không hợp lệ.";
            default -> "Bạn chưa có quyền thực hiện thao tác này.";
        };
        var problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI
            .create("https://ctsv.dut.udn.vn/errors/" + error.code().toLowerCase(Locale.ROOT).replace('_', '-')));
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("errorCode", error.code());
        problem.setProperty("code", error.code()); // Existing MGHP consumers during the
                                                   // same atomic cutover.
        problem.setProperty("authzAction", error.authzAction());
        problem.setProperty("traceId", UUID.randomUUID().toString());
        problem.setProperty("timestamp", Instant.now().toString());
        if (error.status() == 400)
            problem.setProperty("errors", List.of(Map.of("field", "request", "code", error.code(), "message", detail)));
        return ResponseEntity.status(status)
            .header("Cache-Control", "no-store, private")
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .body(problem);
    }

}
