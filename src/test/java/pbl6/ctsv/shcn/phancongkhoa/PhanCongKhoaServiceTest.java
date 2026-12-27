package pbl6.ctsv.shcn.phancongkhoa;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.foundation.PhanCongKhoaFoundationPort;
import pbl6.ctsv.shcn.foundation.PhanCongKhoaFoundationPort.*;
import pbl6.ctsv.shcn.phancongkhoa.dto.PhanCongKhoaDtos.*;
import pbl6.ctsv.shcn.phancongkhoa.entity.DanhSachPhanCongKhoa;
import pbl6.ctsv.shcn.phancongkhoa.entity.PhanCongGvcnKhoa;
import pbl6.ctsv.shcn.phancongkhoa.exception.PhanCongKhoaFailure;
import pbl6.ctsv.shcn.phancongkhoa.repository.PhanCongKhoaAudit;
import pbl6.ctsv.shcn.phancongkhoa.repository.PhanCongKhoaRepository;
import pbl6.ctsv.shcn.phancongkhoa.service.PhanCongKhoaService;
import pbl6.ctsv.shcn.phancongkhoa.validation.PhanCongKhoaRequests;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.mockito.AdditionalMatchers.aryEq;

/** Approved SHCN-TK-01 rules; collaborators are mocked, not SQL integration evidence. */
class PhanCongKhoaServiceTest {
    final byte[] token = new byte[8];
    final Instant instant = Instant.parse("2026-12-02T08:00:00Z");
    final PhanCongKhoaRepository repo = mock(PhanCongKhoaRepository.class);
    final PhanCongKhoaFoundationPort ref = mock(PhanCongKhoaFoundationPort.class);
    final PhanCongKhoaAudit audit = mock(PhanCongKhoaAudit.class);
    final PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
    final DanhSachPhanCongKhoa root = mock(DanhSachPhanCongKhoa.class);
    final Khoa khoa = new Khoa(1,"A","Khoa A",true,true,true,true);
    final Actor actor = new Actor(1,"synthetic-head",true,true,true,List.of(khoa));
    final LopDTO first = new LopDTO("1","L1","Lớp 1","A",true,null);
    final LopDTO second = new LopDTO("2","L2","Lớp 2","A",true,null);
    final GiangVienDTO teacher = new GiangVienDTO("3","GV1","Giáo viên giả","A",true,null);
    PhanCongKhoaService service;

    @BeforeEach void setup() {
        when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        service = new PhanCongKhoaService(manager,mock(FoundationAccess.class),ref,repo,audit,Clock.fixed(instant,ZoneOffset.UTC));
        when(root.getId()).thenReturn(10L);
        when(root.getMaKhoa()).thenReturn("A");
        when(root.getNamHoc()).thenReturn("2026-2027");
        when(root.getPhienBan()).thenReturn(1);
        when(root.getTrangThai()).thenReturn("NHAP");
        when(root.getPhienBanGhi()).thenReturn(token);
        when(root.getNgayTao()).thenReturn(instant.atOffset(ZoneOffset.UTC));
        when(root.getNgayCapNhat()).thenReturn(instant.atOffset(ZoneOffset.UTC));
        when(root.getHieuLucTu()).thenReturn(instant.atOffset(ZoneOffset.UTC));
        when(repo.timDanhSach(10L)).thenReturn(Optional.of(root));
        when(repo.khoaDanhSach(10L)).thenReturn(Optional.of(root));
        when(repo.khoaTongHopNhap("2026-2027")).thenReturn(Optional.of(20L));
        when(repo.phienBanTiepTheo("A","2026-2027")).thenReturn(2);
        when(repo.taoDanhSach(any())).thenReturn(root);
        when(ref.namHoc()).thenReturn(List.of("2026-2027","2025-2026"));
        when(ref.maLuuDuoc("A")).thenReturn(true);
        when(ref.tatCaLopHoatDong(khoa,"2026-2027")).thenReturn(List.of(first,second));
        when(ref.lopTheoMa(eq(khoa),anyCollection())).thenReturn(Map.of("L1",first,"L2",second));
        when(ref.giangVienTheoMa(eq(khoa),anyCollection())).thenReturn(Map.of("GV1",teacher));
        when(repo.cacPhanCong(10L)).thenReturn(List.of(line("L1"),line("L2")));
    }

    PhanCongGvcnKhoa line(String code) {
        var row=new PhanCongGvcnKhoa(10L,code,"GV1",null,instant.atOffset(ZoneOffset.UTC));
        org.springframework.test.util.ReflectionTestUtils.setField(row,"id",(long)code.hashCode());
        return row;
    }

    @Test void canonicalYearRequiredBeforeDraftAllocation() {
        assertThatThrownBy(() -> service.tao(actor,new PhanCongKhoaRequests.TaoNhap("A","unknown",null,null)))
                .isInstanceOfSatisfying(PhanCongKhoaFailure.class,e -> assertThat(e.errors().getFirst().field()).isEqualTo("namHoc"));
        verify(repo,never()).phienBanTiepTheo(anyString(),anyString());
    }

    @Test void backendAllocatesVersionAndEffectiveDates() {
        service.tao(actor,new PhanCongKhoaRequests.TaoNhap("A","2026-2027",null,null));
        var capture = org.mockito.ArgumentCaptor.forClass(DanhSachPhanCongKhoa.class);
        verify(repo).taoDanhSach(capture.capture());
        assertThat(capture.getValue().getPhienBan()).isEqualTo(2);
        assertThat(capture.getValue().getHieuLucTu().toInstant()).isEqualTo(instant);
        assertThat(capture.getValue().getHieuLucDen()).isNull();
    }

    @Test void existingDraftCannotCreateAnotherVersion() {
        when(repo.phienBanTiepTheo("A","2026-2027")).thenThrow(new PhanCongKhoaRepository.XungDot("SHCN_DA_CO_BAN_NHAP"));
        assertThatThrownBy(() -> service.tao(actor,new PhanCongKhoaRequests.TaoNhap("A","2026-2027",null,null)))
                .hasMessage("SHCN_DA_CO_BAN_NHAP");
        verify(repo,never()).taoDanhSach(any());
    }

    @Test void submitLocksAggregateBeforeFacultyChainAndCommitsOneCommandWithAudit() {
        service.guiChuyenVien(actor,10L,token);
        var order = inOrder(repo,audit);
        order.verify(repo).khoaTongHopNhap("2026-2027");
        order.verify(repo).khoaChuoi("A","2026-2027");
        order.verify(repo).khoaDanhSach(10L);
        order.verify(repo).chotGui(eq(10L),aryEq(token),eq(instant.atOffset(ZoneOffset.UTC)),eq(20L));
        order.verify(audit).ghi(1L,"SHCN_KHOA_SUBMIT_SPECIALIST",10L,null);
    }

    @Test void submissionWithoutAggregateDoesNotCreateOne() {
        when(repo.khoaTongHopNhap("2026-2027")).thenReturn(Optional.empty());
        service.guiChuyenVien(actor,10L,token);
        verify(repo).chotGui(eq(10L),aryEq(token),any(),isNull());
    }

    @Test void missingClassesAreReportedAndNothingIsSubmitted() {
        when(repo.cacPhanCong(10L)).thenReturn(List.of(line("L1")));
        assertThatThrownBy(() -> service.guiChuyenVien(actor,10L,token))
                .isInstanceOfSatisfying(PhanCongKhoaFailure.class,e -> {
                    assertThat(e.code()).isEqualTo("SHCN_CHUA_DU_100_PHAN_TRAM_LOP");
                    assertThat(e.details()).containsEntry("soLopChuaPhanCong",1).containsEntry("maLopChuaPhanCong",List.of("L2"));
                });
        verify(repo,never()).chotGui(anyLong(),any(),any(),any());
        verifyNoInteractions(audit);
    }

    @Test void emptyFacultyCannotBeSubmitted() {
        when(ref.tatCaLopHoatDong(khoa,"2026-2027")).thenReturn(List.of());
        assertThatThrownBy(() -> service.guiChuyenVien(actor,10L,token)).hasMessage("SHCN_DANH_SACH_LOP_KHOA_TRONG");
    }

    @Test void staleVersionCannotReachReferenceValidationOrSubmit() {
        byte[] stale = token.clone(); stale[0] = 1;
        assertThatThrownBy(() -> service.guiChuyenVien(actor,10L,stale)).hasMessage("VERSION_CONFLICT");
        verify(ref,never()).tatCaLopHoatDong(any(),any());
        verify(repo,never()).chotGui(anyLong(),any(),any(),any());
    }

    @Test void closedVersionCannotBeSubmittedAgain() {
        when(root.getTrangThai()).thenReturn("DA_GUI_CHUYEN_VIEN");
        assertThatThrownBy(() -> service.guiChuyenVien(actor,10L,token)).hasMessage("SHCN_KHONG_CON_LA_NHAP");
    }

    @Test void movedTeacherOrInactiveClassBlocksSubmission() {
        when(ref.giangVienTheoMa(eq(khoa),anyCollection())).thenReturn(Map.of());
        assertThatThrownBy(() -> service.guiChuyenVien(actor,10L,token)).hasMessage("SHCN_THAM_CHIEU_KHONG_CON_HOP_LE");
        verify(repo,never()).chotGui(anyLong(),any(),any(),any());
    }

    @Test void extraInactiveAssignmentCannotPassACompleteClassCount() {
        when(repo.cacPhanCong(10L)).thenReturn(List.of(line("L1"),line("L2"),line("OLD")));
        assertThatThrownBy(() -> service.guiChuyenVien(actor,10L,token)).hasMessage("SHCN_THAM_CHIEU_KHONG_CON_HOP_LE");
    }

    @Test void otherFacultyRemainsNotFoundBeforeLocks() {
        when(root.getMaKhoa()).thenReturn("B");
        assertThatThrownBy(() -> service.guiChuyenVien(actor,10L,token)).hasMessage("NOT_FOUND");
        verify(repo,never()).khoaTongHopNhap(anyString());
    }

    @Test void preparePermissionDoesNotGrantSubmit() {
        var prepareOnly = new Actor(1,"synthetic",true,true,false,List.of(new Khoa(1,"A","A",true,true,false,true)));
        when(ref.quyen(any())).thenReturn(prepareOnly);
        assertThatThrownBy(() -> service.thucHienGui(null,a -> null)).hasMessage("FORBIDDEN");
    }

    @Test void submitPermissionDoesNotRequirePrepare() {
        var scope = new Khoa(1,"A","A",true,false,true,true);
        var submitOnly = new Actor(1,"synthetic",true,false,true,List.of(scope));
        when(ref.quyen(any())).thenReturn(submitOnly);
        String account = service.thucHienGui(null,a -> a.accountId());
        assertThat(account).isEqualTo("synthetic");
    }

    @Test void draftCannotBeAnInheritanceSource() {
        when(repo.nguonKeThua(10L)).thenReturn(Optional.of(root));
        assertThatThrownBy(() -> service.tao(actor,new PhanCongKhoaRequests.TaoNhap("A","2026-2027",10L,null)))
                .hasMessage("SHCN_NGUON_KE_THUA_KHONG_HOP_LE");
    }

    @Test void submittedSourceFromPreviousYearCanBeInheritedWithoutMutation() {
        var previous=mock(DanhSachPhanCongKhoa.class);
        when(previous.getId()).thenReturn(5L);when(previous.getMaKhoa()).thenReturn("A");
        when(previous.getNamHoc()).thenReturn("2025-2026");when(previous.getTrangThai()).thenReturn("DA_GUI_CHUYEN_VIEN");
        when(repo.nguonKeThua(5L)).thenReturn(Optional.of(previous));
        var inherited=List.of(line("OLD"),line("L1"));when(repo.cacPhanCong(5L)).thenReturn(inherited);
        service.tao(actor,new PhanCongKhoaRequests.TaoNhap("A","2026-2027",5L,null));
        var capture=org.mockito.ArgumentCaptor.forClass(DanhSachPhanCongKhoa.class);verify(repo).taoDanhSach(capture.capture());
        assertThat(capture.getValue().getMaDanhSachTruoc()).isEqualTo(5L);
        assertThat(capture.getValue().getNamHoc()).isEqualTo("2026-2027");
        verify(repo).saoChepCacDong(10L,List.of(inherited.getLast()),instant.atOffset(ZoneOffset.UTC));
        verify(repo,never()).luuNhap(eq(5L),any(),any(),anyList());
    }

    @Test void historyMaySpanYearsAndDraftFlagIsIndependentOfPage() {
        when(repo.trangDanhSach("A",null,null,25,25)).thenReturn(new PhanCongKhoaRepository.TrangDanhSach(List.of(),30));
        when(repo.coBanNhap("A",null)).thenReturn(true);
        var result=service.danhSach(actor,"A",null,null,new PhanCongKhoaRequests.PageQuery(1,25,25,""));
        assertThat(result.coBanNhap()).isTrue();assertThat(result.items()).isEmpty();assertThat(result.totalElements()).isEqualTo(30);
    }

    @Test void publicSubmissionDateUsesPersistedValueRatherThanEffectiveStart() {
        var sent=instant.minusSeconds(3600).atOffset(ZoneOffset.UTC);
        when(root.getNgayGuiChuyenVien()).thenReturn(sent);
        assertThat(service.chiTiet(actor,10L).ngayGuiChuyenVien()).isEqualTo(sent.toInstant().toString());
        when(repo.trangDanhSach("A","2026-2027",null,0,25)).thenReturn(new PhanCongKhoaRepository.TrangDanhSach(List.of(root),1));
        var list=service.danhSach(actor,"A","2026-2027",null,new PhanCongKhoaRequests.PageQuery(0,25,0,""));
        assertThat(list.soLopHoatDong()).isEqualTo(2);
        assertThat(list.items().getFirst().ngayGuiChuyenVien()).isEqualTo(sent.toInstant().toString());
    }
}
