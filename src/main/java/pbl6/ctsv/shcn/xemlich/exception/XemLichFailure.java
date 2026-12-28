package pbl6.ctsv.shcn.xemlich.exception;

public final class XemLichFailure extends RuntimeException {
    private final int status;
    private final String field;

    public XemLichFailure(int status, String code) {
        this(status, code, null);
    }

    private XemLichFailure(int status, String code, String field) {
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

    public static XemLichFailure invalid(String field) {
        return new XemLichFailure(400, "VALIDATION_ERROR", field);
    }

    public static XemLichFailure unavailable() {
        return new XemLichFailure(503, "DEPENDENCY_UNAVAILABLE");
    }
}
