package pbl6.ctsv.shcn.dotsinhhoat;
import java.util.*;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.test.util.ReflectionTestUtils;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shcn.dotsinhhoat.controller.*;
import pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.HanhChinh;
import pbl6.ctsv.shcn.dotsinhhoat.validation.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
class MauPdfPreviewHttpTest{
 final MauServiceTest f=new MauServiceTest();final AuthAccess auth=mock(AuthAccess.class);final ObjectMapper json=new ObjectMapper();MockMvc mvc;
 final String path="/api/shcn/dot-sinh-hoat/7/mau-bien-ban/xem-truoc-pdf";
 @BeforeEach void setup(){f.setup();when(f.repo.find(7)).thenReturn(f.template);when(f.repo.administrative(f.template)).thenReturn(HanhChinh.defaults());when(auth.verifyAccessToken("synthetic")).thenReturn(f.f.principal);mvc=MockMvcBuilders.standaloneSetup(new MauController(auth,f.f.service,f.service,new DotRequests(json),f.parser)).setControllerAdvice(new DotErrors()).build();}
 ObjectNode body(String version){var body=json.createObjectNode().put("expectedVersion",version).put("tenMau","Mẫu đang chỉnh");var sections=json.valueToTree(TemplateDictionary.defaults());for(var section:sections)((ObjectNode)section).remove("laMucHeThong");body.set("muc",sections);body.set("cauHinhHanhChinh",json.valueToTree(new HanhChinh("BM_CNL_01","BÁO CÁO CHƯA LƯU","4","Phòng Công tác Sinh viên.","123/TB-ĐHBK")));return body;}
 void noWrites(){verify(f.repo,never()).save(anyLong(),any(),any(),any());verify(f.repo,never()).compareAndTouch(anyLong(),any(),any());verify(f.f.repository,never()).audit(anyLong(),any(),anyLong());}
 @Test void MAUPDF_API01_savedPreviewIsPdfAndNeverSaves()throws Exception{var response=mvc.perform(get(path).header("Authorization","Bearer synthetic")).andExpect(status().isOk()).andExpect(content().contentType("application/pdf")).andExpect(header().string("Cache-Control","private, no-store")).andReturn().getResponse();try(var pdf=Loader.loadPDF(response.getContentAsByteArray())){assertThat(pdf.getNumberOfPages()).isEqualTo(1);assertThat(new PDFTextStripper().getText(pdf)).contains("Học kỳ: 1").doesNotContain("Học kỳ: 0010");}noWrites();}
 @Test void MAUPDF_API02_draftRendersUnsavedValuesWithoutMutatingTemplateOrRound()throws Exception{var response=mvc.perform(post(path).header("Authorization","Bearer synthetic").contentType("application/json").content(body("AAAAAAAAAAE=").toString())).andExpect(status().isOk()).andReturn().getResponse();try(var pdf=Loader.loadPDF(response.getContentAsByteArray())){assertThat(new PDFTextStripper().getText(pdf)).contains("BÁO CÁO CHƯA LƯU","123/TB-ĐHBK");}assertThat(f.root.getPhienBanGhi()).containsExactly(f.f.token);noWrites();}
 @Test void MAUPDF_API03_permissionsPrecedePathAndJsonParsing()throws Exception{f.f.grant();mvc.perform(post(path.replace("/7/","/invalid/")).header("Authorization","Bearer synthetic").contentType("application/json").content("{" )).andExpect(status().isForbidden());verifyNoInteractions(f.repo);noWrites();}
 @Test void MAUPDF_API04_deputyCannotPreviewSavedOrDraft()throws Exception{f.f.grant("shcn.thongBaoDot.approveSign");mvc.perform(get(path).header("Authorization","Bearer synthetic")).andExpect(status().isForbidden());mvc.perform(post(path).header("Authorization","Bearer synthetic").contentType("application/json").content(body("AAAAAAAAAAE=").toString())).andExpect(status().isForbidden());noWrites();}
 @Test void MAUPDF_API05_staleCasReturns409WithoutSaving()throws Exception{mvc.perform(post(path).header("Authorization","Bearer synthetic").contentType("application/json").content(body("AAAAAAAAAAA=").toString())).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));noWrites();}
 @Test void MAUPDF_API06_strictQueryBodyAndUnknownFields()throws Exception{var body=body("AAAAAAAAAAE=").put("unexpected",true);mvc.perform(post(path).header("Authorization","Bearer synthetic").contentType("application/json").content(body.toString())).andExpect(status().isBadRequest());mvc.perform(post(path+"?unexpected=1").header("Authorization","Bearer synthetic").contentType("application/json").content(body("AAAAAAAAAAE=").toString())).andExpect(status().isBadRequest());mvc.perform(get(path).header("Authorization","Bearer synthetic").content("{}")).andExpect(status().isBadRequest());noWrites();}
 @Test void MAUPDF_API07_revokedPermissionAfterRenderingDoesNotReleasePdf()throws Exception{when(f.f.authz.checkManagement(31,pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.SHCN,"shcn.dot.manage")).thenReturn(
  pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision.allow(),
  pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision.deny(pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason.PERMISSION_REVOKED_OR_CHANGED));mvc.perform(get(path).header("Authorization","Bearer synthetic")).andExpect(status().isForbidden());noWrites();}
 @Test void MAUPDF_API08_versionChangedDuringRenderingDoesNotReleaseStalePdf()throws Exception{int[] reads={0};when(f.f.repository.find(7,false)).thenAnswer(i->{if(++reads[0]>=3)ReflectionTestUtils.setField(f.root,"phienBanGhi",new byte[8]);return f.root;});mvc.perform(get(path).header("Authorization","Bearer synthetic")).andExpect(status().isConflict());noWrites();}
 @Test void MAUPDF_API09_missingSavedTemplateIsNotAnInventedPdf()throws Exception{when(f.repo.find(7)).thenReturn(null);mvc.perform(get(path).header("Authorization","Bearer synthetic")).andExpect(status().isConflict());noWrites();}
 @Test void MAUPDF_API10_requiresAuthentication()throws Exception{mvc.perform(get(path)).andExpect(status().isUnauthorized());verifyNoInteractions(f.repo);}
 @Test void MAUPDF_API11_bothQueryFormsAndDownloadNamesAreSupported()throws Exception{
  for(String form:List.of("BM_CNL_01","BM_CNL_02")){
   var response=mvc.perform(get(path).queryParam("bieuMau",form).header("Authorization","Bearer synthetic")).andExpect(status().isOk()).andExpect(header().string("Content-Disposition","inline; filename=\"mau-"+form.toLowerCase(Locale.ROOT).replace('_','-')+"-shcn-7.pdf\"")).andReturn().getResponse();
   try(var pdf=Loader.loadPDF(response.getContentAsByteArray())){assertThat(new PDFTextStripper().getText(pdf)).contains(form);assertThat(pdf.getNumberOfPages()).isEqualTo(form.endsWith("02")?2:1);}
  }noWrites();
 }
 @Test void MAUPDF_API12_queryOverridesLegacyBodyAndLegacyCodeStillWorks()throws Exception{
  var input=body("AAAAAAAAAAE=");((ObjectNode)input.get("cauHinhHanhChinh")).put("maBieuMau","BM_CNL_02");
  for(boolean explicit:List.of(false,true)){
   var request=post(path).header("Authorization","Bearer synthetic").contentType("application/json").content(input.toString());if(explicit)request.queryParam("bieuMau","BM_CNL_01");
   var response=mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse();try(var pdf=Loader.loadPDF(response.getContentAsByteArray())){assertThat(new PDFTextStripper().getText(pdf)).contains(explicit?"BM_CNL_01":"BM_CNL_02");}
  }noWrites();
 }
 @Test void MAUPDF_API13_rejectsInvalidEmptyDuplicateAndUnknownQuery()throws Exception{
  for(String value:List.of("","BM_CNL_03","bm_cnl_02","BM_CNL_01 ")){
   mvc.perform(get(path).queryParam("bieuMau",value).header("Authorization","Bearer synthetic")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
   mvc.perform(post(path).queryParam("bieuMau",value).header("Authorization","Bearer synthetic").contentType("application/json").content(body("AAAAAAAAAAE=").toString())).andExpect(status().isBadRequest());
  }
  mvc.perform(get(path).queryParam("bieuMau","BM_CNL_01","BM_CNL_02").header("Authorization","Bearer synthetic")).andExpect(status().isBadRequest());
  mvc.perform(get(path).queryParam("unknown","1").header("Authorization","Bearer synthetic")).andExpect(status().isBadRequest());noWrites();
 }
}
