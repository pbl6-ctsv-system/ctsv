package pbl6.ctsv.shcn.phathanh;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shcn.dotsinhhoat.validation.DotRequests;
import pbl6.ctsv.shcn.phathanh.controller.*;
import pbl6.ctsv.shcn.phathanh.dto.PhatHanhDtos.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** MockMvc routing + real service authorization/parser; SQL/IAM remain mocks. */
class PhatHanhDotControllerTest {
 PhatHanhDotServiceTest f;MockMvc mvc;AuthAccess auth;
 @BeforeEach void setup(){f=new PhatHanhDotServiceTest();f.setup();auth=mock(AuthAccess.class);when(auth.verifyAccessToken("synthetic")).thenReturn(f.principal);mvc=MockMvcBuilders.standaloneSetup(new PhatHanhDotController(auth,f.service,new DotRequests(new ObjectMapper()))).setControllerAdvice(new PhatHanhErrors()).build();}
 static final String ROOT="/api/shcn/dot-sinh-hoat/7/";
 MockHttpServletRequestBuilder postBody(String body){return post(ROOT+"phat-hanh").header("Authorization","Bearer synthetic").contentType(MediaType.APPLICATION_JSON).content(body);}
 @Test void CV10_MVC_01_missingBearer401()throws Exception{mvc.perform(get(ROOT+"kiem-tra-phat-hanh")).andExpect(status().isUnauthorized()).andExpect(jsonPath("code").value("UNAUTHENTICATED"));verifyNoInteractions(f.access,f.repo);}
 @Test void CV10_MVC_02_readinessShapeAndNoStore()throws Exception{mvc.perform(get(ROOT+"kiem-tra-phat-hanh").header("Authorization","Bearer synthetic")).andExpect(status().isOk()).andExpect(header().string("Cache-Control","private, no-store")).andExpect(jsonPath("dotId").value("7")).andExpect(jsonPath("version").value("AAAAAAAAAAE=")).andExpect(jsonPath("duocPhatHanh").value(true));}
 @Test void CV10_MVC_03_missingAccounts409IncludesClassDetails()throws Exception{when(f.repo.classes(7)).thenReturn(List.of(f.row("L1",null)));mvc.perform(postBody("{\"expectedVersion\":\"AAAAAAAAAAE=\"}")).andExpect(status().isConflict()).andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)).andExpect(jsonPath("code").value("SHCN_THIEU_TAI_KHOAN_PHAT_HANH")).andExpect(jsonPath("lopLoi[0].maLop").value("L1")).andExpect(jsonPath("lopLoi[0].thieuTaiKhoanGvcn").value(true));verifyNoInteractions(f.writer);}
 @Test void CV10_MVC_04_forbiddenPrecedesBadIdAndBody()throws Exception{when(f.repo.permissions(f.who)).thenReturn(new Permissions(true,false));mvc.perform(post("/api/shcn/dot-sinh-hoat/invalid/phat-hanh").header("Authorization","Bearer synthetic").content("broken")).andExpect(status().isForbidden()).andExpect(jsonPath("code").value("FORBIDDEN"));verifyNoInteractions(f.dots,f.writer);}
 @Test void CV10_MVC_05_rejectsUnknownDuplicateNullAndNonCanonicalVersion()throws Exception{for(String body:List.of("{}","null","{\"expectedVersion\":null}","{\"expectedVersion\":\"AAAAAAAAAAE\"}","{\"expectedVersion\":\"AAAAAAAAAAE=\",\"unknown\":1}","{\"expectedVersion\":\"AAAAAAAAAAE=\",\"expectedVersion\":\"AAAAAAAAAAE=\"}")){mvc.perform(postBody(body)).andExpect(status().isBadRequest()).andExpect(jsonPath("code").value("VALIDATION_ERROR"));}verifyNoInteractions(f.writer);}
 @Test void CV10_MVC_06_wrongMediaType415AndQuery400()throws Exception{mvc.perform(post(ROOT+"phat-hanh").header("Authorization","Bearer synthetic").contentType(MediaType.TEXT_PLAIN).content("{}")).andExpect(status().isUnsupportedMediaType());mvc.perform(get(ROOT+"kiem-tra-phat-hanh").header("Authorization","Bearer synthetic").param("unknown","1")).andExpect(status().isBadRequest());mvc.perform(get(ROOT+"tien-do-thong-bao").header("Authorization","Bearer synthetic").param("maLop","L1","L2")).andExpect(status().isBadRequest());}
 @Test void CV10_MVC_07_publishResponseAndProgressFilters()throws Exception{mvc.perform(postBody("{\"expectedVersion\":\"AAAAAAAAAAE=\"}")).andExpect(status().isOk()).andExpect(jsonPath("trangThai").value("DA_PHAT_HANH")).andExpect(jsonPath("maThongBaoPhatHanh").value("80")).andExpect(jsonPath("soNguoiNhan").value(2));when(f.root.getTrangThai()).thenReturn("DA_PHAT_HANH");when(f.repo.progress(7,"CNTT","L1")).thenReturn(List.of());mvc.perform(get(ROOT+"tien-do-thong-bao").header("Authorization","Bearer synthetic").param("maKhoa","CNTT").param("maLop","L1")).andExpect(status().isOk()).andExpect(jsonPath("tong.tongSoNguoiNhan").value(0));verify(f.repo).progress(7,"CNTT","L1");}
 @Test void CV10_MVC_08_unknownClassFilterIsNotFoundInProgress()throws Exception{when(f.root.getTrangThai()).thenReturn("DA_PHAT_HANH");when(f.repo.progress(7,null,"OTHER")).thenReturn(List.of());mvc.perform(get(ROOT+"tien-do-thong-bao").header("Authorization","Bearer synthetic").param("maLop","OTHER")).andExpect(status().isOk()).andExpect(jsonPath("theoLop").isEmpty());}
 @Test void CV10_MVC_09_invalidIdAndGetBody400()throws Exception{mvc.perform(get("/api/shcn/dot-sinh-hoat/0/kiem-tra-phat-hanh").header("Authorization","Bearer synthetic")).andExpect(status().isBadRequest());mvc.perform(get(ROOT+"kiem-tra-phat-hanh").header("Authorization","Bearer synthetic").content("{}")).andExpect(status().isBadRequest());}
}
