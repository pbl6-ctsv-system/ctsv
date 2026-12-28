package pbl6.ctsv.shcn.lichhop.exception;

import java.util.List;
import pbl6.ctsv.shcn.lichhop.dto.LichHopDtos.Conflict;

public final class LichHopFailure extends RuntimeException {
    public record FieldError(String field, String code, String message) {
    }

    private final int status;
    private final String code;
    private final List<FieldError> errors;
    private final List<Conflict> conflicts;
    private String authzAction;

    public String authzAction() {
        return authzAction;
    }

    public static LichHopFailure authorization(
            pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision decision) {
        var failure = new LichHopFailure(403, decision.errorCode());
        failure.authzAction = decision.authzAction();
        return failure;
    }

    public LichHopFailure(int status, String code) {
        this(status, code, List.of(), List.of());
    }

    private LichHopFailure(int status, String code, List<FieldError> errors, List<Conflict> conflicts) {
        super(code);
        this.status = status;
        this.code = code;
        this.errors = List.copyOf(errors);
        this.conflicts = List.copyOf(conflicts);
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

    public List<Conflict> conflicts() {
        return conflicts;
    }

    public static LichHopFailure invalid(String field) {
        return new LichHopFailure(400, "VALIDATION_ERROR",
                List.of(new FieldError(field, "INVALID", "Giá trị không hợp lệ.")), List.of());
    }

    public static LichHopFailure teacherConflict(List<Conflict> conflicts) {
        return new LichHopFailure(409, "SHCN_TRUNG_LICH_GVCN", List.of(), conflicts);
    }
}
