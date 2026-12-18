package pbl6.ctsv.hocbong.kkht.xet.service;

import java.math.BigDecimal;
import java.util.*;
import pbl6.ctsv.foundation.api.HocVuHocBongTheoKySource.HocPhi;

/** FULL-4 financial evidence: preserve raw missing values separately from the zero contribution. */
public final class HocPhiXet {
 public record CanCu(String rowId,String actualPaid,String tuitionDue,List<String> issues) {public CanCu{issues=List.copyOf(issues);}}
 public static BigDecimal thucNop(HocPhi fee){return fee==null||fee.hocPhiDaNop()==null?BigDecimal.ZERO:fee.hocPhiDaNop();}
 public static CanCu canCu(HocPhi fee){
  if(fee==null)return new CanCu(null,null,null,List.of("MISSING_TUITION"));
  var issues=new ArrayList<String>();if(fee.hocPhiDaNop()==null)issues.add("NULL_PAID_TUITION");
  var due=fee.hocPhi();if(due==null)issues.add("NULL_DUE_TUITION");else if(due.signum()==0)issues.add("ZERO_DUE_TUITION");else if(due.signum()<0)issues.add("NEGATIVE_DUE_TUITION");
  return new CanCu(""+fee.id(),TienHocBong.canonical(fee.hocPhiDaNop()),TienHocBong.canonical(due),issues);
 }
 private HocPhiXet(){}
}
