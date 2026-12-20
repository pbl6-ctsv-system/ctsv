package pbl6.ctsv.drl.service.roster;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.drl.exception.DrlProblem.ErrorLocation;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.reference.DrlReferenceData.AssignmentStaff;
import pbl6.ctsv.drl.reference.DrlReferenceData.EvaluationClass;
import pbl6.ctsv.drl.reference.DrlReferenceData.EvaluationClassBatch;
import pbl6.ctsv.drl.reference.DrlReferenceData.EvaluationClassStatus;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.service.roster.DrlAssignmentValidator.ClassPeople;
import pbl6.ctsv.drl.service.roster.DrlAssignmentValidator.FacultyPerson;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.StaffReferenceSource.FacultyPosition;
import pbl6.ctsv.foundation.api.StaffReferenceSource.Staff;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ClassReference;
import pbl6.ctsv.foundation.api.StudentReferenceSource.SemesterStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/** Direct unit tests for the shared DRL-104 / DRL-105 assignment validator. */
class DrlAssignmentValidatorTest {
    private static final VerifiedSourceContext SOURCE = new VerifiedSourceContext(1, UUID.randomUUID(), null);
    private final DrlReferenceData references = mock(DrlReferenceData.class);
    private final DrlAssignmentValidator validator = new DrlAssignmentValidator(references);

    @Test
    void acceptsValidLeaderSourceAdvisorOutsideGroup199AndFacultyRepresentative() {
        var cls = new ClassReference(101, "22T1", "Lớp 22T1", null);
        when(references.findEvaluationClasses(SOURCE, 2520, List.of(501L)))
                .thenReturn(new EvaluationClassBatch(SemesterStatus.PRESENT,
                        Map.of(501L, resolvedStudent(501L, cls))));
        var facultyRep = new Staff(901, "CB901", "Trưởng Khoa", null, 10L, FacultyPosition.TRUONG_KHOA, true, "199");
        var sourceAdvisorOutside199 = new Staff(801, "CB801", "GVCN Phòng", null, 99L, FacultyPosition.NONE, true, "120");
        when(references.assignmentStaff(SOURCE, 2520, Set.of(101L)))
                .thenReturn(new AssignmentStaff(Map.of(901L, facultyRep),
                        Map.of(101L, List.of(sourceAdvisorOutside199))));

        assertThatCode(() -> validator.requireValid(SOURCE, 2520, true,
                List.of(new ClassPeople(101, 501L, 801L)),
                List.of(new FacultyPerson(10, 901L))))
                .doesNotThrowAnyException();
    }

    @Test
    void reportsRequiredFieldsWithBatchPrefixesWhenCompleteIsRequired() {
        assertThatThrownBy(() -> validator.requireValid(SOURCE, 2520, true,
                List.of(new ClassPeople(101, null, null)),
                List.of(new FacultyPerson(10, null))))
                .isInstanceOf(DrlProblem.class)
                .satisfies(error -> {
                    var problem = (DrlProblem) error;
                    assertThat(problem.errorCode()).isEqualTo("DRL_ROSTER_ASSIGNMENT_REQUIRED");
                    assertThat(problem.errors()).extracting(ErrorLocation::field).containsExactly(
                            "classAssignments.101.leaderStudentId",
                            "classAssignments.101.advisorStaffId",
                            "facultyAssignments.10.representativeStaffId");
                });
    }

    @Test
    void rejectsWrongClassLeaderWrongFacultyOrNonLeaderRepAndInactiveStaff() {
        var otherClass = new ClassReference(202, "22T2", "Lớp 22T2", null);
        when(references.findEvaluationClasses(SOURCE, 2520, List.of(501L)))
                .thenReturn(new EvaluationClassBatch(SemesterStatus.PRESENT,
                        Map.of(501L, resolvedStudent(501L, otherClass))));
        var wrongUnitRep = new Staff(902, "CB902", "Trưởng Khoa Khác", null, 20L, FacultyPosition.TRUONG_KHOA, true, "199");
        var nonLeaderRep = new Staff(903, "CB903", "Giảng Viên", null, 10L, FacultyPosition.NONE, true, "199");
        var inactiveRep = new Staff(904, "CB904", "Đã Nghỉ", null, 10L, FacultyPosition.PHO_TRUONG_KHOA, false, "199");
        var otherClassAdvisor = new Staff(801, "CB801", "GVCN Lớp Khác", null, 99L, FacultyPosition.NONE, true, "120");
        when(references.assignmentStaff(SOURCE, 2520, Set.of(101L)))
                .thenReturn(new AssignmentStaff(
                        Map.of(902L, wrongUnitRep, 903L, nonLeaderRep, 904L, inactiveRep),
                        Map.of(202L, List.of(otherClassAdvisor))));

        assertThatThrownBy(() -> validator.requireValid(SOURCE, 2520, false,
                List.of(new ClassPeople(101, 501L, 801L)),
                List.of(new FacultyPerson(10, 902L), new FacultyPerson(10, 903L), new FacultyPerson(10, 904L))))
                .isInstanceOf(DrlProblem.class)
                .satisfies(error -> {
                    var problem = (DrlProblem) error;
                    assertThat(problem.errorCode()).isEqualTo("DRL_ROSTER_ASSIGNMENT_INVALID");
                    assertThat(problem.errors()).extracting(ErrorLocation::field).containsExactly(
                            "classAssignments.101.leaderStudentId",
                            "classAssignments.101.advisorStaffId",
                            "facultyAssignments.10.representativeStaffId",
                            "facultyAssignments.10.representativeStaffId",
                            "facultyAssignments.10.representativeStaffId");
                });
    }

    @Test
    void requireValidEditOmitsBatchPrefixesAndAllowsNullFields() {
        var otherClass = new ClassReference(202, "22T2", "Lớp 22T2", null);
        when(references.findEvaluationClasses(SOURCE, 2520, List.of(501L)))
                .thenReturn(new EvaluationClassBatch(SemesterStatus.PRESENT,
                        Map.of(501L, resolvedStudent(501L, otherClass))));

        assertThatCode(() -> validator.requireValidEdit(SOURCE, 2520,
                List.of(new ClassPeople(101, null, null)),
                List.of(new FacultyPerson(10, null))))
                .doesNotThrowAnyException();

        assertThatThrownBy(() -> validator.requireValidEdit(SOURCE, 2520,
                List.of(new ClassPeople(101, 501L, null)), List.of()))
                .isInstanceOf(DrlProblem.class)
                .satisfies(error -> assertThat(((DrlProblem) error).errors())
                        .extracting(ErrorLocation::field).containsExactly("leaderStudentId"));
    }

    @Test
    void validatesAdvisorOnlyAndRepresentativeOnlyStaffPathsIndependently() {
        var advisor = new Staff(801, "CB801", "GVCN Khoa", null, 10L, FacultyPosition.NONE, true, "199");
        var facultyRep = new Staff(901, "CB901", "Trưởng Khoa", null, 10L, FacultyPosition.TRUONG_KHOA, true, "199");
        when(references.assignmentStaff(SOURCE, 2520, Set.of(101L)))
                .thenReturn(new AssignmentStaff(Map.of(801L, advisor), Map.of()));
        when(references.assignmentStaff(SOURCE, 2520, Set.of()))
                .thenReturn(new AssignmentStaff(Map.of(901L, facultyRep), Map.of()));

        assertThatCode(() -> validator.requireValidEdit(SOURCE, 2520,
                List.of(new ClassPeople(101, null, 801L)), List.of()))
                .doesNotThrowAnyException();
        assertThatCode(() -> validator.requireValidEdit(SOURCE, 2520,
                List.of(), List.of(new FacultyPerson(10, 901L))))
                .doesNotThrowAnyException();

        assertThatThrownBy(() -> validator.requireValidEdit(SOURCE, 2520,
                List.of(new ClassPeople(101, null, 999L)), List.of()))
                .isInstanceOf(DrlProblem.class)
                .satisfies(error -> assertThat(((DrlProblem) error).errors())
                        .extracting(ErrorLocation::field).containsExactly("advisorStaffId"));
        assertThatThrownBy(() -> validator.requireValidEdit(SOURCE, 2520,
                List.of(), List.of(new FacultyPerson(10, 999L))))
                .isInstanceOf(DrlProblem.class)
                .satisfies(error -> assertThat(((DrlProblem) error).errors())
                        .extracting(ErrorLocation::field).containsExactly("representativeStaffId"));
    }

    @Test
    void assignmentStaffUniqueDeanRequiresExactlyOnePresentDeanInThatFaculty() {
        var deanA = new Staff(1, "TK1", "Trưởng khoa A", null, 10L, FacultyPosition.TRUONG_KHOA, true, "199");
        var deputyA = new Staff(2, "PTK1", "Phó khoa A", null, 10L, FacultyPosition.PHO_TRUONG_KHOA, true, "199");
        var inactiveDeanA = new Staff(3, "TK2", "Trưởng khoa nghỉ", null, 10L, FacultyPosition.TRUONG_KHOA, false, "199");
        var deanB1 = new Staff(4, "TK3", "Trưởng khoa B1", null, 20L, FacultyPosition.TRUONG_KHOA, true, "199");
        var deanB2 = new Staff(5, "TK4", "Trưởng khoa B2", null, 20L, FacultyPosition.TRUONG_KHOA, true, "199");
        var staff = new AssignmentStaff(Map.of(
                1L, deanA, 2L, deputyA, 3L, inactiveDeanA, 4L, deanB1, 5L, deanB2), Map.of());

        assertThat(AssignmentStaff.EMPTY.uniqueDean(10L)).isNull();
        assertThat(staff.uniqueDean(10L)).isEqualTo(deanA);
        assertThat(staff.uniqueDean(20L)).isNull();
        assertThat(staff.uniqueDean(30L)).isNull();
    }

    @Test
    void preloadedOverloadsSkipRedundantQueriesAndStillVerifyMissingLeaders() {
        var cls = new ClassReference(101, "22T1", "Lớp 22T1", null);
        var other = new ClassReference(202, "22T2", "Lớp 22T2", null);
        var rep = new Staff(901, "CB901", "Trưởng Khoa", null, 10L, FacultyPosition.TRUONG_KHOA, true, "199");
        var advisor = new Staff(801, "CB801", "GVCN", null, 99L, FacultyPosition.NONE, true, "120");
        var preloadedStaff = new AssignmentStaff(Map.of(901L, rep), Map.of(101L, List.of(advisor)));
        var preloadedLeaders = Map.of(501L, resolvedStudent(501L, cls));

        assertThatCode(() -> validator.requireValid(SOURCE, 2520, true,
                List.of(new ClassPeople(101, 501L, 801L)),
                List.of(new FacultyPerson(10, 901L)),
                preloadedStaff, preloadedLeaders))
                .doesNotThrowAnyException();
        verifyNoInteractions(references);

        when(references.findEvaluationClasses(SOURCE, 2520, List.of(502L)))
                .thenReturn(new EvaluationClassBatch(SemesterStatus.PRESENT,
                        Map.of(502L, resolvedStudent(502L, other))));
        assertThatThrownBy(() -> validator.requireValidEdit(SOURCE, 2520,
                List.of(new ClassPeople(101, 502L, 801L)), List.of(),
                preloadedStaff, preloadedLeaders))
                .isInstanceOf(DrlProblem.class)
                .satisfies(error -> assertThat(((DrlProblem) error).errors())
                        .extracting(ErrorLocation::field).containsExactly("leaderStudentId"));
        verify(references).findEvaluationClasses(SOURCE, 2520, List.of(502L));
        verifyNoMoreInteractions(references);
    }

    private static EvaluationClass resolvedStudent(long id, ClassReference evaluationClass) {
        return new EvaluationClass(id, "MSSV-" + id, "SV " + id, null, evaluationClass, evaluationClass,
                EvaluationClassStatus.RESOLVED);
    }
}
