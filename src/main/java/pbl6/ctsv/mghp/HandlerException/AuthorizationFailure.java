package pbl6.ctsv.mghp.HandlerException;

public final class AuthorizationFailure extends RuntimeException {

    private final int status;

    private final String code;

    private final String authzAction;

    public AuthorizationFailure(int status, String code, String authzAction) {
        super(code);
        this.status = status;
        this.code = code;
        this.authzAction = authzAction;
    }

    public int status() {
        return status;
    }

    public String code() {
        return code;
    }

    public String authzAction() {
        return authzAction;
    }

}
