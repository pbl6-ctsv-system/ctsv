package pbl6.ctsv.hocbong.kkht.hocky;

import java.time.*;
import java.util.*;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class HocKyHeThongServiceTest {
    final AcademicSemesterSource source = mock(AcademicSemesterSource.class);
    final HocKyHeThongService service = new HocKyHeThongService(source,
            Clock.fixed(Instant.parse("2026-12-01T17:01:00Z"), ZoneOffset.UTC));
    AcademicSemesterSource.Semester term(long id, String code, String start) {
        return new AcademicSemesterSource.Semester(id, code, "SYN", null,
                start == null ? null : LocalDate.parse(start), null, "unverified", true, new byte[8]);
    }
    @Test void canonicalIdentityAndOptionalEndDoNotNeedHbMapping() {
        when(source.findById(21)).thenReturn(Optional.of(term(21, "2610", "2026-09-01")));
        var result = service.doc(21);
        assertThat(result.id()).isEqualTo("21");
        assertThat(result.academicYear()).isEqualTo("2026-2027");
        assertThat(result.endDate()).isNull();
        assertThat(result.selectable()).isTrue();
        verify(source).findById(21);
        verifyNoMoreInteractions(source);
    }
    @Test void listPreservesPagingAndUnavailableCandidates() {
        when(source.findPage("SYN", 2, 20)).thenReturn(new AcademicSemesterSource.Page(
                List.of(term(42, "2621", "2027-07-01")), 2, 20, 41));
        var result = service.danhSach("SYN", new int[]{2, 20});
        assertThat(result.totalElements()).isEqualTo(41);
        assertThat(result.page()).isEqualTo(2);
        assertThat(result.items().getFirst().unavailableReason()).isEqualTo("SUMMER_MERGED_INTO_SEMESTER_2");
    }
    @Test void missingAndInvalidDatesStayUnavailableWithoutGuessing() {
        when(source.findById(1)).thenReturn(Optional.of(term(1, "2610", null)));
        when(source.findById(2)).thenReturn(Optional.of(term(2, "unknown", "2026-09-01")));
        assertThat(service.doc(1).unavailableReason()).isEqualTo("SOURCE_DATES_UNVERIFIED");
        assertThat(service.doc(2).unavailableReason()).isEqualTo("SEMESTER_MAPPING_REQUIRED");
    }
    @Test void sourceNotPresentIsNotSelectable() {
        var p = term(1, "2610", "2026-09-01");
        when(source.findById(1)).thenReturn(Optional.of(new AcademicSemesterSource.Semester(
                1, p.code(), p.name(), null, p.startDate(), null, null, false, new byte[8])));
        assertThat(service.doc(1).unavailableReason()).isEqualTo("SOURCE_NOT_PRESENT");
    }
    @Test void defaultCrossesHundredRowsAndCompletesEqualDateGroup() {
        var first = IntStream.rangeClosed(1, 100).mapToObj(i -> term(i, "2610", "2026-12-02")).toList();
        when(source.findStartedPage(LocalDate.of(2026, 12, 2), 0, 100))
                .thenReturn(new AcademicSemesterSource.Page(first, 0, 100, 101));
        when(source.findStartedPage(LocalDate.of(2026, 12, 2), 1, 100))
                .thenReturn(new AcademicSemesterSource.Page(List.of(term(200, "2620", "2026-12-02")), 1, 100, 101));
        assertThat(service.macDinh().semester().id()).isEqualTo("200");
    }
    @Test void nearestStartWinsOverLargestIdOrCode() {
        when(source.findStartedPage(any(), eq(0), eq(100))).thenReturn(new AcademicSemesterSource.Page(
                List.of(term(2, "2510", "2026-10-01"), term(999, "9910", "2026-09-01")), 0, 100, 2));
        assertThat(service.macDinh().semester().id()).isEqualTo("2");
    }
    @Test void emptyDefaultDiffersFromFailedSource() {
        when(source.findStartedPage(any(), eq(0), eq(100))).thenReturn(new AcademicSemesterSource.Page(List.of(), 0, 100, 0));
        assertThat(service.macDinh().reason()).isEqualTo("NO_ELIGIBLE_SEMESTER");
        when(source.findStartedPage(any(), eq(0), eq(100))).thenThrow(new HocBongFailure(503, "DEPENDENCY_UNAVAILABLE"));
        assertThatThrownBy(service::macDinh).hasMessage("DEPENDENCY_UNAVAILABLE");
    }
    @Test void missingCanonicalIdIsNotFound() {
        when(source.findById(7)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.doc(7)).isInstanceOfSatisfying(HocBongFailure.class,
                e -> assertThat(e.status()).isEqualTo(404));
    }
}
