package pbl6.ctsv.shcn.shared.signing;

/** Internal SHCN technical failure; future signing applications map it at their own HTTP boundary. */
public final class ShcnSigningFailure extends RuntimeException {
    private final int status;
    public ShcnSigningFailure(int status,String code) { super(code);this.status=status; }
    public int status() { return status; }
    public String code() { return getMessage(); }
}
