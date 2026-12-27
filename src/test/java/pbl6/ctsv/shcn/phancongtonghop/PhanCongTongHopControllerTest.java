package pbl6.ctsv.shcn.phancongtonghop;

import com.fasterxml.jackson.databind.*;
import com.networknt.schema.*;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shcn.phancongtonghop.controller.*;
import pbl6.ctsv.shcn.phancongtonghop.dto.PhanCongTongHopDtos.*;
import pbl6.ctsv.shcn.phancongtonghop.validation.PhanCongTongHopRequests;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** Real MVC + validators + services; Auth, repositories and external storage use explicit test doubles. */
class PhanCongTongHopControllerTest {
    final PhanCongTongHopWorkflowTest f=new PhanCongTongHopWorkflowTest();
    final ObjectMapper json=new ObjectMapper();
    final String base="/api/shcn/phan-cong-tong-hop";
    MockMvc mvc;
    JsonNode schemas;
    @BeforeEach void setup()throws Exception{
        f.setup();var auth=mock(AuthAccess.class);when(auth.verifyAccessToken("synthetic")).thenReturn(f.principal);
        mvc=MockMvcBuilders.standaloneSetup(new PhanCongTongHopController(auth,f.service,f.approval,mock(pbl6.ctsv.shcn.phancongtonghop.signing.BghSigningService.class),new PhanCongTongHopRequests(json))).setControllerAdvice(new PhanCongTongHopErrors()).build();
        try(var input=getClass().getResourceAsStream("/shcn/phan-cong-tong-hop.openapi.json")){schemas=json.readTree(input).path("components").path("schemas");}
    }
    ResultActions postAction(String action,String body)throws Exception{return mvc.perform(post(base+"/1/"+action).header("Authorization","Bearer synthetic").contentType("application/json").content(body));}
    String command(){return "{\"expectedVersion\":\"AAAAAAAAAAA=\"}";}
    JsonNode response(ResultActions action,int status,String schema)throws Exception{
        var r=action.andReturn().getResponse();assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(status);assertThat(r.getHeader("Cache-Control")).contains("no-store");
        var body=json.readTree(r.getContentAsByteArray());var wrapper=json.createObjectNode().put("$schema","https://json-schema.org/draft/2020-12/schema").put("$ref","#/$defs/"+schema);
        wrapper.set("$defs",json.readTree(schemas.toString().replace("#/components/schemas/","#/$defs/")));
        assertThat(JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(wrapper).validate(body)).as(body.toString()).isEmpty();return body;
    }
    @Test void missingBearerUsesProblemDetailBeforeBodyValidation()throws Exception{var result=response(mvc.perform(post(base+"/1/xac-nhan").contentType("application/json").content("{}")),401,"ProblemDetail");assertThat(result.path("code").asText()).isEqualTo("UNAUTHENTICATED");verifyNoInteractions(f.repo);}
    @Test void invalidReturnReasonUsesFieldValidationAndDoesNotWrite()throws Exception{f.waiting();var result=response(postAction("tra-lai","{\"expectedVersion\":\"AAAAAAAAAAA=\",\"lyDoTraLai\":\"  \"}"),400,"ProblemDetail");assertThat(result.path("errors").get(0).path("field").asText()).isEqualTo("lyDoTraLai");verify(f.repo,never()).review(anyLong(),anyLong(),anyBoolean(),any(),any());}
    @Test void approvalResponseMatchesDetailedContract()throws Exception{f.waiting();var result=response(postAction("xac-nhan",command()),200,"TongHopChiTietDTO");assertThat(result.path("trangThai").asText()).isEqualTo("CHO_BGH_KY");assertThat(result.path("canConfirm").asBoolean()).isFalse();}
    @Test void previewEndpointStoresWithoutSubmittingAndUsesStrictContract()throws Exception{response(postAction("xem-truoc-pdf",command()),200,"TongHopChiTietDTO");verify(f.repo).attachPreview(eq(1L),any(),any(),any());verify(f.repo,never()).submit(anyLong(),any(),any(),any());}
    @Test void submitWithoutPreviewReturns409()throws Exception{assertThat(response(postAction("trinh-pho-phong",command()),409,"ProblemDetail").path("code").asText()).isEqualTo("SHCN_CAN_XEM_TRUOC_PDF");}
    @Test void deputyCannotGeneratePreviewEvenWithMalformedBody()throws Exception{f.waiting();assertThat(response(postAction("xem-truoc-pdf","{}"),403,"ProblemDetail").path("code").asText()).isEqualTo("PERMISSION_DENIED");verifyNoInteractions(f.pdf);}
    @Test void returnResponseMatchesDetailedContract()throws Exception{f.waiting();var result=response(postAction("tra-lai","{\"expectedVersion\":\"AAAAAAAAAAA=\",\"lyDoTraLai\":\"Rà soát lại\"}"),200,"TongHopChiTietDTO");assertThat(result.path("trangThai").asText()).isEqualTo("BI_TRA_LAI");}
    @Test void missingSigningConfigurationReturns503()throws Exception{f.waiting();f.env.setProperty("ctsv.shcn.signing.enabled","false");assertThat(response(postAction("xac-nhan",command()),503,"ProblemDetail").path("code").asText()).isEqualTo("SIGNING_CONFIGURATION_REQUIRED");}
    @Test void wrongCapabilityIs403ForBothReviewActions()throws Exception{for(String action:List.of("xac-nhan","tra-lai"))assertThat(response(postAction(action,"{}"),403,"ProblemDetail").path("code").asText()).isEqualTo("PERMISSION_DENIED");}
    @Test void replayIs409AndCannotAppendSecondReview()throws Exception{f.waiting();response(postAction("xac-nhan",command()),200,"TongHopChiTietDTO");assertThat(response(postAction("xac-nhan",command()),409,"ProblemDetail").path("code").asText()).isEqualTo("SHCN_TRANG_THAI_KHONG_HOP_LE");verify(f.repo,times(1)).review(anyLong(),anyLong(),anyBoolean(),any(),any());}
    @Test void unknownFieldCannotOverrideGvcn()throws Exception{response(mvc.perform(put(base+"/1").header("Authorization","Bearer synthetic").contentType("application/json").content("{\"expectedVersion\":\"AAAAAAAAAAA=\",\"maHocKy\":null,\"ghiChu\":null,\"cacPhanCong\":[]}")),400,"ProblemDetail");verify(f.repo,never()).save(anyLong(),any(),any(),any(),any());}
    @Test void pagedListExposesCapabilitiesAndMatchesContract()throws Exception{when(f.repo.page(eq(null),eq(null),eq(0),eq(25),eq(0),anyCollection())).thenReturn(new Page<>(List.of(f.root),0,25,1));var result=response(mvc.perform(get(base).header("Authorization","Bearer synthetic")),200,"TrangTongHopDTO");assertThat(result.path("capabilities").path("canPrepare").asBoolean()).isTrue();}
    @Test void deputyDraftDetailAndClassBypassReturn404()throws Exception{
        when(f.ref.quyen(any())).thenReturn(f.deputy);
        for(String path:List.of("/1","/1/chi-tiet-lop"))assertThat(response(mvc.perform(get(base+path).header("Authorization","Bearer synthetic")),404,"ProblemDetail").path("code").asText()).isEqualTo("NOT_FOUND");
        verify(f.ref,never()).chiTietLop(anyLong(),anyList(),any(),any());
    }
    @Test void coverageContainsCreationGatesInContract()throws Exception{response(mvc.perform(get(base+"/tinh-hinh-khoa?namHoc=2026-2027").header("Authorization","Bearer synthetic")),200,"TinhHinhKhoaDTO");}
    @Test void coverageAcceptsSelectedSemesterAndValidatesItsYear()throws Exception{
        response(mvc.perform(get(base+"/tinh-hinh-khoa?namHoc=2025-2026&maHocKy=2520").header("Authorization","Bearer synthetic")),200,"TinhHinhKhoaDTO");
        verify(f.ref).kiemTraHocKy("2025-2026","2520");
    }
    @Test void classSearchUsesServerPagination()throws Exception{when(f.ref.chiTietLop(eq(1L),anyList(),isNull(),any())).thenReturn(new Page<>(f.lines,1,1,2));var result=response(mvc.perform(get(base+"/1/chi-tiet-lop?page=1&size=1&q=Giảng").header("Authorization","Bearer synthetic")),200,"TrangLopDTO");assertThat(result.path("page").asInt()).isEqualTo(1);verify(f.ref).chiTietLop(eq(1L),anyList(),isNull(),argThat(p->p.offset()==1&&p.size()==1&&p.q().equals("Giảng")));}
}
