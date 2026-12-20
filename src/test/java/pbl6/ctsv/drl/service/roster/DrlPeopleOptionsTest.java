package pbl6.ctsv.drl.service.roster;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.dto.roster.DrlRosterFilter.AdvisorScope;
import pbl6.ctsv.drl.dto.roster.DrlRosterFilter.Role;
import pbl6.ctsv.drl.dto.roster.DrlRosterResponse.Option;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.repository.roster.DrlRosterReadRepository;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;
import pbl6.ctsv.foundation.api.StaffReferenceSource.FacultyPosition;
import pbl6.ctsv.foundation.api.StaffReferenceSource.Staff;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ClassReference;
import pbl6.ctsv.foundation.api.StudentReferenceSource.SemesterStatus;
import pbl6.ctsv.foundation.api.StudentReferenceSource.StudentClassFacts;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DrlPeopleOptionsTest {
    private static final VerifiedSourceContext SOURCE = new VerifiedSourceContext(1, UUID.randomUUID(), null);
    private final StudentReferenceSource students = mock(StudentReferenceSource.class);
    private final StaffReferenceSource staff = mock(StaffReferenceSource.class);
    private final DrlPeopleOptions options = new DrlPeopleOptions(new DrlReferenceData(
            students, staff, mock(FoundationSyncReadPort.class)), students, new DrlRosterReadRepository(mock(JdbcTemplate.class)));

    @Test
    void includesTheServingSourceAdvisorOutsideTheFacultyForThisClassAndSemesterOnly() {
        var teacher = new Staff(7, "G7", "Minh", null, 5L, FacultyPosition.NONE, true, "120");
        when(staff.findAssignedHomeroomTeachers(SOURCE, 3, Set.of(62L))).thenReturn(Map.of(62L, List.of(teacher)));

        var scope = AdvisorScope.MANAGING_FACULTY;
        var page = options.find(SOURCE, 1, 3, Role.ADVISOR, 62, scope, "G7", 0, 1);

        assertThat(page.items()).extracting(Option::id).containsExactly("7");
        assertThat(page.items().getFirst().sourceAssigned()).isTrue();
        assertThat(options.find(SOURCE, 1, 4, Role.ADVISOR, 62, scope, "G7", 0, 1).items()).isEmpty();
        assertThat(options.find(SOURCE, 1, 3, Role.ADVISOR, 63, scope, "G7", 0, 1).items()).isEmpty();
    }

    @Test
    void searchesTheUnionOfFacultiesAndAssignedTeachersWithoutDuplicatesBeforePaging() {
        var assigned = new Staff(7, "B", "Minh", null, 5L, FacultyPosition.NONE, true, "199");
        var office = new Staff(8, "C", "Minh", null, 6L, FacultyPosition.NONE, true, "120");
        var other = new Staff(9, "A", "Minh", null, 8L, FacultyPosition.NONE, true, "199");
        when(staff.findServingStaffByUnitGroup(SOURCE, "199")).thenReturn(List.of(assigned, other));
        when(staff.findAssignedHomeroomTeachers(SOURCE, 3, Set.of(62L)))
                .thenReturn(Map.of(62L, List.of(office, assigned)));

        var scope = AdvisorScope.ALL_FACULTIES;
        var page = options.find(SOURCE, 1, 3, Role.ADVISOR, 62, scope, "minh", 0, 2);
        assertThat(page.totalElements()).isEqualTo(3);
        assertThat(page.items()).containsExactly(new Option("9", "A", "Minh", List.of()),
                new Option("7", "B", "Minh", List.of(), true));
        assertThat(options.find(SOURCE, 1, 3, Role.ADVISOR, 62, scope, "C", 0, 2).items())
                .containsExactly(new Option("8", "C", "Minh", List.of(), true));
    }

    @Test
    void advisorQueryUsesEvaluationClassAndIncludesStaffWithoutAPositionInNumericTieOrder() {
        when(staff.findStaffByClassManagingUnit(SOURCE, 62, null)).thenReturn(List.of(
                new Staff(11, "CB01", "An Nguyễn", null, 2L, FacultyPosition.NONE, true, "199"),
                new Staff(2, "CB01", "An Trần", null, 2L, FacultyPosition.TRUONG_KHOA, true, "199"),
                new Staff(8, "CB00", "An Lê", null, 2L, FacultyPosition.NONE, true, "199"),
                new Staff(99, "CB99", "An Phòng", null, 9L, FacultyPosition.NONE, true, "120")));

        var page = options.find(SOURCE, 1, 3, Role.ADVISOR, 62, AdvisorScope.MANAGING_FACULTY, "An", 1, 2);

        assertThat(page.totalElements()).isEqualTo(3);
        assertThat(page.items()).containsExactly(new Option("11", "CB01", "An Nguyễn", List.of()));
        assertThat(options.find(SOURCE, 1, 3, Role.ADVISOR, 62, AdvisorScope.MANAGING_FACULTY, "nguyen", 0, 5).items())
                .extracting(Option::id).containsExactly("11");
        assertThat(options.find(SOURCE, 1, 3, Role.ADVISOR, 62, AdvisorScope.MANAGING_FACULTY, "tran", 0, 5).items())
                .extracting(Option::id).containsExactly("2");
    }

    @Test
    void representativeSearchFiltersByLiteralCodeOrNameBeforePaging() {
        when(staff.findServingStaff(SOURCE, Set.of(2L),
                Set.of(FacultyPosition.TRUONG_KHOA, FacultyPosition.PHO_TRUONG_KHOA))).thenReturn(List.of(
                new Staff(1, "01", "Anh", null, 2L, FacultyPosition.PHO_TRUONG_KHOA, true, "199"),
                new Staff(5, "02", "CB%_ Hà", null, 2L, FacultyPosition.TRUONG_KHOA, true, "199"),
                new Staff(4, "CB%_03", "Bình", null, 2L, FacultyPosition.PHO_TRUONG_KHOA, true, "199"),
                new Staff(9, "CB%_09", "Ngoài Khoa", null, 9L, FacultyPosition.TRUONG_KHOA, true, "120")));

        var page = options.find(SOURCE, 1, 3, Role.REPRESENTATIVE, 2, null, "cb%_", 1, 1);

        assertThat(page.totalElements()).isEqualTo(2);
        assertThat(page.items()).containsExactly(new Option("4", "CB%_03", "Bình", List.of(), null, "Phó trưởng khoa"));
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

        var page = options.find(SOURCE, 1, 3, Role.LEADER, 62, null, "lan", 0, 20);

        assertThat(page.totalElements()).isEqualTo(1);
        assertThat(page.items()).containsExactly(new Option("42", "SV42", "Hoàng Lan", List.of(), null, "Ngoài danh sách xét"));
    }
}
