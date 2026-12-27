package pbl6.ctsv.shcn.phancongkhoa;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.foundation.PhanCongKhoaFoundationPort;
import pbl6.ctsv.shcn.foundation.PhanCongKhoaFoundationPort.*;
import pbl6.ctsv.shcn.phancongkhoa.controller.*;
import pbl6.ctsv.shcn.phancongkhoa.entity.DanhSachPhanCongKhoa;
import pbl6.ctsv.shcn.phancongkhoa.repository.*;
import pbl6.ctsv.shcn.phancongkhoa.service.PhanCongKhoaService;
import pbl6.ctsv.shcn.phancongkhoa.validation.PhanCongKhoaRequests;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** MockMvc + real controller/parser/service. Identity, reference reads, repository and transaction are mocked. */
class PhanCongKhoaControllerTest {
    final PhanCongKhoaFoundationPort ref=mock(PhanCongKhoaFoundationPort.class);
    final PhanCongKhoaRepository repo=mock(PhanCongKhoaRepository.class);
    final PhanCongKhoaAudit audit=mock(PhanCongKhoaAudit.class);
    MockMvc mvc;
    @BeforeEach void setup() {
        var manager=mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        var service=new PhanCongKhoaService(manager,mock(FoundationAccess.class),ref,repo,audit,Clock.systemUTC());
        var controller=new PhanCongKhoaController(mock(AuthAccess.class),service,new PhanCongKhoaRequests(new ObjectMapper()));
        mvc=MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new PhanCongKhoaErrors()).build();
        actor(true,true);
    }
    void actor(boolean prepare,boolean submit) {
        when(ref.quyen(any())).thenReturn(new Actor(1,"synthetic",true,prepare,submit,List.of(new Khoa(1,"A","A",true,prepare,submit,true))));
    }
    @Test void standardYearsHaveTheExactPublicShape() throws Exception {
        when(ref.namHoc()).thenReturn(List.of("2026-2027","2025-2026"));
        mvc.perform(get("/api/shcn/khoa/nam-hoc").header("Authorization","Bearer synthetic"))
            .andExpect(status().isOk()).andExpect(content().json("{\"items\":[\"2026-2027\",\"2025-2026\"]}",true));
    }
    @Test void missingBearerIs401() throws Exception {
        mvc.perform(get("/api/shcn/khoa/nam-hoc")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        verifyNoInteractions(ref);
    }
    @Test void submitHasItsOwnCapabilityAndChecksBeforeParsing() throws Exception {
        actor(true,false);
        mvc.perform(post("/api/shcn/khoa/phan-cong/10/gui-chuyen-vien").header("Authorization","Bearer synthetic").contentType("application/json").content("invalid"))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verifyNoInteractions(repo,audit);
    }
    @Test void submitOnlyDoesNotGrantDraftWrites() throws Exception {
        actor(false,true);
        mvc.perform(post("/api/shcn/khoa/phan-cong").header("Authorization","Bearer synthetic").contentType("application/json").content("{}"))
            .andExpect(status().isForbidden());
        verifyNoInteractions(repo,audit);
    }
    @Test void otherFacultySubmitHasNoExistenceLeak() throws Exception {
        var root=mock(DanhSachPhanCongKhoa.class);when(root.getMaKhoa()).thenReturn("B");when(repo.timDanhSach(10)).thenReturn(Optional.of(root));
        mvc.perform(post("/api/shcn/khoa/phan-cong/10/gui-chuyen-vien").header("Authorization","Bearer synthetic").contentType("application/json").content("{\"expectedVersion\":\"AAAAAAAAAAA=\"}"))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        verify(repo,never()).khoaTongHopNhap(anyString());
    }
    @Test void oldCreateFieldsAreRejected() throws Exception {
        mvc.perform(post("/api/shcn/khoa/phan-cong").header("Authorization","Bearer synthetic").contentType("application/json")
            .content("{\"maKhoa\":\"A\",\"namHoc\":\"2026-2027\",\"maDanhSachTruoc\":null,\"lyDoDieuChinh\":null,\"hieuLucTu\":\"2026-01-01T00:00:00Z\"}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        verifyNoInteractions(repo,audit);
    }
    @Test void missingClassesProblemIncludesCountAndCodes() throws Exception {
        var root=mock(DanhSachPhanCongKhoa.class);when(root.getMaKhoa()).thenReturn("A");when(root.getNamHoc()).thenReturn("2026-2027");
        when(root.getTrangThai()).thenReturn("NHAP");when(root.getPhienBanGhi()).thenReturn(new byte[8]);
        when(repo.timDanhSach(10)).thenReturn(Optional.of(root));when(repo.khoaDanhSach(10)).thenReturn(Optional.of(root));
        when(ref.maLuuDuoc("A")).thenReturn(true);
        when(ref.tatCaLopHoatDong(any(),any())).thenReturn(List.of(
            new pbl6.ctsv.shcn.phancongkhoa.dto.PhanCongKhoaDtos.LopDTO("1","L1","L1","A",true,null),
            new pbl6.ctsv.shcn.phancongkhoa.dto.PhanCongKhoaDtos.LopDTO("2","L2","L2","A",true,null)));
        mvc.perform(post("/api/shcn/khoa/phan-cong/10/gui-chuyen-vien").header("Authorization","Bearer synthetic").contentType("application/json").content("{\"expectedVersion\":\"AAAAAAAAAAA=\"}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SHCN_CHUA_DU_100_PHAN_TRAM_LOP"))
            .andExpect(jsonPath("$.soLopChuaPhanCong").value(2)).andExpect(jsonPath("$.maLopChuaPhanCong[0]").value("L1"))
            .andExpect(jsonPath("$.maLopChuaPhanCong[1]").value("L2"));
        verify(repo,never()).chotGui(anyLong(),any(),any(),any());verifyNoInteractions(audit);
    }
    @ParameterizedTest @CsvSource({"POST,xuat-pdf","GET,ho-so-ky","PUT,noi-dung-pdf","POST,ky-so","POST,ky-so/doi-soat","POST,huy-de-sua"})
    void retiredSigningEndpointsAre404(String method,String suffix) throws Exception {
        mvc.perform(request(org.springframework.http.HttpMethod.valueOf(method),"/api/shcn/khoa/phan-cong/10/"+suffix).header("Authorization","Bearer synthetic"))
            .andExpect(status().isNotFound());
        verifyNoInteractions(ref,repo,audit);
    }
    @Test void retiredProgrammeLookupIsAbsentAndProgrammeFilterIsRejected() throws Exception {
        mvc.perform(get("/api/shcn/khoa/chuong-trinh?maKhoa=A").header("Authorization","Bearer synthetic"))
            .andExpect(status().isNotFound());
        mvc.perform(get("/api/shcn/khoa/lop?maKhoa=A&chuongTrinhId=1").header("Authorization","Bearer synthetic"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        verify(ref,never()).lop(any(),any(),any());
    }
}
