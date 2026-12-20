package pbl6.ctsv.drl.service.assignment;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.repository.assignment.DrlAssignmentRepository.Scope;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.StaffReferenceSource.FacultyPosition;
import pbl6.ctsv.foundation.api.StaffReferenceSource.Staff;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ClassPage;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ClassReference;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ClassSummary;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ManagingUnit;
import pbl6.ctsv.foundation.api.StudentReferenceSource.StudentClassFacts;
import pbl6.ctsv.foundation.api.StudentReferenceSource.StudentIdentity;
import pbl6.ctsv.foundation.api.StudentReferenceSource.TrainingClass;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class DrlAssignmentSourcesTest {
    private static final VerifiedSourceContext SOURCE = new VerifiedSourceContext(1, UUID.randomUUID(), null);
    private static final ManagingUnit UNIT = new ManagingUnit(3, "KT", "Kiến trúc", "199");
    private static final ClassReference TRAINING = new ClassReference(22, "21KT", "21KT", UNIT);
    private static final ClassReference COMBINED = new ClassReference(21, "23KT", "23KT", UNIT);
    private static final Staff DEAN = staff(50, 3, FacultyPosition.TRUONG_KHOA);
    private final StudentReferenceSource students = mock(StudentReferenceSource.class);
    private final StaffReferenceSource staff = mock(StaffReferenceSource.class);
    private final DrlReferenceData references = new DrlReferenceData(students, staff, null);
    private final DrlAssignmentSources sources = new DrlAssignmentSources(references, students, staff);

    @Test
    void vacanciesDoNotLoadDefaultLeadersOrCandidateIdentities() {
        Scope combined = scope(21, null, null, null);
        Scope training = scope(22, null, null, null);
        var classes = Set.of(21L, 22L);
        when(students.findClasses(SOURCE, null, 0, 100)).thenReturn(new ClassPage(List.of(
                new ClassSummary(21, "23KT", "23KT", true, UNIT, "1"),
                new ClassSummary(22, "21KT", "21KT", true, UNIT, "0")), 0, 100, 2));
        when(students.findAssignedClassLeaders(SOURCE, 9, classes)).thenReturn(
                Map.of(21L, List.of(71L), 22L, List.of(72L, 73L)));
        when(students.findClassFacts(SOURCE, 9, List.of(71L))).thenReturn(
                List.of(new StudentClassFacts(71, "SV71", "Mai", null, TRAINING, List.of(COMBINED))));
        when(students.studentIdentities(anySet())).thenReturn(Map.of(71L, new StudentIdentity(71, "SV71", "Mai", 22L)));
        Staff deputy = staff(51, 3, FacultyPosition.PHO_TRUONG_KHOA);
        when(staff.findAssignedHomeroomTeachers(SOURCE, 9, classes)).thenReturn(
                Map.of(21L, List.of(DEAN), 22L, List.of(DEAN, deputy)));
        serving(DEAN, deputy);

        var facts = sources.load(SOURCE, 9, List.of(combined, training));

        for (var row : List.of(combined, training)) {
            for (var choice : List.of(facts.leader(row), facts.advisor(row), facts.representative(row))) {
                assertThat(choice.assigned()).isNull();
                assertThat(choice.issue()).isEqualTo("MISSING");
            }
        }
        verify(students, never()).findAssignedClassLeaders(eq(SOURCE), anyLong(), anySet());
        verify(students, never()).findClassFacts(eq(SOURCE), anyLong(), anyList());
        verify(students, never()).studentIdentities(anySet());
        verify(staff, never()).staffIdentities(anySet());
    }

    @Test
    void treatsAnUnclassifiedManagingUnitAsChangedEvenWhenTheIdMatches() {
        Scope row = scope(21, null, null, null);
        var unit = new ManagingUnit(row.facultyId(), "A", "Đơn vị chưa phân nhóm");
        when(students.findManagingUnitsForClasses(SOURCE, List.of(21L))).thenReturn(List.of(unit));

        assertThat(sources.matchesFaculty(SOURCE, row)).isFalse();
    }

    @Test
    void preservesTheIdentityOfAnAdvisorNoLongerServingButInvalidatesTheAssignment() {
        Scope row = scope(21, null, 101L, null);
        var formerAdvisor = staff(101, 3, FacultyPosition.NONE);
        when(students.findManagingUnitsForClasses(SOURCE, List.of(21L))).thenReturn(List.of(UNIT));
        when(staff.staffIdentities(Set.of(101L))).thenReturn(Map.of(101L, formerAdvisor));
        when(staff.findAssignedHomeroomTeachers(SOURCE, 9, Set.of(21L))).thenReturn(Map.of());
        serving(DEAN);

        var advisor = sources.load(SOURCE, 9, List.of(row)).advisor(row);

        assertThat(advisor.assigned().code()).isEqualTo("CB101");
        assertThat(advisor.issue()).isEqualTo("INVALID");
    }

    @Test
    void keepsSavedPeopleVisibleWhenTheyLeaveTheClassOrFaculty() {
        Scope row = scope(21, 71L, 54L, 55L);
        when(students.findManagingUnitsForClasses(SOURCE, List.of(21L))).thenReturn(List.of(UNIT));
        when(students.semesterStatus(SOURCE, 9)).thenReturn(StudentReferenceSource.SemesterStatus.PRESENT);
        when(students.findClassFacts(SOURCE, 9, List.of(71L))).thenReturn(
                List.of(new StudentClassFacts(71, "SV71", "Mai", null, TRAINING, List.of())));
        when(students.studentIdentities(Set.of(71L))).thenReturn(Map.of(71L, new StudentIdentity(71, "SV71", "Mai", 22L)));
        when(staff.staffIdentities(Set.of(54L, 55L))).thenReturn(Map.of(54L, staff(54, 7, FacultyPosition.NONE)));
        when(staff.findAssignedHomeroomTeachers(SOURCE, 9, Set.of(21L))).thenReturn(Map.of(21L, List.of(DEAN)));
        serving(DEAN);

        var facts = sources.load(SOURCE, 9, List.of(row));

        assertThat(facts.leader(row).assigned().name()).isEqualTo("Mai");
        assertThat(facts.advisor(row).assigned().id()).isEqualTo("54");
        assertThat(facts.representative(row).assigned().id()).isEqualTo("55");
        assertThat(facts.representative(row).assigned().name()).isNull();
        for (var choice : List.of(facts.leader(row), facts.advisor(row), facts.representative(row))) {
            assertThat(choice.issue()).isEqualTo("INVALID");
        }
    }

    @ParameterizedTest
    @CsvSource({"7,199", "3,120"})
    void resolvesFacultiesByClassAcrossPagesAndSuppressesOnlyTheChangedClass(long unitId, String group) {
        Scope changed = scope(21, null, 50L, null);
        Scope stable = scope(22, null, null, null);
        var moved = new ClassSummary(21, "23KT", "23KT", true, new ManagingUnit(unitId, "CK", "Cơ khí", group), "1");
        var kept = new ClassSummary(22, "21KT", "21KT", true, UNIT, "0");
        var first = new ArrayList<ClassSummary>();
        first.add(moved);
        for (int id = 100; id < 199; id++) {
            first.add(new ClassSummary(id, "L" + id, "Lớp " + id, true, UNIT, "0"));
        }
        when(students.findClasses(SOURCE, null, 0, 100)).thenReturn(new ClassPage(first, 0, 100, 101));
        when(students.findClasses(SOURCE, null, 1, 100)).thenReturn(new ClassPage(List.of(kept), 1, 100, 101));
        when(staff.findAssignedHomeroomTeachers(SOURCE, 9, Set.of(21L, 22L)))
                .thenReturn(Map.of(21L, List.of(DEAN), 22L, List.of(DEAN)));
        serving(DEAN, staff(52, 3, FacultyPosition.TRUONG_KHOA));

        var facts = sources.load(SOURCE, 9, List.of(changed, stable));

        assertThat(facts.leader(changed).issue()).isEqualTo("SCOPE_CHANGED");
        assertThat(facts.advisor(changed).issue()).isEqualTo("SCOPE_CHANGED");
        assertThat(facts.advisor(changed).assigned().id()).isEqualTo("50");
        assertThat(facts.advisor(stable).issue()).isEqualTo("MISSING");
        assertThat(facts.representative(stable).issue()).isEqualTo("MISSING");
    }

    @Test
    void losingTheSourceAssignmentOnlyInvalidatesTheTeacherOutsideFacultyUnits() {
        var row = scope(21, null, 51L, null);
        var office = new Staff(51, "CB51", "An", null, 8L, FacultyPosition.NONE, true, "120");
        when(students.findManagingUnitsForClasses(SOURCE, List.of(21L))).thenReturn(List.of(UNIT));
        when(staff.findAssignedHomeroomTeachers(SOURCE, 9, Set.of(21L)))
                .thenReturn(Map.of(21L, List.of(office))).thenReturn(Map.of());

        assertThat(sources.load(SOURCE, 9, List.of(row)).advisor(row).issue()).isNull();
        var lost = sources.load(SOURCE, 9, List.of(row)).advisor(row);
        assertThat(lost.issue()).isEqualTo("INVALID");
        assertThat(lost.assigned().id()).isEqualTo("51");
        serving(staff(51, 9, FacultyPosition.NONE));
        assertThat(sources.load(SOURCE, 9, List.of(row)).advisor(row).issue()).isNull();
    }

    @Test
    void publishedRoundUsesOnlyHistoricalIdentityLookupsEvenIfTheCurrentClassHasChanged() {
        Scope row = scope(21, 71L, 50L, 50L);
        when(students.studentIdentities(Set.of(71L))).thenReturn(Map.of(71L, new StudentIdentity(71, "SV71", "Mai", 22L)));
        when(students.classIdentities(Set.of(21L))).thenReturn(Map.of(21L, new TrainingClass(21, "23KT", "Lớp ghép")));
        when(students.unitIdentities(Set.of(3L))).thenReturn(Map.of(3L, UNIT));
        when(staff.staffIdentities(Set.of(50L))).thenReturn(Map.of(50L, DEAN));

        var facts = sources.load(null, 9, List.of(row));

        assertThat(facts.className(21)).isEqualTo("Lớp ghép");
        assertThat(facts.facultyName(3)).isEqualTo("Kiến trúc");
        assertThat(facts.leader(row).assigned().name()).isEqualTo("Mai");
        assertThat(facts.advisor(row).assigned().code()).isEqualTo("CB50");
        assertThat(facts.leader(row).issue()).isNull();
        assertThat(facts.advisor(row).issue()).isNull();
        assertThat(facts.representative(row).issue()).isNull();
        verify(students).studentIdentities(Set.of(71L));
        verify(students).classIdentities(Set.of(21L));
        verify(students).unitIdentities(Set.of(3L));
        verify(staff).staffIdentities(Set.of(50L));
        verifyNoMoreInteractions(students, staff);
    }

    @Test
    void facultyOnlyLoadSkipsAllClassLeaderAndAdvisorQueries() {
        Scope first = scope(21, 71L, 51L, 50L);
        Scope second = scope(22, 72L, 52L, 50L);
        when(students.unitIdentities(Set.of(3L))).thenReturn(Map.of(3L, UNIT));
        when(staff.staffIdentities(Set.of(50L))).thenReturn(Map.of(50L, DEAN));
        serving(DEAN);

        var facts = sources.loadFaculty(SOURCE, 9, List.of(first, second));

        assertThat(facts.facultyName(3)).isEqualTo("Kiến trúc");
        assertThat(facts.representative(first).assigned().id()).isEqualTo("50");
        assertThat(facts.representative(first).issue()).isNull();
        verify(students).unitIdentities(Set.of(3L));
        verify(staff).findServingStaffByUnitGroup(SOURCE, "199");
        verify(staff).staffIdentities(Set.of(50L));
        verifyNoMoreInteractions(students, staff);
    }

    @Test
    void validatesSavedLeaderAgainstTheResolvedClassWithoutLoadingSourceAssignments() {
        Scope saved = scope(21, 71L, 50L, 50L);
        when(students.findManagingUnitsForClasses(SOURCE, List.of(21L))).thenReturn(List.of(UNIT));
        when(students.semesterStatus(SOURCE, 9)).thenReturn(StudentReferenceSource.SemesterStatus.PRESENT);
        when(students.findClassFacts(SOURCE, 9, List.of(71L))).thenReturn(
                List.of(new StudentClassFacts(71, "SV71", "Mai", null, TRAINING, List.of(COMBINED))));
        when(staff.findAssignedHomeroomTeachers(SOURCE, 9, Set.of(21L))).thenReturn(Map.of());
        serving(DEAN);

        var facts = sources.load(SOURCE, 9, List.of(saved));

        assertThat(facts.leader(saved).issue()).isNull();
        verify(students, never()).findAssignedClassLeaders(eq(SOURCE), anyLong(), anySet());
        verify(students, never()).findClasses(eq(SOURCE), eq(null), anyInt(), anyInt());
    }

    @Test
    void classOnlyLoadSkipsUnitIdentitiesAndRepresentativeStaffIdentityAndCanReuseServingStaff() {
        Scope row = scope(21, 71L, 51L, 50L);
        Staff advisor = staff(51, 3, FacultyPosition.NONE);
        when(students.findManagingUnitsForClasses(SOURCE, List.of(21L))).thenReturn(List.of(UNIT));
        when(students.semesterStatus(SOURCE, 9)).thenReturn(StudentReferenceSource.SemesterStatus.PRESENT);
        when(students.findClassFacts(SOURCE, 9, List.of(71L))).thenReturn(
                List.of(new StudentClassFacts(71, "SV71", "Mai", null, TRAINING, List.of(COMBINED))));
        when(students.classIdentities(Set.of(21L))).thenReturn(Map.of(21L, new TrainingClass(21, "23KT", "Lớp ghép")));
        when(students.studentIdentities(Set.of(71L))).thenReturn(Map.of(71L, new StudentIdentity(71, "SV71", "Mai", 22L)));
        when(staff.staffIdentities(Set.of(51L))).thenReturn(Map.of(51L, advisor));
        when(staff.findAssignedHomeroomTeachers(SOURCE, 9, Set.of(21L))).thenReturn(Map.of(21L, List.of(advisor)));
        serving(DEAN, advisor);

        var facts = sources.loadClass(SOURCE, 9, row);

        assertThat(facts.className(21)).isEqualTo("Lớp ghép");
        assertThat(facts.leader(row).assigned().name()).isEqualTo("Mai");
        assertThat(facts.advisor(row).assigned().id()).isEqualTo("51");
        assertThat(facts.serving().canAdvise(21, 51)).isTrue();
        assertThat(facts.leaders()).containsKey(71L);
        verify(students, never()).unitIdentities(anySet());
        verify(staff).staffIdentities(Set.of(51L));

        var reloaded = sources.loadClass(SOURCE, 9, row, facts.serving());
        assertThat(reloaded.advisor(row).issue()).isNull();
        verify(staff).findServingStaffByUnitGroup(SOURCE, "199");
        verify(staff).findAssignedHomeroomTeachers(SOURCE, 9, Set.of(21L));
    }

    private void serving(Staff... people) {
        when(staff.findServingStaffByUnitGroup(SOURCE, "199"))
                .thenReturn(List.of(people));
    }

    private static Staff staff(long id, long faculty, FacultyPosition position) {
        return new Staff(id, "CB" + id, "Cán bộ " + id, null, faculty, position, true, "199");
    }

    private static Scope scope(long classId, Long leader, Long advisor, Long representative) {
        return new Scope(1, 3, representative, classId + 100, classId, leader, advisor, 10, false, false,
                null, false, false, false, false, false);
    }
}
