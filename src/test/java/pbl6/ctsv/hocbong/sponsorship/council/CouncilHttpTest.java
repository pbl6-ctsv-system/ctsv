package pbl6.ctsv.hocbong.sponsorship.council;
import com.fasterxml.jackson.databind.ObjectMapper;import java.util.*;import java.util.function.Function;import org.junit.jupiter.api.*;import org.springframework.test.web.servlet.*;import org.springframework.test.web.servlet.setup.MockMvcBuilders;import pbl6.ctsv.auth.AuthAccess;import pbl6.ctsv.foundation.api.*;import pbl6.ctsv.hocbong.access.HocBongAccess;import pbl6.ctsv.hocbong.web.HocBongErrors;import pbl6.ctsv.hocbong.exception.HocBongFailure;import static org.mockito.Mockito.*;import static org.assertj.core.api.Assertions.*;import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
class CouncilHttpTest {
 final AuthAccess auth=mock(AuthAccess.class);final HocBongAccess access=mock(HocBongAccess.class);final CouncilService service=mock(CouncilService.class);MockMvc mvc;final String base=CouncilController.BASE,media=CouncilDtos.MEDIA,tag="\"hbtt-council-"+"A".repeat(43)+"\"";boolean permitted=true;
 @BeforeEach void setup(){when(auth.verifyAccessToken("SYN")).thenReturn(new AuthAccess.Principal("issuer",UUID.randomUUID(),1));when(access.execute(any(HocBongAccess.Caller.class),eq(CouncilDtos.MANAGE),any())).thenAnswer(i->{if(!permitted)throw new HocBongFailure(403,"FORBIDDEN");return i.<Function<HocBongAccess.Actor,Object>>getArgument(2).apply(new HocBongAccess.Actor(11,null,111L));});mvc=MockMvcBuilders.standaloneSetup(new CouncilController(auth,access,service,new ObjectMapper())).setControllerAdvice(new HocBongErrors(),new HocBongErrors.MethodErrors()).addFilters((jakarta.servlet.Filter)(request,response,chain)->{FoundationAuthzRequestContext.bindIdentity((jakarta.servlet.http.HttpServletRequest)request,new FoundationAuthzPort.UserIdentity(11,null,901L));chain.doFilter(request,response);}).build();}
 CouncilDtos.View view(){return new CouncilDtos.View("2","SYN","2026-2027",tag,true,false,true,true,false,null,List.of(),List.of());}
 @Test void acceptsJsonFreezeBodyAndUsesSpecificTtPermission()throws Exception{when(service.command(eq(2L),eq("freeze"),eq(List.of()),any(),eq(tag),any())).thenReturn(new CouncilDtos.Written(view(),false));mvc.perform(post(base+"/2/chot-danh-sach").header("Authorization","Bearer SYN").header("If-Match",tag).header("Idempotency-Key",UUID.randomUUID()).accept(media).contentType("application/json").content("{}")).andExpect(status().isCreated()).andExpect(header().string("ETag",tag));verify(access).execute(any(HocBongAccess.Caller.class),eq(CouncilDtos.MANAGE),any());}
 @Test void workflowDoesNotReadStudentRowsForProgress()throws Exception{
  when(service.summary(eq(2L),any())).thenReturn(new CouncilDtos.Summary("2","SYN","2026-2027",null,false));
  mvc.perform(get(base+"/2/tong-quan").header("Authorization","Bearer SYN").accept(media))
   .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("SYN")).andExpect(jsonPath("$.rows").doesNotExist());
  verify(service,never()).get(anyLong(),any());
 }
 @Test void readsOnlyTheRequestedPageWithBoundSortAndFilters()throws Exception{
  var filter=new CouncilDtos.Filter(2,20,"SYN","CAP","SELECTED","amount","desc",false);
  when(service.page(eq(2L),eq(filter),any())).thenReturn(new CouncilDtos.Page(view(),2,20,52,40,40,"123"));
  mvc.perform(get(base+"/2/trang?q=SYN&page=2&size=20&decision=CAP&provisional=SELECTED&sort=amount&direction=desc")
   .header("Authorization","Bearer SYN").accept(media)).andExpect(status().isOk()).andExpect(header().string("ETag",tag))
   .andExpect(jsonPath("$.total").value(52)).andExpect(jsonPath("$.matched").value(40));
  verify(service,never()).get(anyLong(),any());
 }
 @Test void pageRejectsUnknownSortAndOversizedRequests()throws Exception{
  for(String q:List.of("sort=money","direction=ASC","size=51","provisional=UNDEFINED","decision=all","x=1"))
   mvc.perform(get(base+"/2/trang?"+q).header("Authorization","Bearer SYN").accept(media)).andExpect(status().isBadRequest());
  verifyNoInteractions(service);
 }
 @Test void saveParsesAllDecisionsWithoutClientMoney()throws Exception{when(service.command(anyLong(),eq("save"),anyList(),any(),anyString(),any())).thenReturn(new CouncilDtos.Written(view(),false));mvc.perform(post(base+"/2/luu").header("Authorization","Bearer SYN").header("If-Match",tag).header("Idempotency-Key",UUID.randomUUID()).accept(media).contentType("application/json").content("{\"rows\":[{\"applicationId\":\"1\",\"decision\":\"CAP\",\"reason\":null}]}")).andExpect(status().isCreated());}
 @Test void permissionPrecedesMalformedIdsAndBody()throws Exception{permitted=false;mvc.perform(post(base+"/BAD/luu").header("Authorization","Bearer SYN").contentType("application/json").content("bad")).andExpect(status().isForbidden());verifyNoInteractions(service);}
 @Test void rejectsExtraMoneyAndQueryOnCommand()throws Exception{for(String suffix:List.of("","?x=1"))mvc.perform(post(base+"/2/luu"+suffix).header("Authorization","Bearer SYN").header("If-Match",tag).header("Idempotency-Key",UUID.randomUUID()).accept(media).contentType("application/json").content("{\"rows\":[{\"applicationId\":\"1\",\"decision\":\"CAP\",\"amount\":\"1\"}]}")).andExpect(status().isBadRequest());verifyNoInteractions(service);}
 @Test void getChecksMediaAndRejectsRequestBody()throws Exception{mvc.perform(get(base+"/2").header("Authorization","Bearer SYN").accept("application/json")).andExpect(status().isBadRequest());mvc.perform(get(base+"/2").header("Authorization","Bearer SYN").accept(media).content("{}")).andExpect(status().isBadRequest());verifyNoInteractions(service);}
 @Test void exportsFrozenProvisionalRosterBeforeMeetingWithoutPostingOrSigning()throws Exception{mvc.perform(get(base+"/2/excel-truoc-hoi-dong").header("Authorization","Bearer SYN").header("If-Match",tag).accept("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));}
 @Test void revokedPermissionWithholdsGeneratedWorkbook()throws Exception{
  when(service.excel(eq(2L),any())).thenAnswer(call->{permitted=false;return new byte[]{1,2,3};});
  mvc.perform(get(base+"/2/excel").header("Authorization","Bearer SYN").accept("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
    .andExpect(status().isForbidden()).andExpect(header().doesNotExist("Content-Disposition"));
 }
 @Test void meetingExportPermissionPrecedesInputValidation()throws Exception{permitted=false;mvc.perform(get(base+"/BAD/excel-truoc-hoi-dong").header("Authorization","Bearer SYN").accept("application/json")).andExpect(status().isForbidden());verifyNoInteractions(service);}
 @Test void meetingExportUsesBoundEtagAndRejectsUnexpectedQuery()throws Exception{when(service.excelBeforeMeeting(eq(2L),eq(tag),any())).thenReturn(new byte[]{1,2,3});mvc.perform(get(base+"/2/excel-truoc-hoi-dong").header("Authorization","Bearer SYN").header("If-Match",tag).accept("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")).andExpect(status().isOk()).andExpect(content().bytes(new byte[]{1,2,3}));mvc.perform(get(base+"/2/excel-truoc-hoi-dong?x=1").header("Authorization","Bearer SYN").header("If-Match",tag).accept("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")).andExpect(status().isBadRequest());}
}
