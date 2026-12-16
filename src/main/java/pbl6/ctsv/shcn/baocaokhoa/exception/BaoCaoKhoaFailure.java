package pbl6.ctsv.shcn.baocaokhoa.exception;

import pbl6.ctsv.shcn.baocaokhoa.dto.BaoCaoKhoaDtos.Progress;

public final class BaoCaoKhoaFailure extends RuntimeException {
    private final int status;
    private final String field;
    private Progress progress;
    public BaoCaoKhoaFailure(int status, String code) { this(status,code,null); }
    private BaoCaoKhoaFailure(int status, String code, String field) {
        super(code); this.status=status; this.field=field;
    }
    public int status() { return status; }
    public String code() { return getMessage(); }
    public String field() { return field; }
    public Progress progress() { return progress; }
    public static BaoCaoKhoaFailure incomplete(Progress progress) {
        var failure=new BaoCaoKhoaFailure(409,"SHCN_CHUA_DU_100_PHAN_TRAM_BIEN_BAN");
        failure.progress=progress; return failure;
    }
    public static BaoCaoKhoaFailure invalid(String field) {
        return new BaoCaoKhoaFailure(400,"VALIDATION_ERROR",field);
    }
    public static BaoCaoKhoaFailure unavailable() {
        return new BaoCaoKhoaFailure(503,"DEPENDENCY_UNAVAILABLE");
    }
}
