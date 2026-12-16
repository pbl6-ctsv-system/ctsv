package pbl6.ctsv.hocbong.kkht.hocky;

import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.*;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.hocky.entity.*;
import pbl6.ctsv.hocbong.kkht.hocky.repository.HocKyRepository;
import pbl6.ctsv.hocbong.kkht.hocky.service.DoiChieuHocKyService;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class DoiChieuHocKyServiceTest {
    final HocKyRepository repo = mock(HocKyRepository.class);
    final AcademicSemesterSource source = mock(AcademicSemesterSource.class);
    final DoiChieuHocKyService service = new DoiChieuHocKyService(repo, source);
    @BeforeEach void setup() {
        var legacy = new HocKyHocBong();legacy.setAcademicYear("2026-2027");legacy.setSemesterOrder(1);
        legacy.setStartDate(LocalDate.of(2026, 9, 1));when(repo.hocKy(7)).thenReturn(legacy);
        when(source.findById(21)).thenReturn(Optional.of(new AcademicSemesterSource.Semester(21, "2610", "SYN", null,
                legacy.getStartDate(), null, null, true, new byte[8])));
    }
    AnhXaHocKyNguon alias(String id) {
        var a = new AnhXaHocKyNguon();a.setHocKyId(7L);a.setSourceSystem("CTSV");
        a.setSourceKind("ctsv_hoc_ky_id");a.setSourceSemesterCode(id);return a;
    }
    @AfterEach void neverRepairsData() { verify(repo, never()).persist(any()); }
    @Test void nullCalendarDatesDoNotInvalidateAnExactSemesterAlias() {
        when(repo.cacAnhXa(7)).thenReturn(List.of(alias("21")));
        when(source.findById(21)).thenReturn(Optional.of(new AcademicSemesterSource.Semester(
                21,"2610","SYN",null,null,null,null,true,new byte[8])));
        assertThat(service.doiChieu(7).trangThai()).isEqualTo(DoiChieuHocKyService.TrangThai.KHOP);
    }
    @Test void changedCalendarDateDoesNotChangeSemesterIdentity() {
        when(repo.cacAnhXa(7)).thenReturn(List.of(alias("21")));
        when(source.findById(21)).thenReturn(Optional.of(new AcademicSemesterSource.Semester(
                21,"2610","SYN",null,LocalDate.of(2099,1,1),null,null,true,new byte[8])));
        assertThat(service.doiChieu(7).trangThai()).isEqualTo(DoiChieuHocKyService.TrangThai.KHOP);
    }
    @Test void wrongAcademicPeriodIsStillRejectedWithoutRepair() {
        when(repo.cacAnhXa(7)).thenReturn(List.of(alias("21")));
        when(source.findById(21)).thenReturn(Optional.of(new AcademicSemesterSource.Semester(
                21,"2710","SYN",null,null,null,null,true,new byte[8])));
        assertThat(service.doiChieu(7).trangThai()).isEqualTo(DoiChieuHocKyService.TrangThai.KY_KHONG_KHOP);
    }
    @Test void keepsDistinctIdentityDomains() {
        when(repo.cacAnhXa(7)).thenReturn(List.of(alias("21")));
        var r=service.doiChieu(7);
        assertThat(r.hocKyHocBongId()).isEqualTo(7);assertThat(r.hocKyFoundationId()).isEqualTo(21);
        assertThat(r.trangThai()).isEqualTo(DoiChieuHocKyService.TrangThai.KHOP);
    }
    @Test void neverGuessesMissingAliasFromMatchingYearOrNumericId() {
        when(repo.cacAnhXa(7)).thenReturn(List.of());
        assertThat(service.doiChieu(7).trangThai()).isEqualTo(DoiChieuHocKyService.TrangThai.THIEU_ANH_XA);
        verifyNoInteractions(source);
    }
    @Test void rejectsAmbiguousCanonicalTargetsBeforeReadingSource() {
        when(repo.cacAnhXa(7)).thenReturn(List.of(alias("21"),alias("22")));
        assertThat(service.doiChieu(7).trangThai()).isEqualTo(DoiChieuHocKyService.TrangThai.ANH_XA_MO_HO);
        verifyNoInteractions(source);
    }
    @Test void ignoresUntrustedSourceAndRoundQualifiedAliases() {
        var wrong=alias("21");wrong.setSourceSystem("untrusted");var scoped=alias("21");scoped.setSourceRoundCode("SYN");
        when(repo.cacAnhXa(7)).thenReturn(List.of(wrong,scoped));
        assertThat(service.doiChieu(7).trangThai()).isEqualTo(DoiChieuHocKyService.TrangThai.THIEU_ANH_XA);
        verifyNoInteractions(source);
    }
    @Test void invalidNumericAliasCannotBecomeAFoundationId() {
        for(var text:List.of("021"," 21","9223372036854775808")) {
            when(repo.cacAnhXa(7)).thenReturn(List.of(alias(text)));
            assertThat(service.doiChieu(7).trangThai()).isEqualTo(DoiChieuHocKyService.TrangThai.ID_NGUON_SAI);
        }
        verifyNoInteractions(source);
    }
    @Test void absentAndMismatchedSourceAreNotSuccessfulCrosswalks() {
        when(repo.cacAnhXa(7)).thenReturn(List.of(alias("99")));when(source.findById(99)).thenReturn(Optional.empty());
        assertThat(service.doiChieu(7).trangThai()).isEqualTo(DoiChieuHocKyService.TrangThai.THIEU_KY_NGUON);
        when(source.findById(99)).thenReturn(Optional.of(new AcademicSemesterSource.Semester(99,"2620",null,null,
                LocalDate.of(2026,9,1),null,null,true,new byte[8])));
        assertThat(service.doiChieu(7).trangThai()).isEqualTo(DoiChieuHocKyService.TrangThai.KY_KHONG_KHOP);
    }
    @Test void infrastructureErrorDoesNotBecomeMissingAlias() {
        when(repo.cacAnhXa(7)).thenReturn(List.of(alias("21")));
        when(source.findById(21)).thenThrow(new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE"));
        assertThatThrownBy(()->service.doiChieu(7)).hasMessage("DEPENDENCY_UNAVAILABLE");
    }
}
