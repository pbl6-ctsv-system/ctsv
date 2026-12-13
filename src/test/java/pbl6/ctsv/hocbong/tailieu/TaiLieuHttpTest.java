package pbl6.ctsv.hocbong.tailieu;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.util.stream.Stream;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.hocbong.tailieu.controller.TaiLieuController;
import pbl6.ctsv.hocbong.tailieu.dto.TaiLieuDtos.*;
import pbl6.ctsv.hocbong.tailieu.dto.TaiLieuDtos;
import pbl6.ctsv.hocbong.tailieu.service.TaiLieuService;
import pbl6.ctsv.hocbong.web.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** HTTP parser/authorization/dispatch real; identity/business/TM explicitly STUB. */
class TaiLieuHttpTest {
 final AuthAccess auth=mock(AuthAccess.class);final FoundationAccess identity=mock(FoundationAccess.class);final FoundationRoleAccess roles=mock(FoundationRoleAccess.class);
 final FoundationAuthzPort authz=mock(FoundationAuthzPort.class);final TaiLieuService service=mock(TaiLieuService.class);final PlatformTransactionManager tx=mock(PlatformTransactionManager.class);
 final String base="/api/ctsv/hoc-bong/kkht/dot-xet/1/lan-xet/2/tai-lieu",key="b1234567-1234-4234-8234-123456789012";
 final String body="{\"type\":\"BIEN_BAN_HOI_DONG\",\"scope\":{\"kind\":\"round\"},\"fileId\":\"42\",\"sha256\":\""+"a".repeat(64)+"\"}";
 MockMvc mvc;
 @BeforeEach void setup(){
  for(String token:List.of("cv","read","round","sv")){var p=new AuthAccess.Principal(token,UUID.randomUUID(),0);when(auth.verifyAccessToken(token)).thenReturn(p);when(identity.identify(p,false)).thenReturn(new FoundationAccess.Identity(id(token),null,p));}
  when(tx.getTransaction(any())).thenAnswer(i->new SimpleTransactionStatus());when(roles.findActiveGlobalRole(11,"HOC_BONG","cv_ctsv")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(77)));
  when(authz.checkManagement(anyLong(),any(),anyString())).thenAnswer(i->{long u=i.getArgument(0);String permission=i.getArgument(2);boolean allowed=(u!=14&&permission.equals(QuyenHocBong.READ))||(u==11&&permission.equals(QuyenHocBong.DECISION))||(u==13&&permission.equals(QuyenHocBong.MANAGE));return allowed?FoundationAuthzPort.AuthorizationDecision.allow():FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED);});
  var access=new HocBongAccess(tx,identity,roles,authz);mvc=MockMvcBuilders.standaloneSetup(new TaiLieuController(auth,access,service,new ObjectMapper())).setControllerAdvice(new HocBongErrors(),new HocBongErrors.MethodErrors())
   .addFilters((jakarta.servlet.Filter)(request,response,chain)->{var r=(jakarta.servlet.http.HttpServletRequest)request;String h=r.getHeader("Authorization");if(h!=null&&r.getRequestURI().contains("/quan-ly/"))FoundationAuthzRequestContext.bindIdentity(r,new FoundationAuthzPort.UserIdentity(id(h.substring(7)),null,901L));chain.doFilter(request,response);}).build();
 }
 static long id(String token){return switch(token){case "cv"->11;case "read"->12;case "round"->13;default->14;};}
 static Stream<Arguments> protectedRequests(){return Stream.of("/api/ctsv/hoc-bong","/api/ctsv/hoc-bong/quan-ly").flatMap(prefix->Stream.of("POST","PUT","GET").flatMap(method->Stream.of("","sv","read","round").filter(token->!method.equals("GET")||token.isEmpty()||token.equals("sv")).map(token->Arguments.of(method,prefix+"/kkht/dot-xet/BAD/lan-xet/BAD/tai-lieu"+(method.equals("PUT")?"/BAD":""),token,token.isEmpty()?401:403))));}
 @ParameterizedTest @MethodSource("protectedRequests") void permissionPrecedesMalformedIdsMediaAndBody(String method,String path,String token,int status)throws Exception{
  var req=request(HttpMethod.valueOf(method),path).contentType("application/json").content("{bad");if(!token.isEmpty())req.header("Authorization","Bearer "+token);
  mvc.perform(req).andExpect(status().is(status)).andExpect(header().string("Cache-Control","no-store"));verifyNoInteractions(service);
 }
 View view(){var v=new Phien("7",1,new pbl6.ctsv.hocbong.api.TepHocBongAccess.Tep("42","SYN.pdf","application/pdf","10","a".repeat(64),"ready"),"11","2026-12-13T00:00:00Z",null,null);return new View(new TaiLieu("3","1","2","BIEN_BAN_HOI_DONG",new PhamVi("round",null,null,null),"draft","11","2026-12-13T00:00:00Z",v),"\"doc-tag\"");}
 @Test void separateDecisionPermissionCreatesWithWhitelistedReceiptAndEtag()throws Exception{
  when(service.tao(eq(1L),eq(2L),any(),eq(UUID.fromString(key)),eq("\"result\""),any())).thenReturn(new Created(view(),false));
  mvc.perform(post(base).header("Authorization","Bearer cv").header("Idempotency-Key",key).header("If-Match","\"result\"").accept(TaiLieuDtos.MEDIA_TYPE).contentType("application/json").content(body))
   .andExpect(status().isCreated()).andExpect(header().string("ETag","\"doc-tag\"")).andExpect(header().string("Location",base+"/3")).andExpect(header().string("Idempotency-Replayed","false")).andExpect(jsonPath("$.version.file.id").value("42")).andExpect(jsonPath("$.version.lockedAt").isEmpty());
  verify(service).tao(eq(1L),eq(2L),argThat(c->c.scope().kind().equals("round")&&c.fileId()==42),any(),any(),argThat(a->a.userId()==11&&a.roleId()==77));
 }
 @Test void readOnlyCanReadExactVersionButNeverWrites()throws Exception{
  when(service.phien(1,2,3,1)).thenReturn(view().body().version());mvc.perform(get(base+"/3/phien/1").header("Authorization","Bearer read").accept(TaiLieuDtos.MEDIA_TYPE)).andExpect(status().isOk()).andExpect(jsonPath("$.number").value(1));
  verify(service).phien(1,2,3,1);
 }
 @ParameterizedTest @ValueSource(strings={"[]","null","{}","{\"fileId\":42,\"sha256\":\"a\"}","{\"fileId\":\"42\",\"state\":\"locked\"}"})
 void malformedCommandsCannotReachService(String invalid)throws Exception{mvc.perform(post(base).header("Authorization","Bearer cv").header("Idempotency-Key",key).accept(TaiLieuDtos.MEDIA_TYPE).contentType("application/json").content(invalid)).andExpect(status().isBadRequest());verifyNoInteractions(service);}
 @Test void strictTransportRejectsDuplicateKeysTrailingJsonAndUnsupportedMedia()throws Exception{
  for(String invalid:List.of(body.replace("\"fileId\":\"42\"","\"fileId\":\"42\",\"fileId\":\"42\""),body+" {}"))mvc.perform(post(base).header("Authorization","Bearer cv").accept(TaiLieuDtos.MEDIA_TYPE).contentType("application/json").content(invalid)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("body"));
  mvc.perform(post(base).header("Authorization","Bearer cv").accept(TaiLieuDtos.MEDIA_TYPE).contentType("application/xml").content(body)).andExpect(status().isUnsupportedMediaType());verifyNoInteractions(service);
 }
 @Test void bodyLimitAndMissingOrRepeatedKeyAreValidated()throws Exception{
  mvc.perform(post(base).header("Authorization","Bearer cv").accept(TaiLieuDtos.MEDIA_TYPE).contentType("application/json").content(new byte[1_048_577])).andExpect(status().isPayloadTooLarge());
  mvc.perform(post(base).header("Authorization","Bearer cv").accept(TaiLieuDtos.MEDIA_TYPE).contentType("application/json").content(body)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("Idempotency-Key"));
  mvc.perform(post(base).header("Authorization","Bearer cv").header("Idempotency-Key",key,key).accept(TaiLieuDtos.MEDIA_TYPE).contentType("application/json").content(body)).andExpect(status().isBadRequest());verifyNoInteractions(service);
 }
 @Test void lookupAndPageValidationDoNotLeakDifferentContext()throws Exception{
  mvc.perform(get(base+"/lenh/BAD").header("Authorization","Bearer read").accept(TaiLieuDtos.MEDIA_TYPE)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("requestId"));
  mvc.perform(get(base).header("Authorization","Bearer read").accept(TaiLieuDtos.MEDIA_TYPE).param("size","101")).andExpect(status().isBadRequest());
  mvc.perform(get(base+"/3/phien/2147483648").header("Authorization","Bearer read").accept(TaiLieuDtos.MEDIA_TYPE)).andExpect(status().isBadRequest());verifyNoInteractions(service);
 }
}
