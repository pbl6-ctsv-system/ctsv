package pbl6.ctsv.mghp.HandlerException;

public final class IntakeProblem extends RuntimeException {

    public final int status;

    public final String field;

    public IntakeProblem(int status, String code, String field) {
        super(code);
        this.status = status;
        this.field = field;
    }

    public static IntakeProblem invalid(String field) {
        return new IntakeProblem(400, "VALIDATION_ERROR", field);
    }

    public static IntakeProblem missing() {
        return new IntakeProblem(404, "NOT_FOUND", "request");
    }

    public static IntakeProblem conflict(String code) {
        return new IntakeProblem(409, code, "request");
    }

}
