package pbl6.ctsv.drl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.roster.DrlRosterConfiguration;
import pbl6.ctsv.drl.web.DrlProblemAdvice;
import pbl6.ctsv.drl.web.DrlRosterController;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StaffReferenceSource.Staff;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource.AcademicLoadStatus;
import pbl6.ctsv.foundation.api.StudentReferenceSource.Candidate;
import pbl6.ctsv.foundation.api.StudentReferenceSource.CandidateFilter;
import pbl6.ctsv.foundation.api.StudentReferenceSource.CandidatePage;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ClassReference;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ClassStatus;
import pbl6.ctsv.foundation.api.StudentReferenceSource.Classification;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ManagingUnit;
import pbl6.ctsv.foundation.api.StudentReferenceSource.Selection;
import pbl6.ctsv.foundation.api.StudentReferenceSource.StudentClassFacts;
import pbl6.ctsv.foundation.api.StudentReferenceSource.StudentIdentity;
import pbl6.ctsv.foundation.api.StudentReferenceSource.TrainingClass;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.drl.DrlDossierFixture.insert;
import static pbl6.ctsv.drl.DrlFormWebTest.as;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;
import static pbl6.ctsv.foundation.api.StaffReferenceSource.FacultyPosition.NONE;
import static pbl6.ctsv.foundation.api.StaffReferenceSource.FacultyPosition.TRUONG_KHOA;
import static pbl6.ctsv.foundation.api.StudentReferenceSource.AcademicLoadStatus.POSITIVE;
import static pbl6.ctsv.foundation.api.StudentReferenceSource.SemesterStatus.PRESENT;

/** Real HTTP adapter, SQL Server and transactions with stubbed Foundation public ports. */
class DrlRosterApiIT {
    private static final String PATH = "/api/ctsv/drl/quan-ly/dot/%d/danh-sach-xet";
    private static final String MANAGE = "drl.round.manage";
    private static final String KEY_HEADER = "Idempotency-Key";
    private static final String REPLAYED = "Idempotency-Replayed";
    private static final String AUDIT = "RL_THEM_DANH_SACH_XET";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final FoundationAuthzPort ACCESS = mock(FoundationAuthzPort.class);
    private static final FoundationSyncReadPort SYNC = mock(FoundationSyncReadPort.class);
    private static final StudentReferenceSource STUDENTS = mock(StudentReferenceSource.class);
    private static final StaffReferenceSource STAFF = mock(StaffReferenceSource.class);
    private static final AcademicSemesterSource SEMESTERS = mock(AcademicSemesterSource.class);
    private static final FoundationSyncReadPort.VerifiedSourceContext SNAPSHOT =
            new FoundationSyncReadPort.VerifiedSourceContext(1L, UUID.randomUUID(), null);
    private static JdbcTemplate jdbc;
    private static TransactionTemplate fixtures;
    private static AnnotationConfigWebApplicationContext web;
    private static MockMvc mvc;

    @TestConfiguration(proxyBeanMethods = false)
    @EnableWebMvc
    @Import({DrlRosterConfiguration.class, DrlRosterController.class, DrlProblemAdvice.class, DrlReferenceData.class})
    static class WebConfig {}

    @BeforeAll
    static void start() throws Exception {
        var database = DrlTestDatabase.migrateFresh();
        jdbc = new JdbcTemplate(database);
        var transactions = new JdbcTransactionManager(database);
        fixtures = new TransactionTemplate(transactions);
        web = new AnnotationConfigWebApplicationContext();
        web.setServletContext(new MockServletContext());
        TestPropertyValues.of("ctsv.foundation.enabled=true", "ctsv.auth.enabled=true").applyTo(web);
        web.addBeanFactoryPostProcessor(factory -> {
            factory.registerSingleton("objectMapper", JSON);
            factory.registerSingleton("jdbcTemplate", jdbc);
            factory.registerSingleton("transactionManager", transactions);
            factory.registerSingleton("foundationAuthzPort", ACCESS);
            factory.registerSingleton("foundationSyncReadPort", SYNC);
            factory.registerSingleton("studentReferenceSource", STUDENTS);
            factory.registerSingleton("staffReferenceSource", STAFF);
            factory.registerSingleton("academicSemesterSource", SEMESTERS);
        });
        web.register(WebConfig.class);
        web.refresh();
        mvc = MockMvcBuilders.webAppContextSetup(web).build();
    }

    @BeforeEach
    void resetSourceAndPermissions() {
        reset(ACCESS, SYNC, STUDENTS, STAFF);
        when(ACCESS.checkManagement(anyLong(), eq(DRL), anyString()))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
        when(SYNC.acquireVerifiedSnapshotGate(DrlReferenceData.REQUIRED_RESOURCES)).thenReturn(SNAPSHOT);
    }

    @AfterAll
    static void stop() {
        if (web != null) {
            web.close();
        }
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

    private static JsonNode body(ResultActions actions) throws Exception {
        return body(actions.andReturn().getResponse());
    }

    private static JsonNode body(MockHttpServletResponse response) throws Exception {
        return JSON.readTree(response.getContentAsByteArray());
    }

    private static ResultActions add(long actor, long round, UUID key, ObjectNode selection) throws Exception {
        return submit(actor, round, key, command(selection));
    }

    private static ResultActions submit(long actor, long round, UUID key, ObjectNode body) throws Exception {
        return mvc.perform(as(actor, post(path(round)).header(KEY_HEADER, key.toString())
                .contentType(MediaType.APPLICATION_JSON).content(body.toString())));
    }

    private static ResultActions receipt(long actor, long round, UUID key) throws Exception {
        return mvc.perform(as(actor, get(path(round) + "/bien-nhan").header(KEY_HEADER, key.toString())));
    }

    private static String path(long round) {
        return PATH.formatted(round);
    }

    private static ObjectNode command(ObjectNode selection) {
        return JSON.createObjectNode().set("selection", selection);
    }

    private static ObjectNode students(long... ids) {
        var selection = JSON.createObjectNode().put("mode", "STUDENTS");
        var studentIds = selection.putArray("studentIds");
        Arrays.stream(ids).mapToObj(Long::toString).forEach(studentIds::add);
        return selection;
    }

    private static void assign(ObjectNode body, Classroom classroom, long leader) {
        body.withObjectProperty("classAssignments").putObject(Long.toString(classroom.id()))
                .put("leaderStudentId", Long.toString(leader)).put("advisorStaffId", Long.toString(classroom.advisor()));
        body.withObjectProperty("facultyAssignments").putObject(Long.toString(classroom.faculty()))
                .put("representativeStaffId", Long.toString(classroom.representative()));
    }

    private static void requireGateFailure(String errorCode) {
        when(SYNC.acquireVerifiedSnapshotGate(DrlReferenceData.REQUIRED_RESOURCES))
                .thenThrow(new FoundationSyncReadPort.ReadUnavailable(errorCode, "Synthetic unavailable source"));
    }

    private static long manager() {
        long actor = insert(jdbc, "INSERT dbo.nguoi_dung(ho_ten) VALUES (N'DRL104 API synthetic')");
        allow(actor);
        return actor;
    }

    private static void allow(long actor) {
        when(ACCESS.checkManagement(actor, DRL, MANAGE)).thenReturn(AuthorizationDecision.allow());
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

    private enum OpenWindow {
        BEFORE(1, 2), ACTIVE(-1, 1), AFTER(-3, -2);

        private final int startsInHours;
        private final int endsInHours;

        OpenWindow(int startsInHours, int endsInHours) {
            this.startsInHours = startsInHours;
            this.endsInHours = endsInHours;
        }
    }

    private record Classroom(long id, long faculty, long advisor, long representative) {}
    private record Fixture(long round, long semester, Classroom classroom, Classroom otherClassroom, long first,
                           long second, long leader, long otherLeader) {}

    private static Fixture seed(boolean open, OpenWindow window) {
        return fixtures.execute(status -> {
            long semester = insert(jdbc, "INSERT dbo.hoc_ky(ma) VALUES (?)", code());
            long form = DrlFormFixture.call(jdbc, null, DrlFormFixture.createPayload(code())).id();
            long round = insertRound(semester, form, window);
            if (open) {
                jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", round);
            }
            Classroom classroom = classroom();
            Classroom other = classroom();
            return new Fixture(round, semester, classroom, other, createStudent(classroom), createStudent(other),
                    createStudent(classroom), createStudent(other));
        });
    }

    private static long insertRound(long semester, long form, OpenWindow window) {
        long round = insert(jdbc, """
                INSERT dbo.RLDot(MaDot,TenDot,HocKyID,BieuMauID,BatDauSV,KetThucSV,BatDauLop,KetThucLop)
                SELECT ?,N'DRL104 API synthetic',?,?,DATEADD(hour, ?, t),DATEADD(hour, ?, t),
                       DATEADD(hour, ?, t),DATEADD(hour, ?, t)
                FROM (VALUES (SYSDATETIMEOFFSET())) AS now(t)
                """, code(), semester, form, window.startsInHours, window.endsInHours,
                window.endsInHours, window.endsInHours + 1);
        jdbc.update("INSERT dbo.RLDotPhienBanKetQua(DotID) VALUES (?)", round);
        return round;
    }

    private static long publish(Fixture fixture, long actor) {
        return fixtures.execute(transaction -> {
            long round = fixture.round();
            long facultyRound = jdbc.queryForObject("SELECT ID FROM dbo.RLKhoaDot WHERE DotID=?", Long.class, round);
            long classRound = jdbc.queryForObject("SELECT ID FROM dbo.RLLopDot WHERE KhoaDotID=?", Long.class, facultyRound);
            jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", round);
            DrlDossierFixture.closeClass(jdbc, classRound);
            DrlDossierFixture.pair(jdbc, classRound);
            DrlDossierFixture.complete(jdbc, classRound);
            jdbc.update("""
                    UPDATE dbo.RLLopDot SET NgayGuiKhoa=SYSUTCDATETIME(),NgayKhoaKy=SYSUTCDATETIME(),
                           NguoiXNCTSVID=?,NgayXNCTSV=SYSUTCDATETIME() WHERE ID=?
                    """, actor, classRound);
            jdbc.update("UPDATE dbo.RLKhoaDot SET NgayGuiCTSV=SYSUTCDATETIME() WHERE ID=?", facultyRound);
            jdbc.update("UPDATE dbo.RLDot SET TrangThai=2,PhienBanKetQuaCongBo=0 WHERE ID=?", round);
            return jdbc.queryForObject("SELECT BieuMauID FROM dbo.RLDot WHERE ID=?", Long.class, round);
        });
    }

    private static Classroom classroom() {
        long faculty = insert(jdbc, "INSERT dbo.don_vi(ma,ten) VALUES (?,N'Khoa synthetic')", code());
        long classroom = insert(jdbc, """
                INSERT dbo.lop_sinh_hoat(ma,ten,khoa_quan_ly_id) VALUES (?,N'Lớp synthetic',?)
                """, code(), faculty);
        long advisor = insert(jdbc, "INSERT dbo.can_bo(ma_cb,don_vi_nguon_id) VALUES (?,?)", code(), faculty);
        long representative = insert(jdbc, "INSERT dbo.can_bo(ma_cb,don_vi_nguon_id) VALUES (?,?)", code(), faculty);
        return new Classroom(classroom, faculty, advisor, representative);
    }

    private static long createStudent(Classroom classroom) {
        return insert(jdbc, """
                INSERT dbo.sinh_vien(mssv,ho_ten,lop_hien_tai_id) VALUES (?,N'SV synthetic',?)
                """, code(), classroom.id());
    }

    private static String code() {
        return "M104-" + UUID.randomUUID();
    }

    private static Candidate eligible(long studentId, Classroom classroom) {
        return candidate(studentId, classroom, POSITIVE, ClassStatus.RESOLVED, "CN");
    }

    private static Candidate candidate(long studentId, Classroom classroom, AcademicLoadStatus academic,
                                       ClassStatus placement, String curriculum) {
        return new Candidate(new Selection(studentId, classroom.id(), classroom.faculty(),
                new Classification(academic, placement, false, false, false)), "MSSV-" + studentId,
                "Sinh viên synthetic", classroom.id(), null, curriculum, null);
    }

    private static AtomicReference<List<Candidate>> candidateSource(Fixture fixture, List<Candidate> candidates) {
        var rows = new AtomicReference<>(List.copyOf(candidates));
        when(STUDENTS.semesterStatus(SNAPSHOT, fixture.semester())).thenReturn(PRESENT);
        when(STUDENTS.select(eq(SNAPSHOT), any(CandidateFilter.class))).thenAnswer(invocation ->
                matchingRows(rows, invocation.getArgument(1)).stream().map(Candidate::selection).toList());
        when(STUDENTS.preview(eq(SNAPSHOT), any(CandidateFilter.class), anyInt(), anyInt())).thenAnswer(invocation ->
                page(matchingRows(rows, invocation.getArgument(1)), invocation.getArgument(2), invocation.getArgument(3)));
        when(STUDENTS.studentIdentities(anySet())).thenAnswer(invocation -> {
            Set<Long> ids = invocation.getArgument(0);
            return ids.stream().collect(Collectors.toMap(Function.identity(),
                    id -> new StudentIdentity(id, "MSSV-" + id, "Sinh viên synthetic", null)));
        });
        when(STUDENTS.classIdentities(anySet())).thenAnswer(invocation -> {
            Set<Long> ids = invocation.getArgument(0);
            return ids.stream().collect(Collectors.toMap(Function.identity(),
                    id -> new TrainingClass(id, "L-" + id, "Lớp synthetic")));
        });
        when(STUDENTS.unitIdentities(anySet())).thenAnswer(invocation -> {
            Set<Long> ids = invocation.getArgument(0);
            return ids.stream().collect(Collectors.toMap(Function.identity(),
                    id -> new ManagingUnit(id, "K-" + id, "Khoa synthetic")));
        });
        return rows;
    }

    private static List<Candidate> matchingRows(AtomicReference<List<Candidate>> rows, CandidateFilter filter) {
        var result = new ArrayList<Candidate>();
        for (var row : rows.get()) {
            var selection = row.selection();
            if (filter.excludedStudentIds().contains(selection.studentId())
                    || filter.studentIds() != null && !filter.studentIds().contains(selection.studentId())
                    || filter.classIds() != null && (selection.evaluationClassId() == null
                        || !filter.classIds().contains(selection.evaluationClassId()))
                    || filter.facultyId() != null && !filter.facultyId().equals(selection.facultyId())
                    || filter.cohortId() != null && !filter.cohortId().equals(row.cohortId())
                    || filter.curriculumType() != null && !filter.curriculumType().equals(row.curriculumType())) {
                continue;
            }
            var facts = selection.classification();
            var marked = new Classification(facts.academic(), facts.placement(), facts.missingTrainingClass(),
                    facts.missingFaculty(), filter.markedStudentIds().contains(selection.studentId()));
            result.add(new Candidate(new Selection(selection.studentId(), selection.evaluationClassId(), selection.facultyId(),
                    marked), row.mssv(), row.fullName(), row.trainingClassId(), row.cohortId(), row.curriculumType(),
                    row.registeredCourseLoad()));
        }
        result.sort(Comparator.comparingLong(row -> row.selection().studentId()));
        return result;
    }

    private static CandidatePage page(List<Candidate> rows, int page, int size) {
        var counts = new HashMap<Classification, Long>();
        for (var row : rows) {
            counts.merge(row.selection().classification(), 1L, Long::sum);
        }
        int first = Math.min(page * size, rows.size());
        int end = Math.min(first + size, rows.size());
        return new CandidatePage(rows.subList(first, end), page, size, rows.size(), counts);
    }

    private static List<Staff> staffFor(Classroom classroom) {
        return List.of(new Staff(classroom.advisor(), "CB-A", "GVCN synthetic", null, classroom.faculty(), NONE, true),
                new Staff(classroom.representative(), "CB-K", "Trưởng khoa synthetic", null, classroom.faculty(),
                        TRUONG_KHOA, true));
    }

    private static StudentClassFacts leaderFacts(long leader, Classroom classroom) {
        return new StudentClassFacts(leader, "MSSV-" + leader, "LT synthetic", null,
                new ClassReference(classroom.id(), "L-" + classroom.id(), "Lớp synthetic",
                        new ManagingUnit(classroom.faculty(), "K-" + classroom.faculty(), "Khoa synthetic")), List.of());
    }

    private static void assignable(Fixture fixture) {
        Classroom main = fixture.classroom();
        Classroom other = fixture.otherClassroom();
        var leaders = List.of(leaderFacts(fixture.leader(), main), leaderFacts(fixture.otherLeader(), other));
        var staff = new ArrayList<>(staffFor(main));
        staff.addAll(staffFor(other));
        when(STUDENTS.findClassRosterCandidates(SNAPSHOT, fixture.semester(), main.id()))
                .thenReturn(List.of(leaders.getFirst()));
        when(STUDENTS.findClassRosterCandidates(SNAPSHOT, fixture.semester(), other.id()))
                .thenReturn(List.of(leaders.getLast()));
        when(STUDENTS.findClassFacts(eq(SNAPSHOT), eq(fixture.semester()), any())).thenAnswer(invocation -> {
            List<Long> ids = invocation.getArgument(2);
            return leaders.stream().filter(leader -> ids.contains(leader.studentId())).toList();
        });
        when(STAFF.findStaffByClassManagingUnit(eq(SNAPSHOT), eq(main.id()), nullable(String.class)))
                .thenReturn(staffFor(main));
        when(STAFF.findStaffByClassManagingUnit(eq(SNAPSHOT), eq(other.id()), nullable(String.class)))
                .thenReturn(staffFor(other));
        when(STAFF.findServingStaff(eq(SNAPSHOT), anySet(), anySet()))
                .thenAnswer(invocation -> {
                    Set<Long> faculties = invocation.getArgument(1);
                    Set<StaffReferenceSource.FacultyPosition> positions = invocation.getArgument(2);
                    return staff.stream().filter(person -> faculties.contains(person.employingUnitId()))
                            .filter(person -> positions.isEmpty() || positions.contains(person.position()))
                            .toList();
                });
    }
}
