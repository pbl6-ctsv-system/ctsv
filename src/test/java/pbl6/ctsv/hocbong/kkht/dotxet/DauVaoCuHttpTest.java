package pbl6.ctsv.hocbong.kkht.dotxet;

import java.util.*;
import java.util.stream.Stream;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.hocbong.kkht.dotxet.controller.DauVaoCuController;
import pbl6.ctsv.hocbong.web.HocBongErrors;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Replaces erased legacy snapshot/fee replay contracts after owner cleanup.
 * Real HTTP parser/access dispatch, Auth/Foundation/TM STUB; no source/file/business services exist here. */
class DauVaoCuHttpTest {
 final AuthAccess auth=mock(AuthAccess.class);final FoundationAccess identity=mock(FoundationAccess.class);
 final FoundationRoleAccess roles=mock(FoundationRoleAccess.class);final PlatformTransactionManager tx=mock(PlatformTransactionManager.class);
 MockMvc mvc;
 @BeforeEach void setup(){
  for(String token:List.of("cv","sv")){var p=new AuthAccess.Principal(token,UUID.randomUUID(),0);when(auth.verifyAccessToken(token)).thenReturn(p);when(identity.identify(p,false)).thenReturn(new FoundationAccess.Identity(token.equals("cv")?301:302,null,p));}
  when(tx.getTransaction(any())).thenAnswer(c->new SimpleTransactionStatus());
  when(roles.findActiveGlobalRole(301,"HOC_BONG","cv_ctsv")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(74)));
  var access=new HocBongAccess(tx,identity,roles,HocBongAuthzFixture.port(id->id==301));
  mvc=MockMvcBuilders.standaloneSetup(new DauVaoCuController(auth,access)).setControllerAdvice(new HocBongErrors(),new HocBongErrors.MethodErrors())
   .addFilters((jakarta.servlet.Filter)(request,response,chain)->{var r=(jakarta.servlet.http.HttpServletRequest)request;String token=r.getHeader("Authorization");
    if(token!=null&&r.getRequestURI().startsWith("/api/ctsv/hoc-bong/quan-ly/"))FoundationAuthzRequestContext.bindIdentity(r,new FoundationAuthzPort.UserIdentity(token.equals("Bearer cv")?301:302,null,901L));chain.doFilter(request,response);}).build();
 }
 static Stream<Arguments> requests(){
  var routes=new LinkedHashMap<String,String>();
  for(String suffix:List.of("/hoc-phi/yeu-cau/bad","/du-lieu-chuan-bi","/du-lieu-chuan-bi/bad","/du-lieu-chuan-bi/bad/sinh-vien","/du-lieu-chuan-bi/bad/sinh-vien/bad/hoc-phan","/snapshot-hoc-vu/yeu-cau/bad","/snapshot-hoc-vu/bad","/snapshot-hoc-vu/bad/sinh-vien","/snapshot-hoc-vu/bad/sinh-vien/bad/hoc-phan"))routes.put(suffix,"GET");
  for(String suffix:List.of("/hoc-phi/xem-truoc","/hoc-phi/xac-nhan","/snapshot-hoc-vu"))routes.put(suffix,"POST");
  return Stream.of("/api/ctsv/hoc-bong","/api/ctsv/hoc-bong/quan-ly").flatMap(base->routes.entrySet().stream().flatMap(e->Stream.of("","sv","cv").map(token->Arguments.of(e.getValue(),base+"/kkht/dot-xet/bad"+e.getKey(),token,token.isEmpty()?401:token.equals("sv")?403:409))));
 }
 @ParameterizedTest @MethodSource("requests") void retiredRoutesKeepPermissionBeforeAnyParsing(String method,String path,String token,int expected)throws Exception{
  var req=request(HttpMethod.valueOf(method),path).contentType("application/json").content("{invalid");
  if(!token.isEmpty())req.header("Authorization","Bearer "+token);
  mvc.perform(req).andExpect(status().is(expected)).andExpect(content().contentType("application/problem+json"))
   .andExpect(header().string("Cache-Control","no-store"))
   .andExpect(jsonPath("$.code").value(expected==401?"UNAUTHENTICATED":expected==403?"PERMISSION_DENIED":"CONTRACT_UPGRADE_REQUIRED"));
  if(token.isEmpty())verifyNoInteractions(identity,roles,tx);
 }
}
