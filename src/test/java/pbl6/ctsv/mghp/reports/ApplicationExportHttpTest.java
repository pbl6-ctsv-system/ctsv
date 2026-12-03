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
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.assertj.core.api.Assertions.*;

class ApplicationExportHttpTest {
 private AuthAccess auth;private ApplicationExportService exports;private MockMvc mvc;
 private final AuthAccess.Principal principal=new AuthAccess.Principal("ctsv",UUID.randomUUID(),1);
 @BeforeEach void setup(){auth=mock(AuthAccess.class);exports=mock(ApplicationExportService.class);when(auth.verifyAccessToken("ok")).thenReturn(principal);mvc=MockMvcBuilders.standaloneSetup(new ApplicationExportController(auth,exports)).setControllerAdvice(new ReportsErrors()).build();}
 @Test void bearerRequiredAndQueryIsStrict()throws Exception{
  mvc.perform(get("/api/ctsv/mghp/bao-cao/danh-sach-ho-so")).andExpect(status().isUnauthorized());
  mvc.perform(get("/api/ctsv/mghp/bao-cao/danh-sach-ho-so").header("Authorization","Bearer ok").param("states","selected","rejected")).andExpect(status().isBadRequest());
  mvc.perform(get("/api/ctsv/mghp/bao-cao/danh-sach-ho-so").header("Authorization","Bearer ok").param("extra","1")).andExpect(status().isBadRequest());verifyNoInteractions(exports);
 }
 @Test void unsupportedAcceptAndMissingExcelHashCannotExport()throws Exception{
  mvc.perform(get("/api/ctsv/mghp/bao-cao/danh-sach-ho-so").header("Authorization","Bearer ok").accept("text/html")).andExpect(status().isNotAcceptable());
  mvc.perform(get("/api/ctsv/mghp/bao-cao/danh-sach-ho-so").header("Authorization","Bearer ok").accept(ApplicationExportController.XLSX)).andExpect(status().isBadRequest());
  mvc.perform(get("/api/ctsv/mghp/bao-cao/danh-sach-ho-so").header("Authorization","Bearer ok").accept(ApplicationExportController.XLSX).param("expectedDataHash","a".repeat(64)).param("page","0")).andExpect(status().isBadRequest());verifyNoInteractions(exports);
 }
 @Test void jsonNoStoreAndStaleExcelDoesNotReturnFile()throws Exception{
  when(exports.read(eq(principal),any())).thenReturn(new ApplicationExport.Data("2026-12-02T12:00:00Z","a".repeat(64),ApplicationExport.Filter.parse(null,null,null),List.of()));
  mvc.perform(get("/api/ctsv/mghp/bao-cao/danh-sach-ho-so").header("Authorization","Bearer ok")).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.totalElements").value(0));
  mvc.perform(get("/api/ctsv/mghp/bao-cao/danh-sach-ho-so").header("Authorization","Bearer ok").accept(ApplicationExportController.XLSX).param("expectedDataHash","b".repeat(64))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REPORT_DATA_CHANGED"));
 }
 @Test void moduleAuthorizationRemainsMandatoryForBothReadAndOptions()throws Exception{
  when(exports.read(eq(principal),any())).thenThrow(new ReportsProblem(403,"FORBIDDEN","view"));when(exports.options(principal)).thenThrow(new ReportsProblem(403,"FORBIDDEN","view"));
  for(String path:List.of("","/tuy-chon"))mvc.perform(get("/api/ctsv/mghp/bao-cao/danh-sach-ho-so"+path).header("Authorization","Bearer ok")).andExpect(status().isForbidden());
 }
 @Test void actualReportsGateRequiresSpecialistAndTransactionBeforeRepository(){
  var access=mock(FoundationAccess.class);var roles=mock(FoundationRoleAccess.class);var repo=mock(ReportsRepository.class);var manager=mock(PlatformTransactionManager.class);when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());when(access.identify(principal,true)).thenReturn(new FoundationAccess.Identity(3L,null,principal));when(roles.findActiveGlobalRole(3L,"MGHP","mghp_chuyen_vien")).thenReturn(Optional.empty());
  var reports=new ReportsService(access,roles,repo,new ObjectMapper(),manager);var service=new ApplicationExportService(reports,new ObjectMapper());
  assertThatThrownBy(()->service.read(principal,ApplicationExport.Filter.parse(null,null,null))).isInstanceOf(ReportsProblem.class).hasMessage("FORBIDDEN");verifyNoInteractions(repo);
  when(roles.findActiveGlobalRole(3L,"MGHP","mghp_chuyen_vien")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(1)));
  when(repo.rounds(any(),anyList())).thenReturn(List.of());when(repo.cases(any(),anyList())).thenReturn(List.of());
  assertThat(service.read(principal,ApplicationExport.Filter.parse("12,13",null,null)).rows()).isEmpty();verify(repo).cases(any(),eq(List.of(12L,13L)));
 }
}
