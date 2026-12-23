package pbl6.ctsv.shcn.phancongtonghop;

import com.fasterxml.jackson.databind.*;
import com.networknt.schema.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shared.files.ManagedFiles;
import pbl6.ctsv.shcn.phancongtonghop.controller.*;
import pbl6.ctsv.shcn.phancongtonghop.reference.PhanCongTongHopReferencePort.Actor;
import pbl6.ctsv.shcn.phancongtonghop.service.PhanCongTongHopApprovalService;
import pbl6.ctsv.shcn.phancongtonghop.signing.BghSigningRepository.OutputRow;
import pbl6.ctsv.shcn.phancongtonghop.validation.PhanCongTongHopRequests;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** BGH-HTTP at MockMvc level: real validation, application service, preflight and JSON Schema. No SQL. */
class BghSigningControllerTest {
    final BghSigningServiceTest f=new BghSigningServiceTest();
    final ObjectMapper json=new ObjectMapper();
    final String base="/api/shcn/phan-cong-tong-hop/1";
    final String command="{\"expectedVersion\":\"AAAAAAAAAAA=\",\"geometry\":{\"page\":1,\"x\":20,\"y\":30,\"width\":200,\"height\":60}}";
    MockMvc mvc;
    JsonNode schemas;
    @BeforeEach void setup()throws Exception{
        f.setup();var auth=mock(AuthAccess.class);when(auth.verifyAccessToken("synthetic")).thenReturn(f.principal);
        mvc=MockMvcBuilders.standaloneSetup(new PhanCongTongHopController(auth,f.business,mock(PhanCongTongHopApprovalService.class),f.service,new PhanCongTongHopRequests(json))).setControllerAdvice(new PhanCongTongHopErrors()).build();
        try(var in=getClass().getResourceAsStream("/shcn/phan-cong-tong-hop.openapi.json")){schemas=json.readTree(in).path("components").path("schemas");}
    }
    ResultActions postAction(String path,String body)throws Exception{return mvc.perform(post(base+path).header("Authorization","Bearer synthetic").contentType("application/json").content(body));}
    JsonNode response(ResultActions action,int status,String schema)throws Exception{
        var reply=action.andReturn().getResponse();assertThat(reply.getStatus()).as(reply.getContentAsString()).isEqualTo(status);assertThat(reply.getHeader("Cache-Control")).contains("no-store");
        var body=json.readTree(reply.getContentAsByteArray());var wrapper=json.createObjectNode().put("$schema","https://json-schema.org/draft/2020-12/schema").put("$ref","#/$defs/"+schema);wrapper.set("$defs",json.readTree(schemas.toString().replace("#/components/schemas/","#/$defs/")));
        assertThat(JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(wrapper).validate(body)).as(body.toString()).isEmpty();return body;
    }
    @Test void dossierReturnsQuotedVersionAndTestMode()throws Exception{
        var result=mvc.perform(get(base+"/ho-so-ky").header("Authorization","Bearer synthetic"));var body=response(result,200,"HoSoKyTongHopDTO");
        assertThat(result.andReturn().getResponse().getHeader("ETag")).isEqualTo("\""+body.path("version").asText()+"\"");
        assertThat(body.path("yeuCauKy").path("mode").asText()).isEqualTo("TEST");assertThat(body.path("yeuCauKy").path("canSign").asBoolean()).isTrue();
    }
    @Test void signReturns202AndDoesNotWaitForCa()throws Exception{var result=postAction("/ky-so",command);assertThat(response(result,202,"HoSoKyTongHopDTO").path("yeuCauKy").path("status").asText()).isEqualTo("queued");assertThat(f.triggered).containsExactly(30L);}
    @Test void malformedGeometryHasFieldErrorAndNoConsent()throws Exception{var body=response(postAction("/ky-so",command.replace("\"x\":20","\"x\":600")),400,"ProblemDetail");assertThat(body.path("errors").get(0).path("field").asText()).isEqualTo("geometry");assertThat(f.triggered).isEmpty();}
    @Test void missingConfigurationUses503ProblemDetail()throws Exception{f.env.setProperty("ctsv.shcn.signing.enabled","false");assertThat(response(postAction("/ky-so",command),503,"ProblemDetail").path("code").asText()).isEqualTo("SIGNING_CONFIGURATION_REQUIRED");}
    @Test void bothCommandsRejectEveryOtherRoleBeforeParsing()throws Exception{
        for(String role:List.of("shcn_chuyen_vien","shcn_pho_phong","shcn_truong_khoa","shcn_giang_vien","mghp_pho_hieu_truong")){
            when(f.ref.quyen(any())).thenReturn(new Actor(8,role,role.startsWith("shcn_"),false,false,false,false));
            for(String path:List.of("/ky-so","/ky-so/doi-soat"))assertThat(response(postAction(path,"{}"),403,"ProblemDetail").path("code").asText()).isEqualTo("PERMISSION_DENIED");
        }verifyNoInteractions(f.files,f.roots,f.repo);
    }
    @Test void signedPdfIsVisibleToSchoolReadersOnly()throws Exception{
        when(f.ref.quyen(any())).thenReturn(new Actor(5,"cv",true,true,true,false,false));when(f.repo.verifiedOutput(30)).thenReturn(Optional.of(new OutputRow(91,"2026-12-03T02:00:00Z")));
        when(f.files.describe(91)).thenAnswer(a->{BghSigningServiceTest.outside();return new ManagedFiles.Info(91,7L,"da-ky.pdf",900,"a".repeat(64),true);});
        var body=response(mvc.perform(get(base+"/ho-so-ky").header("Authorization","Bearer synthetic")),200,"HoSoKyTongHopDTO");assertThat(body.path("tepDaKy").path("id").asText()).isEqualTo("91");assertThat(body.path("yeuCauKy").path("canSign").asBoolean()).isFalse();
    }
    @Test void missingBearerAndUnknownFieldsUseProblemDetail()throws Exception{
        response(mvc.perform(post(base+"/ky-so").contentType("application/json").content("{}")),401,"ProblemDetail");
        response(postAction("/ky-so",command.replace("\"geometry\":","\"signerEmail\":\"attacker@example.test\",\"geometry\":")),400,"ProblemDetail");
    }
    @Test void dossierRejectsUnknownQuery()throws Exception{response(mvc.perform(get(base+"/ho-so-ky?role=admin").header("Authorization","Bearer synthetic")),400,"ProblemDetail");}
    @Test void staleVersionReturns409()throws Exception{when(f.root.getPhienBanGhi()).thenReturn(new byte[]{1,0,0,0,0,0,0,0});assertThat(response(postAction("/ky-so",command),409,"ProblemDetail").path("code").asText()).isEqualTo("VERSION_CONFLICT");}
    @Test void unauthorizedCommandsRejectBeforeParsingEvenThePathId()throws Exception{
        when(f.ref.quyen(any())).thenReturn(new Actor(5,"cv",true,true,true,false,false));
        for(String suffix:List.of("/ky-so","/ky-so/doi-soat"))response(mvc.perform(post("/api/shcn/phan-cong-tong-hop/not-an-id"+suffix).header("Authorization","Bearer synthetic").contentType("application/json").content("{}")),403,"ProblemDetail");
        verifyNoInteractions(f.roots,f.repo,f.files);
    }
}
