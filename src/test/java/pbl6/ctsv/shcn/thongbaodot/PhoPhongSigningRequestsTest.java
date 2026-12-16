package pbl6.ctsv.shcn.thongbaodot;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.shcn.thongbaodot.validation.PhoPhongSigningRequests;
import static org.assertj.core.api.Assertions.*;

/** PP03-VAL: task PP-03 §6; input shape, CAS and Unicode reason. No SQL/CA. */
class PhoPhongSigningRequestsTest {
 final ObjectMapper json=new ObjectMapper();
 final PhoPhongSigningRequests validator=new PhoPhongSigningRequests();
 @Test void defaultPageUsesLastNoticePage()throws Exception{
  var c=validator.sign(json.readTree("{\"version\":\"AAAAAAAAAAA=\",\"x\":20,\"y\":30,\"width\":200,\"height\":60}"));
  assertThat(c.box(2).page()).isEqualTo(2);
 }
 @Test void appendixAndNonPositivePagesAreRejected()throws Exception{
  for(int p:new int[]{0,-1,3}){
   var n=json.readTree("{\"version\":\"AAAAAAAAAAA=\",\"soTrang\":"+p+",\"x\":20,\"y\":30,\"width\":200,\"height\":60}");
   assertThatThrownBy(()->validator.sign(n).box(2)).hasMessage("VALIDATION_ERROR");
  }
 }
 @Test void strictShapeCoordinatesAndToken()throws Exception{
  for(String body:new String[]{"{}","{\"version\":\"AA==\",\"lyDo\":\"ok\"}","{\"version\":\"AAAAAAAAAAA=\",\"lyDo\":\"ok\",\"extra\":1}"})
   assertThatThrownBy(()->validator.reason(json.readTree(body))).hasMessage("VALIDATION_ERROR");
  for(String v:new String[]{"-1","0","1e999"})
   assertThatThrownBy(()->validator.sign(json.readTree("{\"version\":\"AAAAAAAAAAA=\",\"x\":0,\"y\":0,\"width\":"+v+",\"height\":50}"))).hasMessage("VALIDATION_ERROR");
 }
 @Test void reasonMustContainTextAndFitSqlUtf16()throws Exception{
  for(String value:new String[]{""," \u00a0\u2003 ","x".repeat(4001),"\ud800"}){
   var n=json.createObjectNode().put("version","AAAAAAAAAAA=").put("lyDo",value);
   assertThatThrownBy(()->validator.reason(n)).hasMessage("VALIDATION_ERROR");
  }
  assertThat(validator.reason(json.createObjectNode().put("version","AAAAAAAAAAA=").put("lyDo","Sửa thể thức phụ lục")).lyDo()).isEqualTo("Sửa thể thức phụ lục");
 }
}
