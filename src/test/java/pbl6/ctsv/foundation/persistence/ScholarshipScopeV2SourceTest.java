package pbl6.ctsv.foundation.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.foundation.api.FoundationAccess.Failure;
import pbl6.ctsv.foundation.api.ScholarshipScopeSource;
import pbl6.ctsv.foundation.repository.ScholarshipScopeRepository;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** HB04-002/005/006/007/008/011/015. Real provider/mapper; SQL transport is mocked here. */
class ScholarshipScopeV2SourceTest {
    final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    final AcademicSemesterSource semesters = mock(AcademicSemesterSource.class);
    final ScholarshipScopeSource source = new ScholarshipScopeRepository(jdbc, semesters, new ObjectMapper());
    final List<Map<String, Object>> rows = new ArrayList<>();

    @BeforeEach @SuppressWarnings("unchecked") void fixture() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(semesters.findById(21)).thenReturn(Optional.of(semester("2610", true)));
        when(jdbc.query(anyString(), any(RowMapper.class))).thenAnswer(call -> {
            RowMapper<Object> mapper = call.getArgument(1);
            List<Object> mapped = new ArrayList<>();
            for (var values : rows) {
                ResultSet result = mock(ResultSet.class);
                when(result.getLong(anyString())).thenAnswer(c -> ((Number) values.get(c.getArgument(0))).longValue());
                when(result.getBoolean(anyString())).thenAnswer(c -> values.get(c.getArgument(0)));
                when(result.getString(anyString())).thenAnswer(c -> values.get(c.getArgument(0)));
                when(result.getObject(anyString(), any(Class.class))).thenAnswer(c -> values.get(c.getArgument(0)));
                mapped.add(mapper.mapRow(result, mapped.size()));
            }
            return mapped;
        });
    }
    @AfterEach void clear() { TransactionSynchronizationManager.clear(); }

    @Test void legacyLambdaStaysUsableAndNewPathFailsClosedUntilImplemented() {
        ScholarshipScopeSource legacy = id -> new ScholarshipScopeSource.Catalog("old", List.of());
        assertThat(legacy.catalog(21).revision()).isEqualTo("old");
        assertUnavailable(() -> legacy.catalogV2(21));
    }

    @Test void separatesProgramsWithinSameCohortAndNationalMajorAndCountsEachStudentOnce() {
        rows.add(row(1, 10, 20, 30, "2510"));
        rows.add(row(2, 10, 20, 31, "2610"));
        rows.add(row(3, 10, 20, 30, "2610"));
        rows.add(row(4, 11, 21, 40, "2510"));
        var result = source.catalogV2(21);
        assertThat(result.groups()).extracting("cohortId", "nationalMajorId", "programId", "studentCount")
            .containsExactly(tuple(10L, 20L, 30L, 2), tuple(10L, 20L, 31L, 1), tuple(11L, 21L, 40L, 1));
        assertThat(result.groups().getFirst()).satisfies(g -> {
            assertThat(g.nationalMajorCode()).isEqualTo("N20");
            assertThat(g.programCode()).isEqualTo("P30");
            assertThat(g.programName()).isEqualTo("SYN program 30");
            assertThat(g.programType()).isEqualTo("CN");
        });
        assertThat(result.revision()).matches("[A-Za-z0-9_-]{43}");
        assertThatThrownBy(() -> result.groups().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test void excludesFutureAdmissionsBeforeRequiringCohortAndProgramAndIgnoresAbsentStudents() {
        rows.add(row(1, 10, 20, 30, "2610"));
        var future = row(2, 10, 20, 30, "2620");
        future.put("cohort_id", null); future.put("program_id", null); rows.add(future);
        var absent = row(3, 10, 20, 30, null);
        absent.put("student_present", false); absent.put("first_semester_id", null); rows.add(absent);
        assertThat(source.catalogV2(21).groups()).singleElement().satisfies(g -> assertThat(g.studentCount()).isOne());
    }

    @ParameterizedTest @ValueSource(strings = {"cohort_id", "program_id", "national_major_id", "first_semester_id"})
    void requiredIdentityCannotBeSilentlyDropped(String field) {
        var row = row(1, 10, 20, 30, "2610"); row.put(field, null); rows.add(row);
        assertUnavailable(() -> source.catalogV2(21));
    }

    @ParameterizedTest @ValueSource(strings = {"cohort_present", "program_present", "national_major_present", "first_semester_present"})
    void absentReferenceCannotBeSilentlyDropped(String field) {
        var row = row(1, 10, 20, 30, "2610"); row.put(field, false); rows.add(row);
        assertUnavailable(() -> source.catalogV2(21));
    }

    @ParameterizedTest @NullSource @ValueSource(strings = {"unknown", "26", "2611"})
    void admissionSemesterMustHaveCanonicalSourceCode(String code) {
        rows.add(row(1, 10, 20, 30, code));
        assertUnavailable(() -> source.catalogV2(21));
    }

    @ParameterizedTest @NullSource @ValueSource(strings = {"unmapped", "Cử nhân", "0", "cn"})
    void missingOrUnknownProgramTypeIsNullableMetadataRatherThanRosterFilter(String type) {
        var row = row(1, 10, 20, 30, "2610"); row.put("program_type", type); rows.add(row);
        assertThat(source.catalogV2(21).groups()).singleElement().satisfies(g -> {
            assertThat(g.studentCount()).isOne(); assertThat(g.programType()).isNull();
        });
    }

    @Test void knownProgramTypeAndNullableLabelsArePreserved() {
        var row = row(1, 10, 20, 30, "2610"); row.put("program_type", "KS");
        for (String label : List.of("cohort_code", "national_major_code", "national_major_name", "program_code", "program_name")) row.put(label, null);
        rows.add(row);
        assertThat(source.catalogV2(21).groups()).singleElement().satisfies(g -> {
            assertThat(g.programType()).isEqualTo("KS"); assertThat(g.programName()).isNull();
            assertThat(g.nationalMajorName()).isNull(); assertThat(g.cohortCode()).isNull();
        });
    }

    @ParameterizedTest @ValueSource(strings = {"student_id", "student_present", "cohort_id", "cohort_code", "program_id", "program_code", "program_name", "program_type", "national_major_id", "national_major_code", "national_major_name", "first_semester_id", "first_semester_code"})
    void revisionIncludesFullMembershipAndSourceMetadataEvenWhenCountDoesNotChange(String field) {
        var original = row(1, 10, 20, 30, "2510"); rows.add(original);
        String before = source.catalogV2(21).revision();
        Object value = original.get(field);
        original.put(field, value instanceof Long n ? n + 100 : value instanceof Boolean ? false : field.equals("first_semester_code") ? "2610" : value + "-new");
        assertThat(source.catalogV2(21).revision()).isNotEqualTo(before);
    }

    @Test void selectedSemesterVersionAndIdentityArePartOfRevision() {
        rows.add(row(1, 10, 20, 30, "2510"));
        String before = source.catalogV2(21).revision();
        var old = semester("2610", true);
        when(semesters.findById(21)).thenReturn(Optional.of(new AcademicSemesterSource.Semester(21, old.code(), null, null, old.startDate(), null, null, true, new byte[]{2})));
        assertThat(source.catalogV2(21).revision()).isNotEqualTo(before);
    }

    @Test void actualEmptyRosterIsEmptyWhileDatabaseTimeoutIsPropagated() {
        assertThat(source.catalogV2(21).groups()).isEmpty();
        when(jdbc.query(anyString(), any(RowMapper.class))).thenThrow(new QueryTimeoutException("synthetic timeout"));
        assertThatThrownBy(() -> source.catalogV2(21)).isInstanceOf(QueryTimeoutException.class);
    }

    @Test void requiresCallerTransactionBeforeReadingAnything() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
        assertThatThrownBy(() -> source.catalogV2(21)).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(semesters, jdbc);
    }

    @Test void missingSelectedSemesterIs404AndUnavailableSelectedSemesterIs503() {
        when(semesters.findById(21)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> source.catalogV2(21)).isInstanceOfSatisfying(Failure.class, e -> {
            assertThat(e.status()).isEqualTo(404); assertThat(e.code()).isEqualTo("NOT_FOUND");
        });
        when(semesters.findById(21)).thenReturn(Optional.of(semester("2610", false)));
        assertUnavailable(() -> source.catalogV2(21));
        when(semesters.findById(21)).thenReturn(Optional.of(semester("bad", true)));
        assertUnavailable(() -> source.catalogV2(21));
    }

    private static AcademicSemesterSource.Semester semester(String code, boolean present) {
        return new AcademicSemesterSource.Semester(21, code, null, null, LocalDate.of(2026, 9, 1), null, "unverified", present, new byte[]{1});
    }
    private static Map<String, Object> row(long id, long cohort, long major, long program, String firstCode) {
        var values = new HashMap<String, Object>();
        values.put("student_id", id); values.put("student_present", true);
        values.put("cohort_id", cohort); values.put("cohort_code", "K" + cohort); values.put("cohort_present", true);
        values.put("program_id", program); values.put("program_code", "P" + program); values.put("program_name", "SYN program " + program);
        values.put("program_type", "CN"); values.put("program_present", true);
        values.put("national_major_id", major); values.put("national_major_code", "N" + major); values.put("national_major_name", "SYN national major " + major); values.put("national_major_present", true);
        values.put("first_semester_id", 50L); values.put("first_semester_code", firstCode); values.put("first_semester_present", true);
        return values;
    }
    private static void assertUnavailable(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(Failure.class, e -> {
            assertThat(e.status()).isEqualTo(503); assertThat(e.code()).isEqualTo("SCOPE_SOURCE_UNAVAILABLE");
            assertThat(e.field()).isEqualTo("sourceSemesterId");
        });
    }
}
