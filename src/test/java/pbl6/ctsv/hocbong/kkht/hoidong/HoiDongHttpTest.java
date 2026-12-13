package pbl6.ctsv.hocbong.kkht.hoidong;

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
import pbl6.ctsv.hocbong.kkht.hoidong.controller.HoiDongController;
import pbl6.ctsv.hocbong.kkht.hoidong.service.HoiDongService;
import pbl6.ctsv.hocbong.kkht.hoidong.dto.HoiDongDtos;
import pbl6.ctsv.hocbong.kkht.hoidong.dto.HoiDongDtos.*;

import pbl6.ctsv.hocbong.tailieu.dto.TaiLieuDtos;
import pbl6.ctsv.hocbong.tailieu.service.TaiLieuService;
import pbl6.ctsv.hocbong.web.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** HTTP parser/authorization/dispatch real; identity/business/TM explicitly STUB. */
class HoiDongHttpTest {
 final AuthAccess auth=mock(AuthAccess.class);final FoundationAccess identity=mock(FoundationAccess.class);final FoundationRoleAccess roles=mock(FoundationRoleAccess.class);
 final FoundationAuthzPort authz=mock(FoundationAuthzPort.class);final HoiDongService service=mock(HoiDongService.class);final TaiLieuService documents=mock(TaiLieuService.class);final PlatformTransactionManager tx=mock(PlatformTransactionManager.class);
 final String base="/api/ctsv/hoc-bong/kkht/dot-xet/1/lan-xet/2/hoi-dong",key="b1234567-1234-4234-8234-123456789012";
 final String body="{\"resultHash\":\""+"h".repeat(43)+"\",\"baseRevisionId\":null,\"selection\":{\"mode\":\"all\"},\"changes\":[],\"confirmAdjustmentRemoval\":false}";
 MockMvc mvc;
 @BeforeEach void setup(){
  for(String token:List.of("cv","read","round","sv")){var p=new AuthAccess.Principal(token,UUID.randomUUID(),0);when(auth.verifyAccessToken(token)).thenReturn(p);when(identity.identify(p,false)).thenReturn(new FoundationAccess.Identity(id(token),null,p));}
  when(tx.getTransaction(any())).thenAnswer(i->new SimpleTransactionStatus());when(roles.findActiveGlobalRole(11,"HOC_BONG","cv_ctsv")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(77)));
  when(authz.checkManagement(anyLong(),any(),anyString())).thenAnswer(i->{long u=i.getArgument(0);String permission=i.getArgument(2);boolean allowed=(u!=14&&permission.equals(QuyenHocBong.READ))||(u==11&&permission.equals(QuyenHocBong.DECISION))||(u==13&&permission.equals(QuyenHocBong.MANAGE));return allowed?FoundationAuthzPort.AuthorizationDecision.allow():FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED);});
  var access=new HocBongAccess(tx,identity,roles,authz);mvc=MockMvcBuilders.standaloneSetup(new HoiDongController(auth,access,service,documents,new ObjectMapper())).setControllerAdvice(new HocBongErrors(),new HocBongErrors.MethodErrors())
   .addFilters((jakarta.servlet.Filter)(request,response,chain)->{var r=(jakarta.servlet.http.HttpServletRequest)request;String h=r.getHeader("Authorization");if(h!=null&&r.getRequestURI().contains("/quan-ly/"))FoundationAuthzRequestContext.bindIdentity(r,new FoundationAuthzPort.UserIdentity(id(h.substring(7)),null,901L));chain.doFilter(request,response);}).build();
 }
 static long id(String token){return switch(token){case "cv"->11;case "read"->12;case "round"->13;default->14;};}

 static Stream<Arguments> protectedRequests(){return Stream.of("/api/ctsv/hoc-bong","/api/ctsv/hoc-bong/quan-ly").flatMap(prefix->Stream.of("","/xem-truoc","/phien/BAD/tai-lieu").flatMap(suffix->Stream.of("","sv","read","round").map(token->Arguments.of(prefix+"/kkht/dot-xet/BAD/lan-xet/BAD/hoi-dong"+suffix,token,token.isEmpty()?401:403))));}
 @ParameterizedTest @MethodSource("protectedRequests") void authorizationPrecedesMalformedCommand(String path,String token,int expected)throws Exception{
  var req=post(path).contentType("application/json").content("{bad");if(!token.isEmpty())req.header("Authorization","Bearer "+token);
  mvc.perform(req).andExpect(status().is(expected)).andExpect(header().string("Cache-Control","no-store"));verifyNoInteractions(service,documents);
 }
 View view(){return new View(new Phien("3","2",1,null,"h".repeat(43),null,"a".repeat(64),"draft","11","2026-12-13T00:00:00Z",100,23,"999",List.of()),"\"council-tag\"");}
 @Test void decisionPermissionSavesWithoutRoundManageAndDispatchesTypedCommand()throws Exception{
  when(service.luu(eq(1L),eq(2L),any(),eq(UUID.fromString(key)),eq("\"base\""),any())).thenReturn(new DaLuu(view(),false,false));
  mvc.perform(post(base).header("Authorization","Bearer cv").header("If-Match","\"base\"").header("Idempotency-Key",key).accept(HoiDongDtos.MEDIA_TYPE).contentType("application/json").content(body)).andExpect(status().isCreated()).andExpect(header().string("ETag","\"council-tag\"")).andExpect(header().string("Location",base+"/phien/3")).andExpect(jsonPath("$.grantedCount").value(23));
  verify(service).luu(eq(1L),eq(2L),argThat(c->c.baseRevisionId()==null&&c.selection().mode().equals("all")),any(),any(),argThat(a->a.userId()==11&&a.roleId()==77));
 }
 @Test void readPermissionReadsHistoryAndExactRevisionAndServerPage()throws Exception{
  when(service.doc(1,2,3)).thenReturn(view());when(service.taiLieu(1,2,3)).thenReturn(List.of("71"));mvc.perform(get(base+"/phien/3").header("Authorization","Bearer read").accept(HoiDongDtos.MEDIA_TYPE)).andExpect(status().isOk()).andExpect(jsonPath("$.datasetHash").value("a".repeat(64))).andExpect(jsonPath("$.documentIds[0]").value("71"));
  when(service.lichSu(eq(1L),eq(2L),any())).thenReturn(new Trang<>(List.of(view().body()),0,20,1));mvc.perform(get(base+"/phien").header("Authorization","Bearer read").accept(HoiDongDtos.MEDIA_TYPE)).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
  when(service.danhSach(eq(1L),eq(2L),eq(3L),any(),any(),any(),any())).thenReturn(new Trang<>(List.of(),1,20,0));mvc.perform(get(base+"/phien/3/ket-qua").param("page","1").param("decision","CAP").param("q","Nguyen").header("Authorization","Bearer read").accept(HoiDongDtos.MEDIA_TYPE)).andExpect(status().isOk());
  verify(service).danhSach(eq(1L),eq(2L),eq(3L),argThat(p->p[0]==1&&p[1]==20),eq("CAP"),isNull(),eq("Nguyen"));
 }
 @ParameterizedTest @ValueSource(strings={"[]","null","{}","{\"state\":\"confirmed\"}","{\"finalLevel\":\"A\"}"}) void malformedAndMassAssignmentCannotReachService(String value)throws Exception{
  mvc.perform(post(base).header("Authorization","Bearer cv").accept(HoiDongDtos.MEDIA_TYPE).contentType("application/json").content(value)).andExpect(status().isBadRequest());verifyNoInteractions(service,documents);
 }
 @Test void strictTransportAndQueryAndKeyAreEnforced()throws Exception{
  for(String invalid:List.of(body+" {}",body.replace("\"changes\":[]","\"changes\":[],\"changes\":[]")))mvc.perform(post(base).header("Authorization","Bearer cv").accept(HoiDongDtos.MEDIA_TYPE).contentType("application/json").content(invalid)).andExpect(status().isBadRequest());
  mvc.perform(post(base).header("Authorization","Bearer cv").accept(HoiDongDtos.MEDIA_TYPE).contentType("application/xml").content(body)).andExpect(status().isUnsupportedMediaType());
  mvc.perform(post(base).header("Authorization","Bearer cv").accept(HoiDongDtos.MEDIA_TYPE).contentType("application/json").content(body)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("Idempotency-Key"));
  mvc.perform(get(base+"/phien/3/ket-qua").header("Authorization","Bearer read").accept(HoiDongDtos.MEDIA_TYPE).param("size","101")).andExpect(status().isBadRequest());
  mvc.perform(get(base+"/phien/3/ket-qua").header("Authorization","Bearer read").accept(HoiDongDtos.MEDIA_TYPE).param("decision","confirmed")).andExpect(status().isBadRequest());verifyNoInteractions(service,documents);
 }
}
