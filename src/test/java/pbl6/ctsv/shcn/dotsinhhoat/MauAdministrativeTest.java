package pbl6.ctsv.shcn.dotsinhhoat;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.shcn.dotsinhhoat.validation.MauRequests;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.*;
import pbl6.ctsv.shcn.dotsinhhoat.service.DotService;
import pbl6.ctsv.shcn.dotsinhhoat.exception.DotFailure;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;
class MauAdministrativeTest {
 @Test void TWOFORM_01_writeCanonicalizesLegacyCodeWithoutDroppingAnyOfFiveKeys(){
  var f=new MauServiceTest();f.setup();var old=new HanhChinh("BM_CNL_02","Tiêu đề riêng","Lần 1","Nơi nhận riêng","Số 148/TB-ĐHBK");var input=new Input(f.f.token,"Mẫu",pbl6.ctsv.shcn.dotsinhhoat.validation.TemplateDictionary.defaults(),old);
  f.f.service.execute(f.f.principal,DotService.Action.PREPARE,a->f.service.save(7,input,a));
  var captor=org.mockito.ArgumentCaptor.forClass(Input.class);verify(f.repo).save(eq(7L),captor.capture(),any(),any());assertEquals(old.forClassTemplate(),captor.getValue().cauHinhHanhChinh());assertEquals(5,new ObjectMapper().valueToTree(captor.getValue().cauHinhHanhChinh()).size());assertEquals("BM_CNL_02",old.maBieuMau());
 }
 @Test void CV08_MAU_01_acceptsAdministrativeShellWithEmptyNoticeReference()throws Exception{
  var json=new ObjectMapper();var body=json.createObjectNode().put("expectedVersion","AAAAAAAAAAA=").put("tenMau","Biên bản");body.set("muc",json.valueToTree(pbl6.ctsv.shcn.dotsinhhoat.validation.TemplateDictionary.defaults()));
  for(var section:body.path("muc"))((com.fasterxml.jackson.databind.node.ObjectNode)section).remove("laMucHeThong");
  body.putObject("cauHinhHanhChinh").put("maBieuMau","BM_CNL_01").put("tieuDe","BIÊN BẢN SINH HOẠT CHỦ NHIỆM").put("lanSinhHoat","").put("kinhGui","Phòng Công tác Sinh viên").put("canCuThongBao","");
  assertDoesNotThrow(()->new MauRequests().parse(body));
 }
 @ParameterizedTest @ValueSource(strings={"NHAP","BI_TRA_LAI","DA_DUYET_KY"}) void CV08_MAU_02_patchAllowsOnlyAdministrativeReferenceBeforePublication(String state){
  var f=new MauServiceTest();f.setup();ReflectionTestUtils.setField(f.root,"trangThai",state);when(f.repo.find(7)).thenReturn(f.template);when(f.repo.administrative(f.template)).thenReturn(HanhChinh.defaults());
  f.f.service.execute(f.f.principal,DotService.Action.PREPARE,a->f.service.patchAdministrative(7,new HanhChinhPatch(f.f.token,"Thông báo 12/CTSV"),a));
  verify(f.repo).patchAdministrative(eq(7L),eq(f.f.token),eq(new HanhChinh("BM_CNL_01","BÁO CÁO TÌNH HÌNH SINH HOẠT LỚP SINH VIÊN","","Ban Chủ nhiệm khoa; Phòng Công tác Sinh viên.","Thông báo 12/CTSV")),any(),any());verify(f.repo,never()).save(anyLong(),any(),any(),any());
 }
 @ParameterizedTest @ValueSource(strings={"CHO_PHO_PHONG_DUYET_KY","DA_PHAT_HANH"}) void CV08_MAU_03_patchRejectsClosedState(String state){var f=new MauServiceTest();f.setup();ReflectionTestUtils.setField(f.root,"trangThai",state);assertEquals("STATE_CONFLICT",assertThrows(DotFailure.class,()->f.f.service.execute(f.f.principal,DotService.Action.PREPARE,a->f.service.patchAdministrative(7,new HanhChinhPatch(f.f.token,""),a))).code());verify(f.repo,never()).patchAdministrative(anyLong(),any(),any(),any(),any());}
 @Test void CV08_MAU_04_patchRejectsLockedTemplateAndStaleVersion(){var f=new MauServiceTest();f.setup();when(f.repo.find(7)).thenReturn(f.template);when(f.template.state()).thenReturn("DA_KHOA");assertEquals("STATE_CONFLICT",assertThrows(DotFailure.class,()->f.f.service.execute(f.f.principal,DotService.Action.PREPARE,a->f.service.patchAdministrative(7,new HanhChinhPatch(f.f.token,""),a))).code());assertEquals("VERSION_CONFLICT",assertThrows(DotFailure.class,()->f.f.service.execute(f.f.principal,DotService.Action.PREPARE,a->f.service.patchAdministrative(7,new HanhChinhPatch(new byte[8],""),a))).code());}
 @Test void CV08_MAU_05_patchRejectsUnknownFieldsAndOversizedReference()throws Exception{var json=new ObjectMapper();var validator=new MauRequests();for(String body:new String[]{"{\"expectedVersion\":\"AAAAAAAAAAE=\",\"canCuThongBao\":\"\",\"tenMau\":\"mutate\"}","{\"expectedVersion\":\"AAAAAAAAAAE=\",\"canCuThongBao\":\""+"x".repeat(2001)+"\"}"})assertThrows(DotFailure.class,()->validator.administrativePatch(json.readTree(body)));}
}
