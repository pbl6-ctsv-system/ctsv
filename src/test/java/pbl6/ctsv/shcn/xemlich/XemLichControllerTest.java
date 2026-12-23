package pbl6.ctsv.shcn.xemlich;

import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pbl6.ctsv.auth.*;
import pbl6.ctsv.shcn.xemlich.controller.*;
import pbl6.ctsv.shcn.xemlich.dto.XemLichDtos.*;
import pbl6.ctsv.shcn.xemlich.validation.XemLichRequests;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** MVC simulation: actual controller/service/parser, Auth and SQL mocked; no HTTP socket or DB. */
class XemLichControllerTest {
 XemLichServiceTest f;AuthAccess auth;MockMvc mvc;static final String PATH="/api/shcn/lich-cua-toi";
 @BeforeEach void setup(){f=new XemLichServiceTest();f.setup();auth=mock(AuthAccess.class);when(auth.verifyAccessToken("synthetic")).thenReturn(f.principal);mvc=MockMvcBuilders.standaloneSetup(new XemLichController(auth,f.service,new XemLichRequests())).setControllerAdvice(new XemLichErrors()).build();}
 @Test void LICH01_MVC_01_requiresBearerForBothEndpoints()throws Exception{for(String path:List.of(PATH,PATH+"/quyen"))mvc.perform(get(path)).andExpect(status().isUnauthorized()).andExpect(jsonPath("code").value("UNAUTHENTICATED"));verifyNoInteractions(f.access,f.repo);}
 @Test void LICH01_MVC_02_unrelatedActorCannotListButCanProbe()throws Exception{when(f.repo.permissions(f.teacher)).thenReturn(f.grants(Set.of(),Set.of(),false,false));mvc.perform(get(PATH).header("Authorization","Bearer synthetic").param("page","bad")).andExpect(status().isForbidden()).andExpect(jsonPath("code").value("FORBIDDEN"));mvc.perform(get(PATH+"/quyen").header("Authorization","Bearer synthetic")).andExpect(status().isOk()).andExpect(jsonPath("xemLich").value(false)).andExpect(jsonPath("vaiTro").isEmpty());verify(f.repo,never()).source();}
 @Test void LICH01_MVC_03_presidentProbeUsesDetailedContractNames()throws Exception{f.student(true);mvc.perform(get(PATH+"/quyen").header("Authorization","Bearer synthetic")).andExpect(status().isOk()).andExpect(header().string("Cache-Control","private, no-store")).andExpect(jsonPath("xemLich").value(true)).andExpect(jsonPath("bienBanLop").value(true)).andExpect(jsonPath("baoCaoKhoa").value(false)).andExpect(jsonPath("kienNghi").value(false)).andExpect(jsonPath("vaiTro").value("LOP_TRUONG")).andExpect(jsonPath("duocXemLich").doesNotExist());}
 @Test void LICH01_MVC_04_publishedHandoverCannotBeSignedAndKeepsTeacherName()throws Exception{f.records(f.stored(1,"L1","B","2610","DA_PHAT_HANH","CHO_GVCN_KY"));mvc.perform(get(PATH).header("Authorization","Bearer synthetic")).andExpect(status().isOk()).andExpect(header().string("Cache-Control","private, no-store")).andExpect(jsonPath("items[0].lichHopId").value("1")).andExpect(jsonPath("items[0].loaiHienThiGvcn").value("HO_SO_BAN_GIAO")).andExpect(jsonPath("items[0].tenGiaoVien").value("Thầy B")).andExpect(jsonPath("items[0].cheDoBanGiao").value(true)).andExpect(jsonPath("items[0].duocKyBienBan").value(false)).andExpect(jsonPath("items[0].phongHienThi").value("Trực tuyến / Ms Teams")).andExpect(jsonPath("items[0].ngayHop").value("2026-12-20"));}
 @Test void LICH01_MVC_05_unknownDuplicateQueryAndGetBodyRejected()throws Exception{mvc.perform(get(PATH).header("Authorization","Bearer synthetic").param("unknown","x")).andExpect(status().isBadRequest()).andExpect(jsonPath("errors[0].field").value("unknown"));mvc.perform(get(PATH).header("Authorization","Bearer synthetic").param("page","0","1")).andExpect(status().isBadRequest());mvc.perform(get(PATH).header("Authorization","Bearer synthetic").content("{}")).andExpect(status().isBadRequest());mvc.perform(get(PATH+"/quyen").header("Authorization","Bearer synthetic").param("page","0")).andExpect(status().isBadRequest());}
 @ParameterizedTest @CsvSource({"page,-1","page,1.5","page,2147483648","page,01","size,0","size,101","size,-1","dotId,0","dotId,-1","dotId,9223372036854775808","dotId,1.0","cheDo,OTHER","maHocKy,a b"})
 void LICH01_MVC_06_invalidQueryValues400(String field,String value)throws Exception{mvc.perform(get(PATH).header("Authorization","Bearer synthetic").param(field,value)).andExpect(status().isBadRequest()).andExpect(jsonPath("code").value("VALIDATION_ERROR")).andExpect(jsonPath("errors[0].field").value(field));verify(f.repo,never()).source();}
 @Test void LICH01_MVC_07_offsetOverflowRejectedBeforeRepository()throws Exception{mvc.perform(get(PATH).header("Authorization","Bearer synthetic").param("page","1001").param("size","100")).andExpect(status().isBadRequest()).andExpect(jsonPath("errors[0].field").value("page"));verify(f.repo,never()).source();}
 @Test void LICH01_MVC_08_filtersAndPagingPassedToScopedQuery()throws Exception{var q=new Query("2610",7L,Mode.LICH_SU_DA_PHU_TRACH,1,10);when(f.repo.page(eq(5L),any(),eq(q))).thenReturn(new DataPage(List.of(),1));mvc.perform(get(PATH).header("Authorization","Bearer synthetic").param("maHocKy","2610").param("dotId","7").param("cheDo","LICH_SU_DA_PHU_TRACH").param("page","1").param("size","10")).andExpect(status().isOk()).andExpect(jsonPath("items").isEmpty()).andExpect(jsonPath("totalElements").value(1)).andExpect(jsonPath("page").value(1));verify(f.repo).page(eq(5L),any(),eq(q));}
 @Test void LICH01_MVC_09_unmappedStaffIs200WithMessage()throws Exception{when(f.roles.resolveStaffIdentity(31)).thenReturn(Optional.empty());mvc.perform(get(PATH).header("Authorization","Bearer synthetic")).andExpect(status().isOk()).andExpect(jsonPath("items").isEmpty()).andExpect(jsonPath("thongBao").value("Tài khoản chưa liên kết hồ sơ cán bộ"));}
 @Test void LICH01_MVC_10_onlyReadRoutesExist()throws Exception{mvc.perform(post(PATH).header("Authorization","Bearer synthetic")).andExpect(status().isMethodNotAllowed());mvc.perform(patch(PATH).header("Authorization","Bearer synthetic")).andExpect(status().isMethodNotAllowed());}
 @Test void LICH01_MVC_11_invalidAndDuplicateAuthorization401()throws Exception{mvc.perform(get(PATH).header("Authorization","Bearer synthetic","Bearer synthetic")).andExpect(status().isUnauthorized());mvc.perform(get(PATH).header("Authorization","Basic synthetic")).andExpect(status().isUnauthorized());}
 @Test void LICH01_MVC_12_emptyAndOversizeSemester400()throws Exception{for(String value:List.of("","X".repeat(33),"\uD800"))mvc.perform(get(PATH).header("Authorization","Bearer synthetic").param("maHocKy",value)).andExpect(status().isBadRequest()).andExpect(jsonPath("errors[0].field").value("maHocKy"));}
 @Test void sourceFailureReturnsPartialMenuButCalendarStill503()throws Exception{
  when(f.repo.permissions(f.teacher)).thenThrow(new pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort.Failure());
  when(f.faculty.reportScopes(31)).thenThrow(new pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort.Failure());
  when(f.recommendations.allowed(31)).thenReturn(true);when(f.rounds.canOpen(31)).thenReturn(true);
  mvc.perform(get(PATH+"/quyen").header("Authorization","Bearer synthetic"))
   .andExpect(status().isOk()).andExpect(header().string("Cache-Control","private, no-store"))
   .andExpect(jsonPath("vaiTroDongSanSang").value(false)).andExpect(jsonPath("kienNghi").value(true)).andExpect(jsonPath("baoCaoKhoa").value(true)).andExpect(jsonPath("dotSinhHoat").value(true))
   .andExpect(jsonPath("xemLich").value(false)).andExpect(jsonPath("bienBanLop").value(false)).andExpect(jsonPath("phanCongKhoa").value(false));
  mvc.perform(get(PATH).header("Authorization","Bearer synthetic")).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("code").value("DEPENDENCY_UNAVAILABLE"));
 }

}
