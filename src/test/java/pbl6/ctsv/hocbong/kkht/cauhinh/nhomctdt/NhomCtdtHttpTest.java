package pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.controller.NhomCtdtController;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.dto.NhomCtdtDtos.*;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.service.NhomCtdtService;
import pbl6.ctsv.hocbong.web.HocBongErrors;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
/** MVC/real HB access with Auth/Authz and business doubles; not SQL or shared-filter evidence. */
class NhomCtdtHttpTest {
 final AuthAccess auth=mock(AuthAccess.class);final FoundationAccess identities=mock(FoundationAccess.class);final FoundationRoleAccess roles=mock(FoundationRoleAccess.class);final FoundationAuthzPort authz=mock(FoundationAuthzPort.class);final NhomCtdtService service=mock(NhomCtdtService.class);MockMvc mvc;
 static final String BASE="/api/ctsv/hoc-bong/quan-ly/kkht/nhom-ctdt",KEY="b1234567-1234-4234-8234-123456789012";
 @BeforeEach void setup(){for(String token:List.of("cv","read","sv")){long user=token.equals("cv")?301:token.equals("read")?302:303;var principal=new AuthAccess.Principal(token,UUID.randomUUID(),0);when(auth.verifyAccessToken(token)).thenReturn(principal);when(identities.identify(principal,false)).thenReturn(new FoundationAccess.Identity(user,null,principal));}
  when(roles.findActiveGlobalRole(anyLong(),eq("HOC_BONG"),eq("cv_ctsv"))).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(74)));
  when(authz.checkManagement(anyLong(),eq(FoundationAuthzPort.SubsystemCode.HOC_BONG),anyString())).thenAnswer(c->{long user=c.getArgument(0);String permission=c.getArgument(2);return user==301||user==302&&QuyenHocBong.READ.equals(permission)?FoundationAuthzPort.AuthorizationDecision.allow():FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED);});
  var tx=mock(PlatformTransactionManager.class);when(tx.getTransaction(any())).thenAnswer(c->new SimpleTransactionStatus());var access=new HocBongAccess(tx,identities,roles,authz);mvc=MockMvcBuilders.standaloneSetup(new NhomCtdtController(auth,access,service,new ObjectMapper())).setControllerAdvice(new HocBongErrors(),new HocBongErrors.MethodErrors()).addFilters((jakarta.servlet.Filter)(request,response,chain)->{var r=(jakarta.servlet.http.HttpServletRequest)request;String token=r.getHeader("Authorization");if(token!=null){long user=token.equals("Bearer cv")?301:token.equals("Bearer read")?302:303;FoundationAuthzRequestContext.bindIdentity(r,new FoundationAuthzPort.UserIdentity(user,null,user==303?null:901L));}chain.doFilter(request,response);}).build();
 }
 String command(){return "{\"name\":\"SYN Group\",\"cohortId\":\"1\",\"facultyId\":\"2\",\"nationalMajorId\":\"3\",\"programmeIds\":[\"4\"],\"semesterId\":\"5\",\"openingBalance\":\"-10.123456789012\",\"catalogRevision\":\""+"A".repeat(43)+"\"}";}
 @Test void authenticationAndConfigPermissionPrecedeMalformedBodyForBothRoutes()throws Exception{for(String base:List.of(BASE,"/api/ctsv/hoc-bong/kkht/nhom-ctdt")){mvc.perform(post(base).contentType("application/json").content("bad")).andExpect(status().isUnauthorized());mvc.perform(post(base).header("Authorization","Bearer read").contentType("application/json").content("bad")).andExpect(status().isForbidden());}verifyNoInteractions(service);}
 @Test void readPermissionCanListButCannotDeleteOrEdit()throws Exception{when(service.danhSach(isNull(),isNull(),isNull(),isNull(),any())).thenReturn(new Trang(List.of(),0,20,0));mvc.perform(get(BASE).header("Authorization","Bearer read")).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));mvc.perform(delete(BASE+"/bad").header("Authorization","Bearer read")).andExpect(status().isForbidden());mvc.perform(put(BASE+"/bad/thanh-vien").header("Authorization","Bearer read").content("bad")).andExpect(status().isForbidden());}
 @Test void sourceIsReadOnlyAndRejectsDuplicateOrUnknownQueryParameters()throws Exception{mvc.perform(get(BASE+"/nguon?cohortId=1&cohortId=2").header("Authorization","Bearer cv")).andExpect(status().isBadRequest());mvc.perform(get(BASE+"/nguon?internalMajorId=1").header("Authorization","Bearer cv")).andExpect(status().isBadRequest());verifyNoInteractions(service);}
 @Test void sourceExposesIndependentFacultyCatalogueUnderExistingReadPermission()throws Exception{
  when(service.nguon(1L,null,null,null)).thenReturn(new Nguon("A".repeat(43),List.of(new KhoaHoc("1","K24","2024")),List.of(new Khoa("9","F9","Khoa chưa có ngành")),List.of(),List.of()));
  mvc.perform(get(BASE+"/nguon?cohortId=1").header("Authorization","Bearer read")).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
   .andExpect(jsonPath("$.faculties[0].id").value("9")).andExpect(jsonPath("$.faculties[0].name").value("Khoa chưa có ngành")).andExpect(jsonPath("$.majors").isEmpty());
 }
 @Test void missingEtagCannotReachMembershipWriter()throws Exception{mvc.perform(put(BASE+"/1/thanh-vien").header("Authorization","Bearer cv").contentType("application/json").content("{\"programmeIds\":[\"4\"],\"catalogRevision\":\""+"A".repeat(43)+"\"}")).andExpect(status().isPreconditionRequired());verifyNoInteractions(service);}
 @Test void creationWhitelistsBalanceAndMemberFieldsBeforeBusiness()throws Exception{for(String body:List.of(command().replace("\"openingBalance\":\"-10.123456789012\"","\"openingBalance\":0"),command().replace("[\"4\"]","[\"4\",\"4\"]"),command().replace("\"name\"","\"unknown\"")))mvc.perform(post(BASE).header("Authorization","Bearer cv").header("Idempotency-Key",KEY).contentType("application/json").content(body)).andExpect(status().isBadRequest());verifyNoInteractions(service);}
 @Test void receiptLookupAlwaysUsesAuthenticatedActor()throws Exception{when(service.lenh(301,UUID.fromString(KEY))).thenReturn(new Lenh(KEY,"7"));mvc.perform(get(BASE+"/lenh/"+KEY).header("Authorization","Bearer cv")).andExpect(status().isOk()).andExpect(jsonPath("$.groupId").value("7"));verify(service).lenh(301,UUID.fromString(KEY));}

 @Test void validCreationReadsJsonBodyAndReturnsExactBalanceLocationAndTag()throws Exception{
  var programme=new pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViNhomDtos.ChuongTrinh("4","P","SYN","CN","5","2510");var body=new ChiTiet("7","SYN Group","1","K24",2024,"2","F","Faculty","3","Q","National",1,false,true,null,true,List.of(programme),new SoDu("5","2510","Term","-10.123456789012"));when(service.tao(any(),eq(UUID.fromString(KEY)),any())).thenReturn(new Created(new View(body,"\"group-v1\""),false));
  mvc.perform(post(BASE).header("Authorization","Bearer cv").header("Idempotency-Key",KEY).contentType("application/json").content(command())).andExpect(status().isCreated()).andExpect(header().string("Location",BASE+"/7")).andExpect(header().string("ETag","\"group-v1\"")).andExpect(jsonPath("$.openingBalance.amount").value("-10.123456789012"));verify(service).tao(argThat(c->c.programmeIds().equals(List.of(4L))&&c.openingBalance().toPlainString().equals("-10.123456789012")),eq(UUID.fromString(KEY)),argThat(a->a.userId()==301));
 }
}
