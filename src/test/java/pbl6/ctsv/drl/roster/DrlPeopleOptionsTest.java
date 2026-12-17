package pbl6.ctsv.drl.roster;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.roster.DrlRosterModels.Role;
import pbl6.ctsv.drl.roster.DrlRosterQueries.Option;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StaffReferenceSource.FacultyPosition;
import pbl6.ctsv.foundation.api.StaffReferenceSource.Staff;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ClassReference;
import pbl6.ctsv.foundation.api.StudentReferenceSource.SemesterStatus;
import pbl6.ctsv.foundation.api.StudentReferenceSource.StudentClassFacts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DrlPeopleOptionsTest {
    private static final VerifiedSourceContext SOURCE = new VerifiedSourceContext(1, UUID.randomUUID(), null);
    private final StudentReferenceSource students = mock(StudentReferenceSource.class);
    private final StaffReferenceSource staff = mock(StaffReferenceSource.class);
    private final DrlPeopleOptions options = new DrlPeopleOptions(new DrlReferenceData(
            mock(AcademicSemesterSource.class), students, staff, mock(FoundationSyncReadPort.class)));

    @Test
    void advisorQueryUsesEvaluationClassAndIncludesStaffWithoutAPositionInNumericTieOrder() {
        when(staff.findStaffByClassManagingUnit(SOURCE, 62, "An")).thenReturn(List.of(
                new Staff(11, "CB01", "An Nguyễn", null, 2L, FacultyPosition.NONE, true),
                new Staff(2, "CB01", "An Trần", null, 2L, FacultyPosition.TRUONG_KHOA, true),
                new Staff(8, "CB00", "An Lê", null, 2L, FacultyPosition.NONE, true)));

        var page = options.find(SOURCE, 3, Role.ADVISOR, 62, "An", 1, 2);

        assertThat(page.totalElements()).isEqualTo(3);
        assertThat(page.items()).containsExactly(new Option("11", "CB01", "An Nguyễn", List.of()));
    }

    @Test
    void representativeSearchFiltersByLiteralCodeOrNameBeforePaging() {
        when(staff.findServingStaff(SOURCE, Set.of(2L),
                Set.of(FacultyPosition.TRUONG_KHOA, FacultyPosition.PHO_TRUONG_KHOA))).thenReturn(List.of(
                new Staff(1, "01", "Anh", null, 2L, FacultyPosition.PHO_TRUONG_KHOA, true),
                new Staff(5, "02", "CB%_ Hà", null, 2L, FacultyPosition.TRUONG_KHOA, true),
                new Staff(4, "CB%_03", "Bình", null, 2L, FacultyPosition.PHO_TRUONG_KHOA, true)));

        var page = options.find(SOURCE, 3, Role.REPRESENTATIVE, 2, "cb%_", 1, 1);

        assertThat(page.totalElements()).isEqualTo(2);
        assertThat(page.items()).containsExactly(new Option("4", "CB%_03", "Bình", List.of()));
    }

    @Test
    void leaderSearchUsesTheEffectiveCombinedClassWithoutRequiringABallot() {
        var training = new ClassReference(9, "L9", "Lớp 9", null);
        var target = new ClassReference(62, "L62", "Lớp 62", null);
        when(students.semesterStatus(SOURCE, 3)).thenReturn(SemesterStatus.PRESENT);
        when(students.findClassRosterCandidates(SOURCE, 3, 62)).thenReturn(List.of(
                new StudentClassFacts(42, "SV42", "Hoàng Lan", null, training, List.of(target)),
                new StudentClassFacts(43, "SV43", "Mai Lan", null, target, List.of(training)),
                new StudentClassFacts(44, "SV44", "Hà An", null, target, List.of())));

        var page = options.find(SOURCE, 3, Role.LEADER, 62, "lan", 0, 20);

        assertThat(page.totalElements()).isEqualTo(1);
        assertThat(page.items()).containsExactly(new Option("42", "SV42", "Hoàng Lan", List.of()));
    }
}
