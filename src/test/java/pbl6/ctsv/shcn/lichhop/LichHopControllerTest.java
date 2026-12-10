package pbl6.ctsv.shcn.lichhop;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shcn.lichhop.controller.*;
import pbl6.ctsv.shcn.lichhop.dto.LichHopDtos.*;
import pbl6.ctsv.shcn.lichhop.validation.LichHopRequests;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** MVC_SIMULATED, real service/parser; Auth, persistence and scheduling ports are doubles. */
class LichHopControllerTest {
    final LichHopServiceTest f=new LichHopServiceTest();final AuthAccess auth=mock(AuthAccess.class);MockMvc mvc;
    final String base="/api/shcn/dot-sinh-hoat/7";
    @BeforeEach void setup(){f.setup();when(auth.verifyAccessToken("fixture")).thenReturn(f.principal);mvc=MockMvcBuilders.standaloneSetup(new LichHopController(auth,f.service,new LichHopRequests(new ObjectMapper()))).setControllerAdvice(new LichHopErrors()).build();}
    @Test void unauthenticatedRequestNeverAccessesFoundation()throws Exception{mvc.perform(get(base+"/lich-hop")).andExpect(status().isUnauthorized());verifyNoInteractions(f.access,f.reference,f.repo);}
    @Test void deniedCapabilityPrecedesMalformedBodyAndId()throws Exception{when(f.reference.permissions(f.identity)).thenReturn(new Permissions(false,false));mvc.perform(post("/api/shcn/dot-sinh-hoat/bad/xep-lich").header("Authorization","Bearer fixture").contentType("application/json").content("{" )).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));verifyNoInteractions(f.repo,f.dots);}
    @Test void startsWithOptionalBodyAndReturns202OnlyAfterCommit()throws Exception{mvc.perform(post(base+"/xep-lich").header("Authorization","Bearer fixture")).andExpect(status().isAccepted()).andExpect(header().string("Cache-Control","private, no-store")).andExpect(jsonPath("$.soLopDuaVaoXep").value(1)).andExpect(jsonPath("$.trangThaiXepLichTongHop").value("DANG_XEP_LICH"));org.assertj.core.api.Assertions.assertThat(f.jobs).hasSize(1);}
    @Test void readOnlyDeputyCannotStartRetryOrPut()throws Exception{when(f.reference.permissions(f.identity)).thenReturn(new Permissions(true,false));for(String suffix:new String[]{"/xep-lich","/xep-lich/chay-lai-loi"})mvc.perform(post(base+suffix).header("Authorization","Bearer fixture")).andExpect(status().isForbidden());mvc.perform(put(base+"/lich-hop/1").header("Authorization","Bearer fixture").contentType("application/json").content("{}")).andExpect(status().isForbidden());}
    @Test void invalidManualIs400AndMissingTimetableIs409()throws Exception{
        mvc.perform(put(base+"/lich-hop/1").header("Authorization","Bearer fixture").contentType("application/json").content("{}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors").isArray());
        when(f.teachers.loadBusySlots(anyString(),anySet(),any(),any())).thenThrow(new pbl6.ctsv.shcn.lichhop.port.SchedulingDataFailure("SHCN_THIEU_DU_LIEU_LOP_HOC_PHAN","secret must not leak"));
        mvc.perform(post(base+"/xep-lich").header("Authorization","Bearer fixture")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SHCN_THIEU_DU_LIEU_LOP_HOC_PHAN"));
    }
    @Test void listingHasRoundWideStatisticsAndFilteredPage()throws Exception{
        when(f.repo.page(eq(7L),eq(9L),eq(11),eq(12),any())).thenReturn(new pbl6.ctsv.shcn.lichhop.repository.LichHopRepository.Page(java.util.List.of(f.row(1,"CHUA_XEP_LICH","ONLINE")),1));
        mvc.perform(get(base+"/lich-hop?size=25&hinhThuc=ONLINE").header("Authorization","Bearer fixture")).andExpect(status().isOk()).andExpect(jsonPath("$.thongKe.tongSoLop").value(1)).andExpect(jsonPath("$.items[0].id").value("1")).andExpect(jsonPath("$.canSchedule").value(true));
    }
    @Test void internalExceptionsAreSanitized()throws Exception{when(f.repo.statistics(7,11,12)).thenThrow(new IllegalStateException("SQL-password-secret"));var result=mvc.perform(get(base+"/lich-hop").header("Authorization","Bearer fixture")).andExpect(status().isInternalServerError()).andExpect(content().contentType("application/problem+json")).andExpect(jsonPath("$.traceId").isNotEmpty()).andReturn();org.assertj.core.api.Assertions.assertThat(result.getResponse().getContentAsString()).doesNotContain("SQL-password-secret");}
    @Test void unknownAndDuplicateQueriesAreRejected()throws Exception{for(String query:new String[]{"foo=1","page=0&page=1"})mvc.perform(get(base+"/lich-hop?"+query).header("Authorization","Bearer fixture")).andExpect(status().isBadRequest());}
}
