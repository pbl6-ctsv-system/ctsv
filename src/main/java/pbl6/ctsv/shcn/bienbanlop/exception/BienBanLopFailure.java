package pbl6.ctsv.shcn.bienbanlop.exception;

public final class BienBanLopFailure extends RuntimeException {
    private final int status;
    private final String field;

    public BienBanLopFailure(int status, String code) {
        this(status, code, null);
    }

    private BienBanLopFailure(int status, String code, String field) {
        super(code);
        this.status = status;
        this.field = field;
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

    public static BienBanLopFailure invalid(String field) {
        return new BienBanLopFailure(400, "VALIDATION_ERROR", field);
    }

    public static BienBanLopFailure unavailable() {
        return new BienBanLopFailure(503, "DEPENDENCY_UNAVAILABLE");
    }
}
