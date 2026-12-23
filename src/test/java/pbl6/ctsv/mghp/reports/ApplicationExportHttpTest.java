package pbl6.ctsv.mghp.reports;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.mghp.HandlerException.ReportsErrors;
import pbl6.ctsv.mghp.HandlerException.ReportsProblem;
import pbl6.ctsv.mghp.authz.*;
import pbl6.ctsv.mghp.controller.reports.ApplicationExportController;
import pbl6.ctsv.mghp.dto.reports.ApplicationExport;
import pbl6.ctsv.mghp.repository.reports.ReportsRepository;
import pbl6.ctsv.mghp.service.authz.MghpActors;
import pbl6.ctsv.mghp.service.authz.MghpAuthorization;
import pbl6.ctsv.mghp.service.reports.ApplicationExportService;
import pbl6.ctsv.mghp.dto.reports.ReportsFilter;
import pbl6.ctsv.mghp.service.reports.ReportsService;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;


class ApplicationExportHttpTest {
 private AuthAccess auth;private ApplicationExportService exports;private MockMvc mvc;
 private final AuthAccess.Principal principal=new AuthAccess.Principal("ctsv",UUID.randomUUID(),1);
 @BeforeEach void setup(){auth=mock(AuthAccess.class);exports=mock(ApplicationExportService.class);when(auth.verifyAccessToken("ok")).thenReturn(principal);mvc=MockMvcBuilders.standaloneSetup(new ApplicationExportController(auth,exports)).setControllerAdvice(new ReportsErrors()).build();}
 @Test void bearerRequiredAndQueryIsStrict()throws Exception{
  mvc.perform(get("/api/ctsv/mghp/quan-ly/bao-cao/danh-sach-ho-so")).andExpect(status().isUnauthorized());
  mvc.perform(get("/api/ctsv/mghp/quan-ly/bao-cao/danh-sach-ho-so").header("Authorization","Bearer ok").param("states","selected","rejected")).andExpect(status().isBadRequest());
  mvc.perform(get("/api/ctsv/mghp/quan-ly/bao-cao/danh-sach-ho-so").header("Authorization","Bearer ok").param("extra","1")).andExpect(status().isBadRequest());verifyNoInteractions(exports);
 }
 @Test void unsupportedAcceptAndMissingExcelHashCannotExport()throws Exception{
  mvc.perform(get("/api/ctsv/mghp/quan-ly/bao-cao/danh-sach-ho-so").header("Authorization","Bearer ok").accept("text/html")).andExpect(status().isNotAcceptable());
  mvc.perform(get("/api/ctsv/mghp/quan-ly/bao-cao/danh-sach-ho-so").header("Authorization","Bearer ok").accept(ApplicationExportController.XLSX)).andExpect(status().isBadRequest());
  mvc.perform(get("/api/ctsv/mghp/quan-ly/bao-cao/danh-sach-ho-so").header("Authorization","Bearer ok").accept(ApplicationExportController.XLSX).param("expectedDataHash","a".repeat(64)).param("page","0")).andExpect(status().isBadRequest());verifyNoInteractions(exports);
 }
 @Test void jsonNoStoreAndStaleExcelDoesNotReturnFile()throws Exception{
  when(exports.read(eq(principal),any())).thenReturn(new ApplicationExport.Data("2026-12-02T12:00:00Z","a".repeat(64),ApplicationExport.Filter.parse(null,null,null),List.of()));
  mvc.perform(get("/api/ctsv/mghp/quan-ly/bao-cao/danh-sach-ho-so").header("Authorization","Bearer ok")).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.totalElements").value(0));
  mvc.perform(get("/api/ctsv/mghp/quan-ly/bao-cao/danh-sach-ho-so").header("Authorization","Bearer ok").accept(ApplicationExportController.XLSX).param("expectedDataHash","b".repeat(64))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REPORT_DATA_CHANGED"));
 }
 @Test void roundSelectionIsAcceptedAndInvalidRoundIdsAreRejected()throws Exception{
  when(exports.read(eq(principal),any())).thenReturn(new ApplicationExport.Data("2026-12-03T06:00:00Z","a".repeat(64),ApplicationExport.Filter.parse(null,null,null),List.of()));
  mvc.perform(get("/api/ctsv/mghp/quan-ly/bao-cao/danh-sach-ho-so").header("Authorization","Bearer ok").param("roundIds","10")).andExpect(status().isOk());
  for(String ids:List.of("","10,10","0","-1","10,,11"))mvc.perform(get("/api/ctsv/mghp/quan-ly/bao-cao/danh-sach-ho-so").header("Authorization","Bearer ok").param("roundIds",ids)).andExpect(status().isBadRequest());
 }
 @Test void moduleAuthorizationRemainsMandatoryForBothReadAndOptions()throws Exception{
  when(exports.read(eq(principal),any())).thenThrow(new ReportsProblem(403,"FORBIDDEN","view"));when(exports.options(principal)).thenThrow(new ReportsProblem(403,"FORBIDDEN","view"));
  for(String path:List.of("","/tuy-chon"))mvc.perform(get("/api/ctsv/mghp/quan-ly/bao-cao/danh-sach-ho-so"+path).header("Authorization","Bearer ok")).andExpect(status().isForbidden());
 }
 @Test void actualReportsGateRequiresExportPermissionAndTransactionBeforeRepository(){
  var access=mock(MghpActors.class);var permissions=mock(MghpAuthorization.class);var repo=mock(ReportsRepository.class);var manager=mock(PlatformTransactionManager.class);when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());when(access.management(principal)).thenReturn(new FoundationAccess.Identity(3L,null,principal));
  doThrow(new pbl6.ctsv.mghp.HandlerException.AuthorizationFailure(403,"PERMISSION_DENIED","NONE")).when(permissions).requireManagement(3L,"mghp.report.export");
  var reports=new ReportsService(access,permissions,repo,new ObjectMapper(),manager);var service=new ApplicationExportService(reports,new ObjectMapper());
  assertThatThrownBy(()->service.read(principal,ApplicationExport.Filter.parse(null,null,null))).isInstanceOf(pbl6.ctsv.mghp.HandlerException.AuthorizationFailure.class).hasMessage("PERMISSION_DENIED");
  assertThatThrownBy(()->service.options(principal)).isInstanceOf(pbl6.ctsv.mghp.HandlerException.AuthorizationFailure.class).hasMessage("PERMISSION_DENIED");verifyNoInteractions(repo);
  doNothing().when(permissions).requireManagement(3L,"mghp.report.export");
  when(repo.rounds(any(),anyList())).thenReturn(List.of());when(repo.cases(any(),anyList())).thenReturn(List.of());
  assertThat(service.read(principal,ApplicationExport.Filter.parse("12,13",null,null)).rows()).isEmpty();verify(repo).cases(any(),eq(List.of(12L,13L)));
 }
 @Test void exportOptionsKeepTwoRoundsDistinctEvenWhenTheyShareOneSemester(){
  var reports=mock(ReportsService.class);var service=new ApplicationExportService(reports,new ObjectMapper());
  List<Map<String,Object>> rounds=List.of(Map.of("id","10","code","DOT-1","name","Đợt 1","semesterId","12","semesterName","Học kỳ I","academicYear","2026-2027"),Map.of("id","11","code","DOT-2","name","Đợt 2","semesterId","12","semesterName","Học kỳ I","academicYear","2026-2027"));
  when(reports.exportSnapshot(eq(principal),anyList())).thenReturn(new pbl6.ctsv.mghp.dto.reports.ReportSnapshot("2026-12-03T06:00:00Z",new ReportsFilter("operations",null,null,null,List.of()),"a".repeat(64),rounds,List.of()));
  assertThat(service.options(principal).get("rounds")).isEqualTo(rounds);
 }
}
