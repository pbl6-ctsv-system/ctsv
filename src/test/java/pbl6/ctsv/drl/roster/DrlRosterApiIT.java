package pbl6.ctsv.drl.roster;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import pbl6.ctsv.drl.fixture.DrlManagementWebFixture;
import pbl6.ctsv.drl.fixture.DrlManagementWebFixture.Classroom;
import pbl6.ctsv.drl.fixture.DrlManagementWebFixture.OpenWindow;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource.AcademicLoadStatus;
import pbl6.ctsv.foundation.api.StudentReferenceSource.Candidate;
import pbl6.ctsv.foundation.api.StudentReferenceSource.CandidateFilter;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ClassPage;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ClassStatus;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ClassSummary;
import pbl6.ctsv.foundation.api.StudentReferenceSource.Classification;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ManagingUnit;
import pbl6.ctsv.foundation.api.StudentReferenceSource.Selection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.drl.fixture.DrlFormWebFixture.as;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.ACCESS;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.AUDIT;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.JSON;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.KEY_HEADER;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.MANAGE;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.REPLAYED;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.SNAPSHOT;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.STUDENTS;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.SYNC;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.add;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.allow;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.assign;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.assignable;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.body;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.candidate;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.candidateSource;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.command;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.createStudent;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.eligible;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.fixtures;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.insertRound;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.jdbc;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.manager;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.mvc;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.path;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.publish;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.receipt;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.requireGateFailure;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.seed;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.storedLeaders;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.students;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.submit;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;
import static pbl6.ctsv.foundation.api.StudentReferenceSource.AcademicLoadStatus.POSITIVE;

/** Real HTTP adapter, SQL Server and transactions for DRL roster selection and receipt replay. */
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

    @AfterAll
    static void stop() {
        DrlManagementWebFixture.stop();
    }

    @Test
    void commitsDistinctDraftBallotsAndReplaysOnlyTheOwnersOriginalReceiptAfterSourceStops() throws Exception {
        var fixture = seed(false, OpenWindow.ACTIVE);
        long actor = manager();
        long otherActor = manager();
        candidateSource(fixture, List.of(eligible(fixture.first(), fixture.classroom()),
                eligible(fixture.second(), fixture.classroom())));
        UUID key = UUID.randomUUID();
        long missing = Long.MAX_VALUE;
        ObjectNode selection = students(fixture.first(), fixture.second(), fixture.first(), missing);
        var added = add(actor, fixture.round(), key, selection)
                .andExpect(status().isOk())
                .andExpect(header().string(REPLAYED, "false"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store, private"))
                .andExpect(jsonPath("$.roundId").value(Long.toString(fixture.round())))
                .andExpect(jsonPath("$.consideredCount").value(3))
                .andExpect(jsonPath("$.addedCount").value(2))
                .andExpect(jsonPath("$.skippedCount").value(1))
                .andExpect(jsonPath("$.skippedByReason.UNAVAILABLE_FOR_ROUND").value(1))
                .andReturn().getResponse();
        assertThat(counts(fixture.round())).isEqualTo(new Counts(1, 1, 2, 1, 1));
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.RLPhieuDiemCT ct JOIN dbo.RLPhieu p ON p.ID=ct.PhieuID
                JOIN dbo.RLLopDot l ON l.ID=p.LopDotID JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID WHERE k.DotID=?
                """, Integer.class, fixture.round())).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE nguoi_dung_id=? AND hanh_dong=?
                AND ma_lien_ket_yeu_cau=CONVERT(uniqueidentifier, ?)
                """, Integer.class, actor, AUDIT, key.toString())).isOne();

        requireGateFailure("SYNC_DATA_INCONSISTENT");
        assertThat(body(receipt(actor, fixture.round(), key).andExpect(status().isOk()))).isEqualTo(body(added));
        receipt(otherActor, fixture.round(), key).andExpect(status().isNotFound());
        receipt(actor, Long.MAX_VALUE, key).andExpect(status().isNotFound());
        var reordered = students(missing, fixture.second(), fixture.first());
        assertThat(body(add(actor, fixture.round(), key, reordered).andExpect(status().isOk())
                .andExpect(header().string(REPLAYED, "true")))).isEqualTo(body(added));
        add(actor, fixture.round(), key, students(fixture.first())).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_KEY_REUSED"));
        add(actor, fixture.round(), UUID.randomUUID(), selection).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("SYNC_DATA_INCONSISTENT"));
        mvc.perform(as(actor, get(path(fixture.round())))).andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.items[*].studentId", containsInAnyOrder(
                        Long.toString(fixture.first()), Long.toString(fixture.second()))))
                .andExpect(jsonPath("$.items[0].scores").doesNotHaveJsonPath());
        when(ACCESS.checkManagement(actor, DRL, MANAGE))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED));
        receipt(actor, fixture.round(), key).andExpect(status().isForbidden());
        add(actor, fixture.round(), key, selection).andExpect(status().isForbidden());
        assertThat(counts(fixture.round())).isEqualTo(new Counts(1, 1, 2, 1, 1));

        allow(actor);
        doReturn(SNAPSHOT).when(SYNC).acquireVerifiedSnapshotGate(DrlReferenceData.REQUIRED_RESOURCES);
        add(actor, fixture.round(), UUID.randomUUID(), students(fixture.first(), fixture.second()))
                .andExpect(status().isOk()).andExpect(header().string(REPLAYED, "false"))
                .andExpect(jsonPath("$.addedCount").value(0))
                .andExpect(jsonPath("$.skippedByReason.ALREADY_IN_ROUND").value(2));
        assertThat(counts(fixture.round())).isEqualTo(new Counts(1, 1, 2, 2, 2));
    }

    @Test
    void rosterSummaryCountsAllReasonsButOnlyDisclosesEligibleIdsOfResolvedClasses() throws Exception {
        var fixture = seed(false, OpenWindow.ACTIVE);
        long actor = manager();
        var classroom = fixture.classroom();
        var other = fixture.otherClassroom();
        long third = createStudent(other);
        long fourth = createStudent(other);
        long fifth = createStudent(other);
        var marked = eligible(fixture.first(), classroom);
        candidateSource(fixture, List.of(marked, eligible(fixture.second(), classroom),
                candidate(third, classroom, AcademicLoadStatus.ZERO, ClassStatus.RESOLVED, "CN"),
                new Candidate(new Selection(fourth, null, null,
                        new Classification(POSITIVE, ClassStatus.NO_TRAINING_CLASS, true, false, false)),
                        null, null, null, null, "KS", null),
                new Candidate(new Selection(fifth, other.id(), null,
                        new Classification(POSITIVE, ClassStatus.RESOLVED, false, true, false)),
                        null, null, other.id(), null, "KS", null)));
        add(actor, fixture.round(), UUID.randomUUID(), students(fixture.first())).andExpect(status().isOk());
        String url = path(fixture.round()) + "/tong-hop-lop";
        mvc.perform(as(actor, get(url)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store, private"))
                .andExpect(jsonPath("$.roundId").value(Long.toString(fixture.round())))
                .andExpect(jsonPath("$.allowedActions", contains("create")))
                .andExpect(jsonPath("$.countsByReason.EVALUATION_CLASS_MISSING").value(1))
                .andExpect(jsonPath("$.countsByReason.MANAGING_FACULTY_MISSING").value(1))
                .andExpect(jsonPath("$.countsByReason.NO_REGISTERED_COURSES").value(1))
                .andExpect(jsonPath("$.countsByReason.ALREADY_IN_ROUND").value(1))
                .andExpect(jsonPath("$.countsByReason.ELIGIBLE").value(1))
                .andExpect(jsonPath("$.classes", hasSize(2)))
                .andExpect(jsonPath("$.classes[0].evaluationClassId").value(Long.toString(classroom.id())))
                .andExpect(jsonPath("$.classes[0].facultyId").value(Long.toString(classroom.faculty())))
                .andExpect(jsonPath("$.classes[0].eligibleStudentIds", contains(Long.toString(fixture.second()))))
                .andExpect(jsonPath("$.classes[0].alreadyCount").value(1))
                .andExpect(jsonPath("$.classes[0].reviewCount").value(1))
                .andExpect(jsonPath("$.classes[1].facultyId", nullValue()))
                .andExpect(jsonPath("$.classes[1].eligibleStudentIds", hasSize(0)))
                .andExpect(jsonPath("$.classes[1].reviewCount").value(1))
                .andExpect(jsonPath("$..studentName").doesNotExist());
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
        mvc.perform(as(actor, get(url).param("keyword", "%")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(0)));
        mvc.perform(as(actor, get(url).param("keyword", "x".repeat(201)))).andExpect(status().isBadRequest());
        mvc.perform(as(actor, get(url).param("facultyId", "-1"))).andExpect(status().isBadRequest());
    }

    @Test
    void candidateKeywordIsRestrictedToFilteredSourceAndRecomputesCounts() throws Exception {
        var fixture = seed(false, OpenWindow.ACTIVE);
        long actor = manager();
        candidateSource(fixture, List.of(eligible(fixture.first(), fixture.classroom()),
                candidate(fixture.second(), fixture.otherClassroom(), AcademicLoadStatus.ZERO,
                        ClassStatus.RESOLVED, "KS")));
        String url = path(fixture.round()) + "/ung-vien";
        String needle = "mssv-" + fixture.second();
        mvc.perform(as(actor, get(url).param("keyword", needle).param("size", "1")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].studentId").value(Long.toString(fixture.second())))
                .andExpect(jsonPath("$.meta.countsByReason.NO_REGISTERED_COURSES").value(1))
                .andExpect(jsonPath("$.meta.countsByReason.ELIGIBLE").doesNotExist());
        mvc.perform(as(actor, get(url).param("keyword", needle).param("curriculumType", "CN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(0));
        mvc.perform(as(actor, get(url).param("keyword", "  sInH vien  ").param("size", "1").param("page", "1")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.items", hasSize(1)));
        mvc.perform(as(actor, get(url).param("keyword", "x".repeat(201)))).andExpect(status().isBadRequest());
    }

    @Test
    void classSelectionIntersectsFilterAndPreviewCountsAllPagesByOneReasonPerStudent() throws Exception {
        var fixture = seed(false, OpenWindow.ACTIVE);
        long other = createStudent(fixture.otherClassroom());
        long actor = manager();
        var roster = candidateSource(fixture, List.of(
                candidate(fixture.first(), fixture.classroom(), POSITIVE, ClassStatus.RESOLVED, "CN"),
                candidate(fixture.second(), fixture.classroom(), AcademicLoadStatus.ZERO, ClassStatus.RESOLVED, "CN"),
                candidate(other, fixture.otherClassroom(), AcademicLoadStatus.MULTIPLE, ClassStatus.MULTIPLE_COMBINED, "KS")));

        mvc.perform(as(actor, get(path(fixture.round()) + "/ung-vien").param("size", "1")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].reason").value("ELIGIBLE"))
                .andExpect(jsonPath("$.allowedActions", contains("create")))
                .andExpect(jsonPath("$.page.totalElements").value(3))
                .andExpect(jsonPath("$.meta.countsByReason.ELIGIBLE").value(1))
                .andExpect(jsonPath("$.meta.countsByReason.NO_REGISTERED_COURSES").value(1))
                .andExpect(jsonPath("$.meta.countsByReason.ACADEMIC_NEEDS_VERIFICATION").value(1));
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
                .andExpect(jsonPath("$.skippedByReason.NO_REGISTERED_COURSES").value(1))
                .andExpect(jsonPath("$.classScopes", hasSize(1)))
                .andExpect(jsonPath("$.classScopes[0].evaluationClassId").value(Long.toString(fixture.classroom().id())));
        assertThat(counts(fixture.round())).isEqualTo(Counts.EMPTY);

        // A source change between preview and save must be resolved from the new source, not cached candidates.
        roster.set(List.of(eligible(fixture.first(), fixture.otherClassroom())));
        add(actor, fixture.round(), UUID.randomUUID(), classes).andExpect(status().isOk())
                .andExpect(jsonPath("$.addedCount").value(1));
        assertThat(ballotClasses(fixture.round())).containsExactly(fixture.otherClassroom().id());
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
        submit(actor, fixture.round(), UUID.randomUUID(), valid).andExpect(status().isOk())
                .andExpect(jsonPath("$.addedCount").value(2));
        assertThat(counts(fixture.round())).isEqualTo(new Counts(2, 2, 2, 1, 1));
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
    void rejectsOpenRoundsBeforeAndAfterTheCommonWindowAndChecksPermissionBeforeInput() throws Exception {
        long actor = manager();
        for (OpenWindow window : List.of(OpenWindow.BEFORE, OpenWindow.AFTER)) {
            var fixture = seed(true, window);
            candidateSource(fixture, List.of(eligible(fixture.first(), fixture.classroom())));
            mvc.perform(as(actor, get(path(fixture.round()) + "/tong-hop-lop")))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_WINDOW_CLOSED"));
            add(actor, fixture.round(), UUID.randomUUID(), students(fixture.first()))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_WINDOW_CLOSED"));
            assertThat(counts(fixture.round())).isEqualTo(Counts.EMPTY);
        }
        var draft = seed(false, OpenWindow.ACTIVE);
        mvc.perform(as(Long.MAX_VALUE, post(path(draft.round())).contentType(MediaType.APPLICATION_JSON).content("{")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
        mvc.perform(as(actor, get(path(Long.MAX_VALUE)))).andExpect(status().isNotFound());
    }

    @Test
    void overlappingCommandsUseSeparateSqlTransactionsAndNeverCreateADuplicate() throws Exception {
        var fixture = seed(false, OpenWindow.ACTIVE);
        long actor = manager();
        long otherActor = manager();
        candidateSource(fixture, List.of(eligible(fixture.first(), fixture.classroom()),
                eligible(fixture.second(), fixture.classroom())));
        var start = new CountDownLatch(1);
        var firstKey = UUID.randomUUID();
        var secondKey = UUID.randomUUID();
        var firstInput = students(fixture.first(), fixture.second());
        var secondInput = students(fixture.first());
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> {
                assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                return add(actor, fixture.round(), firstKey, firstInput).andReturn().getResponse();
            });
            var second = workers.submit(() -> {
                assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                return add(otherActor, fixture.round(), secondKey, secondInput).andReturn().getResponse();
            });
            start.countDown();
            var responses = List.of(
                    resolveBusy(first.get(15, TimeUnit.SECONDS), actor, fixture.round(), firstKey, firstInput),
                    resolveBusy(second.get(15, TimeUnit.SECONDS), otherActor, fixture.round(), secondKey, secondInput));
            assertThat(responses.stream().mapToInt(response -> readAdded(response)).sum()).isEqualTo(2);
        }
        assertThat(ballotStudents(fixture.round())).containsExactlyInAnyOrder(fixture.first(), fixture.second());
        assertThat(counts(fixture.round())).isEqualTo(new Counts(1, 1, 2, 2, 2));
    }

    @Test
    void differentCommandTimesOutOnTheRoundLockThenCanUseTheSameKey() throws Exception {
        var fixture = seed(false, OpenWindow.ACTIVE);
        long actor = manager();
        candidateSource(fixture, List.of(eligible(fixture.first(), fixture.classroom())));
        UUID key = UUID.randomUUID();
        try (var holder = jdbc.getDataSource().getConnection()) {
            holder.setAutoCommit(false);
            try {
                try (var lock = holder.prepareStatement("""
                        SELECT ID FROM dbo.RLDot WITH (UPDLOCK,HOLDLOCK,ROWLOCK,INDEX(PK_RLDot)) WHERE ID = ?
                        """)) {
                    lock.setLong(1, fixture.round());
                    try (var row = lock.executeQuery()) {
                        assertThat(row.next()).isTrue();
                    }
                }
                add(actor, fixture.round(), key, students(fixture.first())).andExpect(status().isConflict())
                        .andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_BUSY"));
            } finally {
                holder.rollback();
            }
        }
        receipt(actor, fixture.round(), key).andExpect(status().isNotFound());
        add(actor, fixture.round(), key, students(fixture.first())).andExpect(status().isOk())
                .andExpect(header().string(REPLAYED, "false")).andExpect(jsonPath("$.addedCount").value(1));
    }

    @Test
    void sameCommandReportsInProgressWhileFirstRequestHoldsItsTransactionThenReplays() throws Exception {
        var fixture = seed(false, OpenWindow.ACTIVE);
        long actor = manager();
        var candidate = eligible(fixture.first(), fixture.classroom());
        candidateSource(fixture, List.of(candidate));
        var reachingSources = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(STUDENTS.select(eq(SNAPSHOT), any(CandidateFilter.class))).thenAnswer(invocation -> {
            reachingSources.countDown();
            assertThat(release.await(20, TimeUnit.SECONDS)).isTrue();
            return List.of(candidate.selection());
        });
        UUID key = UUID.randomUUID();
        ObjectNode selection = students(fixture.first());
        try (var worker = Executors.newSingleThreadExecutor()) {
            var first = worker.submit(() -> add(actor, fixture.round(), key, selection)
                    .andExpect(status().isOk()).andExpect(header().string(REPLAYED, "false")).andReturn().getResponse());
            try {
                assertThat(reachingSources.await(10, TimeUnit.SECONDS)).isTrue();
                add(actor, fixture.round(), key, selection).andExpect(status().isConflict())
                        .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_IN_PROGRESS"));
            } finally {
                release.countDown();
            }
            var committed = first.get(10, TimeUnit.SECONDS);
            assertThat(body(add(actor, fixture.round(), key, selection).andExpect(status().isOk())
                    .andExpect(header().string(REPLAYED, "true"))))
                    .isEqualTo(body(committed));
        }
        assertThat(counts(fixture.round())).isEqualTo(new Counts(1, 1, 1, 1, 1));
    }

    @Test
    void failureAfterInsertingRosterRollsBackItsScopesBallotsAndReceipt() throws Exception {
        var fixture = seed(false, OpenWindow.ACTIVE);
        long invalidActor = Long.MAX_VALUE;
        allow(invalidActor);
        candidateSource(fixture, List.of(eligible(fixture.first(), fixture.classroom())));
        add(invalidActor, fixture.round(), UUID.randomUUID(), students(fixture.first()))
                .andExpect(status().isInternalServerError());
        assertThat(counts(fixture.round())).isEqualTo(Counts.EMPTY);
    }

    @Test
    void rejectsARevokedGrantBeforeWritingEvenIfTheSourceReturnedEligibleStudents() throws Exception {
        var fixture = seed(false, OpenWindow.ACTIVE);
        long actor = manager();
        var candidate = eligible(fixture.first(), fixture.classroom());
        candidateSource(fixture, List.of(candidate));
        var revoked = new AtomicBoolean();
        when(ACCESS.checkManagement(actor, DRL, MANAGE)).thenAnswer(invocation -> revoked.get()
                ? AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED) : AuthorizationDecision.allow());
        when(STUDENTS.select(eq(SNAPSHOT), any(CandidateFilter.class))).thenAnswer(invocation -> {
            revoked.set(true);
            return List.of(candidate.selection());
        });

        add(actor, fixture.round(), UUID.randomUUID(), students(fixture.first()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PERMISSION_REVOKED_OR_CHANGED"));
        assertThat(revoked).isTrue();
        assertThat(counts(fixture.round())).isEqualTo(Counts.EMPTY);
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

    private static MockHttpServletResponse resolveBusy(MockHttpServletResponse response, long actor, long round, UUID key,
                                                        ObjectNode selection) throws Exception {
        if (response.getStatus() == 409) {
            assertThat(body(response).path("errorCode").asText()).isEqualTo("DRL_ROSTER_BUSY");
            return add(actor, round, key, selection).andExpect(status().isOk()).andReturn().getResponse();
        }
        assertThat(response.getStatus()).isEqualTo(200);
        return response;
    }

    private static int readAdded(MockHttpServletResponse response) {
        try {
            return body(response).path("addedCount").asInt(-1);
        } catch (Exception exception) {
            throw new AssertionError("Expected a JSON receipt", exception);
        }
    }

    private static List<Long> ballotStudents(long round) {
        return jdbc.queryForList("""
                SELECT p.SinhVienID FROM dbo.RLPhieu p JOIN dbo.RLLopDot l ON l.ID=p.LopDotID
                JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID WHERE k.DotID=? ORDER BY p.ID
                """, Long.class, round);
    }

    private static List<Long> ballotClasses(long round) {
        return jdbc.queryForList("""
                SELECT l.LopID FROM dbo.RLPhieu p JOIN dbo.RLLopDot l ON l.ID=p.LopDotID
                JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID WHERE k.DotID=? ORDER BY p.ID
                """, Long.class, round);
    }

    private static List<Long> storedLeaders(long round) {
        return jdbc.queryForList("""
                SELECT l.LopTruongID FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                WHERE k.DotID=? ORDER BY l.ID
                """, Long.class, round);
    }

    private static Counts counts(long round) {
        return jdbc.queryForObject("""
                SELECT (SELECT COUNT(*) FROM dbo.RLKhoaDot WHERE DotID=?),
                       (SELECT COUNT(*) FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID WHERE k.DotID=?),
                       (SELECT COUNT(*) FROM dbo.RLPhieu p JOIN dbo.RLLopDot l ON l.ID=p.LopDotID
                        JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID WHERE k.DotID=?),
                       (SELECT COUNT(*) FROM dbo.RLDanhSachXetBienNhan WHERE DotID=?),
                       (SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE hanh_dong=? AND doi_tuong_id=?)
                """, (row, ordinal) -> new Counts(row.getInt(1), row.getInt(2), row.getInt(3), row.getInt(4), row.getInt(5)),
                round, round, round, round, AUDIT, Long.toString(round));
    }

    private record Counts(int faculties, int classes, int ballots, int receipts, int audits) {
        private static final Counts EMPTY = new Counts(0, 0, 0, 0, 0);
    }
}