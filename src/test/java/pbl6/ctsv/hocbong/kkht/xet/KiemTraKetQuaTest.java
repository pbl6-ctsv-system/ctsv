package pbl6.ctsv.hocbong.kkht.xet;
import com.fasterxml.jackson.databind.*;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.hocbong.kkht.xet.repository.KetQuaRepository.Dong;
import pbl6.ctsv.hocbong.kkht.xet.service.*;
import static org.assertj.core.api.Assertions.*;
class KiemTraKetQuaTest {
 final ObjectMapper json=new ObjectMapper();final KiemTraKetQua validator=new KiemTraKetQua(json);
 String policy(){try{var n=(com.fasterxml.jackson.databind.node.ObjectNode)json.readTree(PhanLoaiEngineTest.policy());n.putArray("conditions").addObject().put("type","GRADUATION_ELIGIBLE");return n.toString();}catch(Exception e){throw new AssertionError(e);}}
 Dong row(String basis,List<DieuKienEngine.KiemTra> checks){return new Dong(1,1,1,1,2,3,4,new BigDecimal("9"),new BigDecimal("90"),BigDecimal.TEN,"KHONG_DAT",null,2,"KHONG_DAT",null,null,null,null,basis,"[]",null,checks);}
 List<DieuKienEngine.KiemTra> checks(){return List.of(new DieuKienEngine.KiemTra("GRADUATION_ELIGIBLE","false","true","KHONG_DAT"));}
 @Test void explicitFalseIsValidButMissingOrNonBooleanGraduationCannotBecomeFalse(){
  assertThat(validator.kiemTra(row("{\"graduationEligible\":false,\"programType\":null,\"courses\":[]}",checks()),policy(),true,"KHONG_LOC").status()).isEqualTo("KHONG_DAT");
  for(String basis:List.of("{\"courses\":[]}","{\"graduationEligible\":null,\"courses\":[]}","{\"graduationEligible\":\"false\",\"courses\":[]}"))
   assertThatThrownBy(()->validator.kiemTra(row(basis,checks()),policy(),true,"KHONG_LOC")).hasMessage("RESULT_INTEGRITY_FAILED");
 }
 @Test void missingOrForgedConditionCannotPassTheFullOutputCheck(){
  for(var checks:List.of(List.<DieuKienEngine.KiemTra>of(),List.of(new DieuKienEngine.KiemTra("GRADUATION_ELIGIBLE","true","true","DAT"))))
   assertThatThrownBy(()->validator.kiemTra(row("{\"graduationEligible\":false,\"courses\":[]}",checks),policy(),true,"KHONG_LOC")).hasMessage("RESULT_INTEGRITY_FAILED");
 }
}
