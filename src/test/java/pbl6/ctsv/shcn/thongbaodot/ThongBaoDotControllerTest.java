package pbl6.ctsv.shcn.thongbaodot;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shcn.dotsinhhoat.validation.DotRequests;
import pbl6.ctsv.shcn.thongbaodot.controller.*;
import pbl6.ctsv.shcn.thongbaodot.reference.ThongBaoDotReferencePort.Actor;
import pbl6.ctsv.shcn.thongbaodot.signing.ShcnThongBaoFileReadPolicy;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.assertj.core.api.Assertions.*;
class ThongBaoDotControllerTest {
 @Test void CVPP09_API_01_listingExposesScopedCapabilitiesMatchingOpenApi()throws Exception{
  when(f.repository.list(7)).thenReturn(List.of());
  var response=mvc.perform(get(path).header("Authorization","Bearer synthetic")).andExpect(status().isOk())
   .andExpect(jsonPath("$.canPrepare").value(true)).andExpect(jsonPath("$.canSubmit").value(true)).andExpect(jsonPath("$.canApproveSign").value(false)).andReturn().getResponse();
  var json=new com.fasterxml.jackson.databind.ObjectMapper();var contract=json.readTree(getClass().getResourceAsStream("/shcn/thong-bao-dot.openapi.json"));
  var schema=json.createObjectNode().put("$ref","#/$defs/Listing");schema.set("$defs",json.readTree(contract.path("components").path("schemas").toString().replace("#/components/schemas/","#/$defs/")));
  assertThat(com.networknt.schema.JsonSchemaFactory.getInstance(com.networknt.schema.SpecVersion.VersionFlag.V202012).getSchema(schema).validate(json.readTree(response.getContentAsString()))).isEmpty();
 }
 final ThongBaoDotServiceTest f=new ThongBaoDotServiceTest();final AuthAccess auth=mock(AuthAccess.class);MockMvc mvc;
 final String path="/api/shcn/dot-sinh-hoat/7/thong-bao";
 @BeforeEach void setup()throws Exception{f.setup();when(auth.verifyAccessToken("synthetic")).thenReturn(f.principal);mvc=MockMvcBuilders.standaloneSetup(new ThongBaoDotController(auth,f.service,new DotRequests(new com.fasterxml.jackson.databind.ObjectMapper()))).setControllerAdvice(new ThongBaoDotErrors()).build();}
 @Test void CV08_API_01_requiresToken()throws Exception{mvc.perform(get(path)).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));verifyNoInteractions(f.reference,f.repository);}
 @Test void CV08_API_02_forbiddenBeforeMalformedPathAndMultipart()throws Exception{f.grant(new Actor(31,"PP",true,false,false,true));mvc.perform(multipart("/api/shcn/dot-sinh-hoat/invalid/thong-bao").file(new MockMultipartFile("file","test.pdf","application/pdf","fake".getBytes())).header("Authorization","Bearer synthetic")).andExpect(status().isForbidden());verifyNoInteractions(f.repository,f.files);}
 @Test void CV08_API_03_rejectsMultipartWrongMimeAndDuplicateFile()throws Exception{
  mvc.perform(multipart(path).file(new MockMultipartFile("file","test.pdf","text/plain","fake".getBytes())).header("Authorization","Bearer synthetic")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PDF_INVALID"));
  mvc.perform(multipart(path).file(new MockMultipartFile("file","a.pdf","application/pdf","fake".getBytes())).file(new MockMultipartFile("file","b.pdf","application/pdf","fake".getBytes())).header("Authorization","Bearer synthetic")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));verifyNoInteractions(f.files);
 }
 @Test void CV08_API_04_rejectsUnknownOrDuplicateJsonFieldsAndInvalidVersion()throws Exception{
  for(String body:List.of("{\"version\":\"AAAAAAAAAAE=\",\"daXemTruocPdf\":true,\"extra\":1}","{\"version\":\"AAAAAAAAAAE=\",\"version\":\"AAAAAAAAAAE=\",\"daXemTruocPdf\":true}","{\"version\":\"bad\",\"daXemTruocPdf\":true}"))mvc.perform(post(path+"/9/trinh-pho-phong").header("Authorization","Bearer synthetic").contentType("application/json").content(body)).andExpect(status().isBadRequest());verify(f.repository,never()).submit(anyLong(),any(),any(),anyLong(),any(),any());
 }
 @Test void CV08_API_05_deleteRequiresIfMatchAndRejectsStaleValue()throws Exception{mvc.perform(delete(path+"/9").header("Authorization","Bearer synthetic")).andExpect(status().isPreconditionRequired());mvc.perform(delete(path+"/9").header("Authorization","Bearer synthetic").header("If-Match","\"AAAAAAAAAAA=\"")).andExpect(status().isPreconditionFailed());verify(f.repository,never()).delete(any(),any());}
 @Test void CV08_API_06_getRejectsBodyAndQuery()throws Exception{mvc.perform(get(path).header("Authorization","Bearer synthetic").param("unexpected","1")).andExpect(status().isBadRequest());mvc.perform(get(path).header("Authorization","Bearer synthetic").content("{}")).andExpect(status().isBadRequest());}
 @Test void CV08_API_07_excelHasDownloadNameAndContentType()throws Exception{mvc.perform(get("/api/shcn/dot-sinh-hoat/7/lich-hop/xuat-excel").header("Authorization","Bearer synthetic")).andExpect(status().isOk()).andExpect(content().contentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")).andExpect(header().string("Content-Disposition","attachment; filename=\"lich-hop-shcn-dot-7.xlsx\""));}
 @Test void PPUI_API_01_deputyCannotExportEvenBeforePathOrQueryValidation()throws Exception{
  f.grant(new Actor(31,"PP",true,false,false,true,true));
  for(String id:List.of("7","invalid"))mvc.perform(get("/api/shcn/dot-sinh-hoat/"+id+"/lich-hop/xuat-excel").header("Authorization","Bearer synthetic").param("unexpected","1")).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("PERMISSION_DENIED"));
  verifyNoInteractions(f.dots,f.repository,f.files);verify(f.reference,never()).schedule(anyLong());
 }
 @Test void PPUI_API_02_combinedCapabilityStillExportsAccordingToUpdatedContract()throws Exception{
  f.grant(new Actor(31,"COMBINED",true,true,true,true,true));
  mvc.perform(get("/api/shcn/dot-sinh-hoat/7/lich-hop/xuat-excel").header("Authorization","Bearer synthetic")).andExpect(status().isOk()).andExpect(header().string("Cache-Control","private, no-store"));
  var contract=new com.fasterxml.jackson.databind.ObjectMapper().readTree(getClass().getResourceAsStream("/shcn/thong-bao-dot.openapi.json"));
  assertThat(contract.path("paths").path("/api/shcn/dot-sinh-hoat/{dotId}/lich-hop/xuat-excel").path("get").path("x-permission").asText()).isEqualTo("shcn.thongBaoDot.manage");
  assertThat(contract.path("x-api-catalog").get(4).get(5).asText()).isEqualTo("shcn.thongBaoDot.manage");
 }
 @Test void CV08_SEC_01_filePolicyDeniesOwnedFileInsteadOfFallingBackToUploader(){var policy=new ShcnThongBaoFileReadPolicy(f.authority,f.repository);when(f.repository.ownsFile(30)).thenReturn(true);when(f.repository.visibleFile(30,true)).thenReturn(false);assertThatThrownBy(()->policy.canRead(30,f.who)).isInstanceOf(pbl6.ctsv.foundation.api.FoundationAccess.Failure.class);}
 @Test void CV08_SEC_02_filePolicyReturnsFalseForOtherModules(){assertThat(new ShcnThongBaoFileReadPolicy(f.authority,f.repository).canRead(99,f.who)).isFalse();verifyNoInteractions(f.reference);}
 @Test void CV08_CONTRACT_01_openApiAndActualDtoAgree()throws Exception{var json=new com.fasterxml.jackson.databind.ObjectMapper();var c=json.readTree(getClass().getResourceAsStream("/shcn/thong-bao-dot.openapi.json"));assertThat(c.path("x-api-catalog")).hasSize(5);for(var row:c.path("x-api-catalog"))assertThat(row.size()).isEqualTo(11);var schema=json.createObjectNode().put("$ref","#/$defs/Notice");schema.set("$defs",json.readTree(c.path("components").path("schemas").toString().replace("#/components/schemas/","#/$defs/")));var validator=com.networknt.schema.JsonSchemaFactory.getInstance(com.networknt.schema.SpecVersion.VersionFlag.V202012).getSchema(schema);assertThat(validator.validate(json.valueToTree(f.stored.dto(f.stored.hash()).pages(2)))).isEmpty();}

 @Test void canonicalPermissionsControlAllPreparationOperations()throws Exception{
  for(var code:List.of("shcn.dot.manage","shcn.lichHop.manage","shcn.thongBaoDot.read","shcn.thongBaoDot.prepare","shcn.thongBaoDot.submit")){
   f.grant(code);
   mvc.perform(get(path).header("Authorization","Bearer synthetic")).andExpect(status().isForbidden());
   mvc.perform(get("/api/shcn/dot-sinh-hoat/7/lich-hop/xuat-excel").header("Authorization","Bearer synthetic")).andExpect(status().isForbidden());
   mvc.perform(post(path+"/9/trinh-pho-phong").header("Authorization","Bearer synthetic").contentType("application/json").content("{")).andExpect(status().isForbidden());
   mvc.perform(delete(path+"/9").header("Authorization","Bearer synthetic")).andExpect(status().isForbidden());
  }
  verifyNoInteractions(f.repository,f.files,f.dots);
 }
 @Test void disabledAndRevokedPermissionsReturnAuthzHintsBeforeParsing()throws Exception{
  f.grant();
  for(var reason:List.of(pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason.FEATURE_DISABLED_BY_KILLSWITCH,pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason.PERMISSION_REVOKED_OR_CHANGED)){
   when(f.authz.checkManagement(31,pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.SHCN,"shcn.thongBaoDot.manage"))
    .thenReturn(pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision.deny(reason));
   mvc.perform(post("/api/shcn/dot-sinh-hoat/bad/thong-bao").header("Authorization","Bearer synthetic"))
    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(reason.name()))
    .andExpect(jsonPath("$.authzAction").value("RELOAD_CAPABILITIES"));
  }
  verifyNoInteractions(f.repository,f.files,f.dots);
 }
 @Test void pdfPolicyUsesLiveCanonicalPermissionsForOwnedFiles(){
  var policy=new ShcnThongBaoFileReadPolicy(f.authority,f.repository);
  when(f.repository.ownsFile(30)).thenReturn(true);when(f.repository.visibleFile(30,true)).thenReturn(true);
  assertThat(policy.canRead(30,f.who)).isTrue();
  f.grant("shcn.thongBaoDot.approveSign");when(f.repository.visibleFile(30,false)).thenReturn(false);
  assertThatThrownBy(()->policy.canRead(30,f.who)).hasMessage("NOT_FOUND");
  f.grant("shcn.thongBaoDot.read");
  assertThatThrownBy(()->policy.canRead(30,f.who)).hasMessage("NOT_FOUND");
 }
}
