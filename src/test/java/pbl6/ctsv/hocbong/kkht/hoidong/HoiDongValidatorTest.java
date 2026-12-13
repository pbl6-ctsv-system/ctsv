package pbl6.ctsv.hocbong.kkht.hoidong;
import com.fasterxml.jackson.databind.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import pbl6.ctsv.hocbong.kkht.hoidong.validation.HoiDongValidator;
import static org.assertj.core.api.Assertions.*;
class HoiDongValidatorTest {
 final ObjectMapper json=new ObjectMapper();
 JsonNode valid()throws Exception{return json.readTree("{\"resultHash\":\""+"a".repeat(43)+"\",\"baseRevisionId\":null,\"selection\":{\"mode\":\"explicit\",\"resultIds\":[\"1\"]},\"changes\":[],\"confirmAdjustmentRemoval\":false}");}
 @ParameterizedTest @ValueSource(strings={"-1","1.2","1e3","01","+1"," 1","100000000000000000000000000000000000000"})
 void rejectsNonCanonicalOrOutOfRangeManualMoney(String amount)throws Exception{var n=(com.fasterxml.jackson.databind.node.ObjectNode)valid();n.withArray("changes").addObject().put("resultId","1").put("finalAmount",amount).put("reason","R");assertThatThrownBy(()->HoiDongValidator.command(n)).hasMessage("VALIDATION_ERROR");}
 @Test void zeroAndThirtyEightDigitIntegerStayExact()throws Exception{for(String amount:new String[]{"0","9".repeat(38)}){var n=(com.fasterxml.jackson.databind.node.ObjectNode)valid();n.withArray("changes").addObject().put("resultId","1").put("finalAmount",amount);assertThat(HoiDongValidator.command(n).changes().getFirst().finalAmount().toPlainString()).isEqualTo(amount);}}
 @Test void unknownIdentityClassificationOrStateCannotBeMassAssigned()throws Exception{for(String field:new String[]{"studentId","actorId","finalLevel","state"}){var n=(com.fasterxml.jackson.databind.node.ObjectNode)valid();n.put(field,"A");assertThatThrownBy(()->HoiDongValidator.command(n)).hasMessage("VALIDATION_ERROR");}}
 @Test void typedMoneyAndDuplicateOrForeignSelectionFieldsAreRejected()throws Exception{var n=(com.fasterxml.jackson.databind.node.ObjectNode)valid();n.withArray("changes").addObject().put("resultId","1").put("finalAmount",1.5);assertThatThrownBy(()->HoiDongValidator.command(n)).hasMessage("VALIDATION_ERROR");var s=(com.fasterxml.jackson.databind.node.ObjectNode)valid().get("selection");s.withArray("resultIds").add("1");var body=(com.fasterxml.jackson.databind.node.ObjectNode)valid();body.set("selection",s);assertThatThrownBy(()->HoiDongValidator.command(body)).hasMessage("VALIDATION_ERROR");}
 @Test void previousNeedsARevisionAndReasonIsBoundedText()throws Exception{var n=(com.fasterxml.jackson.databind.node.ObjectNode)valid();n.putObject("selection").put("mode","previous");assertThatThrownBy(()->HoiDongValidator.command(n)).hasMessage("VALIDATION_ERROR");var b=(com.fasterxml.jackson.databind.node.ObjectNode)valid();b.withArray("changes").addObject().put("resultId","1").put("reason","x".repeat(2001));assertThatThrownBy(()->HoiDongValidator.command(b)).hasMessage("VALIDATION_ERROR");}
}
