package pbl6.ctsv.hocbong.kkht.xet;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.List;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import pbl6.ctsv.hocbong.kkht.xet.service.*;
import static org.assertj.core.api.Assertions.*;

class HocPhiTachTest {
 final ObjectMapper json=new ObjectMapper();
 TienHocBong.KetQua amount(String average,String conduct,String paid,String due,String status,boolean split){
  var input=new DieuKienEngine.DauVao(1,2,decimal(average),decimal(conduct),null,"CN",decimal(paid),List.of(),decimal(due),split);
  return TienHocBong.tinh(new PhanLoaiEngine(json).danhGia(PhanLoaiEngineTest.policy(),new DieuKienEngine.KetQua(input,status,null,List.of())));
 }
 @ParameterizedTest @CsvSource({"9,90,6000000,10000000,15000000","8,80,6000000,10000000,12000000","7,65,6000000,10000000,10000000","9,90,0,10000000,15000000","9,90,6000000,0,0","9,90,20,0.3333333334,1"})
 void usesDueAndNeverPaid(String avg,String conduct,String paid,String due,String expected){
  var result=amount(avg,conduct,paid,due,"DAT",true);
  assertThat(result.tuDong()).isEqualByComparingTo(expected);
  assertThat(result.canCu().formula()).isEqualTo("TUITION_DUE");
  assertThat(result.canCu().tuition()).isEqualTo(decimal(due).stripTrailingZeros().toPlainString());
 }
 @Test void legacyStillUsesPaid(){var r=amount("9","90","6000000","10000000","DAT",false);assertThat(r.tuDong()).isEqualByComparingTo("9000000");assertThat(r.canCu().formula()).isEqualTo("ACTUAL_PAID_TUITION");}
 @Test void missingDueCannotFallback(){assertThatThrownBy(()->amount("9","90","6000000",null,"DAT",true)).hasMessage("PREPARED_DATA_NOT_READY");}
 @Test void unusedDueIsNotRequired(){for(String status:List.of("KHONG_XET","KHONG_DAT"))assertThat(amount(null,null,"6000000",null,status,true).tuDong()).isNull();}
 @Test void bothAmountsBindNewUsedValuesButLegacyHashIgnoresDue(){
  var a=new DieuKienEngine.DauVao(1,2,BigDecimal.TEN,BigDecimal.TEN,null,"CN",BigDecimal.ONE,List.of(),BigDecimal.TEN,true);
  var b=new DieuKienEngine.DauVao(1,2,BigDecimal.TEN,BigDecimal.TEN,null,"CN",BigDecimal.ONE,List.of(),BigDecimal.ZERO,true);
  assertThat(BamDuLieuXet.dauVao(json,a)).isNotEqualTo(BamDuLieuXet.dauVao(json,b));
  var legacyA=new DieuKienEngine.DauVao(1,2,BigDecimal.TEN,BigDecimal.TEN,null,"CN",BigDecimal.ONE,List.of(),BigDecimal.TEN,false);
  var legacyB=new DieuKienEngine.DauVao(1,2,BigDecimal.TEN,BigDecimal.TEN,null,"CN",BigDecimal.ONE,List.of(),BigDecimal.ZERO,false);
  assertThat(BamDuLieuXet.dauVao(json,legacyA)).isEqualTo(BamDuLieuXet.dauVao(json,legacyB));
  assertThat(BamDuLieuXet.dauVao(json,legacyA)).isEqualTo(BamDuLieuXet.hash(json,Arrays.asList("hocbong:used-values:1",1L,2L,"10","10",null,"CN","1",List.of())));
 }
 @Test void extendedFeeRecordHasExactPreHptsJsonBytes()throws Exception{
  var fee=new pbl6.ctsv.foundation.api.HocVuHocBongTheoKySource.HocPhi(1,2,new BigDecimal("6.0000000000"),null,new BigDecimal("10"));
  assertThat(json.writeValueAsString(fee)).isEqualTo("{\"id\":1,\"sinhVienId\":2,\"hocPhiDaNop\":6.0000000000,\"nguon\":null}");
 }
 private static BigDecimal decimal(String s){return s==null?null:new BigDecimal(s);}
}
