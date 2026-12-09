package pbl6.ctsv.shcn.phancongtonghop;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import pbl6.ctsv.shcn.phancongtonghop.validation.PhanCongTongHopRequests;
import static org.assertj.core.api.Assertions.*;

class PhanCongTongHopRequestsTest {
    final ObjectMapper json=new ObjectMapper();
    final PhanCongTongHopRequests requests=new PhanCongTongHopRequests(json);
    final String version=Base64.getEncoder().encodeToString(new byte[8]);
    com.fasterxml.jackson.databind.node.ObjectNode body(){return json.createObjectNode().put("expectedVersion",version);}
    @Test void returnRequiresNonBlankUnicodeReason(){for(String reason:new String[]{""," ","\t\n","\u00a0\u2003"})assertThatThrownBy(()->requests.traLai(body().put("lyDoTraLai",reason))).hasMessage("VALIDATION_ERROR");assertThatThrownBy(()->requests.traLai(body())).hasMessage("VALIDATION_ERROR");}
    @Test void reasonAndOptionalNoteRespectSqlUtf16Limit(){assertThat(requests.traLai(body().put("lyDoTraLai","Đ".repeat(4000))).lyDoTraLai()).hasSize(4000);assertThatThrownBy(()->requests.traLai(body().put("lyDoTraLai","Đ".repeat(4001)))).hasMessage("VALIDATION_ERROR");assertThatThrownBy(()->requests.xacNhan(body().put("ghiChu","😀".repeat(2001)))).hasMessage("VALIDATION_ERROR");}
    @Test void confirmAllowsOmittedOrNullNote(){assertThat(requests.xacNhan(body()).ghiChu()).isNull();assertThat(requests.xacNhan(body().putNull("ghiChu")).ghiChu()).isNull();}
    @Test void unknownFieldsCannotModifyTeachersOrClaimActor(){assertThatThrownBy(()->requests.xacNhan(body().put("maNguoiXacNhan","forged"))).hasMessage("VALIDATION_ERROR");var n=body().putNull("maHocKy").putNull("ghiChu");n.putArray("cacPhanCong");assertThatThrownBy(()->requests.luu(n)).hasMessage("VALIDATION_ERROR");}
    @Test void canonicalEightByteTokenIsRequired(){for(String token:new String[]{"","0","AAAAAAAAAAA","AAAAAAAAAAAA","AAAAAAAAAA=="})assertThatThrownBy(()->requests.lenh(body().put("expectedVersion",token))).hasMessage("VALIDATION_ERROR");assertThat(requests.lenh(body()).expectedVersion()).hasSize(8);}
    @Test void tokenCannotBeMutatedAfterParsing(){var cmd=requests.lenh(body());cmd.expectedVersion()[0]=9;assertThat(cmd.expectedVersion()[0]).isZero();}
    @Test void duplicateJsonKeysAndTrailingDocumentsAreRejected(){for(String content:new String[]{"{\"expectedVersion\":\"x\",\"expectedVersion\":\"y\"}","{} {}"}){var r=new MockHttpServletRequest();r.setContentType("application/json");r.setContent(content.getBytes(java.nio.charset.StandardCharsets.UTF_8));assertThatThrownBy(()->requests.body(r)).hasMessage("VALIDATION_ERROR");}}
    @Test void repeatedAndUnknownQueryParametersAreRejected(){var r=new MockHttpServletRequest();r.addParameter("page","0","1");assertThatThrownBy(()->requests.query(r,"page")).hasMessage("VALIDATION_ERROR");}
    @Test void deepPaginationAndInvalidStatesAreRejected(){assertThatThrownBy(()->PhanCongTongHopRequests.page("1001","100",null)).hasMessage("VALIDATION_ERROR");assertThatThrownBy(()->PhanCongTongHopRequests.state("CHO_KY")).hasMessage("VALIDATION_ERROR");}
    @Test void queueGroupsAcceptOnlyDistinctApprovedStates(){
        assertThat(PhanCongTongHopRequests.state("CHO_BGH_KY,CO_HIEU_LUC,DA_THAY_THE")).isEqualTo("CHO_BGH_KY,CO_HIEU_LUC,DA_THAY_THE");
        for(String filter:List.of("NHAP,",",NHAP","NHAP,NHAP","NHAP,CHO_KY","NHAP, CO_HIEU_LUC"))assertThatThrownBy(()->PhanCongTongHopRequests.state(filter)).hasMessage("VALIDATION_ERROR");
    }
    @Test void createValidatesCanonicalPredecessorAndPreservesOptionalFields(){assertThat(requests.tao(json.createObjectNode().put("namHoc","2026-2027")).maDanhSachTruoc()).isNull();assertThatThrownBy(()->requests.tao(json.createObjectNode().put("namHoc","2026-2027").put("maDanhSachTruoc",1))).hasMessage("VALIDATION_ERROR");}
}
