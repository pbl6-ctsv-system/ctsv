package pbl6.ctsv.drl.service.dossier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.dto.dossier.DrlDossierCommands.AttendanceStatus;
import pbl6.ctsv.drl.dto.dossier.DrlDossierCommands.Meeting;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Detail;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Rating;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository.Classroom;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository.Ballot;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository.State;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Pure materialization of public source facts; expected ranges use deliberately non-RL2120 thresholds. */
class DrlDossierSnapshotTest {
    private static final Instant NOW = Instant.parse("2026-12-22T00:00:00Z");
    private StudentReferenceSource students;
    private StaffReferenceSource staff;

    @BeforeEach
    void setup() {
        students = mock(StudentReferenceSource.class);
        staff = mock(StaffReferenceSource.class);
        when(students.studentIdentities(anySet())).thenReturn(Map.of(21L,
                new StudentReferenceSource.StudentIdentity(21, "00021", "Nguyễn Văn Một", 999L)));
        when(students.classIdentities(anySet())).thenReturn(Map.of(
                81L, new StudentReferenceSource.TrainingClass(81, "LĐG", "Lớp đánh giá"),
                82L, new StudentReferenceSource.TrainingClass(82, "LĐT", "Lớp đào tạo đã chụp")));
        when(students.unitIdentities(Set.of(91L))).thenReturn(Map.of(91L,
                new StudentReferenceSource.ManagingUnit(91, "CNTT", "Khoa Công nghệ thông tin")));
        when(students.semesterIdentities(anySet())).thenReturn(Map.of(101L,
                new StudentReferenceSource.SemesterIdentity(101, "2610", "Học kỳ I năm học 2026–2027")));
        when(staff.staffIdentities(anySet())).thenReturn(Map.of(121L,
                new StaffReferenceSource.Staff(121, "GV1", "Nguyễn Giáo Viên", 12L, 91L,
                        StaffReferenceSource.FacultyPosition.NONE, true)));
    }

    @Test
    void facultyMustComeFromTheAttachedEvaluationUnitAndParticipateInTheSnapshotDigest() throws Exception {
        var first = snapshot();
        assertThat(first.input().facultyName()).isEqualTo("Khoa Công nghệ thông tin");
        when(students.unitIdentities(Set.of(91L))).thenReturn(Map.of(91L,
                new StudentReferenceSource.ManagingUnit(91, "CNTT", "Khoa đã đổi tên")));
        var changed = snapshot();
        assertThat(changed.hash()).isNotEqualTo(first.hash());
    }

    @Test
    void missingFacultyPrintNameCannotCreateAnIncompleteFormalHeader() {
        when(students.unitIdentities(Set.of(91L))).thenReturn(Map.of());
        assertThatThrownBy(this::snapshot).isInstanceOfSatisfying(DrlProblem.class, failure -> {
            assertThat(failure.errorCode()).isEqualTo("DRL_DOSSIER_STATE_CONFLICT");
            assertThat(failure.errors().getFirst().code()).isEqualTo("SOURCE_DATA_INCOMPLETE");
        });
    }

    @Test
    void descendingScoreRangesUsePinnedThresholdsAndExplicitUpperExclusiveBounds() throws Exception {
        var rows = snapshot().input().distribution();
        assertThat(rows).extracting(row -> row.rating()).containsExactly("Cao", "Giữa", "Thấp");
        assertThat(rows.get(0).scoreRange()).isEqualTo("Từ 88,5 đến 120 điểm");
        assertThat(rows.get(1).scoreRange()).isEqualTo("Từ 37,5 đến dưới 88,5 điểm");
        assertThat(rows.get(2).scoreRange()).isEqualTo("Dưới 37,5 điểm");
        assertThat(rows).extracting(row -> row.count()).containsExactly(1L, 0L, 0L);
        assertThat(rows.getFirst().percentage()).isEqualTo("100.0");
    }

    private DrlDossierSnapshot.Data snapshot() {
        var row = new Classroom(31, 61, 51, 81, 91, 101, 71, 21L, 121L, "DOT", "Đợt kiểm thử",
                RoundStatus.OPEN, NOW.minusSeconds(100), NOW.minusSeconds(20), NOW.minusSeconds(10),
                NOW.minusSeconds(1), NOW.minusSeconds(5), false, null);
        var meeting = new Meeting(NOW.minusSeconds(100), NOW, "Phòng A", "Nội dung họp", null);
        var form = new Detail("71", "CUSTOM", 1, null, null, "Mẫu đã ghim", "120.0", null, List.of(),
                List.of(new Rating("37.5", "Giữa"), new Rating("0.0", "Thấp"), new Rating("88.5", "Cao")));
        return DrlDossierSnapshot.load(row, new State(31, null, null, null, null, null), meeting,
                List.of(new Ballot(41, 21, 82L, true, true, "90.0", "LT_CHAM", AttendanceStatus.PRESENT)),
                form, students, staff, 11, "font-hash");
    }

}
