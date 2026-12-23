package pbl6.ctsv.mghp.HandlerException;

public final class ReportsProblem extends RuntimeException {

    public final int status;

    public final String field;

    public ReportsProblem(int status, String code, String field) {
        super(code);
        this.status = status;
        this.field = field;
    }

    public static ReportsProblem invalid(String field) {
        return new ReportsProblem(400, "VALIDATION_ERROR", field);
    }

    public static ReportsProblem missing() {
        return new ReportsProblem(404, "NOT_FOUND", "roundId");
    }

}
