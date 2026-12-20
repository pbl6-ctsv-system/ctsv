package pbl6.ctsv.drl.sync;

import org.junit.jupiter.api.Tag;
import pbl6.ctsv.drl.fixture.DrlJpaSqlConfiguration;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurationPackages;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.reference.DrlReferenceData.EvaluationClass;
import pbl6.ctsv.drl.reference.DrlReferenceData.EvaluationClassStatus;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StaffReferenceSource.FacultyPosition;
import pbl6.ctsv.foundation.api.StaffReferenceSource.Staff;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource.AcademicLoadStatus;
import pbl6.ctsv.foundation.api.StudentReferenceSource.CandidateFilter;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ClassStatus;
import pbl6.ctsv.foundation.sync.SisProviderHarness;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.summingLong;
import static org.assertj.core.api.Assertions.assertThat;

/** Q13 on the synthetic SIS export. Numeric literals are source IDs, never assumed to be CTSV PKs. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Tag("drl-sync")
class DrlSourceTraceIT {
    private final AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
    private SisProviderHarness.Trace trace;
    private TransactionTemplate tx;
    private DrlReferenceData references;
    private StudentReferenceSource students;
    private StaffReferenceSource staff;

    @BeforeAll
    void synchronizeAndConnect(@TempDir Path temp) throws Exception {
        assertThat(DrlReferenceData.REQUIRED_RESOURCES).hasSize(15);
        Path csvDir = DrlTraceFixtures.prepare(temp);
        trace = SisProviderHarness.synchronize(DrlReferenceData.REQUIRED_RESOURCES, csvDir);
        assertThat(trace.jdbc().queryForObject("""
                SELECT COUNT(*) FROM dbo.can_bo WHERE he_thong_nguon_id = ? AND dang_hien_dien_nguon = 1
                """, Integer.class, trace.sourceId())).isEqualTo(223);
        TestPropertyValues.of("spring.jpa.hibernate.ddl-auto=validate", "spring.jpa.open-in-view=false").applyTo(context);
        AutoConfigurationPackages.register(context, "pbl6.ctsv");
        context.registerBean(DataSource.class, () -> trace.jdbc().getDataSource());
        context.register(DrlJpaSqlConfiguration.class);
        context.refresh();
        tx = new TransactionTemplate(context.getBean(JpaTransactionManager.class));
        students = trace.students();
        staff = trace.staff();
        references = new DrlReferenceData(students, staff, trace.port());
    }

    @AfterAll
    void close() {
        context.close();
    }

    private void read(Consumer<VerifiedSourceContext> assertions) {
        tx.executeWithoutResult(status -> {
            var snapshot = references.openSnapshot();
            assertThat(snapshot.sourceEpoch()).isEqualTo(trace.epoch());
            assertions.accept(snapshot);
        });
    }

    private long term(int id) {
        return trace.local("plans", id);
    }

    private long student(int id) {
        return trace.local("students", id);
    }

    private long group(int id) {
        return trace.local("classes", id);
    }

    private long employee(int id) {
        return trace.local("staff", id);
    }

    @Test
    void distinguishesCohortProgramAndAcademicFactsWithoutInferringMissingValues() {
        read(snapshot -> {
            var ids = List.of(student(1), student(10), student(1226), student(7340));
            var facts = students.findStudents(snapshot, term(1), ids);
            var first = facts.get(student(1));
            assertThat(first.cohort().id()).isEqualTo(trace.local("cohorts", 1));
            assertThat(first.cohort().admissionYear()).isEqualTo("2020");
            assertThat(first.program().id()).isEqualTo(trace.local("programs", 7));
            assertThat(first.program().curriculumType()).isEqualTo("KS");
            assertThat(first.academicLoad().status()).isEqualTo(AcademicLoadStatus.POSITIVE);
            assertThat(facts.get(student(10)).academicLoad().status()).isEqualTo(AcademicLoadStatus.NULL);
            assertThat(facts.get(student(1226)).academicLoad().status()).isEqualTo(AcademicLoadStatus.MISSING);
            assertThat(facts.get(student(1226)).program().curriculumType()).isNull();
            assertThat(facts.get(student(7340)).cohort()).isNull();

            var second = students.findStudents(snapshot, term(2), List.of(student(7347), student(7350)));
            assertThat(second.get(student(7347)).academicLoad().status()).isEqualTo(AcademicLoadStatus.ZERO);
            assertThat(second.get(student(7350)).academicLoad().status()).isEqualTo(AcademicLoadStatus.MULTIPLE);
            assertThat(second.get(student(7350)).academicLoad().registeredCourseLoad()).isNull();
        });
    }

    @Test
    void previewCountsAllStudentsAcrossThreeTermsIncludingMissingAndConflictingFacts() {
        read(snapshot -> {
            var combined = Set.of(group(61), group(122), group(123), group(124), group(210), group(211), group(227));
            for (int number = 1; number <= 3; number++) {
                var filter = new CandidateFilter(term(number), null, null, null, null, null, Set.of(), Set.of());
                var page = students.preview(snapshot, filter, 0, 10);
                assertThat(page.totalElements()).isEqualTo(7354);
                var selections = students.select(snapshot, filter);
                assertThat(selections).hasSize(7354);
                long resolvedCombined = selections.stream().map(StudentReferenceSource.Selection::evaluationClassId)
                        .filter(id -> id != null && combined.contains(id)).count();
                // Term 2 has 80 rows, including two students with two conflicting classes each.
                assertThat(resolvedCombined).isEqualTo(List.of(112L, 76L, 66L).get(number - 1));
                var counts = page.counts().entrySet().stream().collect(groupingBy(
                        entry -> entry.getKey().academic(), summingLong(Map.Entry::getValue)));
                assertThat(counts.get(AcademicLoadStatus.POSITIVE)).isEqualTo(List.of(5645L, 5493L, 1681L).get(number - 1));
                assertThat(counts.get(AcademicLoadStatus.NULL)).isEqualTo(List.of(213L, 361L, 5225L).get(number - 1));
                assertThat(counts.get(AcademicLoadStatus.MISSING)).isEqualTo(List.of(1496L, 1498L, 448L).get(number - 1));
                assertThat(counts.getOrDefault(AcademicLoadStatus.MULTIPLE, 0L)).isEqualTo(number == 2 ? 1 : 0);
                assertThat(counts.getOrDefault(AcademicLoadStatus.ZERO, 0L)).isEqualTo(number == 2 ? 1 : 0);
                var classes = page.counts().entrySet().stream().collect(groupingBy(
                        entry -> entry.getKey().placement(), summingLong(Map.Entry::getValue)));
                assertThat(classes.get(ClassStatus.NO_TRAINING_CLASS)).isEqualTo(2);
                assertThat(classes.getOrDefault(ClassStatus.MULTIPLE_COMBINED, 0L)).isEqualTo(number == 2 ? 2 : 0);
            }
        });
    }

    @Test
    void semesterControlsCombinedClassAndConflictsOnlyBlockTheAffectedStudents() {
        read(snapshot -> {
            var ids = List.of(student(79), student(1786), student(7338), student(7353), student(7354));
            var second = references.findEvaluationClasses(snapshot, term(2), ids).students();
            assertThat(second.get(student(79)).trainingClass().id()).isEqualTo(group(11));
            assertThat(second.get(student(79)).evaluationClass().id()).isEqualTo(group(61));
            assertThat(second.get(student(7338)).status()).isEqualTo(EvaluationClassStatus.NO_TRAINING_CLASS);
            for (long id : List.of(student(7353), student(7354))) {
                assertThat(second.get(id).status()).isEqualTo(EvaluationClassStatus.NEEDS_VERIFICATION);
                assertThat(second.get(id).evaluationClass()).isNull();
            }
            var roster = references.findClassRoster(snapshot, term(2), group(61));
            assertThat(roster.members().stream().map(EvaluationClass::studentId).toList())
                    .contains(student(79)).doesNotContain(student(7353), student(7354));
            assertThat(roster.studentsNeedingVerification().stream().map(EvaluationClass::studentId).toList())
                    .containsExactlyInAnyOrder(student(7353), student(7354));
            var third = references.findEvaluationClasses(snapshot, term(3), ids).students();
            assertThat(third.get(student(79)).evaluationClass().id()).isEqualTo(group(11));
            assertThat(third.get(student(1786)).trainingClass().id()).isEqualTo(group(67));
            assertThat(third.get(student(1786)).evaluationClass().id()).isEqualTo(group(122));
            assertThat(third.get(student(7353)).evaluationClass().id()).isEqualTo(group(212));
        });
    }

    @Test
    void leadersRequireOneLtForTheActualEvaluationClassAndTerm() {
        read(snapshot -> {
            var suggestions = references.findSuggestedClassLeaderDetails(snapshot, term(1),
                    Set.of(group(2), group(11), group(122)));
            assertThat(suggestions).containsOnlyKeys(group(2), group(122));
            assertThat(suggestions.get(group(2)).studentId()).isEqualTo(student(10));
            assertThat(suggestions.get(group(122)).studentId()).isEqualTo(student(1786));
            var ambiguous = Set.of(group(212), group(2));
            var assignments = students.findAssignedClassLeaders(snapshot, term(2), ambiguous);
            assertThat(assignments.getOrDefault(group(212), List.of())).isEmpty();
            assertThat(assignments.get(group(2))).containsExactlyInAnyOrder(student(4), student(5));
            assertThat(references.findSuggestedClassLeaderDetails(snapshot, term(2), ambiguous)).isEmpty();
        });
    }

    @Test
    void sourceTeacherCanBelongToAnotherUnitForTheAssignedClassAndSemester() {
        read(snapshot -> {
            long semester = term(1);
            var assigned = staff.findAssignedHomeroomTeachers(snapshot, semester,
                    Set.of(group(26), group(62), group(91)));
            assertThat(assigned.get(group(91)).stream().map(Staff::id).toList()).containsExactly(employee(211));
            assertThat(assigned.get(group(91)).getFirst().employingUnitId()).isEqualTo(trace.local("units", 21));
            assertThat(students.findManagingUnitsForClasses(snapshot, List.of(group(91))).getFirst().id())
                    .isEqualTo(trace.local("units", 2));
            var people = references.assignmentStaff(snapshot, semester,
                    Set.of(group(26), group(62), group(91), group(156)));
            assertThat(people.uniqueAdvisor(group(91)).id()).isEqualTo(employee(211));
            // An inactive unit and a missing HoSoGVCNID (despite a current advisor) cannot supply a teacher.
            assertThat(assigned).doesNotContainKeys(group(26), group(62));
            assertThat(people.uniqueAdvisor(group(26))).isNull();
            assertThat(people.uniqueAdvisor(group(62))).isNull();
            // CVHT_GV 128 has two distinct staff IDs: advisor 129, homeroom teacher 117.
            var teacher = people.uniqueAdvisor(group(156));
            assertThat(teacher.id()).isEqualTo(employee(117));
            assertThat(teacher.position()).isEqualTo(FacultyPosition.NONE);
        });
    }

    @Test
    void servingCandidatesAndRepresentativesUseTheManagingFaculty() {
        read(snapshot -> {
            long faculty = trace.local("units", 1);
            var replacements = references.findHomeroomReplacementCandidates(snapshot, group(11), null);
            assertThat(replacements.stream().map(Staff::employingUnitId).distinct().toList()).containsExactly(faculty);
            assertThat(replacements.stream().map(Staff::id).toList()).hasSize(31).contains(employee(4))
                    .doesNotContain(employee(212), employee(223), employee(211));
            assertThat(staff.findServingStaff(snapshot, Set.of(faculty), Set.of(FacultyPosition.TRUONG_KHOA)))
                    .extracting(Staff::id)
                    .containsExactly(employee(10));
            assertThat(references.findFacultyRepresentatives(snapshot, faculty).stream().map(Staff::id).toList())
                    .containsExactlyInAnyOrder(employee(10), employee(22));
            assertThat(staff.findServingStaff(snapshot, Set.of(trace.local("units", 13), trace.local("units", 18)),
                    EnumSet.allOf(FacultyPosition.class))).isEmpty();
        });
    }

    @Test
    void attachedIdentitiesIncludeAnInitiallyInactiveUnitWithoutASnapshot() {
        long unit = trace.local("units", 18);
        long teacher = employee(210);
        long member = student(79);
        long training = group(11);
        long evaluation = group(61);
        tx.executeWithoutResult(status -> {
            assertThat(students.unitIdentities(Set.of(unit)).keySet()).containsExactly(unit);
            assertThat(staff.staffIdentities(Set.of(teacher)).get(teacher).employingUnitId()).isEqualTo(unit);
            assertThat(students.studentIdentities(Set.of(member)).get(member).trainingClassId()).isEqualTo(training);
            assertThat(students.classIdentities(Set.of(evaluation)).keySet()).containsExactly(evaluation);
        });
    }
}
