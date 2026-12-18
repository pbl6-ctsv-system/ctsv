package pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.controller.SoDuDauKyController;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.dto.SoDuDauKyDtos.*;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.service.SoDuDauKyService;
import pbl6.ctsv.hocbong.web.HocBongErrors;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class OpeningBalanceHttpTest {
 final NhomCtdtHttpTest auth=new NhomCtdtHttpTest();final SoDuDauKyService service=mock(SoDuDauKyService.class);MockMvc mvc;
 static final String BASE=NhomCtdtHttpTest.BASE+"/7/so-du/5";
 @BeforeEach void setup(){auth.setup();var tx=mock(PlatformTransactionManager.class);when(tx.getTransaction(any())).thenAnswer(c->new SimpleTransactionStatus());
  mvc=MockMvcBuilders.standaloneSetup(new SoDuDauKyController(auth.auth,new HocBongAccess(tx,auth.identities,auth.roles,auth.authz),service,new ObjectMapper())).setControllerAdvice(new HocBongErrors(),new HocBongErrors.MethodErrors()).addFilters((jakarta.servlet.Filter)(request,response,chain)->{var r=(jakarta.servlet.http.HttpServletRequest)request;String token=r.getHeader("Authorization");if(token!=null){long user=token.equals("Bearer cv")?301:302;FoundationAuthzRequestContext.bindIdentity(r,new FoundationAuthzPort.UserIdentity(user,null,901L));}chain.doFilter(request,response);}).build();
 }
 View view(){var b=new SoDu("7","5","2510","SYN Term","-10.123456789012",true,null,"\"balance-v1\"");return new View(b,b.etag());}
 @Test void permissionPrecedesBodyAndEtagForCanonicalAndAlias()throws Exception{for(String url:List.of(BASE,BASE.replace("/quan-ly", ""))){mvc.perform(put(url).content("bad")).andExpect(status().isUnauthorized());mvc.perform(put(url).header("Authorization","Bearer read").content("bad")).andExpect(status().isForbidden());}verifyNoInteractions(service);}
 @Test void missingTagIs428()throws Exception{mvc.perform(put(BASE).header("Authorization","Bearer cv").contentType("application/json").content("{\"amount\":\"0\"}")).andExpect(status().isPreconditionRequired());verifyNoInteractions(service);}
 @Test void onlyCanonicalSignedMoneyStringIsAccepted()throws Exception{for(String body:List.of("{\"amount\":0}","{\"amount\":null}","{\"amount\":\"1e2\"}","{\"amount\":\"0\",\"groupId\":\"8\"}","{\"amount\":\"1.0000000000001\"}"))mvc.perform(put(BASE).header("Authorization","Bearer cv").header("If-Match","\"v1\"").contentType("application/json").content(body)).andExpect(status().isBadRequest());verifyNoInteractions(service);}
 @Test void readReturnsNoStoreAndResourceTag()throws Exception{when(service.doc(7,5)).thenReturn(view());mvc.perform(get(BASE).header("Authorization","Bearer read")).andExpect(status().isOk()).andExpect(header().string("ETag",view().etag())).andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.amount").value("-10.123456789012"));}
 @Test void signedAbsolutePutUsesAuthenticatedActor()throws Exception{when(service.sua(eq(7L),eq(5L),any(),eq("\"v1\""),any())).thenReturn(view());mvc.perform(put(BASE).header("Authorization","Bearer cv").header("If-Match","\"v1\"").contentType("application/json").content("{\"amount\":\"-10.123456789012\"}")).andExpect(status().isOk()).andExpect(header().string("ETag",view().etag()));verify(service).sua(eq(7L),eq(5L),argThat(a->a.toPlainString().equals("-10.123456789012")),eq("\"v1\""),argThat(a->a.userId()==301));}
 @Test void staleAndLifecycleFailuresKeepTheirHttpStatus()throws Exception{for(var failure:List.of(new HocBongFailure(412,"VERSION_CONFLICT"),new HocBongFailure(409,"FUND_BALANCE_LOCKED"),new HocBongFailure(409,"ROUND_REVIEW_IN_PROGRESS"),new HocBongFailure(409,"ROUND_RUN_ACTIVE"))){doThrow(failure).when(service).sua(anyLong(),anyLong(),any(),anyString(),any());mvc.perform(put(BASE).header("Authorization","Bearer cv").header("If-Match","\"v1\"").contentType("application/json").content("{\"amount\":\"0\"}")).andExpect(status().is(failure.status()));}}
 @Test void queryWhitelistIsEnforced()throws Exception{mvc.perform(get(BASE+"?unknown=1").header("Authorization","Bearer cv")).andExpect(status().isBadRequest());verifyNoInteractions(service);}
}
