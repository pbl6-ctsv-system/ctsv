package pbl6.ctsv.shcn.phancongkhoa.exception;

import java.util.List;
import java.util.Map;

public final class PhanCongKhoaFailure extends RuntimeException {
    public record FieldError(String field, String code, String message) {
    }

    private final int status;
    private final String code;
    private final List<FieldError> errors;
    private final Map<String, Object> details;

    public PhanCongKhoaFailure(int status, String code) {
        this(status, code, List.of());
    }

    private PhanCongKhoaFailure(int status, String code, List<FieldError> errors) {
        this(status, code, errors, Map.of());
    }

    private PhanCongKhoaFailure(int status, String code, List<FieldError> errors, Map<String, Object> details) {
        super(code);
        this.status = status;
        this.code = code;
        this.errors = List.copyOf(errors);
        this.details = Map.copyOf(details);
    }

    public int status() {
        return status;
    }

    public String code() {
        return code;
    }

    public List<FieldError> errors() {
        return errors;
    }

    public Map<String, Object> details() {
        return details;
    }

    private String authzAction;

    public String authzAction() {
        return authzAction;
    }

    public static PhanCongKhoaFailure authorization(
            pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision decision) {
        var failure = new PhanCongKhoaFailure(403, decision.errorCode());
        failure.authzAction = decision.authzAction();
        return failure;
    }

    public static PhanCongKhoaFailure thieuLop(List<String> codes) {
        return new PhanCongKhoaFailure(409, "SHCN_CHUA_DU_100_PHAN_TRAM_LOP", List.of(),
                Map.of("soLopChuaPhanCong", codes.size(), "maLopChuaPhanCong", List.copyOf(codes)));
    }

    public static PhanCongKhoaFailure invalid(String field) {
        return new PhanCongKhoaFailure(400, "VALIDATION_ERROR",
                List.of(new FieldError(field, "INVALID_VALUE", "Invalid request value")));
    }

    public static PhanCongKhoaFailure unavailable() {
        return new PhanCongKhoaFailure(503, "DEPENDENCY_UNAVAILABLE");
    }

    public static PhanCongKhoaFailure notFound() {
        return new PhanCongKhoaFailure(404, "NOT_FOUND");
    }

    public static PhanCongKhoaFailure conflict(String code) {
        return new PhanCongKhoaFailure(409, code);
    }
}
