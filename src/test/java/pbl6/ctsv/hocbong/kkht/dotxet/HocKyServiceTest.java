package pbl6.ctsv.hocbong.kkht.dotxet;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.hocky.dto.HocKyDtos;
import pbl6.ctsv.hocbong.kkht.hocky.entity.HocKyHocBong;
import pbl6.ctsv.hocbong.kkht.hocky.repository.HocKyRepository;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyService;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.*;
import java.util.*;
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
    private final HocKyService service = new HocKyService(repo, source);

    @Test void manualSelectionKeepsAnUnverifiedSemesterAndOptionalEndDate() {
        var term = new Semester(21,"2610",null,null,today,null,"unverified",true,new byte[8]);
        when(source.findById(21)).thenReturn(Optional.of(term));
        assertThat(service.layHocKyNguon(21).selectable()).isTrue();
        assertThat(service.layHocKyNguon(21).endDate()).isNull();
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

    @Test void manualDefaultDoesNotDependOnSourceAvailability() {
        when(source.findStartedPage(today,0,100)).thenThrow(new DataAccessResourceFailureException("synthetic outage"));
        assertThat(service.hocKyMacDinh().reason()).isEqualTo("MANUAL_SELECTION_REQUIRED");
        verifyNoInteractions(source);
    }

    @Test void manualDefaultHasNoSourceOrRepositoryDependency() {
        // Owner15/12: no nearest-date/tie/midnight default selection remains.
        var result=service.hocKyMacDinh();
        assertThat(result.hocKy()).isNull();
        assertThat(result.reason()).isEqualTo("MANUAL_SELECTION_REQUIRED");
        verifyNoInteractions(source,repo);
    }
    @Test void directReadStillPropagatesSourceFailure() {
        when(source.findById(999)).thenThrow(new DataAccessResourceFailureException("synthetic outage"));
        assertThatThrownBy(()->service.layHocKyNguon(999)).isInstanceOf(DataAccessResourceFailureException.class);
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

    private Semester term(long id,String code,String start) {
        var date=LocalDate.parse(start);
        return new Semester(id,code,"SYN-HB-T025","raw-year-ignored",date,date.plusMonths(4),"verified",true,new byte[8]);
    }
}
