package pbl6.ctsv.shcn.lichhop.port;

/** Internal readiness failure; CV-06 can map code() at its HTTP boundary. */
public final class SchedulingDataFailure extends RuntimeException {
    private final String code;
    public SchedulingDataFailure(String code, String message) { super(message); this.code = code; }
    public String code() { return code; }
}
