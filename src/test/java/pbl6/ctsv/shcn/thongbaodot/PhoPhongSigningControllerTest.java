package pbl6.ctsv.shcn.thongbaodot;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shcn.dotsinhhoat.validation.DotRequests;
import pbl6.ctsv.shcn.thongbaodot.controller.*;
import pbl6.ctsv.shcn.thongbaodot.service.ThongBaoDotService;
import pbl6.ctsv.shcn.thongbaodot.reference.ThongBaoDotReferencePort.Actor;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.assertj.core.api.Assertions.*;

/** PP03-API: MockMvc, real service/validator; IAM/SQL mocked. */
class PhoPhongSigningControllerTest {
 final PhoPhongSigningServiceTest f=new PhoPhongSigningServiceTest();final AuthAccess auth=mock(AuthAccess.class);MockMvc mvc;final String path="/api/shcn/dot-sinh-hoat/1/thong-bao/9";
 @BeforeEach void setup()throws Exception{f.setup();when(auth.verifyAccessToken("synthetic")).thenReturn(f.principal);mvc=MockMvcBuilders.standaloneSetup(new ThongBaoDotController(auth,mock(ThongBaoDotService.class),new DotRequests(new ObjectMapper()),f.service)).setControllerAdvice(new ThongBaoDotErrors()).build();}
 @Test void PP03_API_01_missingTokenIs401()throws Exception{mvc.perform(get(path+"/ho-so-ky")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));}
 @Test void PP03_API_02_dossierMatchesSchema()throws Exception{
  var result=mvc.perform(get(path+"/ho-so-ky").header("Authorization","Bearer synthetic")).andExpect(status().isOk()).andExpect(header().string("Cache-Control","private, no-store")).andExpect(jsonPath("$.choPhepKy").value(true)).andExpect(jsonPath("$.soTrangThongBao").value(1)).andReturn();
  var json=new ObjectMapper();var contract=json.readTree(getClass().getResourceAsStream("/shcn/pho-phong-signing.openapi.json"));assertThat(contract.path("x-api-catalog")).hasSize(4);for(var row:contract.path("x-api-catalog"))assertThat(row.size()).isEqualTo(11);
  var schema=json.createObjectNode().put("$ref","#/$defs/HoSoKy");schema.set("$defs",json.readTree(contract.path("components").path("schemas").toString().replace("#/components/schemas/","#/$defs/")));
  var validator=com.networknt.schema.JsonSchemaFactory.getInstance(com.networknt.schema.SpecVersion.VersionFlag.V202012).getSchema(schema);assertThat(validator.validate(json.readTree(result.getResponse().getContentAsByteArray()))).isEmpty();
 }
 @Test void PP03_API_03_validSignReturns202AndQueue()throws Exception{mvc.perform(post(path+"/duyet-ky").header("Authorization","Bearer synthetic").contentType("application/json").content("{\"version\":\"AAAAAAAAAAA=\",\"x\":20,\"y\":30,\"width\":200,\"height\":60}")).andExpect(status().isAccepted()).andExpect(jsonPath("$.yeuCauKy.status").value("queued"));assertThat(f.triggered).containsExactly(30L);}
 @Test void PP03_API_04_appendixAndBlankReason400()throws Exception{
  mvc.perform(post(path+"/duyet-ky").header("Authorization","Bearer synthetic").contentType("application/json").content("{\"version\":\"AAAAAAAAAAA=\",\"soTrang\":2,\"x\":20,\"y\":30,\"width\":200,\"height\":60}")).andExpect(status().isBadRequest());
  mvc.perform(post(path+"/tra-lai").header("Authorization","Bearer synthetic").contentType("application/json").content("{\"version\":\"AAAAAAAAAAA=\",\"lyDo\":\"   \"}")).andExpect(status().isBadRequest());
 }
 @Test void PP03_API_05_deniedWriterCannotProbeMalformedPathOrBody()throws Exception{when(f.ref.permissions(any())).thenReturn(new Actor(7,"cv",true,true,true,true,false));for(String action:new String[]{"tra-lai","duyet-ky","doi-soat-ky"})mvc.perform(post("/api/shcn/dot-sinh-hoat/bad/thong-bao/bad/"+action).header("Authorization","Bearer synthetic").contentType("application/json").content("bad")).andExpect(status().isForbidden());verifyNoInteractions(f.roots,f.repo);}
 @Test void PP03_API_06_getQueryAndBodyAreRejected()throws Exception{mvc.perform(get(path+"/ho-so-ky?extra=1").header("Authorization","Bearer synthetic")).andExpect(status().isBadRequest());mvc.perform(get(path+"/ho-so-ky").header("Authorization","Bearer synthetic").content("{}")).andExpect(status().isBadRequest());}
 @Test void PP03_API_07_unknownFieldsAndDuplicateJsonRejected()throws Exception{for(String body:new String[]{"{\"version\":\"AAAAAAAAAAA=\",\"lyDo\":\"ok\",\"extra\":1}","{\"version\":\"AAAAAAAAAAA=\",\"lyDo\":\"ok\",\"lyDo\":\"again\"}"})mvc.perform(post(path+"/tra-lai").header("Authorization","Bearer synthetic").contentType("application/json").content(body)).andExpect(status().isBadRequest());}
}
