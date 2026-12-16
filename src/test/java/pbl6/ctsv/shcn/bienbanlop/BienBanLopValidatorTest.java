package pbl6.ctsv.shcn.bienbanlop;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import pbl6.ctsv.shcn.bienbanlop.dto.BienBanLopDtos.*;
import pbl6.ctsv.shcn.bienbanlop.exception.BienBanLopFailure;
import pbl6.ctsv.shcn.bienbanlop.validation.BienBanLopValidator;
import pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.Muc;
import pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.Truong;
import static org.assertj.core.api.Assertions.*;

class BienBanLopValidatorTest {
    final ObjectMapper json=new ObjectMapper();
    final BienBanLopValidator validator=new BienBanLopValidator();
    ObjectNode body() { var n=json.createObjectNode().putNull("version").putNull("tongSoSv").putNull("soSvCoMat").putNull("soSvVangMat");n.set("noiDung",json.createObjectNode());n.set("kienNghiSinhVien",json.createArrayNode());n.set("kienNghiGvcn",json.createArrayNode());return n; }
    Muc section(String type,boolean required) { return new Muc("TEST","Test",2,"NOI_DUNG",required,List.of(new Truong("FIELD","Field",type,required,"NGUOI_NHAP",null)),false); }
    Input input(Integer total,Integer present,Integer absent,ObjectNode content) { return new Input(null,total,present,absent,content,List.of(),List.of()); }
    void invalid(org.assertj.core.api.ThrowableAssert.ThrowingCallable action) { assertThatThrownBy(action).isInstanceOfSatisfying(BienBanLopFailure.class,e->assertThat(e.code()).isEqualTo("VALIDATION_ERROR")); }
    @Test void BB01_VAL_01_draftAllowsMissingRequiredFieldsAndAttendance() { assertThat(validator.validate(validator.parse(body()),List.of(section("VAN_BAN",true)),json.createObjectNode(),false)).isEmpty(); }
    @Test void BB01_VAL_02_signingRequiresAttendanceAndRequiredFields() { invalid(()->validator.validate(validator.parse(body()),List.of(section("VAN_BAN",true)),json.createObjectNode(),true)); invalid(()->validator.validate(input(0,0,0,json.createObjectNode()),List.of(section("VAN_BAN",true)),json.createObjectNode(),true)); }
    @ParameterizedTest @CsvSource({"40,38,2","0,0,0","2147483647,2147483647,0"})
    void BB01_VAL_03_validAttendance(int a,int b,int c) { validator.validate(input(a,b,c,json.createObjectNode()),List.of(),json.createObjectNode(),false); }
    @Test void BB01_VAL_04_partialNegativeMismatchAndOverflowRejected() { for(Input i:List.of(input(1,null,1,json.createObjectNode()),input(-1,0,0,json.createObjectNode()),input(2,1,0,json.createObjectNode()),input(2147483647,2147483647,2147483647,json.createObjectNode()))) invalid(()->validator.validate(i,List.of(),json.createObjectNode(),false)); }
    @ParameterizedTest @CsvSource({"CHUOI,\"chuỗi\"","VAN_BAN,\"nội dung\"","SO_NGUYEN,0","BOOLEAN,false","NGAY,\"2026-12-14\""})
    void BB01_VAL_05_correctDynamicTypes(String type,String value) throws Exception { var content=json.createObjectNode();content.putObject("TEST").set("FIELD",json.readTree(value));assertThat(validator.validate(input(0,0,0,content),List.of(section(type,true)),json.createObjectNode(),true)).isEqualTo(content); }
    @ParameterizedTest @CsvSource({"CHUOI,1","VAN_BAN,true","SO_NGUYEN,1.0","SO_NGUYEN,2147483648","BOOLEAN,\"false\"","NGAY,\"2026-02-30\"","NGAY,\"14/12/2026\""})
    void BB01_VAL_06_wrongDynamicTypes(String type,String value) throws Exception { var content=json.createObjectNode();content.putObject("TEST").set("FIELD",json.readTree(value));invalid(()->validator.validate(input(null,null,null,content),List.of(section(type,false)),json.createObjectNode(),false)); }
    @Test void BB01_VAL_07_unknownSectionAndFieldRejected() { var n=json.createObjectNode();n.putObject("UNKNOWN");invalid(()->validator.validate(input(null,null,null,n),List.of(section("CHUOI",false)),json.createObjectNode(),false));n.removeAll().putObject("TEST").put("ALIEN","x");invalid(()->validator.validate(input(null,null,null,n),List.of(section("CHUOI",false)),json.createObjectNode(),false)); }
    @Test void BB01_VAL_08_systemValuesComeFromSnapshot() { var s=new Muc("TEST","Test",2,"NOI_DUNG",true,List.of(new Truong("FIELD","Field","CHUOI",true,"HE_THONG","GVCN_HO_TEN")),false);var snapshot=json.createObjectNode().put("tenGiaoVien","Thầy A");var n=validator.validate(input(0,0,0,json.createObjectNode()),List.of(s),snapshot,true);assertThat(n.path("TEST").path("FIELD").asText()).isEqualTo("Thầy A");n.withObject("TEST").put("FIELD","Thầy B");invalid(()->validator.validate(input(0,0,0,n),List.of(s),snapshot,false)); }
    @Test void BB01_VAL_09_recommendationTrimAndStableId() { var n=body();n.withArray("kienNghiSinhVien").addObject().put("id","17").put("noiDung","  Đề xuất  ");var i=validator.parse(n);assertThat(i.kienNghiSinhVien()).containsExactly(new KienNghiInput(17L,"Đề xuất")); }
    @ParameterizedTest @ValueSource(strings={"","   ","\u2003\u00a0"})
    void BB01_VAL_10_blankRecommendationRejected(String text) { var n=body();n.withArray("kienNghiGvcn").addObject().putNull("id").put("noiDung",text);invalid(()->validator.parse(n)); }
    @Test void BB01_VAL_11_recommendationLengthAndDuplicateId() { var n=body();n.withArray("kienNghiSinhVien").addObject().putNull("id").put("noiDung","x".repeat(4001));invalid(()->validator.parse(n));n.withArray("kienNghiSinhVien").removeAll().addObject().put("id","1").put("noiDung","x");n.withArray("kienNghiGvcn").addObject().put("id","1").put("noiDung","y");invalid(()->validator.parse(n)); }
    @Test void BB01_VAL_12_noClientSnapshotStateOrVideoField() { for(String field:List.of("link_minh_chung","linkMinhChung","thongTinChot","trangThai","hoanThienDeKy")) { var n=body().put(field,"x");invalid(()->validator.parse(n)); } }
    @Test void BB01_VAL_13_versionMustBeCanonicalEightBytes() { assertThat(validator.parse(body().put("version","AAAAAAAAAAA=")).version()).hasSize(8);for(String v:List.of("","AA==","AAAAAAAAAAA","AAAAAAAAAAB=")) invalid(()->validator.parse(body().put("version",v))); }
}
