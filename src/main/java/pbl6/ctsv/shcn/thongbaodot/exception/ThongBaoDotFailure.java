package pbl6.ctsv.shcn.thongbaodot.exception;

public final class ThongBaoDotFailure extends RuntimeException {
    private final int status;
    private final String code;
    private String authzAction;

    public String authzAction() {
        return authzAction;
    }

    public static ThongBaoDotFailure authorization(
            pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision decision) {
        var failure = new ThongBaoDotFailure(403, decision.errorCode());
        failure.authzAction = decision.authzAction();
        return failure;
    }

    public ThongBaoDotFailure(int status, String code) {
        super(code);
        this.status = status;
        this.code = code;
    }

    public int status() {
        return status;
    }

    public String code() {
        return code;
    }

    public static ThongBaoDotFailure conflict(String code) {
        return new ThongBaoDotFailure(409, code);
    }
}
