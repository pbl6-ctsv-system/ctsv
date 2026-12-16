package pbl6.ctsv.shcn.bienbanlop;

import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pbl6.ctsv.auth.*;
import pbl6.ctsv.shcn.bienbanlop.controller.*;
import pbl6.ctsv.shcn.bienbanlop.validation.*;
import pbl6.ctsv.shcn.dotsinhhoat.validation.DotRequests;
import pbl6.ctsv.shcn.xemlich.dto.XemLichDtos.Grants;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** MVC simulation: real controller/service/validators; Auth, Foundation and persistence mocked. */
class BienBanLopControllerTest {
    static final String PATH="/api/shcn/bien-ban-lop",DETAIL=PATH+"/theo-lich/1";
    BienBanLopServiceTest f;AuthAccess auth;MockMvc mvc;
    @BeforeEach void setup() {
        f=new BienBanLopServiceTest();f.setup();auth=mock(AuthAccess.class);when(auth.verifyAccessToken("synthetic")).thenReturn(f.principal);
        mvc=MockMvcBuilders.standaloneSetup(new BienBanLopController(auth,f.service,new BienBanLopRequests(new DotRequests(f.json),new BienBanLopValidator()))).setControllerAdvice(new BienBanLopErrors()).build();
    }
    String body() throws Exception { return f.json.writeValueAsString(Map.of("version","AAAAAAAAAAA=","tongSoSv",40,"soSvCoMat",38,"soSvVangMat",2,"noiDung",Map.of("TRIEN_KHAI",Map.of("NOI_DUNG","Nội dung")),"kienNghiSinhVien",List.of(),"kienNghiGvcn",List.of())); }
    org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder save(String text) { return put(DETAIL).header("Authorization","Bearer synthetic").header("X-CSRF-Protection","1").contentType(MediaType.APPLICATION_JSON).content(text); }
    @Test void BB01_MVC_01_allRoutesRequireBearer() throws Exception { mvc.perform(get(PATH)).andExpect(status().isUnauthorized());mvc.perform(get(DETAIL)).andExpect(status().isUnauthorized());mvc.perform(put(DETAIL)).andExpect(status().isUnauthorized()).andExpect(jsonPath("code").value("UNAUTHENTICATED"));verifyNoInteractions(f.repo); }
    @Test void BB01_MVC_02_getMissingDraftAndListAreReadOnly() throws Exception { mvc.perform(get(DETAIL).header("Authorization","Bearer synthetic")).andExpect(status().isOk()).andExpect(jsonPath("trangThai").value("CHUA_LAP")).andExpect(jsonPath("id").isEmpty()).andExpect(jsonPath("duocSua").value(true)).andExpect(jsonPath("thongTinChot.maPhong").isEmpty()).andExpect(header().string("Cache-Control","private, no-store"));mvc.perform(get(PATH).header("Authorization","Bearer synthetic")).andExpect(status().isOk()).andExpect(jsonPath("items[0].lichHopId").value("1")).andExpect(jsonPath("items[0].ngayHop").value("2026-12-14"));verify(f.repo,never()).audit(anyLong(),anyLong()); }
    @Test void BB01_MVC_03_putUpdatesDraft() throws Exception { when(f.repo.find(eq(1L),anyBoolean())).thenReturn(f.root("DANG_SOAN"));mvc.perform(save(body())).andExpect(status().isOk()).andExpect(jsonPath("id").value("90")).andExpect(jsonPath("version").value("AAAAAAAAAAA=")).andExpect(jsonPath("trangThai").value("DANG_SOAN"));verify(f.repo).audit(31,90); }
    @Test void BB01_MVC_04_capabilityPrecedesInvalidInput() throws Exception { when(f.participants.permissions(f.student)).thenReturn(new Grants(Set.of(),Set.of(),false,false));mvc.perform(save("garbage")).andExpect(status().isForbidden()).andExpect(jsonPath("code").value("FORBIDDEN"));mvc.perform(get(PATH).header("Authorization","Bearer synthetic").param("page","bad")).andExpect(status().isForbidden()); }
    @Test void BB01_MVC_05_crossClassIs404() throws Exception { f.c=f.context("DA_PHAT_HANH","OTHER","CNTT","A");mvc.perform(get(DETAIL).header("Authorization","Bearer synthetic")).andExpect(status().isNotFound());mvc.perform(save(body())).andExpect(status().isNotFound()); }
    @Test void BB01_MVC_06_teacherCannotPutButCanReadHandover() throws Exception { f.teacher("B",Set.of("L1"));mvc.perform(get(DETAIL).header("Authorization","Bearer synthetic")).andExpect(status().isOk()).andExpect(jsonPath("loaiHienThiGvcn").value("HO_SO_BAN_GIAO")).andExpect(jsonPath("duocSua").value(false));mvc.perform(save(body())).andExpect(status().isForbidden()); }
    @ParameterizedTest @CsvSource({"page,-1","page,01","page,100001","size,0","size,101","dotId,0","dotId,9223372036854775808","trangThai,NHAP","cheDo,INVALID","maKhoa,a b"})
    void BB01_MVC_07_strictFilters(String field,String value) throws Exception { mvc.perform(get(PATH).header("Authorization","Bearer synthetic").param(field,value)).andExpect(status().isBadRequest()).andExpect(jsonPath("code").value("VALIDATION_ERROR")); }
    @Test void BB01_MVC_08_unknownDuplicateQueryAndGetBody() throws Exception { mvc.perform(get(PATH).header("Authorization","Bearer synthetic").param("unknown","1")).andExpect(status().isBadRequest());mvc.perform(get(PATH).header("Authorization","Bearer synthetic").param("page","0","1")).andExpect(status().isBadRequest());mvc.perform(get(DETAIL).header("Authorization","Bearer synthetic").content("{}")).andExpect(status().isBadRequest()); }
    @Test void BB01_MVC_09_strictJsonDuplicateAndTrailingTokens() throws Exception { when(f.repo.find(1,true)).thenReturn(f.root("DANG_SOAN"));for(String text:List.of("{} {}","{\"version\":null,\"version\":null}","[1]",body().replace("\"tongSoSv\":40","\"tongSoSv\":1.1"),body().replace("\"noiDung\":","\"linkMinhChung\":\"https://example.test\",\"noiDung\":"))) mvc.perform(save(text)).andExpect(status().isBadRequest()).andExpect(jsonPath("code").value("VALIDATION_ERROR")); }
    @Test void BB01_MVC_10_unsupportedMediaAndSize() throws Exception { when(f.repo.find(1,true)).thenReturn(f.root("DANG_SOAN"));mvc.perform(save(body()).contentType(MediaType.TEXT_PLAIN)).andExpect(status().isUnsupportedMediaType());mvc.perform(save("x".repeat(1048577))).andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("code").value("PAYLOAD_TOO_LARGE")); }
    @Test void BB01_MVC_11_csrfHeaderRequired() throws Exception { mvc.perform(put(DETAIL).header("Authorization","Bearer synthetic").contentType(MediaType.APPLICATION_JSON).content(body())).andExpect(status().isForbidden()).andExpect(jsonPath("code").value("CSRF_REJECTED")); }
    @Test void BB01_MVC_12_staleVersionAndLockedState409() throws Exception { when(f.repo.find(1,true)).thenReturn(f.root("DANG_SOAN"));mvc.perform(save(body().replace("AAAAAAAAAAA=","AQAAAAAAAAA="))).andExpect(status().isConflict()).andExpect(jsonPath("code").value("VERSION_CONFLICT"));when(f.repo.find(1,true)).thenReturn(f.root("CHO_GVCN_KY"));mvc.perform(save(body())).andExpect(status().isConflict()).andExpect(jsonPath("code").value("SHCN_BIEN_BAN_DA_KHOA")); }
    @Test void BB01_MVC_13_sanitizesSqlError() throws Exception { when(f.repo.context(5,1,false)).thenThrow(new IllegalStateException("secret SQL password"));mvc.perform(get(DETAIL).header("Authorization","Bearer synthetic")).andExpect(status().isInternalServerError()).andExpect(jsonPath("code").value("INTERNAL_ERROR")).andExpect(jsonPath("traceId").isString()).andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("secret")))); }
    @Test void BB01_MVC_14_badOrDuplicateBearer401() throws Exception { mvc.perform(get(PATH).header("Authorization","Bearer synthetic","Bearer synthetic")).andExpect(status().isUnauthorized());mvc.perform(get(PATH).header("Authorization","Basic synthetic")).andExpect(status().isUnauthorized()); }
}
