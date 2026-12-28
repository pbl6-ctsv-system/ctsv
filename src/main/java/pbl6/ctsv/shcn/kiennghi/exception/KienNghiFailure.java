package pbl6.ctsv.shcn.kiennghi.exception;

import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;

public final class KienNghiFailure extends RuntimeException {
    private final int status;
    private final String field;
    private final String authzAction;

    public static KienNghiFailure authorization(AuthorizationDecision decision) {
        return new KienNghiFailure(403, decision.errorCode(), null, decision.authzAction());
    }

    public String authzAction() {
        return authzAction;
    }

    public KienNghiFailure(int status, String code) {
        this(status, code, null);
    }

    public KienNghiFailure(int status, String code, String field) {
        this(status, code, field, null);
    }

    private KienNghiFailure(int status, String code, String field, String authzAction) {
        super(code);
        this.status = status;
        this.field = field;
        this.authzAction = authzAction;
    }

    public int status() {
        return status;
    }

    public String code() {
        return getMessage();
    }

    public String field() {
        return field;
    }

    public static KienNghiFailure invalid(String field) {
        return new KienNghiFailure(400, "VALIDATION_FAILED", field);
    }

    public static KienNghiFailure unit() {
        return new KienNghiFailure(400, "SHCN_DON_VI_XU_LY_KHONG_HOP_LE", "dsMaDonVi");
    }

    public static KienNghiFailure conflict() {
        return new KienNghiFailure(409, "SHCN_KHONG_THE_GOP_KIEN_NGHI");
    }

    public static KienNghiFailure unavailable() {
        return new KienNghiFailure(503, "DEPENDENCY_UNAVAILABLE");
    }
}
