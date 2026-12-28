package pbl6.ctsv.shcn.phathanh.exception;

import java.util.List;
import pbl6.ctsv.shcn.phathanh.dto.PhatHanhDtos.LopLoi;

public final class PhatHanhFailure extends RuntimeException {
    private String authzAction;

    public String authzAction() {
        return authzAction;
    }

    public static PhatHanhFailure authorization(
            pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision decision) {
        var failure = new PhatHanhFailure(403, decision.errorCode());
        failure.authzAction = decision.authzAction();
        return failure;
    }

    private final int status;
    private final List<LopLoi> classes;

    public PhatHanhFailure(int status, String code) {
        this(status, code, List.of());
    }

    public PhatHanhFailure(int status, String code, List<LopLoi> classes) {
        super(code);
        this.status = status;
        this.classes = List.copyOf(classes);
    }

    public int status() {
        return status;
    }

    public String code() {
        return getMessage();
    }

    public List<LopLoi> classes() {
        return classes;
    }

    public static PhatHanhFailure unavailable() {
        return new PhatHanhFailure(503, "DEPENDENCY_UNAVAILABLE");
    }
}
