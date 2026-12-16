package pbl6.ctsv.shcn.baocaokhoa;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shcn.baocaokhoa.controller.*;
import pbl6.ctsv.shcn.baocaokhoa.validation.*;
import pbl6.ctsv.shcn.dotsinhhoat.validation.DotRequests;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** BCK02-MVC: actual controller/parser/service; simulated servlet and mocked auth/persistence/storage. */
class BaoCaoKhoaSigningControllerTest {
    final BaoCaoKhoaSigningServiceTest f=new BaoCaoKhoaSigningServiceTest();final AuthAccess auth=mock(AuthAccess.class);
    MockMvc mvc;static final String BASE="/api/shcn/bao-cao-khoa/90";
    @BeforeAll static void pdfs()throws Exception{BaoCaoKhoaSigningServiceTest.pdfs();}
    @BeforeEach void setup(){f.setup();var parser=new DotRequests(f.f.json);var requests=new BaoCaoKhoaSigningRequests(parser);var ids=new BaoCaoKhoaRequests(parser);when(auth.verifyAccessToken("synthetic")).thenReturn(f.f.principal);mvc=MockMvcBuilders.standaloneSetup(new BaoCaoKhoaSigningController(auth,f.service,requests,ids)).setControllerAdvice(new BaoCaoKhoaErrors()).build();}
    MockHttpServletRequestBuilder command(String suffix,String body){return post(BASE+suffix).header("Authorization","Bearer synthetic").header("X-CSRF-Protection","1").contentType(MediaType.APPLICATION_JSON).content(body);}
    String version(){return "{\"version\":\""+java.util.Base64.getEncoder().encodeToString(f.root.getPhienBanGhi())+"\"}";}
    String sign(){return version().replace("}",",\"soTrang\":1,\"x\":60,\"y\":60,\"width\":180,\"height\":70}");}
    @Test void unauthenticatedCannotReadOrWrite()throws Exception{mvc.perform(get(BASE+"/ho-so-ky")).andExpect(status().isUnauthorized());mvc.perform(post(BASE+"/thu-ky-ky")).andExpect(status().isUnauthorized());verifyNoInteractions(f.repo);}
    @Test void previewThenSignReturns202WithoutPerformingCaInsideRequest()throws Exception{mvc.perform(command("/xem-truoc-pdf",version())).andExpect(status().isOk()).andExpect(jsonPath("tepGoc.id").value("80"));mvc.perform(command("/thu-ky-ky",sign())).andExpect(status().isAccepted()).andExpect(jsonPath("trangThai").value("CHO_THU_KY_KHOA_KY")).andExpect(header().string("Cache-Control","private, no-store"));}
    @Test void getIsReadOnlyAndRejectsQueryAndBody()throws Exception{mvc.perform(get(BASE+"/ho-so-ky").header("Authorization","Bearer synthetic")).andExpect(status().isOk());mvc.perform(get(BASE+"/ho-so-ky").header("Authorization","Bearer synthetic").param("unknown","1")).andExpect(status().isBadRequest());mvc.perform(get(BASE+"/ho-so-ky").header("Authorization","Bearer synthetic").content("{}")).andExpect(status().isBadRequest());}
    @Test void csrfRequired()throws Exception{mvc.perform(post(BASE+"/xem-truoc-pdf").header("Authorization","Bearer synthetic").contentType(MediaType.APPLICATION_JSON).content(version())).andExpect(status().isForbidden()).andExpect(jsonPath("code").value("CSRF_REJECTED"));}
    @ParameterizedTest @ValueSource(strings={"{}","[]","{\"version\":null}","{\"version\":\"bad\"}","{\"version\":\"AAAAAAAAAAA=\",\"version\":\"AAAAAAAAAAA=\"}","{\"version\":\"AAAAAAAAAAA=\",\"trangThai\":\"HOAN_TAT\"}","{} {}"})
    void strictJsonAndVersion(String text)throws Exception{mvc.perform(command("/xem-truoc-pdf",text)).andExpect(status().isBadRequest()).andExpect(jsonPath("code").value("VALIDATION_ERROR"));}
    @Test void unsupportedMediaAndOversizeRejected()throws Exception{mvc.perform(command("/xem-truoc-pdf",version()).contentType(MediaType.TEXT_PLAIN)).andExpect(status().isUnsupportedMediaType());mvc.perform(command("/xem-truoc-pdf","x".repeat(1048577))).andExpect(status().isPayloadTooLarge());}
    @ParameterizedTest @ValueSource(strings={"\"NaN\"","-1","1e309","null","true"}) void invalidCoordinates(String x)throws Exception{mvc.perform(command("/thu-ky-ky",sign().replace("\"x\":60","\"x\":"+x))).andExpect(status().isBadRequest());}
    @Test void BCK4_secretaryCannotSignSecondAndHeadCannotProbeAnUnpresentedDraft()throws Exception{f.preview();mvc.perform(command("/truong-khoa-ky",sign())).andExpect(status().isForbidden());f.head("CNTT");mvc.perform(command("/truong-khoa-ky",sign())).andExpect(status().isNotFound()).andExpect(jsonPath("code").value("NOT_FOUND"));}
    @Test void handoverTeacherCannotSignAndNoReturnRouteExists()throws Exception{f.waiting();f.head("OTHER");mvc.perform(command("/truong-khoa-ky",sign())).andExpect(status().isNotFound());mvc.perform(command("/tra-lai",version())).andExpect(status().isNotFound());}
    @Test void staleVersionAndOutOfBoundsGeometry()throws Exception{mvc.perform(command("/xem-truoc-pdf",version().replace("AAAAAAAAAAA=","AQAAAAAAAAA="))).andExpect(status().isConflict());f.preview();mvc.perform(command("/thu-ky-ky",sign().replace("\"x\":60","\"x\":600"))).andExpect(status().isBadRequest()).andExpect(jsonPath("code").value("CA_GEOMETRY_INVALID"));}
}
