package pbl6.ctsv.hocbong.kkht.xet.service;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Set;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
/** Exact automatic KKHT amount only; Council decisions and other scholarships are separate. */
public final class TienHocBong {
 public record CanCu(String formula,String tuition,String multiplier,String unrounded,String rounded,String rounding,int scale,String stage) {}
 public record KetQua(PhanLoaiEngine.KetQua phanLoai,BigDecimal chuaLamTron,BigDecimal tuDong,CanCu canCu) {}
 public static KetQua tinh(PhanLoaiEngine.KetQua classification){
  if(!classification.trangThai().equals("DAT"))return new KetQua(classification,null,null,null);
  var input=classification.dieuKien().dauVao();var fee=input.tachHocPhi()?input.hocPhiPhaiNop():input.hocPhi();var factor=classification.heSo();
  if(classification.loai()==null||!Set.of("A","B","C").contains(classification.loai())||factor==null||factor.signum()<=0)throw invalid();
  if(input.hocPhiTuyChon()&&(fee==null||fee.signum()<=0))return new KetQua(classification,null,null,new CanCu("TUITION_DUE",canonical(fee),canonical(factor),null,null,"HALF_UP",0,"AMOUNT_UNAVAILABLE"));
  if(fee==null||fee.signum()<0)throw invalid();
  try{if(fee.setScale(10,RoundingMode.UNNECESSARY).precision()>28||factor.setScale(4,RoundingMode.UNNECESSARY).precision()>19)throw invalid();}catch(ArithmeticException e){throw invalid();}
  var raw=fee.multiply(factor);var rounded=raw.setScale(0,RoundingMode.HALF_UP);
  return new KetQua(classification,raw,rounded,new CanCu(input.tachHocPhi()?"TUITION_DUE":"ACTUAL_PAID_TUITION",canonical(fee),canonical(factor),canonical(raw),canonical(rounded),"HALF_UP",0,"FINAL_AMOUNT"));
 }
 public static String canonical(BigDecimal value){return value==null?null:value.stripTrailingZeros().toPlainString();}
 private static HocBongFailure invalid(){return new HocBongFailure(409,"PREPARED_DATA_NOT_READY");}
 private TienHocBong() {}
}
