package pbl6.ctsv.hocbong.kkht.dotxet;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.hocky.dto.HocKyDtos;
import pbl6.ctsv.hocbong.kkht.hocky.entity.HocKyHocBong;
import pbl6.ctsv.hocbong.kkht.hocky.repository.HocKyRepository;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyService;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.*;
import java.util.*;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.util.ReflectionTestUtils;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.foundation.api.AcademicSemesterSource.Semester;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** HB-T024-001–005: real HB assessment, mocked public source/repository; not SQL evidence. */
class HocKyServiceTest {
    private final HocKyRepository repo = mock(HocKyRepository.class);
    private final AcademicSemesterSource source = mock(AcademicSemesterSource.class);
    private final LocalDate today = LocalDate.of(2026, 11, 20);
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-20T03:00:00Z"), ZoneOffset.UTC);
    private final HocKyService service = new HocKyService(repo, source, clock);

    @Test void startDateAloneAllowsSelectingAndDefaultingAnUnverifiedSemester() {
        var term = new Semester(21,"2610",null,null,today,null,"unverified",true,new byte[8]);
        when(source.findById(21)).thenReturn(Optional.of(term));
        candidates(0,List.of(term),1);
        assertThat(service.layHocKyNguon(21).selectable()).isTrue();
        assertThat(service.layHocKyNguon(21).endDate()).isNull();
        assertThat(service.hocKyMacDinh().hocKy().hocKyNguonId()).isEqualTo("21");
    }

    @Test void optionalEndDateDoesNotChangeAnExistingSemesterMapping() {
        var persisted = new HocKyHocBong();
        ReflectionTestUtils.setField(persisted,"id",501L);
        persisted.setAcademicYear("2026-2027"); persisted.setSemesterOrder(1);
        persisted.setStartDate(today); persisted.setEndDate(today.plusMonths(4));
        when(repo.hocKyTheoNienKy("2026-2027",1)).thenReturn(Optional.of(persisted));
        when(source.findById(21)).thenReturn(Optional.of(new Semester(21,"2610",null,null,today,null,null,true,new byte[8])));
        assertThat(service.layHocKyNguon(21).selectable()).isTrue();
        assertThat(service.layHocKyNguon(21).hocKyHocBongId()).isEqualTo("501");
        assertThat(persisted.getEndDate()).isEqualTo(today.plusMonths(4));
    }

    @AfterEach void readsNeverCreateBusinessFacts() {
        verify(repo, never()).persist(any());
    }

    @Test void nearestUsesStartDateRatherThanHighestCodeOrId() {
        candidates(0, List.of(term(2, "2610", "2026-09-01"), term(900, "9910", "2025-09-01")), 2);
        var result = service.hocKyMacDinh();
        assertThat(result.hocKy()).isNotNull();
        assertThat(result.hocKy().hocKyNguonId()).isEqualTo("2");
        assertThat(result.hocKy().academicYear()).isEqualTo("2026-2027");
        assertThat(result.reason()).isNull();
    }

    @Test void eligibleCandidateBeyondFirstHundredRowsIsNotLost() {
        candidates(0, IntStream.rangeClosed(1,100).mapToObj(i -> term(i,"2621","2026-11-19")).toList(), 101);
        candidates(1, List.of(term(101,"2610","2026-09-01")), 101);
        assertThat(service.hocKyMacDinh().hocKy()).isNotNull()
            .extracting(HocKyDtos.HocKyNguonDto::hocKyNguonId).isEqualTo("101");
    }

    @Test void examinesEqualDateCandidatesAcrossPageBoundaryBeforeCanonicalTieBreak() {
        candidates(0, IntStream.rangeClosed(1,100).mapToObj(i -> term(i,"2610","2026-09-01")).toList(), 101);
        candidates(1, List.of(term(101,"2620","2026-09-01")), 101);
        assertThat(service.hocKyMacDinh().hocKy()).isNotNull()
            .extracting(HocKyDtos.HocKyNguonDto::hocKyNguonId).isEqualTo("101");
    }

    @Test void equalDatesUseCanonicalYearThenSemesterAndNumericAliasId() {
        candidates(0, List.of(term(20,"2510","2026-09-01"), term(30,"2610","2026-09-01"),
            term(2,"2620","2026-09-01"), term(10,"2620","2026-09-01")), 4);
        assertThat(service.hocKyMacDinh().hocKy()).isNotNull()
            .extracting(HocKyDtos.HocKyNguonDto::hocKyNguonId).isEqualTo("2");
    }

    @Test void skipsAbsentUnknownCodeMissingStartAndInvalidRanges() {
        var absent = new Semester(1,"2610",null,null,today,today.plusMonths(1),"verified",false,new byte[8]);
        var missingStart = new Semester(2,"2610",null,null,null,null,null,true,new byte[8]);
        var reversed = new Semester(4,"2610",null,null,today,today.minusDays(1),"verified",true,new byte[8]);
        candidates(0,List.of(absent,missingStart,reversed,term(5,"unknown","2026-11-20"),
            term(6,"2610","2026-09-01")),5);
        assertThat(service.hocKyMacDinh().hocKy()).isNotNull()
            .extracting(HocKyDtos.HocKyNguonDto::hocKyNguonId).isEqualTo("6");
    }

    @Test void skipsCandidateWhosePersistedPeriodConflictsWithSourceDates() {
        var persisted = new HocKyHocBong();
        ReflectionTestUtils.setField(persisted,"id",501L);
        persisted.setAcademicYear("2026-2027");persisted.setSemesterOrder(1);
        persisted.setStartDate(LocalDate.of(2026,8,1));persisted.setEndDate(today.plusMonths(1));
        when(repo.cacHocKyTheoNguon(anyCollection())).thenReturn(Map.of(1L,persisted));
        candidates(0,List.of(term(1,"2610","2026-11-20"),term(2,"2520","2026-01-01")),2);
        assertThat(service.hocKyMacDinh().hocKy()).isNotNull()
            .extracting(HocKyDtos.HocKyNguonDto::hocKyNguonId).isEqualTo("2");
    }

    @Test void includesTodayUsingVietnamDateEvenBeforeUtcMidnight() {
        var vietnamMidnight = new HocKyService(repo,source,
            Clock.fixed(Instant.parse("2026-11-19T17:00:00Z"),ZoneOffset.UTC));
        candidates(0,List.of(term(7,"2610","2026-11-20")),1);
        assertThat(vietnamMidnight.hocKyMacDinh().hocKy()).isNotNull()
            .extracting(HocKyDtos.HocKyNguonDto::hocKyNguonId).isEqualTo("7");
    }

    @Test void clockBeforeVietnamMidnightUsesPreviousDate() {
        when(source.findStartedPage(LocalDate.of(2026,11,19),0,100))
            .thenReturn(new AcademicSemesterSource.Page(List.of(),0,100,0));
        var beforeMidnight = new HocKyService(repo,source,
            Clock.fixed(Instant.parse("2026-11-19T16:59:59Z"),ZoneOffset.UTC));
        var result = beforeMidnight.hocKyMacDinh();
        assertThat(result.hocKy()).isNull();
        assertThat(result.reason()).isEqualTo("NO_ELIGIBLE_SEMESTER");
        verify(source).findStartedPage(LocalDate.of(2026,11,19),0,100);
    }

    @Test void noDatedCandidatesReturnsAnExplicitEmptyDefault() {
        candidates(0,List.of(),0);
        var result = service.hocKyMacDinh();
        assertThat(result.hocKy()).isNull();
        assertThat(result.reason()).isEqualTo("NO_ELIGIBLE_SEMESTER");
    }

    @Test void noSelectableCandidateAlsoReturnsAnExplicitEmptyDefault() {
        candidates(0,List.of(term(1,"2621","2026-09-01")),1);
        assertThat(service.hocKyMacDinh().reason()).isEqualTo("NO_ELIGIBLE_SEMESTER");
    }

    @Test void dependencyFailureIsNotReportedAsAnEmptyDefault() {
        when(source.findStartedPage(today,0,100)).thenThrow(new DataAccessResourceFailureException("synthetic outage"));
        assertThatThrownBy(service::hocKyMacDinh).isInstanceOf(DataAccessResourceFailureException.class);
    }

    @Test void directReadKeepsSummerExplanationAndNullableNameWithoutWritingAlias() {
        var summer = new Semester(90,"2621",null,null,today,today.plusMonths(1),"verified",true,new byte[8]);
        when(source.findById(90)).thenReturn(Optional.of(summer));
        var result = service.layHocKyNguon(90);
        assertThat(result.hocKyNguonId()).isEqualTo("90");
        assertThat(result.name()).isNull();
        assertThat(result.academicYear()).isEqualTo("2026-2027");
        assertThat(result.semesterOrder()).isEqualTo(2);
        assertThat(result.selectable()).isFalse();
        assertThat(result.unavailableReason()).isEqualTo("SUMMER_MERGED_INTO_SEMESTER_2");
    }

    @Test void directReadOfFutureRegularSemesterRemainsSelectable() {
        when(source.findById(91)).thenReturn(Optional.of(term(91,"2710","2027-09-01")));
        assertThat(service.layHocKyNguon(91).selectable()).isTrue();
    }

    @Test void missingSourceIs404RatherThanEmptyDefault() {
        assertThatThrownBy(() -> service.layHocKyNguon(999)).isInstanceOfSatisfying(HocBongFailure.class, e -> {
            assertThat(e.status()).isEqualTo(404);assertThat(e.code()).isEqualTo("NOT_FOUND");
        });
    }

    private void candidates(int page,List<Semester> items,long total) {
        when(source.findStartedPage(today,page,100)).thenReturn(new AcademicSemesterSource.Page(items,page,100,total));
    }
    private Semester term(long id,String code,String start) {
        var date=LocalDate.parse(start);
        return new Semester(id,code,"SYN-HB-T025","raw-year-ignored",date,date.plusMonths(4),"verified",true,new byte[8]);
    }
}
