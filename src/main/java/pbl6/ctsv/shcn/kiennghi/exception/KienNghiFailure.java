package pbl6.ctsv.shcn.kiennghi.exception;

public final class KienNghiFailure extends RuntimeException {
    private final int status;
    private final String field;
    public KienNghiFailure(int status,String code){this(status,code,null);}
    public KienNghiFailure(int status,String code,String field){super(code);this.status=status;this.field=field;}
    public int status(){return status;}
    public String code(){return getMessage();}
    public String field(){return field;}
    public static KienNghiFailure invalid(String field){return new KienNghiFailure(400,"VALIDATION_FAILED",field);}
    public static KienNghiFailure unit(){return new KienNghiFailure(400,"SHCN_DON_VI_XU_LY_KHONG_HOP_LE","dsMaDonVi");}
    public static KienNghiFailure conflict(){return new KienNghiFailure(409,"SHCN_KHONG_THE_GOP_KIEN_NGHI");}
    public static KienNghiFailure unavailable(){return new KienNghiFailure(503,"DEPENDENCY_UNAVAILABLE");}
}
