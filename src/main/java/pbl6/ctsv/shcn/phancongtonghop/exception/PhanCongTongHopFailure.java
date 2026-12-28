package pbl6.ctsv.shcn.phancongtonghop.exception;

import java.util.List;
import java.util.Map;

public final class PhanCongTongHopFailure extends RuntimeException {
    public record FieldError(String field, String code, String message) {
    }

    private final int status;
    private final String code;
    private final Map<String, Object> details;

    public PhanCongTongHopFailure(int status, String code) {
        this(status, code, Map.of());
    }

    public PhanCongTongHopFailure(int status, String code, Map<String, Object> details) {
        super(code);
        this.status = status;
        this.code = code;
        this.details = Map.copyOf(details);
    }

    public int status() {
        return status;
    }

    public String code() {
        return code;
    }

    public Map<String, Object> details() {
        return details;
    }

    public static PhanCongTongHopFailure authorization(
            pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision decision) {
        return new PhanCongTongHopFailure(403, decision.errorCode(),
                Map.of("authzAction", decision.authzAction()));
    }

    public static PhanCongTongHopFailure invalid(String field) {
        return new PhanCongTongHopFailure(400, "VALIDATION_ERROR",
                Map.of("errors", List.of(new FieldError(field, "INVALID_VALUE", "Giá trị không hợp lệ."))));
    }

    public static PhanCongTongHopFailure conflict(String code) {
        return new PhanCongTongHopFailure(409, code);
    }

    public static PhanCongTongHopFailure unavailable() {
        return new PhanCongTongHopFailure(503, "DEPENDENCY_UNAVAILABLE");
    }

    public static PhanCongTongHopFailure notFound() {
        return new PhanCongTongHopFailure(404, "NOT_FOUND");
    }
}
