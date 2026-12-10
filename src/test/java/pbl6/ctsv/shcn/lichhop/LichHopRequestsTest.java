package pbl6.ctsv.shcn.lichhop;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import pbl6.ctsv.shcn.lichhop.validation.LichHopRequests;
import static org.assertj.core.api.Assertions.*;

class LichHopRequestsTest {
    final ObjectMapper json=new ObjectMapper();final LichHopRequests parser=new LichHopRequests(json);
    @Test void defaultStartAndPartialRetryKeepTaskDefaults()throws Exception{
        assertThat(parser.start(json.readTree("{}" )).mode()).isEqualTo("XEP_LAI_TOAN_BO");
        assertThat(parser.retry(json.readTree("{\"denNgayNoiRong\":\"2026-12-31\"}" )).until()).isEqualTo(LocalDate.of(2026,12,31));
    }
    @Test void rejectsUnknownNullAndMistypedCommands()throws Exception{
        for(String body:new String[]{"{\"cheDo\":null}","{\"cheDo\":\"ALL\"}","{\"extra\":1}"})assertThatThrownBy(()->parser.start(json.readTree(body))).hasMessage("VALIDATION_ERROR");
        assertThatThrownBy(()->parser.retry(json.readTree("{\"tuNgayNoiRong\":null}"))).hasMessage("VALIDATION_ERROR");
    }
    @Test void manualRequiresCanonicalVersionAndAllFieldsIncludingNullableRoom()throws Exception{
        var input=parser.manual(json.readTree("{\"expectedVersion\":\"AAAAAAAAAAE=\",\"ngayHop\":\"2026-12-14\",\"tietDau\":11,\"tietCuoi\":12,\"maPhong\":null}"));
        assertThat(input.expectedVersion()).containsExactly(0,0,0,0,0,0,0,1);assertThat(input.room()).isNull();
        assertThatThrownBy(()->parser.manual(json.readTree("{\"expectedVersion\":\"bad\"}"))).hasMessage("VALIDATION_ERROR");
    }
    @Test void transportRejectsDuplicateKeysTrailingJsonAndUnknownQuery(){
        for(String body:new String[]{"{\"cheDo\":\"CHI_LOP_CHUA_XEP\",\"cheDo\":\"XEP_LAI_TOAN_BO\"}","{} {}"}){
            var request=new MockHttpServletRequest();request.setContentType("application/json");request.setContent(body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            assertThatThrownBy(()->parser.body(request,true)).hasMessage("VALIDATION_ERROR");
        }
        var get=new MockHttpServletRequest();get.addParameter("size","10","20");assertThatThrownBy(()->parser.query(get)).hasMessage("VALIDATION_ERROR");
    }
    @Test void getValidatesOffsetBooleanFiltersAndSort(){
        var get=new MockHttpServletRequest();get.addParameter("page","2000");get.addParameter("size","100");assertThatThrownBy(()->parser.query(get)).hasMessage("VALIDATION_ERROR");
        var filters=new MockHttpServletRequest();filters.addParameter("ngoaiTietUuTien","true");filters.addParameter("sort","maLop,desc");var q=parser.query(filters);assertThat(q.outside()).isTrue();assertThat(q.descending()).isTrue();assertThat(q.size()).isEqualTo(50);
    }
    @Test void invalidIdAndInvalidSqlDatesAreRejected(){
        for(String id:new String[]{"0","01","9223372036854775808","-1"})assertThatThrownBy(()->LichHopRequests.id(id)).hasMessage("VALIDATION_ERROR");
        var get=new MockHttpServletRequest();get.addParameter("ngayHop","2026-02-30");get.addParameter("tietDau","11");get.addParameter("tietCuoi","12");assertThatThrownBy(()->parser.lookup(get)).hasMessage("VALIDATION_ERROR");
    }
}
