package pbl6.ctsv.shcn.dotsinhhoat;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import pbl6.ctsv.shcn.dotsinhhoat.validation.DotRequests;
import pbl6.ctsv.shcn.dotsinhhoat.exception.DotFailure;
import static org.assertj.core.api.Assertions.*;
class DotRequestsTest {
 final ObjectMapper json=new ObjectMapper();final DotRequests parser=new DotRequests(json);
 ObjectNode body()throws Exception{return (ObjectNode)json.readTree("""
 {"maHocKy":"0010","tenDot":"Sinh hoạt đầu kỳ","doiTuongApDung":[{"loaiDoiTuong":"KHOA_HOC","maDoiTuong":"2023","hinhThuc":"OFFLINE","tuNgay":"2026-12-01","denNgay":"2026-12-07"}]}
 """);}
 @Test void defaultsPriorityWithoutChangingBusinessCode()throws Exception{var c=parser.create(body());assertThat(c.maHocKy()).isEqualTo("0010");assertThat(c.tietUuTienDau()).isEqualTo(11);assertThat(c.tietUuTienCuoi()).isEqualTo(12);}
 @Test void equalAndPastDatesAreValid()throws Exception{var n=body();((ObjectNode)n.path("doiTuongApDung").get(0)).put("tuNgay","2000-01-01").put("denNgay","2000-01-01");parser.create(n);}
 @ParameterizedTest @ValueSource(strings={"ma_nguoi_tao","trangThai","namHoc","maKhoa","requestId","id","khungNgayBatDau","khungTietChoPhep","hanChotDangKyLich","maDanhSachPhanCongTongHop"})
 void rejectsMetadataAndObsoleteFields(String key)throws Exception{assertThatThrownBy(()->parser.create(body().put(key,"injected"))).isInstanceOf(DotFailure.class);}
 @ParameterizedTest @ValueSource(strings={"maHocKy","tenDot","doiTuongApDung"}) void requiresCoreFields(String key)throws Exception{var n=body();n.remove(key);assertThatThrownBy(()->parser.create(n)).isInstanceOf(DotFailure.class);}
 @ParameterizedTest @ValueSource(strings={"2026-02-30","2026-2-01","0000-01-01","2026-12-08"}) void rejectsInvalidOrReversedDates(String date)throws Exception{var n=body();((ObjectNode)n.path("doiTuongApDung").get(0)).put("tuNgay",date);assertThatThrownBy(()->parser.create(n)).isInstanceOf(DotFailure.class);}
 @Test void patchIsPartialButCannotChangeSemester()throws Exception{assertThat(parser.update(json.readTree("{\"expectedVersion\":\"AAAAAAAAAAE=\",\"tenDot\":\"Tên mới\"}")).cauHinh().tietUuTienDau()).isNull();assertThatThrownBy(()->parser.update(body().put("expectedVersion","AAAAAAAAAAE="))).isInstanceOf(DotFailure.class);}
 @ParameterizedTest @ValueSource(strings={"AAAAAAAAAAE","AAAAAAAAAAB=","","AAAA-AAAAAA="}) void rejectsNonCanonicalTokens(String token)throws Exception{var n=json.createObjectNode().put("expectedVersion",token).put("tenDot","Tên mới");assertThatThrownBy(()->parser.update(n)).isInstanceOf(DotFailure.class);}
 @Test void periodBoundsAndOrderingAreEnforced()throws Exception{parser.create(body().put("tietUuTienDau",1).put("tietUuTienCuoi",16));for(int value:new int[]{0,17,32767})assertThatThrownBy(()->parser.create(body().put("tietUuTienCuoi",value))).isInstanceOf(DotFailure.class);assertThatThrownBy(()->parser.create(body().put("tietUuTienDau",13))).isInstanceOf(DotFailure.class);assertThatThrownBy(()->parser.create(body().put("tietUuTienDau",1.5))).isInstanceOf(DotFailure.class);}
 @Test void unicodeLengthAndWhitespaceAreNotRepaired()throws Exception{parser.create(body().put("tenDot","😀".repeat(100)));for(String name:new String[]{"😀".repeat(101)," "," đầu","cuối "})assertThatThrownBy(()->parser.create(body().put("tenDot",name))).isInstanceOf(DotFailure.class);}
 @Test void paginationAndNewStates(){assertThat(DotRequests.query("0","25","id:desc","%_'",null,"102","CHO_PHO_PHONG_DUYET_KY").maKhoa()).isEqualTo("102");assertThatThrownBy(()->DotRequests.query("2147483647","100",null,null,null,null,null)).isInstanceOf(DotFailure.class);assertThatThrownBy(()->DotRequests.query(null,null,null,null,null,null,"CHO_DUYET")).isInstanceOf(DotFailure.class);}
 @Test void strictUtf8DuplicateKeysAndSizeLimit(){var r=new MockHttpServletRequest();r.setContentType("application/json");for(byte[] content:new byte[][]{new byte[]{(byte)0xc3,(byte)0x28},"{\"x\":1,\"x\":2}".getBytes(java.nio.charset.StandardCharsets.UTF_8),new byte[1048577]}){r.setContent(content);assertThatThrownBy(()->parser.body(r)).isInstanceOf(DotFailure.class);}}
 @Test void deleteRequiresSingleStrongQuotedVersion(){var r=new MockHttpServletRequest();assertThatThrownBy(()->parser.ifMatch(r)).isInstanceOfSatisfying(DotFailure.class,e->assertThat(e.status()).isEqualTo(428));r.addHeader("If-Match","\"AAAAAAAAAAE=\"");assertThat(parser.ifMatch(r)).hasSize(8);r.addHeader("If-Match","\"AAAAAAAAAAI=\"");assertThatThrownBy(()->parser.ifMatch(r)).isInstanceOf(DotFailure.class);}
}
