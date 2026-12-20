package pbl6.ctsv.drl.roster;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.roster.DrlRosterAccess.Round;
import pbl6.ctsv.drl.roster.DrlRosterModels.AdvisorScope;
import pbl6.ctsv.drl.roster.DrlRosterModels.ClassType;
import pbl6.ctsv.drl.roster.DrlRosterModels.Filter;
import pbl6.ctsv.drl.roster.DrlRosterModels.FilterKind;
import pbl6.ctsv.drl.roster.DrlRosterModels.Mode;
import pbl6.ctsv.drl.roster.DrlRosterModels.Option;
import pbl6.ctsv.drl.roster.DrlRosterModels.Role;
import pbl6.ctsv.drl.roster.DrlRosterWrites.Enrollment;
import pbl6.ctsv.drl.roster.DrlRosterWrites.ExistingScopes;
import pbl6.ctsv.drl.roster.DrlRosterWrites.StoredClass;
import pbl6.ctsv.drl.roster.DrlRosterWrites.StoredFaculty;
import pbl6.ctsv.drl.support.DrlProblem;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource.AcademicLoadStatus;
import pbl6.ctsv.foundation.api.StudentReferenceSource.Candidate;
import pbl6.ctsv.foundation.api.StudentReferenceSource.CandidateFilter;
import pbl6.ctsv.foundation.api.StudentReferenceSource.CandidatePage;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ClassStatus;
import pbl6.ctsv.foundation.api.StudentReferenceSource.Classification;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ManagingUnit;
import pbl6.ctsv.foundation.api.StudentReferenceSource.Selection;
import pbl6.ctsv.foundation.api.StudentReferenceSource.TrainingClass;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DrlRosterQueriesTest {
    private static final StudentReferenceSource.ClassCriteria DRL_CLASSES =
            new StudentReferenceSource.ClassCriteria("HT1", "199", null, true);
    private static final Round ROUND = new Round(1, 9, 0, Instant.EPOCH, Instant.EPOCH);
    private static final VerifiedSourceContext SOURCE = new VerifiedSourceContext(1, UUID.randomUUID(), null);
    private static final Filter UNFILTERED = new Filter(null, null, null, null, null);

    @Test
    void allowsOpenRoundBeforeStartAndBeforeCommonDeadlineButRejectsAtExactDeadline() {
        var access = new DrlRosterAccess(mock(JdbcTemplate.class),
                mock(FoundationAuthzPort.class), mock(DrlReferenceData.class),
                mock(StudentReferenceSource.class));
        Instant start = Instant.parse("2026-12-17T01:00:00Z");
        Instant end = Instant.parse("2026-12-18T01:00:00Z");

        assertThat(access.canAdd(new Round(1, 9, 1, end, start.minusNanos(100)))).isTrue();
        assertThat(access.canAdd(new Round(1, 9, 1, end, start))).isTrue();
        assertThat(access.canAdd(new Round(1, 9, 1, end, end.minusNanos(100)))).isTrue();
        assertThat(access.canAdd(new Round(1, 9, 1, end, end))).isFalse();
    }

    @ParameterizedTest
    @CsvSource({
            "NEGATIVE, MULTIPLE_COMBINED, false, false, true, ALREADY_IN_ROUND",
            "POSITIVE, RESOLVED, false, false, true, ALREADY_IN_ROUND",
            "POSITIVE, RESOLVED, false, false, false, ELIGIBLE",
            "NEGATIVE, MULTIPLE_COMBINED, false, false, false, UNAVAILABLE_FOR_ROUND",
            "MULTIPLE, RESOLVED, false, true, false, UNAVAILABLE_FOR_ROUND",
            "MISSING, RESOLVED, false, false, false, UNAVAILABLE_FOR_ROUND",
            "NULL, RESOLVED, false, true, false, UNAVAILABLE_FOR_ROUND",
            "ZERO, MULTIPLE_COMBINED, false, false, false, UNAVAILABLE_FOR_ROUND",
            "POSITIVE, MULTIPLE_COMBINED, false, false, false, UNAVAILABLE_FOR_ROUND",
            "POSITIVE, RESOLVED, false, true, false, UNAVAILABLE_FOR_ROUND",
            "POSITIVE, NO_TRAINING_CLASS, true, false, false, UNAVAILABLE_FOR_ROUND",
            "POSITIVE, RESOLVED, true, false, false, UNAVAILABLE_FOR_ROUND"
    })
    void classifiesEligibleAlreadyInRoundAndUnavailableReasons(
            AcademicLoadStatus academic, ClassStatus placement, boolean missingTraining, boolean missingFaculty,
            boolean marked, String expected) {
        var facts = new Classification(academic, placement, missingTraining, missingFaculty, marked);

        assertThat(DrlRosterSelection.reason(facts).name()).isEqualTo(expected);
    }

    @Test
    void classSelectionUsesTheIntersectionOfItsIdsAndThePreviewFilter() {
        var students = mock(StudentReferenceSource.class);
        var selectionPolicy = new DrlRosterSelection(mock(JdbcTemplate.class), students);
        var sameFacultyCohortAndProgram = new Filter(8L, 3L, 10L, "KS", ClassType.COMBINED);
        var selection = new DrlRosterModels.Selection(Mode.CLASSES_IN_FILTER, sameFacultyCohortAndProgram,
                List.of(2L, 3L, 4L), List.of());
        var intersection = new CandidateFilter(9, 10L, "KS", 8L, Set.of(3L), null, Set.of(), Set.of(),
                new StudentReferenceSource.ClassCriteria("HT1", "199", true, true));
        when(students.select(SOURCE, intersection)).thenReturn(List.of(
                new Selection(12, 3L, 8L, new Classification(AcademicLoadStatus.POSITIVE,
                        ClassStatus.RESOLVED, false, false, false))));

        assertThat(selectionPolicy.resolve(SOURCE, ROUND, selection).eligible()).containsExactly(new Enrollment(12, 3, 8));
    }

    @Test
    void facultyOptionsAndClassTotalsPreserveTheRegularClassConstraint() {
        var students = mock(StudentReferenceSource.class);
        var queries = queries(mock(JdbcTemplate.class), students);
        var regular = new Filter(null, null, 10L, "CN", ClassType.REGULAR);
        var expected = new CandidateFilter(9, 10L, "CN", null, null, null, Set.of(), Set.of(),
                new StudentReferenceSource.ClassCriteria("HT1", "199", false, true));
        var eligible = new Classification(AcademicLoadStatus.POSITIVE, ClassStatus.RESOLVED, false, false, false);
        when(students.select(SOURCE, expected)).thenReturn(List.of(new Selection(12, 3L, 8L, eligible)));
        when(students.unitIdentities(Set.of(8L))).thenReturn(Map.of(8L, new ManagingUnit(8, "KH08", "Khoa 08")));

        var filtered = new Filter(8L, null, 10L, "CN", ClassType.REGULAR);
        assertThat(queries.filters(5, 1, FilterKind.FACULTY, filtered, 0, 20).items())
                .extracting(Option::id).containsExactly("8");
        assertThat(queries.summary(5, 1, regular).classes()).singleElement()
                .satisfies(row -> assertThat(row.eligibleStudentIds()).containsExactly("12"));
    }

    @Test
    void explicitSelectionCountsAbsentIdsWithoutDisclosingPublishedOrMissingRecords() {
        var sql = mock(JdbcTemplate.class);
        doAnswer(invocation -> {
            RowCallbackHandler callback = invocation.getArgument(1);
            var attached = mock(ResultSet.class);
            when(attached.getLong(1)).thenReturn(20L);
            when(attached.getLong(2)).thenReturn(1L);
            callback.processRow(attached);
            var published = mock(ResultSet.class);
            when(published.getLong(1)).thenReturn(30L);
            when(published.getLong(2)).thenReturn(2L);
            callback.processRow(published);
            return null;
        }).when(sql).query(anyString(), any(RowCallbackHandler.class), eq(9L), eq(1L));
        var students = mock(StudentReferenceSource.class);
        var selectionPolicy = new DrlRosterSelection(sql, students);
        var explicit = new DrlRosterModels.Selection(Mode.STUDENTS, null, List.of(), List.of(40L, 30L, 20L, 10L, 10L));
        var expected = new CandidateFilter(9, null, null, null, null, Set.of(10L, 40L), Set.of(), Set.of(),
                DRL_CLASSES);
        when(students.select(SOURCE, expected)).thenReturn(List.of(
                new Selection(10, 3L, 8L, new Classification(AcademicLoadStatus.POSITIVE,
                        ClassStatus.RESOLVED, false, false, false))));

        var result = selectionPolicy.resolve(SOURCE, ROUND, explicit);

        assertThat(result.consideredCount()).isEqualTo(4);
        assertThat(result.eligible()).containsExactly(new Enrollment(10, 3, 8));
        assertThat(result.resolvedStudentIds()).containsExactly(10L, 20L);
        assertThat(result.skippedByReason()).hasSize(2)
                .containsEntry("ALREADY_IN_ROUND", 1L).containsEntry("UNAVAILABLE_FOR_ROUND", 2L);
    }

    @Test
    void previewCountsEligibleAndAlreadyInRoundAcrossEntireFilteredScope() {
        var students = mock(StudentReferenceSource.class);
        var queries = queries(mock(JdbcTemplate.class), students);
        var applied = new CandidateFilter(9, null, null, null, null, null, Set.of(), Set.of(),
                DRL_CLASSES);
        var eligible = new Classification(AcademicLoadStatus.POSITIVE, ClassStatus.RESOLVED, false, false, false);
        var already = new Classification(AcademicLoadStatus.POSITIVE, ClassStatus.RESOLVED, false, false, true);
        when(students.preview(SOURCE, applied, 1, 1)).thenReturn(new CandidatePage(
                List.of(new Candidate(new Selection(4, 3L, 8L, already), "SV04", "Sinh viên 04",
                        3L, null, "CN", BigDecimal.ONE)), 1, 1, 3,
                Map.of(eligible, 2L, already, 1L)));
        when(students.classIdentities(Set.of(3L))).thenReturn(Map.of(3L, new TrainingClass(3, "LT03", "Lớp 03")));
        when(students.unitIdentities(Set.of(8L))).thenReturn(Map.of(8L, new ManagingUnit(8, "KH08", "Khoa 08")));

        var result = queries.preview(5, 1, UNFILTERED, null, 1, 1);

        assertThat(result.page().totalElements()).isEqualTo(3);
        assertThat(result.meta().countsByReason()).hasSize(2).containsAllEntriesOf(
                Map.of("ELIGIBLE", 2L, "ALREADY_IN_ROUND", 1L));
        assertThat(result.items()).singleElement().satisfies(candidate -> {
            assertThat(candidate.reason()).isEqualTo("ALREADY_IN_ROUND");
            assertThat(candidate.facultyName()).isEqualTo("Khoa 08");
        });
    }

    @Test
    void checkRejectsLockedStoredClassConsistentlyWithAdd() {
        var students = mock(StudentReferenceSource.class);
        var writes = mock(DrlRosterWrites.class);
        var queries = queries(mock(JdbcTemplate.class), students, mock(DrlReferenceData.class), writes);
        var applied = new CandidateFilter(9, null, null, null, null, null, Set.of(), Set.of(), DRL_CLASSES);
        var eligible = new Classification(AcademicLoadStatus.POSITIVE, ClassStatus.RESOLVED, false, false, false);
        when(students.select(SOURCE, applied)).thenReturn(List.of(new Selection(5, 3L, 8L, eligible)));
        when(students.classIdentities(Set.of(3L))).thenReturn(Map.of(3L, new TrainingClass(3, "LT03", "Lớp 03")));
        when(students.unitIdentities(Set.of(8L))).thenReturn(Map.of(8L, new ManagingUnit(8, "KH08", "Khoa 08")));
        when(writes.existingScopes(1)).thenReturn(new ExistingScopes(
                Map.of(8L, new StoredFaculty(15, 7L)),
                Map.of(3L, new StoredClass(16, 8, 12L, 28L, true))));

        assertThatThrownBy(() -> queries.check(5, 1, new DrlRosterModels.Selection(Mode.ALL_FILTERED, UNFILTERED, null, null)))
                .isInstanceOf(DrlProblem.class)
                .satisfies(err -> assertThat(((DrlProblem) err).errorCode()).isEqualTo("DRL_CLASS_RESULT_LOCKED"));
    }

    @Test
    void checkReturnsAStoredAssignmentOnceEvenWhenTheScopeHasMultipleNewStudents() {
        var students = mock(StudentReferenceSource.class);
        var writes = mock(DrlRosterWrites.class);
        var queries = queries(mock(JdbcTemplate.class), students, mock(DrlReferenceData.class), writes);
        var applied = new CandidateFilter(9, null, null, null, null, null, Set.of(), Set.of(),
                DRL_CLASSES);
        var eligible = new Classification(AcademicLoadStatus.POSITIVE, ClassStatus.RESOLVED, false, false, false);
        when(students.select(SOURCE, applied)).thenReturn(List.of(
                new Selection(5, 3L, 8L, eligible), new Selection(6, 3L, 8L, eligible)));
        when(students.classIdentities(Set.of(3L))).thenReturn(Map.of(3L, new TrainingClass(3, "LT03", "Lớp 03")));
        when(students.unitIdentities(Set.of(8L))).thenReturn(Map.of(8L, new ManagingUnit(8, "KH08", "Khoa 08")));
        when(writes.existingScopes(1)).thenReturn(new ExistingScopes(
                Map.of(8L, new StoredFaculty(15, 7L)),
                Map.of(3L, new StoredClass(16, 8, 12L, 28L, false))));

        var result = queries.check(5, 1, new DrlRosterModels.Selection(Mode.ALL_FILTERED, UNFILTERED, null, null));

        assertThat(result.eligibleCount()).isEqualTo(2);
        assertThat(result.facultyScopes()).containsExactly(new DrlRosterQueries.FacultyScope("8", "Khoa 08", "15", "7", null));
        assertThat(result.classScopes()).containsExactly(new DrlRosterQueries.ClassScope(
                "3", "Lớp 03", "8", "16", "12", "28", null, null));
    }

    @Test
    void checkRejectsStoredClassWhoseManagingFacultyChangedWithScopeChangedConflict() {
        var students = mock(StudentReferenceSource.class);
        var writes = mock(DrlRosterWrites.class);
        var queries = queries(mock(JdbcTemplate.class), students, mock(DrlReferenceData.class), writes);
        var applied = new CandidateFilter(9, null, null, null, null, null, Set.of(), Set.of(), DRL_CLASSES);
        var eligible = new Classification(AcademicLoadStatus.POSITIVE, ClassStatus.RESOLVED, false, false, false);
        when(students.select(SOURCE, applied)).thenReturn(List.of(new Selection(5, 3L, 99L, eligible)));
        when(writes.existingScopes(1)).thenReturn(new ExistingScopes(
                Map.of(8L, new StoredFaculty(15, 7L)),
                Map.of(3L, new StoredClass(16, 8, 12L, 28L, false))));

        assertThatThrownBy(() -> queries.check(5, 1, new DrlRosterModels.Selection(Mode.ALL_FILTERED, UNFILTERED, null, null)))
                .isInstanceOfSatisfying(DrlProblem.class,
                        problem -> assertThat(problem.errorCode()).isEqualTo("DRL_ROSTER_SCOPE_CHANGED"));
    }

    @Test
    void choicesDoNotReadPersonnelWhenTheClassHasNoEligibleNewStudent() {
        var students = mock(StudentReferenceSource.class);
        var reference = mock(DrlReferenceData.class);
        var queries = queries(mock(JdbcTemplate.class), students, reference, mock(DrlRosterWrites.class));
        var applied = new CandidateFilter(9, null, null, null, Set.of(15L), null, Set.of(), Set.of(),
                DRL_CLASSES);
        var ineligible = new Classification(AcademicLoadStatus.ZERO, ClassStatus.RESOLVED, false, false, false);
        when(students.select(SOURCE, applied)).thenReturn(List.of(new Selection(5, 15L, 8L, ineligible)));

        assertThatThrownBy(() -> queries.choices(5, 1, Role.ADVISOR, 15, AdvisorScope.ALL_FACULTIES, null, 0, 20))
                .isInstanceOf(DrlProblem.class);
        verifyNoInteractions(reference);
    }

    private static DrlRosterQueries queries(JdbcTemplate jdbc, StudentReferenceSource students) {
        return queries(jdbc, students, mock(DrlReferenceData.class), mock(DrlRosterWrites.class));
    }

    private static DrlRosterQueries queries(JdbcTemplate jdbc, StudentReferenceSource students,
                                            DrlReferenceData reference, DrlRosterWrites writes) {
        var access = mock(DrlRosterAccess.class);
        when(access.round(1, false)).thenReturn(ROUND);
        when(access.source()).thenReturn(SOURCE);
        var transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any(TransactionDefinition.class))).thenAnswer(call -> new SimpleTransactionStatus());
        return new DrlRosterQueries(new DrlRosterSelection(jdbc, students), transactions, access, students,
                new DrlPeopleOptions(reference, students, jdbc), writes, reference);
    }
}
