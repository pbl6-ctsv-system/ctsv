package pbl6.ctsv.drl.round;

import org.junit.jupiter.api.Tag;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlFormFixture;
import pbl6.ctsv.drl.fixture.DrlFormWebFixture;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import pbl6.ctsv.drl.round.DrlRoundCreate;
import pbl6.ctsv.drl.web.DrlProblemAdvice;
import pbl6.ctsv.drl.web.DrlRoundController;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.EffectivePermissionView;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.drl.fixture.DrlDossierFixture.insert;
import static pbl6.ctsv.drl.fixture.DrlFormWebFixture.as;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;
import static pbl6.ctsv.foundation.api.StudentReferenceSource.SemesterStatus.PRESENT;

/** Real SQL Server, controllers and transactions with stubbed Foundation identity, authorization and SYNC ports. */
@Tag("drl-sql")
class DrlRoundApiIT {
    private static final String PATH = "/api/ctsv/drl/quan-ly/dot";
    private static final String MANAGE = "drl.round.manage";
    private static final String REASON = "Điều chỉnh lịch đã thống nhất";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final DateTimeFormatter UTC = new DateTimeFormatterBuilder().appendInstant(-1).toFormatter();
    private static final FoundationAuthzPort ACCESS = mock(FoundationAuthzPort.class);
    private static final FoundationSyncReadPort SYNC = mock(FoundationSyncReadPort.class);
    private static final StudentReferenceSource STUDENTS = mock(StudentReferenceSource.class);
    private static final AcademicSemesterSource SEMESTERS = mock(AcademicSemesterSource.class);
    private static final Set<String> PLANS = Set.of("plans");
    private static final FoundationSyncReadPort.VerifiedSourceContext SNAPSHOT =
            new FoundationSyncReadPort.VerifiedSourceContext(1, UUID.randomUUID(), null);
    private static JdbcTemplate jdbc;
    private static TransactionTemplate fixtures;
    private static MockMvc mvc;
    private static AnnotationConfigWebApplicationContext web;

    @TestConfiguration(proxyBeanMethods = false)
    @EnableWebMvc
    @ComponentScan(basePackageClasses = DrlRoundCreate.class)
    @Import({DrlRoundController.class, DrlProblemAdvice.class})
    static class WebConfig {}

    @BeforeAll
    static void start() throws Exception {
        var database = DrlTestDatabase.migrateFresh();
        jdbc = new JdbcTemplate(database);
        var tx = new JdbcTransactionManager(database);
        fixtures = new TransactionTemplate(tx);
        when(ACCESS.checkManagement(anyLong(), eq(DRL), anyString()))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
        when(ACCESS.resolveManagementPermissions(anyLong(), eq(DRL))).thenReturn(new EffectivePermissionView(Set.of()));
        when(SYNC.acquireVerifiedSnapshotGate(PLANS)).thenReturn(SNAPSHOT);
        when(SEMESTERS.findById(anyLong())).thenAnswer(call -> lockedSemester(call.getArgument(0)));
        web = new AnnotationConfigWebApplicationContext();
        web.setServletContext(new MockServletContext());
        TestPropertyValues.of("ctsv.foundation.enabled=true", "ctsv.auth.enabled=true").applyTo(web);
        web.addBeanFactoryPostProcessor(factory -> {
            factory.registerSingleton("objectMapper", JSON);
            factory.registerSingleton("jdbcTemplate", jdbc);
            factory.registerSingleton("transactionManager", tx);
            factory.registerSingleton("foundationAuthzPort", ACCESS);
            factory.registerSingleton("foundationSyncReadPort", SYNC);
            factory.registerSingleton("studentReferenceSource", STUDENTS);
            factory.registerSingleton("academicSemesterSource", SEMESTERS);
        });
        web.register(WebConfig.class);
        web.refresh();
        mvc = MockMvcBuilders.webAppContextSetup(web).build();
    }

    @AfterAll
    static void stop() {
        if (web != null) {
            web.close();
        }
    }

    @Test
    void pointsToTheSubmittedFormWhenTheRoundTriggerRejectsItsRatingScale() throws Exception {
        var source = fixtures.execute(status -> new Source(
                insert(jdbc, "INSERT dbo.hoc_ky(ma) VALUES (?)", code()),
                DrlFormFixture.legacyFormWithoutZeroRating(jdbc)));
        when(STUDENTS.semesterStatus(SNAPSHOT, source.semester())).thenReturn(PRESENT);
        String code = code();

        create(actor(MANAGE), UUID.randomUUID(), createBody(source, code, futureSchedule()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DRL_ROUND_RATING_SCALE_INVALID"))
                .andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].scope").value("FIELD"))
                .andExpect(jsonPath("$.errors[0].field").value("formVersionId"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLDot WHERE MaDot=?", Integer.class, code)).isZero();
    }

    @Test
    void createsOneRoundWithRevisionZeroAndReplaysTheSameReceipt() throws Exception {
        long manager = actor(MANAGE);
        var source = seedSource();
        String code = code();
        var key = UUID.randomUUID();
        String input = createBody(source, code, futureSchedule());

        long round = created(create(manager, key, input), false);
        assertThat(jdbc.queryForObject("""
                SELECT v.PhienBanKetQua
                FROM dbo.RLDot d JOIN dbo.RLDotPhienBanKetQua v ON v.DotID=d.ID
                WHERE d.ID=? AND d.HocKyID=? AND d.BieuMauID=? AND d.TrangThai=0
                """, Long.class, round, source.semester(), source.form())).isZero();
        assertThat(jdbc.queryForObject("SELECT DATALENGTH(PhienBan) FROM dbo.RLDotPhienBan WHERE DotID=?",
                Integer.class, round)).isEqualTo(8);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLDotBienNhan WHERE DotID=? AND NguoiDungID=?",
                Integer.class, round, manager)).isOne();
        assertThat(auditActions(manager)).containsExactly("RL_TAO_DOT");

        when(SYNC.acquireVerifiedSnapshotGate(PLANS))
                .thenThrow(new FoundationSyncReadPort.ReadUnavailable("SYNC_IN_PROGRESS", "Synthetic unavailable gate"));
        try {
            assertThat(created(create(manager, key, input), true)).isEqualTo(round);
            create(manager, UUID.randomUUID(), input).andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.errorCode").value("SYNC_IN_PROGRESS"));
            when(ACCESS.checkManagement(manager, DRL, MANAGE))
                    .thenReturn(AuthorizationDecision.allow(), AuthorizationDecision.allow(),
                            AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED));
            clearInvocations(ACCESS);
            create(manager, key, input).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.errorCode").value("PERMISSION_REVOKED_OR_CHANGED"))
                    .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
            verify(ACCESS, times(3)).checkManagement(manager, DRL, MANAGE);
        } finally {
            doReturn(SNAPSHOT).when(SYNC).acquireVerifiedSnapshotGate(PLANS);
            allow(manager, MANAGE);
        }
        assertThat(auditActions(manager)).containsExactly("RL_TAO_DOT");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLDot WHERE HocKyID=?", Integer.class,
                source.semester())).isOne();
        create(manager, key, input.replace(code, code())).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_KEY_REUSED"));
        create(manager, UUID.randomUUID(), createBody(seedSource(), code, futureSchedule()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("DRL_ROUND_CODE_EXISTS"));
    }

    @Test
    void returnsInProgressForTheSameKeyWhileTheFirstPostHoldsItsLock() throws Exception {
        long manager = actor(MANAGE);
        var source = seedSource();
        var key = UUID.randomUUID();
        String input = createBody(source, code(), futureSchedule());
        var locksHeld = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(SEMESTERS.findById(source.semester())).thenAnswer(call -> {
            var semester = lockedSemester(source.semester());
            locksHeld.countDown();
            assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
            return semester;
        });

        try (var worker = Executors.newSingleThreadExecutor()) {
            var first = worker.submit(() -> created(create(manager, key, input), false));
            try {
                assertThat(locksHeld.await(10, TimeUnit.SECONDS)).isTrue();
                create(manager, key, input).andExpect(status().isConflict())
                        .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_IN_PROGRESS"));
            } finally {
                release.countDown();
            }
            long firstId = first.get(10, TimeUnit.SECONDS);
            assertThat(created(create(manager, key, input), true)).isEqualTo(firstId);
            assertThat(auditActions(manager)).containsExactly("RL_TAO_DOT");
        }
    }

    @Test
    void concurrentCreatesAllowOnlyOneUnpublishedRoundAndAPublishedRoundAllowsTheNext() throws Exception {
        long manager = actor(MANAGE);
        var source = seedSource();
        var schedule = historicalSchedule();
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> create(manager, UUID.randomUUID(), createBody(source, code(), schedule)).andReturn());
            var second = workers.submit(() -> create(manager, UUID.randomUUID(), createBody(source, code(), schedule)).andReturn());
            var responses = List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)).stream()
                    .map(result -> result.getResponse()).toList();
            assertThat(responses).extracting(response -> response.getStatus()).containsExactlyInAnyOrder(201, 409);
            var conflict = responses.stream().filter(response -> response.getStatus() == 409).findFirst().orElseThrow();
            assertThat(JSON.readTree(conflict.getContentAsByteArray()).path("errorCode").textValue())
                    .isEqualTo("DRL_UNPUBLISHED_ROUND_EXISTS");
            assertThat(auditActions(manager)).containsExactly("RL_TAO_DOT");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLDot WHERE HocKyID=?", Integer.class,
                    source.semester())).isOne();
            var accepted = responses.stream().filter(response -> response.getStatus() == 201).findFirst().orElseThrow();
            long firstId = Long.parseLong(JSON.readTree(accepted.getContentAsByteArray()).path("roundId").textValue());
            var beforePublication = round(manager, firstId);
            markPublished(firstId, manager);
            change(manager, PATH + "/" + firstId + "/lich", beforePublication.tag(), scheduleBody(schedule))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("DRL_ROUND_CHANGE_FORBIDDEN"));
            long next = created(create(manager, UUID.randomUUID(), createBody(source, code(), schedule)), false);
            assertThat(next).isNotEqualTo(firstId);
            assertThat(jdbc.queryForList("SELECT TrangThai FROM dbo.RLDot WHERE HocKyID=? ORDER BY ID",
                    Integer.class, source.semester())).containsExactly(2, 0);
        }
    }

    @Test
    void auditFailureRollsBackRoundCompanionAndRevision() throws Exception {
        long nonexistentActor = Long.MAX_VALUE;
        allow(nonexistentActor, MANAGE);
        var source = seedSource();
        String code = code();
        create(nonexistentActor, UUID.randomUUID(), createBody(source, code, futureSchedule()))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.errorCode").value("INTERNAL_ERROR"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLDot WHERE HocKyID=?", Integer.class,
                source.semester())).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLDotBienNhan WHERE NguoiDungID=?", Integer.class,
                nonexistentActor)).isZero();
        assertThat(auditActions(nonexistentActor)).isEmpty();
    }

    @Test
    void scheduleReturnsTheExactNewBodyAndRejectsTheOldTagEvenForANoop() throws Exception {
        long manager = actor(MANAGE);
        var input = futureSchedule();
        var source = seedSource();
        String code = code();
        long round = created(create(manager, UUID.randomUUID(), createBody(source, code, input)), false);
        when(STUDENTS.semesterIdentities(Set.of(source.semester()))).thenReturn(Map.of(source.semester(),
                new StudentReferenceSource.SemesterIdentity(source.semester(), "HK2099", "Học kỳ 2099")));
        var original = round(manager, round);
        assertThat(original.data().path("semesterCode").asText()).isEqualTo("HK2099");
        assertThat(original.data().path("semesterName").asText()).isEqualTo("Học kỳ 2099");
        assertThat(original.data().path("formCode").asText()).isNotBlank();
        assertThat(original.data().path("formVersion").asInt()).isEqualTo(1);
        assertThat(original.data().path("formTitle").asText()).isEqualTo("Mẫu điểm rèn luyện tổng hợp");
        mvc.perform(as(manager, get(PATH).param("semesterId", Long.toString(source.semester()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].semesterCode").value("HK2099"))
                .andExpect(jsonPath("$.items[0].semesterName").value("Học kỳ 2099"))
                .andExpect(jsonPath("$.items[0].formVersion").value(1))
                .andExpect(jsonPath("$.items[0].formTitle").value("Mẫu điểm rèn luyện tổng hợp"));
        assertThat(original.data().path("schedule").path("selfStartAt").asText())
                .isEqualTo(input.path("selfStartAt").asText());
        var updatedSchedule = ((ObjectNode) original.data().path("schedule")).deepCopy();
        updatedSchedule.put("classDeadline", "2099-02-02T17:00:00.0000001Z");
        String body = scheduleBody(updatedSchedule);
        String path = PATH + "/" + round + "/lich";

        mvc.perform(as(manager, patch(path).contentType(MediaType.APPLICATION_JSON).content(body)))
                .andExpect(status().isPreconditionRequired()).andExpect(jsonPath("$.errorCode").value("PRECONDITION_REQUIRED"));
        change(manager, path, "W/" + original.tag(), body).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_PRECONDITION_HEADER"));
        var invalidSchedule = updatedSchedule.deepCopy().put("semesterId", "1");
        change(manager, path, original.tag(), scheduleBody(invalidSchedule)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("schedule.semesterId"));
        var updated = tagged(change(manager, path, original.tag(), body).andExpect(status().isOk()), "round", round);
        assertThat(updated.tag()).isNotEqualTo(original.tag());
        assertThat(updated.data().path("schedule")).isEqualTo(updatedSchedule);
        assertThat(round(manager, round)).isEqualTo(updated);

        change(manager, path, original.tag(), body).andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.errorCode").value("ETAG_MISMATCH"));
        change(manager, path, updated.tag(), body).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("DRL_NO_CHANGE"));
        assertThat(round(manager, round)).isEqualTo(updated);
        assertThat(auditActions(manager)).containsExactly("RL_TAO_DOT", "RL_SUA_LICH");
    }

    @Test
    void personalDeadlineSurvivesScheduleHashChangesAndUsesStrictC5Bounds() throws Exception {
        long manager = actor(MANAGE);
        var roster = roster();
        String path = deadlinePath(roster.round(), roster.first());
        var initial = deadline(manager, roster);
        assertThat(initial.data().path("extendedSelfDeadline").isNull()).isTrue();
        assertThat(initial.data().path("effectiveSelfDeadline")).isEqualTo(initial.data().path("commonSelfDeadline"));
        assertThat(initial.data().path("allowedActions").get(0).asText()).isEqualTo("grantDeadline");

        var oldRound = round(manager, roster.round());
        var schedule = ((ObjectNode) oldRound.data().path("schedule")).deepCopy();
        var classEnd = Instant.parse(schedule.path("classDeadline").asText()).plus(1, ChronoUnit.DAYS);
        schedule.put("classDeadline", UTC.format(classEnd));
        change(manager, PATH + "/" + roster.round() + "/lich", oldRound.tag(),
                scheduleBody(schedule)).andExpect(status().isOk());
        var afterSchedule = deadline(manager, roster);
        assertThat(afterSchedule.token()).isEqualTo(initial.token());
        assertThat(afterSchedule.tag()).isNotEqualTo(initial.tag());
        change(manager, path, initial.tag(), deadlineBody(classEnd)).andExpect(status().isPreconditionFailed());
        for (Instant invalid : List.of(Instant.parse(afterSchedule.data().path("commonSelfDeadline").asText()),
                classEnd.plusNanos(100))) {
            change(manager, path, afterSchedule.tag(), deadlineBody(invalid)).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("DRL_PERSONAL_DEADLINE_CONFLICT"));
        }
        var granted = tagged(change(manager, path, afterSchedule.tag(), deadlineBody(classEnd)).andExpect(status().isOk())
                .andExpect(jsonPath("$.allowedActions").value(contains("updateDeadline", "revokeDeadline"))),
                "deadline", roster.first());
        assertThat(Instant.parse(granted.data().path("effectiveSelfDeadline").asText())).isEqualTo(classEnd);

        Instant shorter = classEnd.minus(1, ChronoUnit.HOURS);
        var revised = tagged(change(manager, path, granted.tag(), deadlineBody(shorter)).andExpect(status().isOk()),
                "deadline", roster.first());
        assertThat(Instant.parse(revised.data().path("effectiveSelfDeadline").asText())).isEqualTo(shorter);
        var revoked = tagged(change(manager, path, revised.tag(), deadlineBody(null)).andExpect(status().isOk())
                .andExpect(jsonPath("$.extendedSelfDeadline").value(nullValue())), "deadline", roster.first());
        assertThat(revoked.data().path("effectiveSelfDeadline")).isEqualTo(revoked.data().path("commonSelfDeadline"));
        assertThat(deadline(manager, roster)).isEqualTo(revoked);
        assertThat(auditActions(manager)).containsExactly("RL_SUA_LICH", "CAP_HAN_SV", "SUA_HAN_SV", "HUY_HAN_SV");
        assertThat(deadlineAudit(manager, roster.first())).containsExactly(
                new DeadlineAudit("CAP_HAN_SV", REASON, "thoi_diem", "null", "co_gia_tri", null, classEnd),
                new DeadlineAudit("SUA_HAN_SV", REASON, "thoi_diem", "co_gia_tri", "co_gia_tri", classEnd, shorter),
                new DeadlineAudit("HUY_HAN_SV", REASON, "thoi_diem", "co_gia_tri", "null", shorter, null));
    }

    @Test
    void reviewAndAdjustmentSeeMetadataAtFacultySignatureButApprovalWaitsForCtsv() throws Exception {
        var data = roster();
        long reader = actor("drl.round.read");
        long adjuster = actor("drl.record.adjust");
        long approver = actor("drl.round.approve");
        String path = PATH + "/" + data.round();
        String semester = jdbc.queryForObject("SELECT HocKyID FROM dbo.RLDot WHERE ID=?", String.class, data.round());

        mvc.perform(as(reader, get(path))).andExpect(status().isOk())
                .andExpect(jsonPath("$.schedule").exists()).andExpect(jsonPath("$.allowedActions", hasSize(0)))
                .andExpect(header().doesNotExist(HttpHeaders.ETAG));
        mvc.perform(as(adjuster, get(path))).andExpect(status().isNotFound());

        fixtures.executeWithoutResult(status -> signByFaculty(data.round(), data.root()));
        for (long actor : List.of(adjuster, actor("drl.record.review"))) {
            mvc.perform(as(actor, get(path))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.schedule").doesNotHaveJsonPath())
                    .andExpect(jsonPath("$.allowedActions", hasSize(0)))
                    .andExpect(header().doesNotExist(HttpHeaders.ETAG));
        }
        mvc.perform(as(approver, get(path))).andExpect(status().isNotFound());
        mvc.perform(as(approver, get(PATH).param("semesterId", semester))).andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(0)).andExpect(jsonPath("$.items", hasSize(0)));

        confirmByCtsv(actor(MANAGE), data.root());
        mvc.perform(as(approver, get(path))).andExpect(status().isOk())
                .andExpect(jsonPath("$.schedule").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.allowedActions", hasSize(0)))
                .andExpect(header().doesNotExist(HttpHeaders.ETAG));
    }

    @Test
    void rejectsCrossRoundBallotIdsAndMasksSchedulesForAuxiliaryReaders() throws Exception {
        long manager = actor(MANAGE);
        long reviewer = actor("drl.record.review");
        var first = roster();
        var other = roster();
        var old = deadline(manager, first);
        String crossRound = deadlinePath(other.round(), first.first());
        mvc.perform(as(manager, get(crossRound))).andExpect(status().isNotFound());
        change(manager, crossRound, old.tag(), deadlineBody(Instant.now().truncatedTo(ChronoUnit.MILLIS).plus(1, ChronoUnit.HOURS)))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));
        mvc.perform(as(reviewer, get(deadlinePath(first.round(), first.first())))).andExpect(status().isForbidden());
        mvc.perform(as(reviewer, patch(PATH + "/" + first.round() + "/lich")
                        .contentType(MediaType.APPLICATION_JSON).content("{")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
        mvc.perform(as(reviewer, get(PATH + "/" + first.round()))).andExpect(status().isNotFound());

        markPublished(manager, first);
        mvc.perform(as(manager, get(deadlinePath(first.round(), first.first())))).andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.ETAG)).andExpect(jsonPath("$.allowedActions", hasSize(0)));
        mvc.perform(as(reviewer, get(PATH + "/" + first.round()))).andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.ETAG)).andExpect(jsonPath("$.schedule").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.allowedActions", hasSize(0)));
        long semester = jdbc.queryForObject("SELECT HocKyID FROM dbo.RLDot WHERE ID=?", Long.class, first.round());
        mvc.perform(as(reviewer, get(PATH).param("semesterId", Long.toString(semester))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].roundId").value(Long.toString(first.round())));
    }

    @Test
    void deadlineTotalCoversOnlyMatchingBallotsEvenPastTheLastPage() throws Exception {
        long manager = actor(MANAGE);
        var data = roster();
        String path = PATH + "/" + data.round() + "/han-tu-danh-gia";
        mvc.perform(as(manager, get(path).param("page", "1").param("size", "1")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.items[0].ballotId").value(Long.toString(data.second())));
        mvc.perform(as(manager, get(path).param("page", "2").param("size", "1")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.items").isEmpty());
    }

    @Test
    void listsOnlyTheRequestedBallot() throws Exception {
        long manager = actor(MANAGE);
        var roster = roster();
        long studentId = jdbc.queryForObject("SELECT SinhVienID FROM dbo.RLPhieu WHERE ID=?", Long.class, roster.first());
        long classId = jdbc.queryForObject("SELECT LopID FROM dbo.RLLopDot WHERE ID=?", Long.class, roster.root());
        var student = new StudentReferenceSource.StudentIdentity(studentId, "SV-TEST", "Họ tên giả lập", null);
        var evaluationClass = new StudentReferenceSource.TrainingClass(classId, "22T_DT1", "22T_DT1");
        when(STUDENTS.studentIdentities(Set.of(studentId))).thenReturn(Map.of(studentId, student));
        when(STUDENTS.classIdentities(Set.of(classId))).thenReturn(Map.of(classId, evaluationClass));
        mvc.perform(as(manager, get(PATH + "/" + roster.round() + "/han-tu-danh-gia")
                        .param("classRoundId", Long.toString(roster.root())).param("studentId", Long.toString(studentId))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.meta.roundId").value(Long.toString(roster.round())))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].ballotId").value(Long.toString(roster.first())))
                .andExpect(jsonPath("$.items[0].evaluationClassId").value(Long.toString(classId)))
                .andExpect(jsonPath("$.items[0].evaluationClassName").value("22T_DT1"))
                .andExpect(jsonPath("$.items[0].studentCode").value("SV-TEST"))
                .andExpect(jsonPath("$.items[0].studentName").value("Họ tên giả lập"))
                .andExpect(jsonPath("$.items[0].individualScore").doesNotHaveJsonPath());
        mvc.perform(as(manager, get(deadlinePath(roster.round(), roster.first()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.evaluationClassId").value(Long.toString(classId)))
                .andExpect(jsonPath("$.evaluationClassName").value("22T_DT1"))
                .andExpect(jsonPath("$.studentCode").value("SV-TEST"))
                .andExpect(jsonPath("$.studentName").value("Họ tên giả lập"));
        verify(STUDENTS, times(2)).studentIdentities(Set.of(studentId));
        verify(STUDENTS, times(2)).classIdentities(Set.of(classId));
    }

    @Test
    void onlyMainSemestersCountTowardsPagesEvenWhenSummerPrecedesTheRequestedRow() throws Exception {
        var rows = List.of(term(1, "2410"), term(2, "2420"), term(3, "2421"), term(4, "2510"), term(5, "x210"));
        when(STUDENTS.findSemesters(eq(SNAPSHOT), eq("học kỳ"), anyInt(), anyInt())).thenAnswer(call -> {
                    int page = call.getArgument(2);
                    int size = call.getArgument(3);
                    return new AcademicSemesterSource.Page(rows.stream().skip((long) page * size).limit(size).toList(),
                            page, size, rows.size());
                });
        mvc.perform(as(actor(MANAGE), get(PATH + "/hoc-ky").param("keyword", "học kỳ").param("page", "1").param("size", "2")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(3))
                .andExpect(jsonPath("$.items", hasSize(1))).andExpect(jsonPath("$.items[0].semesterId").value("4"))
                .andExpect(jsonPath("$.items[0].semesterCode").value("2510"))
                .andExpect(jsonPath("$.items[0].allowedActions", hasSize(0)));
    }

    @Test
    void semesterSearchAndCreationRequireTheGrantAfterReadingTheSource() throws Exception {
        long manager = actor(MANAGE);
        var source = seedSource();
        var revoked = new AtomicBoolean();
        when(ACCESS.checkManagement(manager, DRL, MANAGE)).thenAnswer(call -> revoked.get()
                ? AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED) : AuthorizationDecision.allow());
        when(STUDENTS.findSemesters(eq(SNAPSHOT), eq("2510"), anyInt(), anyInt())).thenAnswer(call -> {
            revoked.set(true);
            return new AcademicSemesterSource.Page(List.of(term(1, "2510")), 0, 100, 1);
        });
        mvc.perform(as(manager, get(PATH + "/hoc-ky").param("keyword", "2510"))).andExpect(status().isForbidden());
        revoked.set(false);
        when(STUDENTS.semesterStatus(SNAPSHOT, source.semester())).thenAnswer(call -> {
            revoked.set(true);
            return PRESENT;
        });
        create(manager, UUID.randomUUID(), createBody(source, code(), futureSchedule())).andExpect(status().isForbidden());
        assertThat(auditActions(manager)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLDot WHERE HocKyID=?", Integer.class, source.semester())).isZero();
    }

    @Test
    void creatingByIdCannotBypassTheSemesterFilter() throws Exception {
        long manager = actor(MANAGE);
        var source = seedSource();
        for (String code : List.of("2521", "2511", "DEV-2026-1")) {
            doReturn(Optional.of(term(source.semester(), code))).when(SEMESTERS).findById(source.semester());
            create(manager, UUID.randomUUID(), createBody(source, code(), futureSchedule()))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("DRL_SEMESTER_NOT_ELIGIBLE"));
        }
        assertThat(auditActions(manager)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLDot WHERE HocKyID=?", Integer.class, source.semester())).isZero();
    }

    @Test
    void nonBreakingSpacesCannotStandInForRoundFieldsOrAnAuditReason() throws Exception {
        long manager = actor(MANAGE);
        String empty = "\u00a0\u202f\u2007\u00a0\u202f";
        ObjectNode body = (ObjectNode) JSON.readTree(createBody(seedSource(), code(), futureSchedule()));
        for (String field : List.of("roundCode", "title")) {
            create(manager, UUID.randomUUID(), body.deepCopy().put(field, empty).toString())
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value(field));
        }
        var data = roster();
        var original = deadline(manager, data);
        var end = Instant.parse(original.data().path("classDeadline").asText());
        change(manager, deadlinePath(data.round(), data.first()), original.tag(), deadlineBody(end).replace(REASON, empty))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("reason"));
        assertThat(deadline(manager, data)).isEqualTo(original);
        assertThat(auditActions(manager)).isEmpty();
    }

    @Test
    void enforcesAuthorizationBeforeQueryParsingAndLimitsJsonNestingAndSize() throws Exception {
        long outsider = insert(jdbc, "INSERT dbo.nguoi_dung(ho_ten) VALUES (N'DRL103 outsider')");
        for (var request : List.of(
                get(PATH).param("status", "UNKNOWN").param("extra", "1"),
                get(PATH + "/0"),
                get(PATH + "/hoc-ky").param("extra", "1"),
                get(PATH + "/0/han-tu-danh-gia").param("studentId", "bad"),
                get(PATH + "/0/phieu/0/han-tu-danh-gia"))) {
            mvc.perform(as(outsider, request))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
        }

        long manager = actor(MANAGE);
        String deeplyNested = "{\"a\":{\"b\":{\"c\":{\"d\":{\"e\":{\"f\":{\"g\":{\"h\":{\"i\":1}}}}}}}}}";
        create(manager, UUID.randomUUID(), deeplyNested)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
        mvc.perform(as(manager, post(PATH).contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .content(new byte[16_385])))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.errorCode").value("PAYLOAD_TOO_LARGE"));
    }

    private static AcademicSemesterSource.Semester term(long id, String code) {
        return new AcademicSemesterSource.Semester(id, code, "Học kỳ giả lập", null, null, null, null, true, null);
    }

    private static Optional<AcademicSemesterSource.Semester> lockedSemester(long semester) {
        // The stub models the public source port's locking contract in the transaction under test.
        return jdbc.query("SELECT id FROM dbo.hoc_ky WITH (UPDLOCK,HOLDLOCK) WHERE id=?",
                (rs, row) -> term(rs.getLong(1), "2520"), semester).stream().findFirst();
    }

    private static long actor(String permission) {
        long actor = insert(jdbc, "INSERT dbo.nguoi_dung(ho_ten) VALUES (N'DRL103 round API test')");
        allow(actor, permission);
        return actor;
    }

    private static void allow(long actor, String permission) {
        when(ACCESS.checkManagement(actor, DRL, permission)).thenReturn(AuthorizationDecision.allow());
        when(ACCESS.resolveManagementPermissions(actor, DRL)).thenReturn(new EffectivePermissionView(Set.of(permission)));
    }

    private record Source(long semester, long form) {}

    private static Source seedSource() {
        var source = fixtures.execute(status -> {
            long semester = insert(jdbc, "INSERT dbo.hoc_ky(ma) VALUES (?)", code());
            long form = DrlFormFixture.call(jdbc, null, DrlFormFixture.createPayload(code())).id();
            return new Source(semester, form);
        });
        when(STUDENTS.semesterStatus(SNAPSHOT, source.semester())).thenReturn(PRESENT);
        return source;
    }

    private static DrlDossierFixture.ClassData roster() {
        return fixtures.execute(status -> DrlDossierFixture.createWithRevision(jdbc));
    }

    private static String code() {
        return "DRL103-" + UUID.randomUUID();
    }

    private static ObjectNode futureSchedule() {
        return schedule("2099-01-30T17:00:00.1234567Z", "2099-02-01T01:00:00Z", "2099-02-02T17:00:00Z");
    }

    private static ObjectNode historicalSchedule() {
        return schedule("2020-01-01T00:00:00Z", "2020-01-02T00:00:00Z", "2020-01-03T00:00:00Z");
    }

    private static ObjectNode schedule(String start, String middle, String end) {
        return JSON.createObjectNode().put("selfStartAt", start).put("commonSelfDeadline", middle)
                .put("classStartAt", middle).put("classDeadline", end);
    }

    private static String createBody(Source source, String code, JsonNode schedule) {
        var body = JSON.createObjectNode().put("roundCode", code).put("title", "Đợt điểm rèn luyện tổng hợp")
                .put("semesterId", Long.toString(source.semester())).put("formVersionId", Long.toString(source.form()));
        body.set("schedule", schedule);
        return body.toString();
    }

    private static String scheduleBody(JsonNode schedule) {
        var body = JSON.createObjectNode().put("reason", REASON);
        body.set("schedule", schedule);
        return body.toString();
    }

    private static String deadlineBody(Instant deadline) {
        var body = JSON.createObjectNode().put("reason", REASON);
        if (deadline == null) {
            body.putNull("extendedSelfDeadline");
        } else {
            body.put("extendedSelfDeadline", UTC.format(deadline));
        }
        return body.toString();
    }

    private static ResultActions create(long actor, UUID key, String content) throws Exception {
        return mvc.perform(as(actor, post(PATH).contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", key.toString()).content(content)));
    }

    private static ResultActions change(long actor, String path, String tag, String content) throws Exception {
        return mvc.perform(as(actor, patch(path).contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.IF_MATCH, tag).content(content)));
    }

    private static long created(ResultActions actions, boolean replayed) throws Exception {
        var response = actions.andExpect(status().isCreated()).andExpect(jsonPath("$.roundId").isString())
                .andExpect(header().string("Idempotency-Replayed", Boolean.toString(replayed))).andReturn().getResponse();
        long id = Long.parseLong(JSON.readTree(response.getContentAsByteArray()).path("roundId").textValue());
        assertThat(response.getHeader(HttpHeaders.LOCATION)).isEqualTo(PATH + "/" + id);
        return id;
    }

    private record Tagged(JsonNode data, String tag, String token) {}

    private static Tagged tagged(ResultActions actions, String resource, long id) throws Exception {
        var response = actions.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store, private"))
                .andExpect(header().string(HttpHeaders.VARY, HttpHeaders.AUTHORIZATION)).andReturn().getResponse();
        byte[] body = response.getContentAsByteArray();
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        String tag = response.getHeader(HttpHeaders.ETAG);
        String sql = "round".equals(resource) ? "SELECT PhienBan FROM dbo.RLDotPhienBan WHERE DotID=?"
                : "SELECT PhienBan FROM dbo.RLPhieuPhienBan WHERE PhieuID=?";
        String token = HexFormat.of().formatHex(jdbc.queryForObject(sql, byte[].class, id));
        assertThat(tag).isEqualTo("\"drl-" + resource + "-" + id + "-v1-" + token + "-" + digest + "\"");
        return new Tagged(JSON.readTree(body), tag, token);
    }

    private static Tagged round(long actor, long round) throws Exception {
        return tagged(mvc.perform(as(actor, get(PATH + "/" + round))).andExpect(status().isOk()), "round", round);
    }

    private static Tagged deadline(long actor, DrlDossierFixture.ClassData roster) throws Exception {
        return tagged(mvc.perform(as(actor, get(deadlinePath(roster.round(), roster.first()))))
                .andExpect(status().isOk()), "deadline", roster.first());
    }

    private static String deadlinePath(long round, long ballot) {
        return PATH + "/" + round + "/phieu/" + ballot + "/han-tu-danh-gia";
    }

    private static List<String> auditActions(long actor) {
        return jdbc.queryForList("SELECT hanh_dong FROM dbo.nhat_ky_thao_tac WHERE nguoi_dung_id=? ORDER BY id",
                String.class, actor);
    }

    private record DeadlineAudit(String action, String reason, String kind, String oldState, String newState,
                                 Instant oldValue, Instant newValue) {}

    private static List<DeadlineAudit> deadlineAudit(long actor, long ballot) {
        return jdbc.query("""
                SELECT a.hanh_dong,a.ly_do,d.kieu_gia_tri,d.trang_thai_gia_tri_cu,d.trang_thai_gia_tri_moi,
                       d.thoi_diem_cu,d.thoi_diem_moi
                FROM dbo.nhat_ky_thao_tac AS a
                JOIN dbo.chi_tiet_nhat_ky_thao_tac AS d ON d.nhat_ky_id=a.id
                WHERE a.nguoi_dung_id=? AND a.loai_doi_tuong=N'RLPhieu' AND a.doi_tuong_id=?
                  AND d.ten_truong=N'HanGiaHanSV'
                ORDER BY a.id
                """, (row, index) -> new DeadlineAudit(row.getString(1), row.getString(2), row.getString(3),
                row.getString(4), row.getString(5), instant(row.getObject(6, OffsetDateTime.class)),
                instant(row.getObject(7, OffsetDateTime.class))), actor, Long.toString(ballot));
    }

    private static Instant instant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }

    private static void markPublished(long round, long manager) {
        fixtures.executeWithoutResult(status -> {
            String code = code();
            long unit = insert(jdbc, "INSERT dbo.don_vi(ma) VALUES (?)", code);
            long classroom = insert(jdbc, "INSERT dbo.lop_sinh_hoat(ma,khoa_quan_ly_id) VALUES (?,?)", code, unit);
            long faculty = insert(jdbc, "INSERT dbo.RLKhoaDot(DotID,KhoaID) VALUES (?,?)", round, unit);
            long root = insert(jdbc, "INSERT dbo.RLLopDot(KhoaDotID,LopID) VALUES (?,?)", faculty, classroom);
            publishFixture(round, manager, root, faculty);
        });
    }

    private static void markPublished(long manager, DrlDossierFixture.ClassData roster) {
        fixtures.executeWithoutResult(status -> publishFixture(roster.round(), manager, roster.root(), roster.facultyRound()));
    }

    private static void signByFaculty(long round, long root) {
        jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", round);
        DrlDossierFixture.closeClass(jdbc, root);
        DrlDossierFixture.pair(jdbc, root);
        DrlDossierFixture.complete(jdbc, root);
        jdbc.update("UPDATE dbo.RLLopDot SET NgayGuiKhoa=SYSUTCDATETIME(),NgayKhoaKy=SYSUTCDATETIME() WHERE ID=?", root);
    }

    private static void confirmByCtsv(long manager, long root) {
        jdbc.update("UPDATE dbo.RLLopDot SET NguoiXNCTSVID=?,NgayXNCTSV=SYSUTCDATETIME() WHERE ID=?", manager, root);
    }

    private static void publishFixture(long round, long manager, long root, long faculty) {
        signByFaculty(round, root);
        confirmByCtsv(manager, root);
        jdbc.update("UPDATE dbo.RLKhoaDot SET NgayGuiCTSV=SYSUTCDATETIME() WHERE ID=?", faculty);
        jdbc.update("UPDATE dbo.RLDot SET TrangThai=2,PhienBanKetQuaCongBo=0 WHERE ID=?", round);
    }
}
