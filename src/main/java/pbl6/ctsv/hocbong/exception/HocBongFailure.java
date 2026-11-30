package pbl6.ctsv.hocbong.exception;

public final class HocBongFailure extends RuntimeException {
    private final int status;
    private final String code;
    private final String field;

    public HocBongFailure(int status,String code) { this(status,code,"request"); }
    public HocBongFailure(int status,String code,String field) {
        super(code); this.status=status; this.code=code; this.field=field;
    }
    public static HocBongFailure invalid(String field) { return new HocBongFailure(400,"VALIDATION_ERROR",field); }
    public int status(){return status;}
    public String code(){return code;}
    public String field(){return field;}
}
