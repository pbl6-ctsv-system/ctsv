package pbl6.ctsv.mghp.HandlerException;

public final class ConfigFailure extends RuntimeException {

    public final int status;

    public final String code, field;

    public ConfigFailure(int status, String code) {
        this(status, code, "request");
    }

    public ConfigFailure(int status, String code, String field) {
        super(code);
        this.status = status;
        this.code = code;
        this.field = field;
    }

    public static ConfigFailure invalid(String field) {
        return new ConfigFailure(400, "VALIDATION_ERROR", field);
    }

}
