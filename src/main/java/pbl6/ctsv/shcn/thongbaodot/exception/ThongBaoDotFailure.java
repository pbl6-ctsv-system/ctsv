package pbl6.ctsv.shcn.thongbaodot.exception;
public final class ThongBaoDotFailure extends RuntimeException {
 private final int status;private final String code;
 public ThongBaoDotFailure(int status,String code){super(code);this.status=status;this.code=code;}
 public int status(){return status;}public String code(){return code;}
 public static ThongBaoDotFailure conflict(String code){return new ThongBaoDotFailure(409,code);}
}
