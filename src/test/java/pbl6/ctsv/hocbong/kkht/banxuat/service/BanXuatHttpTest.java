package pbl6.ctsv.hocbong.kkht.banxuat.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.util.*;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.kkht.banxuat.controller.BanXuatController;
import pbl6.ctsv.hocbong.kkht.banxuat.dto.BanXuatDtos.*;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetNhomDtos;
import pbl6.ctsv.hocbong.web.HocBongErrors;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class BanXuatHttpTest {
 final AuthAccess auth=mock(AuthAccess.class);final FoundationAccess identities=mock(FoundationAccess.class);final FoundationRoleAccess roles=mock(FoundationRoleAccess.class);
 final PlatformTransactionManager manager=mock(PlatformTransactionManager.class);final BanXuatService service=mock(BanXuatService.class);final BanXuatExcel renderer=spy(new BanXuatExcel());
 final String base="/api/ctsv/hoc-bong/kkht/dot-xet/7/lan-xet/8/ban-xuat",media=DotXetNhomDtos.MEDIA_TYPE;
 final UUID key=UUID.fromString("c6e2135c-93cd-4802-88e4-23f242bfca12");MockMvc mvc;
 String body(){return "{\"requestId\":\""+key+"\",\"selectionId\":\"11\",\"templateVersion\":\""+BanXuatExcel.VERSION+"\"}";}
 @BeforeEach void setup(){for(String token:List.of("cv","sv","admin")){var p=new AuthAccess.Principal(token,UUID.randomUUID(),0);when(auth.verifyAccessToken(token)).thenReturn(p);when(identities.identify(p,false)).thenReturn(new FoundationAccess.Identity(token.equals("cv")?301:302,null,p));}
  when(roles.findActiveGlobalRole(301,"HOC_BONG","cv_ctsv")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(74)));when(manager.getTransaction(any())).thenAnswer(c->new SimpleTransactionStatus());
  mvc=MockMvcBuilders.standaloneSetup(new BanXuatController(auth,new HocBongAccess(manager,identities,roles,pbl6.ctsv.hocbong.access.HocBongAuthzFixture.fromMockedGrant(roles)),service,renderer,new ObjectMapper().findAndRegisterModules())).setMessageConverters(new pbl6.ctsv.hocbong.web.BanXuatExcelHttpConverter(),new org.springframework.http.converter.json.MappingJackson2HttpMessageConverter()).setControllerAdvice(new HocBongErrors(),new HocBongErrors.MethodErrors()).build();
 }
 @Test void allFiveOperationsAuthorizeBeforeParsingEvenForAuthAdmin()throws Exception{
  for(String token:List.of("sv","admin")){
   for(String suffix:List.of("","/bad","/lenh/bad","/bad/noi-dung"))mvc.perform(get(base.replace("/7/","/bad/")+suffix+"?extra=x").header("Authorization","Bearer "+token)).andExpect(status().isForbidden());
   mvc.perform(post(base).header("Authorization","Bearer "+token).content("broken")).andExpect(status().isForbidden());
  }
  mvc.perform(get(base)).andExpect(status().isUnauthorized());verifyNoInteractions(service,renderer);
 }
 @Test void confirmAndReplayExposeOnlyReferenceMetadata()throws Exception{
  var row=BanXuatExcelTest.context(1).export();for(boolean replay:List.of(false,true)){
   when(service.xacNhan(eq(7L),eq(8L),any(),any(),any())).thenReturn(new KetQua(row,replay));
   var result=mvc.perform(post(base).header("Authorization","Bearer cv").header("If-Match","\"abc\"").accept(media).contentType("application/json").content(body())).andExpect(status().is(replay?200:201)).andExpect(header().string("Location",base+"/12")).andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.selectionId").value("11")).andExpect(jsonPath("$.resultIds").doesNotExist()).andExpect(jsonPath("$.groups").doesNotExist()).andReturn();
   assertThat(new ObjectMapper().readTree(result.getResponse().getContentAsByteArray()).size()).isEqualTo(6);
  }
 }
 @Test void invalidJsonIdsTemplateUuidAndDuplicateFieldsNeverReachService()throws Exception{
  for(String b:List.of("{}",body().replace("\"11\"","11"),body().replace("\"11\"","\"01\""),body().replace("\"11\"","\"9223372036854775808\""),body().replace(key.toString(),"bad"),body().replace(BanXuatExcel.VERSION,"current"),body().replace("\"selectionId\":","\"selectionId\":\"12\",\"selectionId\":"),body().replace("}",",\"rows\":[]}"),body()+"{}"))
   mvc.perform(post(base).header("Authorization","Bearer cv").header("If-Match","\"abc\"").accept(media).contentType("application/json").content(b)).andExpect(status().isBadRequest());verifyNoInteractions(service);
 }
 @Test void missingIfMatchIs428AndReadQueryIsStrict()throws Exception{
  mvc.perform(post(base).header("Authorization","Bearer cv").accept(media).contentType("application/json").content(body())).andExpect(status().isPreconditionRequired());
  for(String q:List.of("size=201","page=1&page=2","page=-1","unknown=x"))mvc.perform(get(base+"?"+q).header("Authorization","Bearer cv").accept(media)).andExpect(status().isBadRequest());
  mvc.perform(get(base+"/12?extra=x").header("Authorization","Bearer cv").accept(media)).andExpect(status().isBadRequest());verifyNoInteractions(service);
 }
 @Test void historyExactAndActorLookupUseNoStoreAndDoNotRender()throws Exception{
  var row=BanXuatExcelTest.context(1).export();when(service.lichSu(eq(7L),eq(8L),any())).thenReturn(new Trang(List.of(row),0,20,1));when(service.doc(7,8,12)).thenReturn(row);when(service.lenh(eq(7L),eq(8L),eq(key),any())).thenReturn(row);
  for(String path:List.of(base,base+"/12",base+"/lenh/"+key))mvc.perform(get(path).header("Authorization","Bearer cv").accept(media)).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("Vary","Accept"));verifyNoInteractions(renderer);
 }
 @Test void downloadParsesRealWorkbookAndRechecksRightsBeforeBytes()throws Exception{
  var context=BanXuatExcelTest.context(2);when(service.chuanBi(7,8,12)).thenReturn(context);when(service.doc(7,8,12)).thenReturn(context.export());when(service.trang(eq(7L),eq(8L),eq(context),any())).thenAnswer(i->((List<Long>)i.getArgument(3)).stream().map(BanXuatExcelTest::row).toList());
  var result=mvc.perform(get(base+"/12/noi-dung").header("Authorization","Bearer cv").accept(BanXuatExcel.CONTENT_TYPE)).andExpect(status().isOk()).andExpect(content().contentType(BanXuatExcel.CONTENT_TYPE)).andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("X-Content-Type-Options","nosniff")).andExpect(header().string("Content-Disposition","attachment; filename=\"hoc-bong-kkht-dot-7-ban-12.xlsx\"")).andReturn();
  try(var book=WorkbookFactory.create(new ByteArrayInputStream(result.getResponse().getContentAsByteArray()))){assertThat(book.getSheet("Danh sách").getLastRowNum()).isEqualTo(2);assertThat(book.getSheet("Quỹ nhóm")).isNotNull();}verify(service).doc(7,8,12);verify(roles,atLeast(3)).findActiveGlobalRole(301,"HOC_BONG","cv_ctsv");
 }
 @Test void grantRevokedAfterReadingPreventsWorkbookDisclosure()throws Exception{
  var context=BanXuatExcelTest.context(1);when(service.chuanBi(7,8,12)).thenReturn(context);when(service.trang(eq(7L),eq(8L),eq(context),any())).thenAnswer(i->{when(roles.findActiveGlobalRole(301,"HOC_BONG","cv_ctsv")).thenReturn(Optional.empty());return List.of(BanXuatExcelTest.row(1));});
  mvc.perform(get(base+"/12/noi-dung").header("Authorization","Bearer cv").accept(BanXuatExcel.CONTENT_TYPE)).andExpect(status().isForbidden()).andExpect(content().contentType("application/problem+json"));verify(service,never()).doc(anyLong(),anyLong(),anyLong());
 }
 @Test void precommitIoFailureClearsAttachmentHeadersLengthAndBufferedZipBytes()throws Exception{
  var context=BanXuatExcelTest.context(1);when(service.chuanBi(7,8,12)).thenReturn(context);when(service.doc(7,8,12)).thenReturn(context.export());
  for(boolean partial:List.of(false,true)){
   var file=mock(BanXuatExcel.TepTam.class);when(file.kichThuoc()).thenReturn(10000L);doAnswer(i->{if(partial)((java.io.OutputStream)i.getArgument(0)).write(new byte[]{80,75,3,4});throw new java.io.IOException("SYN copy failed");}).when(file).saoChep(any());doReturn(file).when(renderer).tao(any(),any());
   var result=mvc.perform(get(base+"/12/noi-dung").header("Authorization","Bearer cv").accept(BanXuatExcel.CONTENT_TYPE)).andExpect(status().isServiceUnavailable()).andExpect(content().contentType("application/problem+json")).andExpect(header().doesNotExist("Content-Disposition")).andExpect(jsonPath("$.code").value("DEPENDENCY_UNAVAILABLE")).andReturn();
   assertThat(result.getResponse().getHeader("Content-Length")).isNotEqualTo("10000");assertThat(new ObjectMapper().readTree(result.getResponse().getContentAsByteArray()).isObject()).isTrue();verify(file).close();
  }
 }

 void canonicalMvc(){mvc=MockMvcBuilders.standaloneSetup(new BanXuatController(auth,new HocBongAccess(manager,identities,roles,pbl6.ctsv.hocbong.access.HocBongAuthzFixture.fromMockedGrant(roles)),service,renderer,new ObjectMapper().findAndRegisterModules()))
  .setMessageConverters(new pbl6.ctsv.hocbong.web.BanXuatExcelHttpConverter(),new org.springframework.http.converter.json.MappingJackson2HttpMessageConverter()).setControllerAdvice(new HocBongErrors(),new pbl6.ctsv.foundation.authz.AuthzWebAdvice((pbl6.ctsv.foundation.authz.PermissionCatalogCache)null)).build();}
 org.springframework.test.web.servlet.request.RequestPostProcessor trusted(){return r->{var p=auth.verifyAccessToken("cv");pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzRequestContext.bind(r,new pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzRequestContext(p,new FoundationAuthzPort.UserIdentity(301,null,99L),List.of("ctsv.access"),4,8));return r;};}
 String canonical(){return base.replace("/hoc-bong/","/hoc-bong/quan-ly/")+"/12/noi-dung";}
 void workbook(){var c=BanXuatExcelTest.context(1);when(service.chuanBi(7,8,12)).thenReturn(c);when(service.doc(7,8,12)).thenReturn(c.export());when(service.trang(eq(7L),eq(8L),eq(c),any())).thenReturn(List.of(BanXuatExcelTest.row(1)));}
 @Test void HBAZ_authRevokedDuringRenderCannotDiscloseCanonicalWorkbook()throws Exception{canonicalMvc();workbook();var denied=mock(pbl6.ctsv.auth.AuthFailure.class);when(denied.status()).thenReturn(403);when(denied.code()).thenReturn("ACCOUNT_DISABLED");
  when(service.trang(anyLong(),anyLong(),any(),any())).thenAnswer(i->{doThrow(denied).when(auth).requireCtsvAccess(any(),any());return List.of(BanXuatExcelTest.row(1));});
  mvc.perform(get(canonical()).with(trusted()).header("Authorization","Bearer cv").accept(BanXuatExcel.CONTENT_TYPE)).andExpect(status().isForbidden()).andExpect(header().doesNotExist("Content-Disposition"));
 }
 @Test void HBAZ_changedIdentityBindingDuringRenderCannotDiscloseCanonicalWorkbook()throws Exception{canonicalMvc();workbook();
  when(service.trang(anyLong(),anyLong(),any(),any())).thenAnswer(i->{when(identities.identify(any(),eq(false))).thenAnswer(v->new FoundationAccess.Identity(302,null,v.getArgument(0)));return List.of(BanXuatExcelTest.row(1));});
  mvc.perform(get(canonical()).with(trusted()).header("Authorization","Bearer cv").accept(BanXuatExcel.CONTENT_TYPE)).andExpect(status().isForbidden()).andExpect(header().doesNotExist("Content-Disposition"));
 }
 @Test void HBAZ_canonicalWorkbookUsesSharedRevisionAndPrivateAuthorizationVary()throws Exception{canonicalMvc();workbook();
  mvc.perform(get(canonical()).with(trusted()).header("Authorization","Bearer cv").accept(BanXuatExcel.CONTENT_TYPE)).andExpect(status().isOk()).andExpect(header().string("X-Authz-Revision","c4-u8")).andExpect(header().string("Cache-Control","no-store, private")).andExpect(header().string("Vary",org.hamcrest.Matchers.containsString("Authorization")));
 }
}
