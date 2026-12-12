package pbl6.ctsv.hocbong.kkht.xet;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.xet.controller.LanXetController;
import pbl6.ctsv.hocbong.kkht.xet.dto.LanXetDtos.*;
import pbl6.ctsv.hocbong.kkht.xet.service.LanXetService;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetNhomDtos;
import pbl6.ctsv.hocbong.web.HocBongErrors;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real MVC/parser/capability precedence. Service/Auth/transaction manager mocked, not SQL or HTTP DEV. */
class LanXetHttpTest {
 final AuthAccess auth=mock(AuthAccess.class);final FoundationAccess identities=mock(FoundationAccess.class);final FoundationRoleAccess roles=mock(FoundationRoleAccess.class);
 final PlatformTransactionManager manager=mock(PlatformTransactionManager.class);final LanXetService service=mock(LanXetService.class);
 final String base="/api/ctsv/hoc-bong/kkht/dot-xet/7",media=DotXetNhomDtos.MEDIA_TYPE,revision="A".repeat(43);
 final UUID key=UUID.fromString("d9cbaad6-1545-4fc3-a4b4-4feea87e3ca4");MockMvc mvc;
 String body(){return "{\"requestId\":\""+key+"\",\"contextRevision\":\""+revision+"\",\"fundRevision\":\""+revision+"\"}";}
 @BeforeEach void setup(){
  for(String token:List.of("cv","sv","admin")){var p=new AuthAccess.Principal(token,UUID.randomUUID(),0);when(auth.verifyAccessToken(token)).thenReturn(p);when(identities.identify(p,false)).thenReturn(new FoundationAccess.Identity(token.equals("cv")?301:302,null,p));}
  when(roles.findActiveGlobalRole(301,"HOC_BONG","cv_ctsv")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(74)));
  when(manager.getTransaction(any())).thenAnswer(c->new SimpleTransactionStatus());mvc=MockMvcBuilders.standaloneSetup(new LanXetController(auth,new HocBongAccess(manager,identities,roles,pbl6.ctsv.hocbong.access.HocBongAuthzFixture.fromMockedGrant(roles)),service,new ObjectMapper().findAndRegisterModules())).setControllerAdvice(new HocBongErrors(),new HocBongErrors.MethodErrors()).build();
 }
 @Test void roleBeforeMalformedInputForAllFiveOperations()throws Exception{
  for(String token:List.of("sv","admin")){
   for(String suffix:List.of("/ngu-canh-chay-xet","/lan-xet","/lan-xet/bad","/yeu-cau-chay-xet/bad"))mvc.perform(get(base.replace("/7/","/bad/")+suffix+"?extra=1").header("Authorization","Bearer "+token)).andExpect(status().isForbidden());
   mvc.perform(post(base+"/lan-xet").header("Authorization","Bearer "+token).content("broken")).andExpect(status().isForbidden());
  }
  mvc.perform(post(base+"/lan-xet").content("broken")).andExpect(status().isUnauthorized());verifyNoInteractions(service);
 }
 @Test void contextIsMetadataAndExplicitlyUnavailable()throws Exception{
  when(service.nguCanh(7)).thenReturn(new NguCanh("\"round\"",revision,null,false,List.of("RUN_ENGINE_UNAVAILABLE"),null,null));
  mvc.perform(get(base+"/ngu-canh-chay-xet").header("Authorization","Bearer cv").accept(media)).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("Vary","Accept")).andExpect(jsonPath("$.canStart").value(false));
  verify(service).nguCanh(7);verifyNoMoreInteractions(service);
 }
 @Test void strictBodyRevisionAndUuidRejectUnknownDuplicateAndLegacyBatch()throws Exception{
  for(String b:List.of("{}",body().replace("\"requestId\":", "\"requestId\":\"bad\",\"requestId\":"),body().replace("A".repeat(43),"B".repeat(43)),body().replace("}",",\"preparedBatchId\":\"1\"}"),body()+"{}"))
   mvc.perform(post(base+"/lan-xet").header("Authorization","Bearer cv").header("If-Match","\"round\"").accept(media).contentType("application/json").content(b)).andExpect(status().isBadRequest());
  verifyNoInteractions(service);
 }
 @Test void missingIfMatchIs428AndEngineUnavailableIs503()throws Exception{
  when(service.gui(eq(7L),any(),any(),any(),any())).thenAnswer(c->{if(c.getArgument(1)==null)throw new HocBongFailure(428,"PRECONDITION_REQUIRED");throw new HocBongFailure(503,"RUN_ENGINE_UNAVAILABLE");});
  mvc.perform(post(base+"/lan-xet").header("Authorization","Bearer cv").accept(media).contentType("application/json").content(body())).andExpect(status().isPreconditionRequired());
  mvc.perform(post(base+"/lan-xet").header("Authorization","Bearer cv").header("If-Match","\"round\"").accept(media).contentType("application/json").content(body())).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("RUN_ENGINE_UNAVAILABLE")).andExpect(header().string("Cache-Control","no-store"));
 }
 @Test void ackReplayAndLocationAreConsistent()throws Exception{
  var ack=new XacNhan("8","7",key,"queued",base+"/lan-xet/8");
  for(boolean replay:List.of(false,true)){
   when(service.gui(eq(7L),eq("\"round\""),any(),any(),any())).thenReturn(new DaNhan(ack,replay));
   mvc.perform(post(base+"/lan-xet").header("Authorization","Bearer cv").header("If-Match","\"round\"").accept(media).contentType("application/json").content(body())).andExpect(status().is(replay?200:202)).andExpect(header().string("Location",ack.statusUrl())).andExpect(jsonPath("$.id").value("8"));
  }
 }
 @Test void lookupIsActorScopedAndListAndRunCannotSmuggleParameters()throws Exception{
  when(service.traCuu(7,key,301)).thenReturn(new XacNhan("8","7",key,"failed",base+"/lan-xet/8"));
  mvc.perform(get(base+"/yeu-cau-chay-xet/"+key).header("Authorization","Bearer cv").accept(media)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("failed"));
  when(service.doc(7,8)).thenThrow(new HocBongFailure(404,"NOT_FOUND"));mvc.perform(get(base+"/lan-xet/8").header("Authorization","Bearer cv").accept(media)).andExpect(status().isNotFound());
  for(String suffix:List.of("/ngu-canh-chay-xet?extra=1","/lan-xet?page=1&page=2","/lan-xet?size=101","/lan-xet/8?x=1"))mvc.perform(get(base+suffix).header("Authorization","Bearer cv").accept(media)).andExpect(status().isBadRequest());
 }
 @Test void listHasPagingAndNoStudentPayload()throws Exception{
  when(service.danhSach(eq(7L),any())).thenReturn(new Trang(List.of(),1,10,0));mvc.perform(get(base+"/lan-xet?page=1&size=10").header("Authorization","Bearer cv").accept(media)).andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty()).andExpect(jsonPath("$.page").value(1));
 }
}
