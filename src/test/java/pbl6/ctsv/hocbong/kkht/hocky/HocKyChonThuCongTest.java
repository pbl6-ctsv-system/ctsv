package pbl6.ctsv.hocbong.kkht.hocky;

import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.hocbong.kkht.hocky.repository.HocKyRepository;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyService;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Owner15/12: manual choice, no date gate/default; NULL dates remain selectable. */
class HocKyChonThuCongTest {
    final AcademicSemesterSource source=mock(AcademicSemesterSource.class);
    final HocKyRepository repo=mock(HocKyRepository.class);
    final HocKyHeThongService canonical=new HocKyHeThongService(source);
    final HocKyService legacy=new HocKyService(repo,source);

    @Test void canonicalDefaultRequiresManualSelectionWithoutReadingSource() {
        var result=canonical.macDinh();
        assertThat(result.semester()).isNull();
        assertThat(result.reason()).isEqualTo("MANUAL_SELECTION_REQUIRED");
        verifyNoInteractions(source,repo);
    }
    @Test void legacyDefaultRequiresManualSelectionWithoutReadingSource() {
        var result=legacy.hocKyMacDinh();
        assertThat(result.hocKy()).isNull();
        assertThat(result.reason()).isEqualTo("MANUAL_SELECTION_REQUIRED");
        verifyNoInteractions(source,repo);
    }
    @ParameterizedTest @ValueSource(strings={"2000-01-01","2097-09-01"})
    void canonicalManualReadDoesNotCompareStartWithTodayOrEnd(String start) {
        var date=LocalDate.parse(start);
        when(source.findById(21)).thenReturn(Optional.of(term(date,date.minusDays(1))));
        var result=canonical.doc(21);
        assertThat(result.selectable()).isTrue();
        assertThat(result.startDate()).isEqualTo(start);
        assertThat(result.endDate()).isEqualTo(date.minusDays(1).toString());
        verify(source).findById(21);
        verifyNoMoreInteractions(source);
    }
    @Test void legacyManualReadDoesNotCompareStartWithEnd() {
        var date=LocalDate.of(2097,9,1);
        when(source.findById(21)).thenReturn(Optional.of(term(date,date.minusDays(1))));
        assertThat(legacy.layHocKyNguon(21).selectable()).isTrue();
    }
    @Test void nullDatesRemainSelectableInBothRepresentations() {
        when(source.findById(21)).thenReturn(Optional.of(term(null,null)));
        assertThat(canonical.doc(21).selectable()).isTrue();
        assertThat(canonical.doc(21).unavailableReason()).isNull();
        assertThat(legacy.layHocKyNguon(21).selectable()).isTrue();
        assertThat(legacy.layHocKyNguon(21).unavailableReason()).isNull();
    }
    private AcademicSemesterSource.Semester term(LocalDate start,LocalDate end) {
        return new AcademicSemesterSource.Semester(21,"9710","SYN",null,start,end,"unverified",true,new byte[8]);
    }
}
