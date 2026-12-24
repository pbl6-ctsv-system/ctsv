package pbl6.ctsv.hocbong.kkht.banxuat.service;
import java.io.ByteArrayInputStream;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.hocbong.kkht.banxuat.controller.BanXuatCuoiController;
import pbl6.ctsv.hocbong.web.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
class BanXuatCuoiHttpTest {
 final AuthAccess auth=mock(AuthAccess.class);final FoundationAccess identities=mock(FoundationAccess.class);final FoundationRoleAccess roles=mock(FoundationRoleAccess.class);final PlatformTransactionManager manager=mock(PlatformTransactionManager.class);
 final BanXuatCuoiService service=mock(BanXuatCuoiService.class);final AtomicBoolean allowed=new AtomicBoolean(true);
 final String base="/api/ctsv/hoc-bong/kkht/dot-xet/7/lan-xet/8/hoi-dong/12/danh-sach-nhan-hoc-bong";MockMvc mvc;
 final BanXuatCuoiService.NguCanh context=new BanXuatCuoiService.NguCanh(7,8,12,1,"2025-2026_HKII_Dot1_Nhóm CNTT.xlsx",BanXuatCuoiExcelTest.plan(2));
 @BeforeEach void setup(){
  var principal=new AuthAccess.Principal("cv",UUID.randomUUID(),0);when(auth.verifyAccessToken("cv")).thenReturn(principal);when(identities.identify(any(),eq(false))).thenAnswer(i->new FoundationAccess.Identity(301,null,i.getArgument(0)));
  var authz=mock(FoundationAuthzPort.class);when(authz.checkManagement(anyLong(),any(),anyString())).thenAnswer(i->allowed.get()&&QuyenHocBong.READ.equals(i.getArgument(2))?FoundationAuthzPort.AuthorizationDecision.allow():FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
  when(manager.getTransaction(any())).thenAnswer(i->new SimpleTransactionStatus());
  mvc=MockMvcBuilders.standaloneSetup(new BanXuatCuoiController(auth,new HocBongAccess(manager,identities,roles,authz),service,new BanXuatCuoiExcel())).setMessageConverters(new BanXuatExcelHttpConverter(),new org.springframework.http.converter.json.MappingJackson2HttpMessageConverter()).setControllerAdvice(new HocBongErrors(),new HocBongErrors.MethodErrors()).build();
  when(service.chuanBi(7,8,12,null)).thenReturn(context);when(service.chuanBi(7,8,12,7L)).thenReturn(context);
  when(service.trang(eq(context),any())).thenAnswer(i->((List<Long>)i.getArgument(1)).stream().map(id->new BanXuatCuoiExcel.ChiTietDong(BanXuatExcelTest.row(id),"23T_DT1")).toList());
 }
 @Test void readOnlyPermissionAllowsStatusWithoutDecisionGrant()throws Exception{
  when(service.trangThai(7,8,12)).thenReturn(new BanXuatCuoiService.TrangThai("7","8","12",true));
  mvc.perform(get(base).header("Authorization","Bearer cv").accept(ConfiguredGroupMedia.CURRENT)).andExpect(status().isOk()).andExpect(jsonPath("$.confirmed").value(true)).andExpect(header().string("Cache-Control","no-store"));verifyNoInteractions(roles);
 }
 @Test void authAndGrantAreCheckedBeforeParsing()throws Exception{
  mvc.perform(get(base+".xlsx")).andExpect(status().isUnauthorized());allowed.set(false);
  mvc.perform(get(base.replace("/7/","/bad/")+".xlsx?unknown=x").header("Authorization","Bearer cv")).andExpect(status().isForbidden());verifyNoInteractions(service);
 }
 @Test void strictQueryRejectsPageSearchDuplicatesAndInvalidGroup()throws Exception{
  for(String q:List.of("page=0","q=name","groupId=0","groupId=07","groupId=7&groupId=8","groupId="))mvc.perform(get(base+".xlsx?"+q).header("Authorization","Bearer cv").accept(BanXuatExcel.CONTENT_TYPE)).andExpect(status().isBadRequest());
  mvc.perform(get(base+".xlsx").header("Authorization","Bearer cv").accept("application/json")).andExpect(status().isBadRequest());verifyNoInteractions(service);
 }
 @Test void bothRoutesStreamExactWorkbookWithSafeUnicodeAttachmentAndLateCheck()throws Exception{
  for(String route:List.of(base,base.replace("/hoc-bong/","/hoc-bong/quan-ly/"))){
   var result=mvc.perform(get(route+".xlsx?groupId=7").with(r->{pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzRequestContext.bind(r,new pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzRequestContext(auth.verifyAccessToken("cv"),new FoundationAuthzPort.UserIdentity(301,null,99L),List.of("ctsv.access"),4,8));return r;}).header("Authorization","Bearer cv").accept(BanXuatExcel.CONTENT_TYPE)).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("X-Content-Type-Options","nosniff")).andReturn();
   assertThat(org.springframework.http.ContentDisposition.parse(result.getResponse().getHeader("Content-Disposition")).getFilename()).isEqualTo(context.filename());
   try(var book=WorkbookFactory.create(new ByteArrayInputStream(result.getResponse().getContentAsByteArray()))){assertThat(book.getSheet("Danh sách").getLastRowNum()).isEqualTo(1);}
  }
  verify(service,times(2)).kiemTra(7,8,12);verify(auth,times(2)).requireCtsvAccess(any(),any());verifyNoInteractions(roles);
 }
 @Test void revokedGrantAfterRenderReturnsNoAttachmentOrWorkbook()throws Exception{
  when(service.trang(eq(context),any())).thenAnswer(i->{allowed.set(false);return List.of(new BanXuatCuoiExcel.ChiTietDong(BanXuatExcelTest.row(1),null));});
  mvc.perform(get(base+".xlsx").header("Authorization","Bearer cv").accept(BanXuatExcel.CONTENT_TYPE)).andExpect(status().isForbidden()).andExpect(header().doesNotExist("Content-Disposition")).andExpect(content().contentType("application/problem+json"));verify(service,never()).kiemTra(anyLong(),anyLong(),anyLong());
 }
 @Test void unconfirmedReviewCannotRender()throws Exception{
  when(service.chuanBi(7,8,12,null)).thenThrow(new pbl6.ctsv.hocbong.exception.HocBongFailure(409,"REVIEW_NOT_CONFIRMED"));
  mvc.perform(get(base+".xlsx").header("Authorization","Bearer cv").accept(BanXuatExcel.CONTENT_TYPE)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REVIEW_NOT_CONFIRMED")).andExpect(header().doesNotExist("Content-Disposition"));verify(service,never()).trang(any(),any());
 }
 @Test void filenameUsesSafeYearAndExactGroupName(){
  assertThat(BanXuatCuoiService.tenTep("2025/2026",2,1,"Nhóm CNTT")).isEqualTo("2025-2026_HKII_Dot1_Nhóm CNTT.xlsx");
  assertThat(BanXuatCuoiService.tenTep("2025/2026",1,2,"N\r\nA/B\u202e")).isEqualTo("2025-2026_HKI_Dot2_NA-B.xlsx");
 }
}
