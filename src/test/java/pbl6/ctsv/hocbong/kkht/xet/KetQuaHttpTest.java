package pbl6.ctsv.hocbong.kkht.xet;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.xet.controller.KetQuaController;
import pbl6.ctsv.hocbong.kkht.xet.dto.KetQuaDtos.*;
import pbl6.ctsv.hocbong.kkht.xet.service.KetQuaService;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetNhomDtos;
import pbl6.ctsv.hocbong.web.HocBongErrors;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
class KetQuaHttpTest {
 final AuthAccess auth=mock(AuthAccess.class);final FoundationAccess identities=mock(FoundationAccess.class);final FoundationRoleAccess roles=mock(FoundationRoleAccess.class);
 final PlatformTransactionManager manager=mock(PlatformTransactionManager.class);final KetQuaService service=mock(KetQuaService.class);
 final String base="/api/ctsv/hoc-bong/kkht/dot-xet/7/lan-xet/8",media=DotXetNhomDtos.MEDIA_TYPE,revision="A".repeat(43);final UUID key=UUID.fromString("d9cbaad6-1545-4fc3-a4b4-4feea87e3ca4");MockMvc mvc;
 String body(){return "{\"requestId\":\""+key+"\",\"resultHash\":\""+revision+"\",\"selection\":{\"mode\":\"explicit\",\"resultIds\":[\"9\"]}}";}
 @BeforeEach void setup(){for(String token:List.of("cv","sv","admin")){var p=new AuthAccess.Principal(token,UUID.randomUUID(),0);when(auth.verifyAccessToken(token)).thenReturn(p);when(identities.identify(p,false)).thenReturn(new FoundationAccess.Identity(token.equals("cv")?301:302,null,p));}
  when(roles.findActiveGlobalRole(301,"HOC_BONG","cv_ctsv")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(74)));when(manager.getTransaction(any())).thenAnswer(c->new SimpleTransactionStatus());
  mvc=MockMvcBuilders.standaloneSetup(new KetQuaController(auth,new HocBongAccess(manager,identities,roles,pbl6.ctsv.hocbong.access.HocBongAuthzFixture.fromMockedGrant(roles)),service,new ObjectMapper().findAndRegisterModules())).setControllerAdvice(new HocBongErrors(),new HocBongErrors.MethodErrors()).build();
 }
 @Test void allSixOperationsAuthorizeBeforeParsingStudentAndAuthAdminInput()throws Exception{
  for(String token:List.of("sv","admin")){for(String p:List.of("/ket-qua","/ket-qua/bad","/lua-chon-xuat","/lua-chon-xuat/bad"))mvc.perform(get(base.replace("/7/","/bad/")+p+"?extra=x").header("Authorization","Bearer "+token)).andExpect(status().isForbidden());
   for(String p:List.of("/lua-chon-xuat","/lua-chon-xuat/xem-truoc"))mvc.perform(post(base+p).header("Authorization","Bearer "+token).content("broken")).andExpect(status().isForbidden());}
  mvc.perform(get(base+"/ket-qua")).andExpect(status().isUnauthorized());verifyNoInteractions(service);
 }
 @Test void strictSelectionUuidRevisionAndIdsCannotReachApplicationOnInvalidInput()throws Exception{
  for(String b:List.of("{}",body().replace("\"resultHash\":","\"resultHash\":\"bad\",\"resultHash\":"),body().replace("[\"9\"]","[9]"),body().replace("[\"9\"]","[\"9\",\"9\"]"),body().replace("[\"9\"]","[\"9223372036854775808\"]"),body().replace("explicit","unknown"),body().replace(revision,"B".repeat(43)),body().replace(key.toString(),"bad"),body().replace("\"explicit\",\"resultIds\":[\"9\"]","\"all\",\"resultIds\":[\"9\"]")))
   mvc.perform(post(base+"/lua-chon-xuat").header("Authorization","Bearer cv").header("If-Match","\""+revision+"\"").accept(media).contentType("application/json").content(b)).andExpect(status().isBadRequest());
  verifyNoInteractions(service);
 }
 @Test void missingWritePreconditionAndUnpublishedResultsAreExplicit()throws Exception{
  mvc.perform(post(base+"/lua-chon-xuat").header("Authorization","Bearer cv").accept(media).contentType("application/json").content(body())).andExpect(status().isPreconditionRequired());
  when(service.danhSach(eq(7L),eq(8L),any(),any(),any(),any(),any(),anyBoolean())).thenThrow(new HocBongFailure(409,"RESULT_NOT_AVAILABLE"));mvc.perform(get(base+"/ket-qua").header("Authorization","Bearer cv").accept(media)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RESULT_NOT_AVAILABLE"));
 }
 @Test void resultPageAndPreviewKeepExactHashNoStoreAndTwoHundredLimit()throws Exception{
  when(service.danhSach(eq(7L),eq(8L),any(),any(),any(),any(),any(),anyBoolean())).thenReturn(new Trang("8",revision,List.of(),List.of(),0,200,0));
  mvc.perform(get(base+"/ket-qua?size=200").header("Authorization","Bearer cv").accept(media)).andExpect(status().isOk()).andExpect(header().string("ETag","\""+revision+"\"")).andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("Vary","Accept"));
  for(String query:List.of("size=201","page=1&page=2","cohortId=1","status=dat","programId=3","internalMajorId=2","needsReview=1","needsReview=true&needsReview=false"))mvc.perform(get(base+"/ket-qua?"+query).header("Authorization","Bearer cv").accept(media)).andExpect(status().isBadRequest());
  when(service.xemTruoc(eq(7L),eq(8L),any())).thenReturn(new XemTruoc("8",revision,List.of("9"),List.of(),1,"123.456789"));
  mvc.perform(post(base+"/lua-chon-xuat/xem-truoc").header("Authorization","Bearer cv").accept(media).contentType("application/json").content(body().replace("\"requestId\":\""+key+"\",",""))).andExpect(status().isOk()).andExpect(jsonPath("$.totalAmount").value("123.456789"));
 }
 @Test void committedSelectionAndReplayExposeExactVersionLocation()throws Exception{
  var row=new DaLuu("10","8",1,key,revision,List.of("9"),List.of(),1,"123","301",OffsetDateTime.parse("2026-12-03T00:00:00Z"));
  for(boolean replay:List.of(false,true)){when(service.luu(eq(7L),eq(8L),any(),eq(key),any(),any())).thenReturn(new KetQuaLuu(row,replay));mvc.perform(post(base+"/lua-chon-xuat").header("Authorization","Bearer cv").header("If-Match","\""+revision+"\"").accept(media).contentType("application/json").content(body())).andExpect(status().is(replay?200:201)).andExpect(header().string("Location",base+"/lua-chon-xuat/10")).andExpect(jsonPath("$.resultIds[0]").value("9"));}
 }
 @Test void nameSearchIsAValidatedReadFilterAndDoesNotChangeTheResultTag()throws Exception{
  when(service.danhSach(eq(7L),eq(8L),any(),any(),any(),any(),any(),anyBoolean())).thenReturn(new Trang("8",revision,List.of(),List.of(),0,20,0));
  mvc.perform(get(base+"/ket-qua").param("q","  Nguyễn Tiến  ").param("status","DAT").param("cohortId","1").param("groupId","2").header("Authorization","Bearer cv").accept(media)).andExpect(status().isOk()).andExpect(header().string("ETag","\""+revision+"\"")).andExpect(header().string("Cache-Control","no-store"));
  verify(service).danhSach(eq(7L),eq(8L),any(),eq("DAT"),eq(1L),eq(2L),eq("Nguyễn Tiến"),eq(false));
 }

 @Test void reviewFilterCombinesWithExistingStatusWithoutChangingHash()throws Exception{
  when(service.danhSach(eq(7L),eq(8L),any(),eq("KHONG_DAT"),isNull(),isNull(),isNull(),eq(true))).thenReturn(new Trang("8",revision,List.of(),List.of(),0,20,0));
  mvc.perform(get(base+"/ket-qua?status=KHONG_DAT&needsReview=true").header("Authorization","Bearer cv").accept(media)).andExpect(status().isOk()).andExpect(header().string("ETag","\""+revision+"\""));
  verify(service).danhSach(eq(7L),eq(8L),any(),eq("KHONG_DAT"),isNull(),isNull(),isNull(),eq(true));
 }

 @Test void invalidSearchAndDuplicateQueryCannotReachServiceAndRightsStillComeFirst()throws Exception{
  for(String value:List.of("x".repeat(101),"An\u0000B","An\nB","\nAn","An\t","\r"))mvc.perform(get(base+"/ket-qua").param("q",value).header("Authorization","Bearer cv").accept(media)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
  mvc.perform(get(base+"/ket-qua").param("q","An","Bình").header("Authorization","Bearer cv").accept(media)).andExpect(status().isBadRequest());
  mvc.perform(get(base+"/ket-qua").param("q","x".repeat(101)).header("Authorization","Bearer sv").accept(media)).andExpect(status().isForbidden());verifyNoInteractions(service);
 }

}
