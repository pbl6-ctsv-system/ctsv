package pbl6.ctsv.shcn.kiennghi;

import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.SHCN;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shcn.dotsinhhoat.validation.DotRequests;
import pbl6.ctsv.shcn.kiennghi.controller.*;
import pbl6.ctsv.shcn.kiennghi.dto.KienNghiDtos.*;
import pbl6.ctsv.shcn.kiennghi.validation.KienNghiRequests;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static pbl6.ctsv.shcn.shared.access.ShcnRecommendationAccess.MANAGE;

/** Real controller/service/parser; mocked Auth, Foundation and persistence, no HTTP socket/SQL. */
class KienNghiControllerTest {
    static final String ROOT="/api/shcn/dot-sinh-hoat/7",KN=ROOT+"/kien-nghi",UNITS="/api/shcn/tra-cuu/don-vi-xu-ly";
    KienNghiServiceTest f;MockMvc mvc;
    static final String ROUNDS="/api/shcn/tra-cuu/dot-da-phat-hanh";
    @Test void publishedRoundsOnlyAcceptsAnAuthenticatedUnfilteredGet() throws Exception {
        mvc.perform(get(ROUNDS)).andExpect(status().isUnauthorized());
        mvc.perform(auth(get(ROUNDS).param("trangThai","NHAP"))).andExpect(status().isBadRequest());
        mvc.perform(auth(get(ROUNDS).content("{}"))).andExpect(status().isBadRequest());
        mvc.perform(auth(get(ROUNDS))).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control","private, no-store"))
            .andExpect(content().json("{\"items\":[]}",true));
    }
    @Test void publishedRoundsExposeOnlyIdAndTitleAndUseCurrentPermission() throws Exception {
        when(f.repo.publishedRounds(5L)).thenReturn(List.of(new PublishedRound("9007199254740993","Round 1")));
        mvc.perform(auth(get(ROUNDS))).andExpect(status().isOk())
            .andExpect(content().json("{\"items\":[{\"id\":\"9007199254740993\",\"tenDot\":\"Round 1\"}]}",true));
        when(f.authz.checkManagement(31,SHCN,MANAGE)).thenReturn(FoundationAuthzPort.AuthorizationDecision.deny(
            FoundationAuthzPort.DenialReason.FEATURE_DISABLED_BY_KILLSWITCH));
        mvc.perform(auth(get(ROUNDS))).andExpect(status().isForbidden())
            .andExpect(jsonPath("code").value("FEATURE_DISABLED_BY_KILLSWITCH"))
            .andExpect(jsonPath("authzAction").value("RELOAD_CAPABILITIES"));
        verify(f.repo,times(1)).publishedRounds(5L);
    }
    @Test void directRoundIdHasTheSamePublicationBoundaryAsThePicker() throws Exception {
        when(f.repo.round(5L,7L,false)).thenReturn(false);
        when(f.repo.round(5L,7L,true)).thenReturn(false);
        mvc.perform(auth(get(KN))).andExpect(status().isNotFound());
        mvc.perform(auth(get(KN+"/xuat-excel"))).andExpect(status().isNotFound());
        verify(f.repo,never()).list(anyLong(),any(),anyBoolean());
        verify(f.repo,never()).audit(anyLong(),anyLong(),anyString());
    }
    @BeforeEach void setup(){
        f=new KienNghiServiceTest();f.setup();var auth=mock(AuthAccess.class);when(auth.verifyAccessToken("synthetic")).thenReturn(f.principal);
        mvc=MockMvcBuilders.standaloneSetup(new KienNghiController(auth,f.service,new KienNghiRequests(new DotRequests(new com.fasterxml.jackson.databind.ObjectMapper()))))
            .setControllerAdvice(new KienNghiErrors()).build();
    }
    MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder r){return r.header("Authorization","Bearer synthetic");}
    MockHttpServletRequestBuilder write(MockHttpServletRequestBuilder r,String body){return auth(r).header("X-CSRF-Protection","1").contentType(MediaType.APPLICATION_JSON).content(body);}
    List<MockHttpServletRequestBuilder> routes(){return List.of(get(ROUNDS),get(UNITS),get(ROOT+"/tiep-nhan-bao-cao-khoa"),get(KN),put(KN+"/gan-don-vi"),post(KN+"/gop"),patch(KN+"/9"),post(KN+"/9/tach-gop"),get(KN+"/xuat-excel"));}
    @Test void KN01_MVC_01_allRoutesRequireAuthentication() throws Exception {
        for(var route:routes())mvc.perform(route).andExpect(status().isUnauthorized()).andExpect(jsonPath("code").value("UNAUTHENTICATED"));verifyNoInteractions(f.repo);
    }
    @Test void KN01_MVC_02_deniedRoleAndScopeCannotParseAnyRoute() throws Exception {
        when(f.authz.checkManagement(31,SHCN,MANAGE)).thenReturn(FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_REVOKED_OR_CHANGED));
        for(var route:routes())mvc.perform(auth(route).param("unknown","1")).andExpect(status().isForbidden()).andExpect(jsonPath("code").value("PERMISSION_REVOKED_OR_CHANGED"));
        verifyNoInteractions(f.units);
    }
    @Test void KN01_MVC_03_readsProgressListUnitsAndNoStore() throws Exception {
        when(f.repo.receipts(5,7)).thenReturn(List.of(new Receipt("CNTT","CNTT","HOAN_TAT_DA_GUI_CTSV",f.now,2,"42"),new Receipt("DIEN","Điện","CHUA_GUI",null,0,null)));
        mvc.perform(auth(get(ROOT+"/tiep-nhan-bao-cao-khoa"))).andExpect(status().isOk()).andExpect(jsonPath("nhanTienDo").value("1/2 khoa đã gửi báo cáo"));
        mvc.perform(auth(get(UNITS))).andExpect(status().isOk()).andExpect(jsonPath("items[0].nhom").value("PHONG_BAN")).andExpect(header().string("Cache-Control","private, no-store"));
        when(f.repo.count(eq(7L),any())).thenReturn(1L);when(f.repo.list(eq(7L),any(),eq(true))).thenReturn(List.of(f.first));
        mvc.perform(auth(get(KN).param("maDonVi","105"))).andExpect(status().isOk()).andExpect(jsonPath("totalElements").value("1")).andExpect(jsonPath("items[0].nguon[0].noiDung").value("Nguyên văn 1"));
    }
    @Test void KN01_MVC_04_assignmentMergeEditAndSplit() throws Exception {
        mvc.perform(write(put(KN+"/gan-don-vi"),"{\"kienNghiIds\":[\"1\",\"2\"],\"dsMaDonVi\":[\"115\",\"105\"]}")).andExpect(status().isOk());
        mvc.perform(write(post(KN+"/gop"),"{\"kienNghiGocIds\":[\"1\",\"2\"],\"noiDungTongHop\":\"Tổng\"}")).andExpect(status().isCreated()).andExpect(header().string("Location",KN+"/9"));
        mvc.perform(write(patch(KN+"/9"),"{\"noiDungTongHop\":\"Sửa\"}")).andExpect(status().isOk());
        mvc.perform(write(post(KN+"/9/tach-gop"),"{}")).andExpect(status().isOk());
    }
    @ParameterizedTest @ValueSource(strings={"{\"kienNghiIds\":[1],\"dsMaDonVi\":[]}","{\"kienNghiIds\":[\"01\"],\"dsMaDonVi\":[]}","{\"kienNghiIds\":[\"1\"],\"dsMaDonVi\":[],\"extra\":1}","{\"kienNghiIds\":[\"1\"],\"dsMaDonVi\":[],\"dsMaDonVi\":[]}","{} {}","[]","null"})
    void KN01_MVC_05_rejectsMalformedOrAmbiguousJson(String body) throws Exception {
        mvc.perform(write(put(KN+"/gan-don-vi"),body)).andExpect(status().isBadRequest()).andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        verify(f.repo,never()).assign(anyLong(),anyLong(),any(),anyLong(),any());
    }
    @ParameterizedTest @ValueSource(strings={"page=-1","size=101","trangThaiPhanLoai=WRONG","loaiBanGhi=WRONG","q=","unknown=1","maDonVi="})
    void KN01_MVC_06_rejectsInvalidListQueries(String query) throws Exception {
        String[] pair=query.split("=",-1);mvc.perform(auth(get(KN).param(pair[0],pair[1]))).andExpect(status().isBadRequest());
    }
    @Test void KN01_MVC_07_getBodyDuplicateQueriesCsrfMediaAndLimit() throws Exception {
        mvc.perform(auth(get(KN).content("{}"))).andExpect(status().isBadRequest());
        mvc.perform(auth(get(KN).param("maDonVi","105","115"))).andExpect(status().isBadRequest());
        mvc.perform(auth(put(KN+"/gan-don-vi").contentType(MediaType.APPLICATION_JSON).content("{}"))).andExpect(status().isForbidden()).andExpect(jsonPath("code").value("CSRF_REJECTED"));
        mvc.perform(auth(put(KN+"/gan-don-vi")).header("X-CSRF-Protection","1").contentType(MediaType.TEXT_PLAIN).content("{}")).andExpect(status().isUnsupportedMediaType());
        mvc.perform(write(put(KN+"/gan-don-vi")," ".repeat(1048577))).andExpect(status().isPayloadTooLarge());
    }
    @Test void KN01_MVC_08_exportRequiresManagementAndReturnsXlsx() throws Exception {
        when(f.repo.list(eq(7L),any(),eq(false))).thenReturn(List.of(f.first));
        mvc.perform(auth(get(KN+"/xuat-excel").param("maDonVi","105"))).andExpect(status().isOk())
            .andExpect(content().contentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
            .andExpect(header().string("Content-Disposition",org.hamcrest.Matchers.containsString(".xlsx")));
        verify(f.authz).checkManagement(31,SHCN,MANAGE);verify(f.repo).audit(31,7,"XUAT_EXCEL_KIEN_NGHI");
    }
}
