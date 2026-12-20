package pbl6.ctsv.drl.roster;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlManagementWebFixture;
import pbl6.ctsv.drl.fixture.DrlManagementWebFixture.OpenWindow;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.roster.DrlRosterTestSupport.Counts;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource.AcademicLoadStatus;
import pbl6.ctsv.foundation.api.StudentReferenceSource.Candidate;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ClassStatus;
import pbl6.ctsv.foundation.api.StudentReferenceSource.Classification;
import pbl6.ctsv.foundation.api.StudentReferenceSource.Selection;
import pbl6.ctsv.foundation.api.StudentReferenceSource.SemesterStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.drl.fixture.DrlFormWebFixture.as;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.ACCESS;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.JSON;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.MANAGE;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.REPLAYED;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.SNAPSHOT;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.STAFF;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.STUDENTS;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.SYNC;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.add;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.assign;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.assignable;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.candidate;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.candidateSource;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.command;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.createStudent;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.eligible;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.fixtures;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.insertRound;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.jdbc;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.leaderFacts;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.manager;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.mvc;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.path;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.publish;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.receipt;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.requireGateFailure;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.seed;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.staffFor;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.storedLeaders;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.students;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.submit;
import static pbl6.ctsv.drl.roster.DrlRosterTestSupport.ballotClasses;
import static pbl6.ctsv.drl.roster.DrlRosterTestSupport.ballotStudents;
import static pbl6.ctsv.drl.roster.DrlRosterTestSupport.counts;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;
import static pbl6.ctsv.foundation.api.StudentReferenceSource.AcademicLoadStatus.POSITIVE;

/** Real HTTP adapter and SQL Server IT for DRL roster filtering, preview, check, assignment, and lifecycle rules. */
@Tag("drl-sql")
class DrlRosterApiIT {
    @BeforeAll
    static void start() throws Exception {
        DrlManagementWebFixture.start();
    }

    @BeforeEach
    void resetSourceAndPermissions() {
        DrlManagementWebFixture.resetSourceAndPermissions();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/tong-hop", "/tong-hop-lop?compact=true", "?studentOnly=true&keyword=absent"})
    void grantRevokedDuringLabelLookupWithholdsRosterAndTag(String endpoint) throws Exception {
        long actor = manager();
        var fixture = seed(false, OpenWindow.ACTIVE);
        var classroom = fixture.classroom();
        candidateSource(fixture, List.of(eligible(fixture.first(), classroom), eligible(fixture.second(), classroom)));
        add(actor, fixture.round(), UUID.randomUUID(), students(fixture.first())).andExpect(status().isOk());

        var revoked = new AtomicBoolean();
        when(ACCESS.checkManagement(actor, DRL, MANAGE)).thenAnswer(call -> revoked.get()
                ? AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED)
                : AuthorizationDecision.allow());
        if (endpoint.startsWith("?studentOnly")) {
            when(STUDENTS.studentIdentities(anySet())).thenAnswer(call -> {
                revoked.set(true);
                return Map.of();
            });
        } else {
            when(STUDENTS.classIdentities(anySet())).thenAnswer(call -> {
                revoked.set(true);
                return Map.of(classroom.id(), new StudentReferenceSource.TrainingClass(classroom.id(), "A", "Lớp A"));
            });
        }
        mvc.perform(as(actor, get(path(fixture.round()) + endpoint)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PERMISSION_REVOKED_OR_CHANGED"))
                .andExpect(jsonPath("$.items").doesNotExist()).andExpect(jsonPath("$.groups").doesNotExist())
                .andExpect(header().doesNotExist(HttpHeaders.ETAG));
        assertThat(revoked).isTrue();
    }

    @Test
    void compactIndexSplitsAClassByStudentFactsAndExcludesAlreadyAttachedIds() throws Exception {
        var fixture = seed(false, OpenWindow.ACTIVE);
        long actor = manager();
        var classroom = fixture.classroom();
        var first = fixture.first();
        var second = fixture.second();
        candidateSource(fixture, List.of(eligible(first, classroom), eligible(second, classroom)));
        var training = new StudentReferenceSource.TrainingClass(classroom.id(), "ABC", "Lớp ABC");
        var cohort = new StudentReferenceSource.Cohort(17, "24", "2024", true);
        var program = new StudentReferenceSource.Program(101, "KS1", "Kỹ sư", "KS");
        when(STUDENTS.findStudents(eq(SNAPSHOT), eq(fixture.semester()), anyList()))
                .thenReturn(Map.of(first, new StudentReferenceSource.Student(first, "A", "First", null, true,
                                training, cohort, program, null),
                        second, new StudentReferenceSource.Student(second, "B", "Second", null, true,
                                training, null, null, null)));
        var lead = leaderFacts(first, classroom);
        var combined = new StudentReferenceSource.StudentClassFacts(first, "A", "First", null,
                lead.trainingClass(), List.of(lead.trainingClass()));
        when(STUDENTS.findClassFacts(eq(SNAPSHOT), eq(fixture.semester()), anyList()))
                .thenReturn(List.of(combined, leaderFacts(second, classroom)));
        String url = path(fixture.round()) + "/tong-hop-lop";
        mvc.perform(as(actor, get(url).param("compact", "true")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.groups", hasSize(2)))
                .andExpect(jsonPath("$.groups[?(@.cohortCode=='24')].classType", contains("COMBINED")))
                .andExpect(jsonPath("$.groups[?(@.cohortCode=='24')].curriculumType", contains("KS")))
                .andExpect(jsonPath("$.groups[?(@.classType=='REGULAR')].curriculumType", contains("UNSPECIFIED")))
                .andExpect(jsonPath("$..studentName").doesNotExist());
        add(actor, fixture.round(), UUID.randomUUID(), students(first)).andExpect(status().isOk());
        mvc.perform(as(actor, get(url).param("compact", "true")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.groups", hasSize(1)))
                .andExpect(jsonPath("$.groups[0].studentIds", contains(Long.toString(second))))
                .andExpect(jsonPath("$.groups[0].ballotIds", hasSize(0)));
        mvc.perform(as(actor, get(url).param("compact", "true").param("cohortId", "17")))
                .andExpect(status().isBadRequest());
        mvc.perform(as(Long.MAX_VALUE, get(url).param("compact", "true"))).andExpect(status().isForbidden());
        requireGateFailure("SYNC_DATA_INCONSISTENT");
        mvc.perform(as(actor, get(path(fixture.round()) + "/tong-hop")))
                .andExpect(status().isOk()).andExpect(header().doesNotExist(HttpHeaders.ETAG))
                .andExpect(jsonPath("$.groups", hasSize(1)))
                .andExpect(jsonPath("$.groups[0].studentIds", contains(Long.toString(first))))
                .andExpect(jsonPath("$.groups[0].ballotIds", hasSize(1)))
                .andExpect(jsonPath("$.groups[0].cohortCode").value("24"))
                .andExpect(jsonPath("$.groups[0].curriculumType").value("KS"))
                .andExpect(jsonPath("$.groups[0].classType").value("COMBINED"))
                .andExpect(jsonPath("$..studentName").doesNotExist());
        mvc.perform(as(actor, get(path(fixture.round()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].cohortCode").value("24"))
                .andExpect(jsonPath("$.items[0].trainingClassName").value("Lớp synthetic"))
                .andExpect(jsonPath("$.items[0].confirmed").doesNotExist());
    }

    @Test
    void openCheckOffersUniqueSourceAssignmentsWithoutWritingThem() throws Exception {
        var fixture = seed(true, OpenWindow.ACTIVE);
        long actor = manager();
        var classroom = fixture.classroom();
        candidateSource(fixture, List.of(eligible(fixture.first(), classroom)));
        assignable(fixture);
        when(STUDENTS.findAssignedClassLeaders(SNAPSHOT, fixture.semester(), Set.of(classroom.id())))
                .thenReturn(Map.of(classroom.id(), List.of(fixture.leader())));
        when(STAFF.findAssignedHomeroomTeachers(SNAPSHOT, fixture.semester(), Set.of(classroom.id())))
                .thenReturn(Map.of(classroom.id(), List.of(staffFor(classroom).getFirst())));
        String url = path(fixture.round());
        var payload = command(students(fixture.first()));
        mvc.perform(as(actor, post(url + "/kiem-tra").contentType(MediaType.APPLICATION_JSON)
                        .content(payload.toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.classScopes[0].suggestedLeader.id").value(Long.toString(fixture.leader())))
                .andExpect(jsonPath("$.classScopes[0].suggestedAdvisor.sourceAssigned").value(true))
                .andExpect(jsonPath("$.facultyScopes[0].suggestedRepresentative.id")
                        .value(Long.toString(classroom.representative())))
                .andExpect(jsonPath("$.classScopes[0].leaderStudentId").doesNotExist());
        assertThat(counts(fixture.round())).isEqualTo(Counts.EMPTY);
        assign(payload, classroom, fixture.leader());
        submit(actor, fixture.round(), UUID.randomUUID(), payload).andExpect(status().isOk());
        mvc.perform(as(actor, get(url + "/tong-hop"))).andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.ETAG));
        mvc.perform(as(actor, get(url))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].confirmed").value(false));
    }

    @Test
    void rosterSummaryExcludesIneligibleStudentsAndExplicitCheckBlocksThemWithUnavailableReason() throws Exception {
        var fixture = seed(false, OpenWindow.ACTIVE);
        long actor = manager();
        var classroom = fixture.classroom();
        var other = fixture.otherClassroom();
        long third = createStudent(other);
        long fourth = createStudent(other);
        long fifth = createStudent(other);
        long sixth = createStudent(other);
        var marked = eligible(fixture.first(), classroom);
        candidateSource(fixture, List.of(marked, eligible(fixture.second(), classroom),
                candidate(third, classroom, AcademicLoadStatus.ZERO, ClassStatus.RESOLVED, "CN"),
                new Candidate(new Selection(fourth, null, null,
                        new Classification(POSITIVE, ClassStatus.MULTIPLE_COMBINED, false, false, false)),
                        null, null, null, null, "KS", null),
                new Candidate(new Selection(fifth, other.id(), null,
                        new Classification(POSITIVE, ClassStatus.RESOLVED, false, true, false)),
                        null, null, other.id(), null, "KS", null),
                candidate(sixth, other, AcademicLoadStatus.NEGATIVE, ClassStatus.RESOLVED, "KS")));
        add(actor, fixture.round(), UUID.randomUUID(), students(fixture.first())).andExpect(status().isOk());
        String url = path(fixture.round()) + "/tong-hop-lop";
        mvc.perform(as(actor, get(url)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store, private"))
                .andExpect(jsonPath("$.roundId").value(Long.toString(fixture.round())))
                .andExpect(jsonPath("$.allowedActions", contains("create")))
                .andExpect(jsonPath("$.countsByReason.length()").value(2))
                .andExpect(jsonPath("$.countsByReason.ALREADY_IN_ROUND").value(1))
                .andExpect(jsonPath("$.countsByReason.ELIGIBLE").value(1))
                .andExpect(jsonPath("$.classes", hasSize(1)))
                .andExpect(jsonPath("$.classes[0].evaluationClassId").value(Long.toString(classroom.id())))
                .andExpect(jsonPath("$.classes[0].facultyId").value(Long.toString(classroom.faculty())))
                .andExpect(jsonPath("$.classes[0].eligibleStudentIds", contains(Long.toString(fixture.second()))))
                .andExpect(jsonPath("$.classes[0].alreadyCount").value(1))
                .andExpect(jsonPath("$.classes[0].reviewCount").doesNotExist())
                .andExpect(jsonPath("$..studentName").doesNotExist());
        var ineligibleAndAttached = students(fixture.first(), third, fourth, fifth, sixth);
        mvc.perform(as(actor, post(path(fixture.round()) + "/kiem-tra").contentType(MediaType.APPLICATION_JSON)
                        .content(command(ineligibleAndAttached).toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.consideredCount").value(5))
                .andExpect(jsonPath("$.eligibleCount").value(0))
                .andExpect(jsonPath("$.skippedCount").value(5))
                .andExpect(jsonPath("$.skippedByReason.ALREADY_IN_ROUND").value(1))
                .andExpect(jsonPath("$.skippedByReason.UNAVAILABLE_FOR_ROUND").value(4));
        add(actor, fixture.round(), UUID.randomUUID(), ineligibleAndAttached)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.addedCount").value(0))
                .andExpect(jsonPath("$.skippedByReason.ALREADY_IN_ROUND").value(1))
                .andExpect(jsonPath("$.skippedByReason.UNAVAILABLE_FOR_ROUND").value(4));
        mvc.perform(as(actor, get(url).param("curriculumType", "CN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.classes", hasSize(1)));
        mvc.perform(as(actor, get(url).param("cohortId", "1")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.classes", hasSize(0)));
        mvc.perform(as(actor, get(url).param("facultyId", "2"))).andExpect(status().isBadRequest());
        mvc.perform(as(Long.MAX_VALUE, get(url))).andExpect(status().isForbidden());
        mvc.perform(as(actor, get(path(Long.MAX_VALUE) + "/tong-hop-lop"))).andExpect(status().isNotFound());
        requireGateFailure("SYNC_DATA_INCONSISTENT");
        mvc.perform(as(actor, get(url))).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("SYNC_DATA_INCONSISTENT"));
        assertThat(ballotStudents(fixture.round())).containsExactly(fixture.first());
    }

    @Test
    void studentLookupIgnoresClassNameAndPreservesAccentInsensitiveMatching() throws Exception {
        long actor = manager();
        var fixture = seed(false, OpenWindow.ACTIVE);
        candidateSource(fixture, List.of(eligible(fixture.first(), fixture.classroom())));
        add(actor, fixture.round(), UUID.randomUUID(), students(fixture.first())).andExpect(status().isOk());
        String url = path(fixture.round());
        mvc.perform(as(actor, get(url).param("studentOnly", "true").param("keyword", "lop synthetic")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(as(actor, get(url).param("studentOnly", "true").param("keyword", "Sinh Vien")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].studentId").value(Long.toString(fixture.first())));
        mvc.perform(as(actor, get(url).param("studentOnly", "yes"))).andExpect(status().isBadRequest());
    }

    @Test
    void savedRosterFiltersAttachedScopesAndLiteralKeywordBeforePaging() throws Exception {
        var fixture = seed(false, OpenWindow.ACTIVE);
        long actor = manager();
        candidateSource(fixture, List.of(eligible(fixture.first(), fixture.classroom()),
                eligible(fixture.second(), fixture.otherClassroom())));
        add(actor, fixture.round(), UUID.randomUUID(), students(fixture.first(), fixture.second()))
                .andExpect(status().isOk());
        String url = path(fixture.round());
        String faculty = Long.toString(fixture.otherClassroom().faculty());
        String classroom = Long.toString(fixture.otherClassroom().id());
        mvc.perform(as(actor, get(url).param("facultyId", faculty).param("evaluationClassId", classroom)
                        .param("keyword", "  LOP syN  ").param("size", "1")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].studentId").value(Long.toString(fixture.second())));
        mvc.perform(as(actor, get(url).param("facultyId", faculty)
                        .param("evaluationClassId", Long.toString(fixture.classroom().id()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(0));
        mvc.perform(as(actor, get(url).param("keyword", "mssv-" + fixture.second()).param("size", "1")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].studentId").value(Long.toString(fixture.second())));
        mvc.perform(as(actor, get(url).param("keyword", "SINH VIEN").param("page", "1").param("size", "1")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.items", hasSize(1)));
        mvc.perform(as(actor, get(url).param("page", "5").param("size", "1")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.items", hasSize(0)));
        mvc.perform(as(actor, get(url).param("keyword", "%")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(0)));
        mvc.perform(as(actor, get(url).param("keyword", "x".repeat(201)))).andExpect(status().isBadRequest());
        mvc.perform(as(actor, get(url).param("facultyId", "-1"))).andExpect(status().isBadRequest());
    }

    @Test
    void candidateKeywordIsRestrictedToEligibleFilteredSourceAndRecomputesCounts() throws Exception {
        var fixture = seed(false, OpenWindow.ACTIVE);
        long actor = manager();
        long ineligible = createStudent(fixture.otherClassroom());
        candidateSource(fixture, List.of(
                eligible(fixture.first(), fixture.classroom()),
                candidate(fixture.second(), fixture.otherClassroom(), POSITIVE, ClassStatus.RESOLVED, "KS"),
                candidate(ineligible, fixture.otherClassroom(), AcademicLoadStatus.ZERO, ClassStatus.RESOLVED, "KS")));
        add(actor, fixture.round(), UUID.randomUUID(), students(fixture.first())).andExpect(status().isOk());
        String url = path(fixture.round()) + "/ung-vien";
        String needle = "mssv-" + fixture.second();
        mvc.perform(as(actor, get(url).param("keyword", needle).param("size", "1")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].studentId").value(Long.toString(fixture.second())))
                .andExpect(jsonPath("$.meta.countsByReason.length()").value(1))
                .andExpect(jsonPath("$.meta.countsByReason.ELIGIBLE").value(1));
        mvc.perform(as(actor, get(url).param("keyword", "mssv-" + ineligible)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(0));
        mvc.perform(as(actor, get(url).param("keyword", needle).param("curriculumType", "CN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(0));
        mvc.perform(as(actor, get(url).param("keyword", "  sInH vien  ").param("size", "1").param("page", "1")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.items", hasSize(1)));
        mvc.perform(as(actor, get(url).param("keyword", "x".repeat(201)))).andExpect(status().isBadRequest());
    }

    @Test
    void classSelectionIntersectsFilterAndPreviewCountsAllPagesAcrossTwoStates() throws Exception {
        var fixture = seed(false, OpenWindow.ACTIVE);
        long ineligibleInClass = createStudent(fixture.classroom());
        long other = createStudent(fixture.otherClassroom());
        long actor = manager();
        var roster = candidateSource(fixture, List.of(
                candidate(fixture.first(), fixture.classroom(), POSITIVE, ClassStatus.RESOLVED, "CN"),
                candidate(fixture.second(), fixture.classroom(), POSITIVE, ClassStatus.RESOLVED, "CN"),
                candidate(ineligibleInClass, fixture.classroom(), AcademicLoadStatus.ZERO, ClassStatus.RESOLVED, "CN"),
                candidate(other, fixture.otherClassroom(), AcademicLoadStatus.MULTIPLE, ClassStatus.MULTIPLE_COMBINED, "KS")));
        add(actor, fixture.round(), UUID.randomUUID(), students(fixture.second())).andExpect(status().isOk());
        clearInvocations(SYNC);

        mvc.perform(as(actor, get(path(fixture.round()) + "/ung-vien").param("size", "1")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].reason").value("ELIGIBLE"))
                .andExpect(jsonPath("$.allowedActions", contains("create")))
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.meta.countsByReason.length()").value(2))
                .andExpect(jsonPath("$.meta.countsByReason.ELIGIBLE").value(1))
                .andExpect(jsonPath("$.meta.countsByReason.ALREADY_IN_ROUND").value(1));
        verify(SYNC).acquireVerifiedSnapshotGate(DrlReferenceData.REQUIRED_RESOURCES);
        mvc.perform(as(actor, get(path(fixture.round()) + "/bo-loc")
                        .param("kind", "FACULTY").param("curriculumType", "CN")
                        .param("facultyId", Long.toString(fixture.otherClassroom().faculty()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(Long.toString(fixture.classroom().faculty())))
                .andExpect(jsonPath("$.items[0].allowedActions", hasSize(0)));

        var classes = JSON.createObjectNode().put("mode", "CLASSES_IN_FILTER");
        classes.putObject("filter").put("curriculumType", "CN");
        classes.putArray("evaluationClassIds").add(Long.toString(fixture.classroom().id()))
                .add(Long.toString(fixture.classroom().id())).add(Long.toString(fixture.otherClassroom().id()));
        mvc.perform(as(actor, post(path(fixture.round()) + "/kiem-tra").contentType(MediaType.APPLICATION_JSON)
                        .content(command(classes).toString())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.consideredCount").value(2))
                .andExpect(jsonPath("$.eligibleCount").value(1))
                .andExpect(jsonPath("$.skippedByReason.ALREADY_IN_ROUND").value(1))
                .andExpect(jsonPath("$.classScopes", hasSize(1)))
                .andExpect(jsonPath("$.classScopes[0].evaluationClassId").value(Long.toString(fixture.classroom().id())));
        assertThat(ballotStudents(fixture.round())).containsExactly(fixture.second());

        // A source change between preview and save must be resolved from the new source, not cached candidates.
        roster.set(List.of(eligible(fixture.first(), fixture.otherClassroom())));
        add(actor, fixture.round(), UUID.randomUUID(), classes).andExpect(status().isOk())
                .andExpect(jsonPath("$.addedCount").value(1));
        assertThat(ballotClasses(fixture.round())).containsExactly(fixture.classroom().id(), fixture.otherClassroom().id());
    }

    @Test
    void openRoundRejectsAllNewScopesUntilEveryAssignmentIsValidThenKeepsSavedAssignments() throws Exception {
        var fixture = seed(true, OpenWindow.ACTIVE);
        long actor = manager();
        var source = candidateSource(fixture, List.of(eligible(fixture.first(), fixture.classroom()),
                eligible(fixture.second(), fixture.otherClassroom())));
        assignable(fixture);
        UUID key = UUID.randomUUID();
        ObjectNode selection = students(fixture.first(), fixture.second());

        assertChoice(actor, fixture.round(), "LEADER", fixture.classroom().id(), fixture.leader());
        assertChoice(actor, fixture.round(), "REPRESENTATIVE", fixture.classroom().faculty(),
                fixture.classroom().representative());
        mvc.perform(as(actor, get(path(fixture.round()) + "/lua-chon-phan-cong")
                        .param("role", "LEADER").param("scopeId", Long.toString(Long.MAX_VALUE))))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));

        var partial = command(selection);
        assign(partial, fixture.classroom(), fixture.leader());
        submit(actor, fixture.round(), key, partial).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_ASSIGNMENT_REQUIRED"))
                .andExpect(jsonPath("$.errors[*].field", hasItem("classAssignments." + fixture.otherClassroom().id()
                        + ".leaderStudentId")));
        assertThat(counts(fixture.round())).isEqualTo(Counts.EMPTY);
        receipt(actor, fixture.round(), key).andExpect(status().isNotFound());

        var invalid = command(selection);
        assign(invalid, fixture.classroom(), fixture.otherLeader());
        assign(invalid, fixture.otherClassroom(), fixture.otherLeader());
        submit(actor, fixture.round(), UUID.randomUUID(), invalid).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_ASSIGNMENT_INVALID"));
        assertThat(counts(fixture.round())).isEqualTo(Counts.EMPTY);

        var valid = command(selection);
        assign(valid, fixture.classroom(), fixture.leader());
        assign(valid, fixture.otherClassroom(), fixture.otherLeader());
        // The same serving advisor may cover both classes, even in different faculties.
        long sharedAdvisor = fixture.classroom().advisor();
        valid.withObjectProperty("classAssignments").withObjectProperty(Long.toString(fixture.otherClassroom().id()))
                .put("advisorStaffId", Long.toString(sharedAdvisor));
        submit(actor, fixture.round(), UUID.randomUUID(), valid).andExpect(status().isOk())
                .andExpect(jsonPath("$.addedCount").value(2));
        assertThat(counts(fixture.round())).isEqualTo(new Counts(2, 2, 2, 1, 1));
        assertThat(jdbc.queryForList("""
                SELECT l.GVCNID FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                WHERE k.DotID=?
                """, Long.class, fixture.round())).containsExactly(sharedAdvisor, sharedAdvisor);
        assertThat(storedLeaders(fixture.round())).containsExactlyInAnyOrder(fixture.leader(), fixture.otherLeader());
        assertThat(ballotStudents(fixture.round())).containsExactlyInAnyOrder(fixture.first(), fixture.second());

        long third = createStudent(fixture.classroom());
        source.set(List.of(eligible(third, fixture.classroom())));
        var conflicting = command(students(third));
        assign(conflicting, fixture.classroom(), fixture.otherLeader());
        submit(actor, fixture.round(), UUID.randomUUID(), conflicting).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_SCOPE_CHANGED"));
        add(actor, fixture.round(), UUID.randomUUID(), students(third)).andExpect(status().isOk())
                .andExpect(jsonPath("$.addedCount").value(1));
        assertThat(storedLeaders(fixture.round())).containsExactlyInAnyOrder(fixture.leader(), fixture.otherLeader());
        assertThat(counts(fixture.round())).isEqualTo(new Counts(2, 2, 3, 2, 2));
    }

    @Test
    void allowsOpenRoundBeforeSelfStartRejectsAfterCommonDeadlineAndChecksPermissionBeforeInput() throws Exception {
        long actor = manager();
        var before = seed(true, OpenWindow.BEFORE);
        candidateSource(before, List.of(eligible(before.first(), before.classroom())));
        assignable(before);
        mvc.perform(as(actor, get(path(before.round()) + "/tong-hop-lop")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.countsByReason.ELIGIBLE").value(1));
        mvc.perform(as(actor, get(path(before.round()) + "/ung-vien")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1));
        var beforeReq = command(students(before.first()));
        assign(beforeReq, before.classroom(), before.leader());
        submit(actor, before.round(), UUID.randomUUID(), beforeReq)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.addedCount").value(1));
        assertThat(ballotStudents(before.round())).containsExactly(before.first());

        var after = seed(true, OpenWindow.AFTER);
        candidateSource(after, List.of(eligible(after.first(), after.classroom())));
        mvc.perform(as(actor, get(path(after.round()) + "/tong-hop-lop")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_WINDOW_CLOSED"));
        mvc.perform(as(actor, get(path(after.round()) + "/ung-vien")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_WINDOW_CLOSED"));
        mvc.perform(as(actor, post(path(after.round()) + "/kiem-tra")
                        .contentType(MediaType.APPLICATION_JSON).content(command(students(after.first())).toString())))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_WINDOW_CLOSED"));
        add(actor, after.round(), UUID.randomUUID(), students(after.first()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_WINDOW_CLOSED"));
        assertThat(counts(after.round())).isEqualTo(Counts.EMPTY);

        var draft = seed(false, OpenWindow.ACTIVE);
        mvc.perform(as(Long.MAX_VALUE, post(path(draft.round())).contentType(MediaType.APPLICATION_JSON).content("{")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
        mvc.perform(as(actor, get(path(Long.MAX_VALUE)))).andExpect(status().isNotFound());
    }

    @Test
    void supportsUnspecifiedCurriculumTypeAcrossEndpointsAndDistinguishesFingerprint() throws Exception {
        var fixture = seed(false, OpenWindow.ACTIVE);
        long actor = manager();
        long third = createStudent(fixture.classroom());
        long fourth = createStudent(fixture.otherClassroom());
        candidateSource(fixture, List.of(
                candidate(fixture.first(), fixture.classroom(), POSITIVE, ClassStatus.RESOLVED, "CN"),
                candidate(fixture.second(), fixture.classroom(), POSITIVE, ClassStatus.RESOLVED, null),
                candidate(third, fixture.classroom(), POSITIVE, ClassStatus.RESOLVED, "KSTN"),
                candidate(fourth, fixture.otherClassroom(), POSITIVE, ClassStatus.RESOLVED, "KS")));

        mvc.perform(as(actor, get(path(fixture.round()) + "/ung-vien").param("curriculumType", "UNSPECIFIED")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.items[*].studentId", containsInAnyOrder(
                        Long.toString(fixture.second()), Long.toString(third))));
        mvc.perform(as(actor, get(path(fixture.round()) + "/tong-hop-lop").param("curriculumType", "UNSPECIFIED")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.countsByReason.ELIGIBLE").value(2))
                .andExpect(jsonPath("$.classes", hasSize(1)));

        var selection = JSON.createObjectNode().put("mode", "ALL_FILTERED");
        var filter = selection.putObject("filter");
        filter.put("curriculumType", "UNSPECIFIED");
        filter.putNull("classType");
        mvc.perform(as(actor, post(path(fixture.round()) + "/kiem-tra")
                        .contentType(MediaType.APPLICATION_JSON).content(command(selection).toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eligibleCount").value(2));

        UUID key = UUID.randomUUID();
        add(actor, fixture.round(), key, selection)
                .andExpect(status().isOk())
                .andExpect(header().string(REPLAYED, "false"))
                .andExpect(jsonPath("$.addedCount").value(2));
        assertThat(ballotStudents(fixture.round())).containsExactlyInAnyOrder(fixture.second(), third);

        add(actor, fixture.round(), key, selection)
                .andExpect(status().isOk())
                .andExpect(header().string(REPLAYED, "true"))
                .andExpect(jsonPath("$.addedCount").value(2));
        var unfiltered = JSON.createObjectNode().put("mode", "ALL_FILTERED");
        unfiltered.putObject("filter");
        add(actor, fixture.round(), key, unfiltered)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_KEY_REUSED"));
    }

    @Test
    void mixedExistingAndUnassignedNewClassInOpenRoundRollsBackAllAndLockedClassFailsInCheckAndCommit() throws Exception {
        var fixture = seed(true, OpenWindow.ACTIVE);
        long actor = manager();
        long third = createStudent(fixture.classroom());
        candidateSource(fixture, List.of(
                eligible(fixture.first(), fixture.classroom()),
                eligible(third, fixture.classroom()),
                eligible(fixture.second(), fixture.otherClassroom())));
        assignable(fixture);

        var initial = command(students(fixture.first()));
        assign(initial, fixture.classroom(), fixture.leader());
        submit(actor, fixture.round(), UUID.randomUUID(), initial)
                .andExpect(status().isOk()).andExpect(jsonPath("$.addedCount").value(1));
        assertThat(ballotStudents(fixture.round())).containsExactly(fixture.first());

        add(actor, fixture.round(), UUID.randomUUID(), students(third, fixture.second()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_ASSIGNMENT_REQUIRED"));
        assertThat(ballotStudents(fixture.round())).containsExactly(fixture.first());
        assertThat(counts(fixture.round())).isEqualTo(new Counts(1, 1, 1, 1, 1));

        var lockedRound = seed(false, OpenWindow.AFTER);
        long extra = createStudent(lockedRound.classroom());
        candidateSource(lockedRound, List.of(
                eligible(lockedRound.first(), lockedRound.classroom()),
                eligible(extra, lockedRound.classroom())));
        add(actor, lockedRound.round(), UUID.randomUUID(), students(lockedRound.first()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.addedCount").value(1));
        long classRoundId = jdbc.queryForObject("""
                SELECT l.ID FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID = l.KhoaDotID
                WHERE k.DotID = ? AND l.LopID = ?
                """, Long.class, lockedRound.round(), lockedRound.classroom().id());
        DrlDossierFixture.closeClass(jdbc, classRoundId);
        mvc.perform(as(actor, post(path(lockedRound.round()) + "/kiem-tra")
                        .contentType(MediaType.APPLICATION_JSON).content(command(students(extra)).toString())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DRL_CLASS_RESULT_LOCKED"));
        add(actor, lockedRound.round(), UUID.randomUUID(), students(extra))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DRL_CLASS_RESULT_LOCKED"));
        assertThat(ballotStudents(lockedRound.round())).containsExactly(lockedRound.first());
    }

    @Test
    void rejectsSyncInProgressAndAbsentSemesterWithContractErrorCodes() throws Exception {
        var fixture = seed(false, OpenWindow.ACTIVE);
        long actor = manager();
        candidateSource(fixture, List.of(eligible(fixture.first(), fixture.classroom())));

        requireGateFailure("SYNC_IN_PROGRESS");
        mvc.perform(as(actor, get(path(fixture.round()) + "/ung-vien")))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("SYNC_IN_PROGRESS"));
        mvc.perform(as(actor, get(path(fixture.round()) + "/tong-hop-lop")))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("SYNC_IN_PROGRESS"));
        mvc.perform(as(actor, post(path(fixture.round()) + "/kiem-tra")
                        .contentType(MediaType.APPLICATION_JSON).content(command(students(fixture.first())).toString())))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("SYNC_IN_PROGRESS"));
        add(actor, fixture.round(), UUID.randomUUID(), students(fixture.first()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("SYNC_IN_PROGRESS"));
        mvc.perform(as(actor, get(path(fixture.round())))).andExpect(status().isOk());

        doReturn(SNAPSHOT).when(SYNC).acquireVerifiedSnapshotGate(DrlReferenceData.REQUIRED_RESOURCES);
        when(STUDENTS.semesterStatus(SNAPSHOT, fixture.semester())).thenReturn(SemesterStatus.ABSENT_FROM_SOURCE);
        mvc.perform(as(actor, get(path(fixture.round()) + "/ung-vien")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DRL_SEMESTER_NOT_PRESENT"));
        mvc.perform(as(actor, post(path(fixture.round()) + "/kiem-tra")
                        .contentType(MediaType.APPLICATION_JSON).content(command(students(fixture.first())).toString())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DRL_SEMESTER_NOT_PRESENT"));
        add(actor, fixture.round(), UUID.randomUUID(), students(fixture.first()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DRL_SEMESTER_NOT_PRESENT"));
    }

    @Test
    void rejectsPutAndDeleteAndRequiresAnEditPreviewForPatch() throws Exception {
        var fixture = seed(false, OpenWindow.ACTIVE);
        long actor = manager();
        candidateSource(fixture, List.of(eligible(fixture.first(), fixture.classroom())));
        add(actor, fixture.round(), UUID.randomUUID(), students(fixture.first()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.addedCount").value(1));

        mvc.perform(as(actor, patch(path(fixture.round())).header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                        {"addStudentIds":["%d"],"removeBallotIds":[]}
                        """.formatted(fixture.second()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("changeToken"));
        for (var unsupported : List.of(
                put(path(fixture.round())).contentType(MediaType.APPLICATION_JSON).content("{}"),
                delete(path(fixture.round())))) {
            mvc.perform(as(actor, unsupported))
                    .andExpect(status().isMethodNotAllowed())
                    .andExpect(header().exists(HttpHeaders.ALLOW))
                    .andExpect(jsonPath("$.errorCode").value("METHOD_NOT_ALLOWED"));
        }
        assertThat(ballotStudents(fixture.round())).containsExactly(fixture.first());
    }

    @Test
    void previousPublishedBallotsStayReadOnlyAndAreExcludedFromTheNextRoundInTheSameSemester() throws Exception {
        var original = seed(false, OpenWindow.AFTER);
        long actor = manager();
        var previousBallot = eligible(original.first(), original.classroom());
        candidateSource(original, List.of(previousBallot, eligible(original.second(), original.otherClassroom())));
        var key = UUID.randomUUID();
        add(actor, original.round(), key, students(original.first())).andExpect(status().isOk());
        long form = publish(original, actor);

        mvc.perform(as(actor, get(path(original.round())))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].studentId").value(Long.toString(original.first())));
        add(actor, original.round(), key, students(original.first())).andExpect(status().isOk())
                .andExpect(header().string(REPLAYED, "true"));
        add(actor, original.round(), UUID.randomUUID(), students(original.second()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("DRL_PUBLISHED_ROSTER_LOCKED"));

        long next = fixtures.execute(transaction -> insertRound(original.semester(), form, OpenWindow.ACTIVE));
        mvc.perform(as(actor, get(path(next) + "/ung-vien"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].studentId").value(Long.toString(original.second())));
        add(actor, next, UUID.randomUUID(), students(original.first(), original.second()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.consideredCount").value(2))
                .andExpect(jsonPath("$.addedCount").value(1))
                .andExpect(jsonPath("$.skippedByReason.UNAVAILABLE_FOR_ROUND").value(1));
        assertThat(ballotStudents(original.round())).containsExactly(original.first());
        assertThat(ballotStudents(next)).containsExactly(original.second());
        requireGateFailure("SYNC_DATA_INCONSISTENT");
        mvc.perform(as(actor, get(path(original.round())).param("keyword", "mssv-" + original.first())
                        .param("facultyId", Long.toString(original.classroom().faculty()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].studentId").value(Long.toString(original.first())));
    }

    private static void assertChoice(long actor, long round, String role, long scope, long expected) throws Exception {
        mvc.perform(as(actor, get(path(round) + "/lua-chon-phan-cong").param("role", role)
                        .param("scopeId", Long.toString(scope))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(Long.toString(expected)));
    }
}
