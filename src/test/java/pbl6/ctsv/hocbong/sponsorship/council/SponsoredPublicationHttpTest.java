package pbl6.ctsv.hocbong.sponsorship.council;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import java.util.*;import java.util.function.Function;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.web.HocBongErrors;
import pbl6.ctsv.hocbong.sponsorship.publication.*;
import static pbl6.ctsv.hocbong.sponsorship.publication.PublicationDtos.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class SponsoredPublicationHttpTest {
 final AuthAccess auth=mock(AuthAccess.class);final HocBongAccess access=mock(HocBongAccess.class);final PublicationService service=mock(PublicationService.class);
 MockMvc mvc;boolean permitted=true;final String base=PublicationController.BASE,tag="\"hbtt-publication-"+"a".repeat(64)+"\"";
 Publication publication(){return new Publication("3","2","8","SYN","2026-2027","2026-12-26T01:00:00Z",1,"7000000",new pbl6.ctsv.hocbong.kkht.kysobienban.KyBienBanDtos.File("9","SYN.pdf","a".repeat(64)));}
 @BeforeEach void setup(){
  when(auth.verifyAccessToken("SYN")).thenReturn(new AuthAccess.Principal("issuer",UUID.randomUUID(),1));
  when(access.execute(any(HocBongAccess.Caller.class),nullable(String.class),any())).thenAnswer(i->{if(!permitted)throw new HocBongFailure(403,"FORBIDDEN");return i.<Function<HocBongAccess.Actor,Object>>getArgument(2).apply(new HocBongAccess.Actor(11,22L,111L));});
  when(service.status(eq(2L),any())).thenReturn(new Status("2","8","SYN","2026-2027",true,true,true,null,tag));
  when(service.publish(eq(2L),any(),eq(tag),any())).thenReturn(new Written(publication(),false));
  mvc=MockMvcBuilders.standaloneSetup(new PublicationController(service,access,auth,new ObjectMapper())).setControllerAdvice(new HocBongErrors(),new HocBongErrors.MethodErrors()).addFilters((jakarta.servlet.Filter)(r,s,c)->{FoundationAuthzRequestContext.bindIdentity((jakarta.servlet.http.HttpServletRequest)r,new FoundationAuthzPort.UserIdentity(11,22L,901L));c.doFilter(r,s);}).build();
 }
 @Test void publicationStatusRouteIsAvailable()throws Exception{
  mvc.perform(get(base+"/2").header("Authorization","Bearer SYN").accept(MEDIA)).andExpect(status().isOk()).andExpect(header().string("ETag",tag)).andExpect(jsonPath("$.canPublish").value(true));
 }
 @Test void publishesOnlyEmptyBodyWithDedicatedPermissionAndKey()throws Exception{mvc.perform(post(base+"/2").header("Authorization","Bearer SYN").header("If-Match",tag).header("Idempotency-Key",UUID.randomUUID()).accept(MEDIA).contentType("application/json").content("{}")).andExpect(status().isCreated()).andExpect(header().string("Idempotency-Replayed","false")).andExpect(jsonPath("$.file.id").value("9"));verify(access).execute(any(HocBongAccess.Caller.class),eq(PUBLISH),any());}
 @Test void replayReturns200()throws Exception{when(service.publish(anyLong(),any(),anyString(),any())).thenReturn(new Written(publication(),true));mvc.perform(post(base+"/2").header("Authorization","Bearer SYN").header("If-Match",tag).header("Idempotency-Key",UUID.randomUUID()).accept(MEDIA).contentType("application/json").content("{}")).andExpect(status().isOk()).andExpect(header().string("Idempotency-Replayed","true"));}
 @Test void rejectsClientMoneyAndNonObjectBody()throws Exception{for(String body:List.of("{\"amount\":\"1\"}","[]","null"))mvc.perform(post(base+"/2").header("Authorization","Bearer SYN").header("If-Match",tag).header("Idempotency-Key",UUID.randomUUID()).accept(MEDIA).contentType("application/json").content(body)).andExpect(status().isBadRequest());verify(service,never()).publish(anyLong(),any(),any(),any());}
 @Test void rejectsMissingCommandHeadersAndDuplicateQuery()throws Exception{mvc.perform(post(base+"/2").header("Authorization","Bearer SYN").accept(MEDIA).contentType("application/json").content("{}")).andExpect(status().isBadRequest());mvc.perform(get(base+"/bao-cao?academicYear=2026-2027&academicYear=2026-2027").header("Authorization","Bearer SYN").accept(MEDIA)).andExpect(status().isBadRequest());}
 @Test void readRequiresExactMediaAndNoBody()throws Exception{mvc.perform(get(base+"/2").header("Authorization","Bearer SYN").accept("application/json")).andExpect(status().isBadRequest());mvc.perform(get(base+"/2").header("Authorization","Bearer SYN").accept(MEDIA).content("{}")).andExpect(status().isBadRequest());}
 @Test void permissionPrecedesMalformedInput()throws Exception{permitted=false;mvc.perform(post(base+"/BAD").header("Authorization","Bearer SYN").contentType("application/json").content("bad")).andExpect(status().isForbidden());verifyNoInteractions(service);}
 @Test void reportUsesYearNoticeAndPagingFilters()throws Exception{when(service.report(eq("2026-2027"),eq(2L),isNull(),eq(1),eq(20),any())).thenReturn(new Report(List.of(publication()),1,20,1,new Summary(1,1,"7000000")));mvc.perform(get(base+"/bao-cao?academicYear=2026-2027&noticeId=2&page=1&size=20").header("Authorization","Bearer SYN").accept(MEDIA)).andExpect(status().isOk()).andExpect(jsonPath("$.summary.totalAmount").value("7000000"));}
 @Test void studentEndpointAcceptsNoArbitraryStudentId()throws Exception{when(service.own(eq(0),eq(20),any())).thenReturn(new OwnPage(List.of(new OwnResult("5","CAP","7000000","7000000",publication())),0,20,1));mvc.perform(get(PublicationController.SELF).header("Authorization","Bearer SYN").accept(MEDIA)).andExpect(status().isOk()).andExpect(jsonPath("$.items[0].decision").value("CAP")).andExpect(jsonPath("$.items[0].reason").doesNotExist());mvc.perform(get(PublicationController.SELF+"?studentId=33").header("Authorization","Bearer SYN").accept(MEDIA)).andExpect(status().isBadRequest());}
 @Test void lookupNeverPublishesAgain()throws Exception{var key=UUID.randomUUID();when(service.lookup(eq(key),any())).thenReturn(publication());mvc.perform(get(base+"/lenh/"+key).header("Authorization","Bearer SYN").accept(MEDIA)).andExpect(status().isOk());verify(service,never()).publish(anyLong(),any(),any(),any());}
}
