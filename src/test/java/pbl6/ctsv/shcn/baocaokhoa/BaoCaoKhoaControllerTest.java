package pbl6.ctsv.shcn.baocaokhoa;

import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shcn.baocaokhoa.controller.*;
import pbl6.ctsv.shcn.baocaokhoa.dto.BaoCaoKhoaDtos.*;
import pbl6.ctsv.shcn.baocaokhoa.validation.BaoCaoKhoaRequests;
import pbl6.ctsv.shcn.dotsinhhoat.validation.DotRequests;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** MVC_SIMULATED: controller, service, strict parser and error mapper real; ports/DB/Auth mocked. */
class BaoCaoKhoaControllerTest {
    static final String ROUND="/api/shcn/dot-sinh-hoat/7/bao-cao-khoa",REPORT="/api/shcn/bao-cao-khoa/90";
    BaoCaoKhoaServiceTest f;AuthAccess auth;MockMvc mvc;
    @BeforeEach void setup() {
        f=new BaoCaoKhoaServiceTest();f.setup();auth=mock(AuthAccess.class);when(auth.verifyAccessToken("synthetic")).thenReturn(f.principal);
        mvc=MockMvcBuilders.standaloneSetup(new BaoCaoKhoaController(auth,f.service,new BaoCaoKhoaRequests(new DotRequests(f.json))))
            .setControllerAdvice(new BaoCaoKhoaErrors()).build();
    }
    MockHttpServletRequestBuilder authorized(MockHttpServletRequestBuilder r) { return r.header("Authorization","Bearer synthetic"); }
    MockHttpServletRequestBuilder write(MockHttpServletRequestBuilder r,String body) {
        return authorized(r).header("X-CSRF-Protection","1").contentType(MediaType.APPLICATION_JSON).content(body);
    }
    String update() throws Exception { return f.json.writeValueAsString(Map.of("version","AAAAAAAAAAA=","mucIiNoiDung",MucIi.empty())); }
    String selection() { return "{\"version\":\"AAAAAAAAAAA=\",\"items\":[{\"kienNghiId\":\"501\",\"duocChonGuiCtsv\":true}]}"; }
    @Test void BCK4_contextsAreStrictAuthenticatedReadOnlyReportLookups() throws Exception {
        when(f.repo.contexts(5,Set.of("CNTT"),false)).thenReturn(List.of(new ReportContext("7","Đợt 1","CNTT","Công nghệ thông tin")));
        String path="/api/shcn/bao-cao-khoa/ngu-canh";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(authorized(get(path))).andExpect(status().isOk()).andExpect(jsonPath("items[0].dotId").value("7"))
            .andExpect(jsonPath("items[0].maKhoa").value("CNTT")).andExpect(header().string("Cache-Control","private, no-store"));
        mvc.perform(authorized(get(path).param("unknown","1"))).andExpect(status().isBadRequest());
        verify(f.repo,never()).sources(anyLong(),anyLong(),anyString(),anyBoolean());
    }
    @Test void BCK01_MVC_01_allSixRoutesRequireBearer() throws Exception {
        for(var request:List.of(get(ROUND+"/tien-do"),get(ROUND),post(ROUND),put(REPORT),get(REPORT+"/kien-nghi"),patch(REPORT+"/kien-nghi")))
            mvc.perform(request).andExpect(status().isUnauthorized()).andExpect(jsonPath("code").value("UNAUTHENTICATED"));
        verifyNoInteractions(f.repo);
    }
    @Test void BCK01_MVC_02_progressAndGetReadWithoutWrites() throws Exception {
        mvc.perform(authorized(get(ROUND+"/tien-do").param("maKhoa","CNTT"))).andExpect(status().isOk())
            .andExpect(jsonPath("tongSoLop").value(2)).andExpect(jsonPath("nhanTienDo").value("2/2 lớp đã có biên bản"));
        mvc.perform(authorized(get(ROUND).param("maKhoa","CNTT"))).andExpect(status().isOk()).andExpect(jsonPath("id").value("90"))
            .andExpect(jsonPath("duocSua").value(true)).andExpect(header().string("Cache-Control","private, no-store"));
        verify(f.repo,never()).create(any(),anyString(),any(),any());verify(f.repo,never()).audit(anyLong(),anyLong(),anyString());
    }
    @Test void BCK01_MVC_03_createReturns201AndReadableLocation() throws Exception {
        mvc.perform(write(post(ROUND),"{\"maKhoa\":\"CNTT\"}")).andExpect(status().isCreated())
            .andExpect(header().string("Location",ROUND+"?maKhoa=CNTT")).andExpect(jsonPath("maThuKyKhoa").value("CB31"));
    }
    @Test void BCK01_MVC_04_putAllowsDraftEmptySections() throws Exception {
        mvc.perform(write(put(REPORT),update())).andExpect(status().isOk()).andExpect(jsonPath("version").value("AAAAAAAAAAA="));
        verify(f.repo).update(eq(90L),any(),eq(MucIi.empty()),eq(f.now));
    }
    @Test void BCK01_MVC_05_originalsAndPatchReturnVersionAndUnchangedText() throws Exception {
        mvc.perform(authorized(get(REPORT+"/kien-nghi"))).andExpect(status().isOk()).andExpect(jsonPath("items[0].noiDung").value("Nội dung gốc"));
        mvc.perform(write(patch(REPORT+"/kien-nghi"),selection())).andExpect(status().isOk())
            .andExpect(jsonPath("version").value("AAAAAAAAAAA=")).andExpect(jsonPath("items[0].kienNghiId").value("501"));
        verify(f.repo).select(7,"CNTT",new Selection(501,true),31,f.now);
    }
    @Test void BCK_UPDATE_originalsReadAliasPreservesAuthorizationAndPayload() throws Exception {
        mvc.perform(authorized(get(REPORT+"/kien-nghi-goc"))).andExpect(status().isOk())
            .andExpect(jsonPath("baoCaoKhoaId").value("90")).andExpect(jsonPath("items[0].noiDung").value("Nội dung gốc"));
        mvc.perform(get(REPORT+"/kien-nghi-goc")).andExpect(status().isUnauthorized());
        when(f.roles.resolveFacultyRoleScopes(31,"shcn.baoCaoKhoa.read")).thenReturn(Set.of("OTHER"));
        mvc.perform(authorized(get(REPORT+"/kien-nghi-goc"))).andExpect(status().isNotFound());
        verify(f.repo,never()).forwardAllOriginals(anyLong(),anyString(),anyLong(),any());
    }
    @Test void BCK01_MVC_06_capabilityAndScopeCheckedBeforePayload() throws Exception {
        f.reader(false);mvc.perform(write(put(REPORT),"not JSON")).andExpect(status().isForbidden());
        when(f.repo.permissions(f.who)).thenReturn(new Permissions(true,true,false));
        when(f.roles.resolveFacultyRoleScopes(31,"shcn.baoCaoKhoa.prepare")).thenReturn(Set.of("OTHER"));
        mvc.perform(write(patch(REPORT+"/kien-nghi"),"not JSON")).andExpect(status().isNotFound());
    }
    @Test void BCK01_MVC_07_missingDuplicateUnknownQueryAndGetBodyRejected() throws Exception {
        for(var request:List.of(get(ROUND),get(ROUND).param("maKhoa","CNTT","OTHER"),get(ROUND).param("maKhoa","CNTT").param("unknown","1"),
            get(ROUND).param("maKhoa","CNTT").content("{}"),get(REPORT+"/kien-nghi").param("maKhoa","CNTT")))
            mvc.perform(authorized(request)).andExpect(status().isBadRequest()).andExpect(jsonPath("code").value("VALIDATION_ERROR"));
    }
    @ParameterizedTest @ValueSource(strings={"0","01","-1","9223372036854775808","x"})
    void BCK01_MVC_08_invalidIds(String id) throws Exception {
        mvc.perform(authorized(get("/api/shcn/bao-cao-khoa/"+id+"/kien-nghi"))).andExpect(status().isBadRequest());
    }
    @Test void BCK01_MVC_09_strictJsonSectionsVersionAndTypes() throws Exception {
        for(String body:List.of("{} {}","{\"version\":\"AAAAAAAAAAA=\",\"version\":\"AAAAAAAAAAA=\"}","[]",update().replace("\"ketLuanChung\":null","\"extra\":null"),
            update().replace("\"ketLuanChung\":null","\"ketLuanChung\":4"),update().replace("AAAAAAAAAAA=","AAAAAAAAAAA"),update().replace("\"mucIiNoiDung\":","\"noiDungGoc\":\"forbidden\",\"mucIiNoiDung\":")))
            mvc.perform(write(put(REPORT),body)).andExpect(status().isBadRequest()).andExpect(jsonPath("errors").isArray());
    }
    @Test void BCK01_MVC_10_duplicateForeignAndNonBooleanSelectionRejectBeforeWrite() throws Exception {
        mvc.perform(write(patch(REPORT+"/kien-nghi"),selection().replace("true","1"))).andExpect(status().isBadRequest());
        mvc.perform(write(patch(REPORT+"/kien-nghi"),selection().replace("\"501\"","\"999\""))).andExpect(status().isNotFound());
        mvc.perform(write(patch(REPORT+"/kien-nghi"),selection().replace("}]","},{\"kienNghiId\":\"501\",\"duocChonGuiCtsv\":false}]"))).andExpect(status().isBadRequest());
        verify(f.repo,never()).touch(anyLong(),any(),any());
    }
    @Test void BCK01_MVC_11_csrfMediaAndPayloadLimit() throws Exception {
        mvc.perform(authorized(put(REPORT)).contentType(MediaType.APPLICATION_JSON).content(update())).andExpect(status().isForbidden()).andExpect(jsonPath("code").value("CSRF_REJECTED"));
        mvc.perform(write(put(REPORT),update()).contentType(MediaType.TEXT_PLAIN)).andExpect(status().isUnsupportedMediaType());
        mvc.perform(write(put(REPORT),"x".repeat(1048577))).andExpect(status().isPayloadTooLarge());
    }
    @Test void BCK01_MVC_12_staleLockedAndMissingClassesConflict() throws Exception {
        mvc.perform(write(put(REPORT),update().replace("AAAAAAAAAAA=","AQAAAAAAAAA="))).andExpect(status().isConflict()).andExpect(jsonPath("code").value("VERSION_CONFLICT"));
        f.root=f.root("CHO_TRUONG_KHOA_KY");mvc.perform(write(patch(REPORT+"/kien-nghi"),selection())).andExpect(status().isConflict()).andExpect(jsonPath("code").value("SHCN_BAO_CAO_KHOA_DA_KHOA"));
        when(f.repo.sources(5,7,"CNTT",true)).thenReturn(List.of(f.source(1,"HOAN_TAT"),f.source(2,"CHUA_LAP")));
        mvc.perform(write(post(ROUND),"{\"maKhoa\":\"CNTT\"}")).andExpect(status().isConflict())
            .andExpect(jsonPath("code").value("SHCN_CHUA_DU_100_PHAN_TRAM_BIEN_BAN")).andExpect(jsonPath("lopChuaHoanTat[0].maLop").value("L2"));
    }
    @Test void BCK01_MVC_13_specialistCannotReadDraft() throws Exception {
        f.reader(true);mvc.perform(authorized(get(ROUND).param("maKhoa","CNTT"))).andExpect(status().isNotFound());
        mvc.perform(authorized(get(REPORT+"/kien-nghi"))).andExpect(status().isNotFound());
    }
    @Test void BCK01_MVC_14_sanitizesSqlExceptionsAndDuplicateBearer() throws Exception {
        when(f.repo.context(5,7,"CNTT")).thenThrow(new IllegalStateException("secret database details"));
        mvc.perform(authorized(get(ROUND).param("maKhoa","CNTT"))).andExpect(status().isInternalServerError()).andExpect(jsonPath("traceId").isString())
            .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("secret"))));
        mvc.perform(get(ROUND).header("Authorization","Bearer synthetic","Bearer synthetic")).andExpect(status().isUnauthorized());
    }
    @ParameterizedTest @ValueSource(ints={1048575,1048576,1048577})
    void BCK01_MVC_15_jsonLimitUsesActualUtf8Bytes(int bytes) throws Exception {
        String envelope=update().replace("\"tinhHinhThucHien\":null","\"tinhHinhThucHien\":\"\"");
        int overhead=envelope.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        String body=envelope.replace("\"tinhHinhThucHien\":\"\"","\"tinhHinhThucHien\":\""+"a".repeat(bytes-overhead)+"\"");
        org.assertj.core.api.Assertions.assertThat(body.getBytes(java.nio.charset.StandardCharsets.UTF_8)).hasSize(bytes);
        mvc.perform(write(put(REPORT),body)).andExpect(bytes>1048576?status().isPayloadTooLarge():status().isOk());
    }
}
