package pbl6.ctsv.drl.round;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
import pbl6.ctsv.drl.fixture.DrlFormFixture;
import pbl6.ctsv.drl.fixture.DrlManagementWebFixture;
import pbl6.ctsv.drl.round.DrlRoundTestSupport.Source;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.drl.fixture.DrlDossierFixture.insert;
import static pbl6.ctsv.drl.fixture.DrlFormWebFixture.as;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.ACCESS;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.JSON;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.MANAGE;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.SEMESTERS;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.SNAPSHOT;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.STUDENTS;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.SYNC;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.fixtures;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.jdbc;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.mvc;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.PATH;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.PLANS;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.actor;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.allow;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.auditActions;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.change;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.code;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.confirmByCtsv;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.create;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.createBody;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.created;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.deadline;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.deadlineBody;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.deadlinePath;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.futureSchedule;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.historicalSchedule;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.lockedSemester;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.managerActor;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.markPublished;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.openRoster;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.openRosterDuringSelfAssessment;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.roster;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.round;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.schedule;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.scheduleBody;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.seedSource;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.signByFaculty;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.tagged;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.term;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;
import static pbl6.ctsv.foundation.api.StudentReferenceSource.SemesterStatus.PRESENT;

/** Real SQL Server and MockMvc IT for round creation, semester gates, schedule updates, and auxiliary visibility. */
@Tag("drl-sql")
class DrlRoundApiIT {
    @BeforeAll
    static void start() throws Exception {
        DrlManagementWebFixture.start();
    }

    @BeforeEach
    void resetDefaults() {
        DrlRoundTestSupport.resetDefaults();
    }

    @AfterAll
    static void stop() {
        DrlManagementWebFixture.stop();
    }

    @Test
    void createsWithNoTechnicalCodeAndReplaysAfterDeletionWithoutResurrectingTheRound() throws Exception {
        long manager = managerActor();
        var source = seedSource();
        var key = UUID.randomUUID();
        var body = (ObjectNode) JSON.readTree(createBody(source, code(), futureSchedule()));
        body.remove("roundCode");
        body.put("title", "  Kỳ  II   — ĐRL ");
        long id = created(create(manager, key, body.toString()), false);
        var detail = round(manager, id);
        assertThat(detail.data().path("title").asText()).isEqualTo("Kỳ II — ĐRL");
        assertThat(detail.data().path("roundCode").asText()).isNotBlank();
        assertThat(detail.data().path("allowedActions").toString()).contains("\"delete\"");
        mvc.perform(as(manager, delete(PATH + "/" + id).contentType(MediaType.APPLICATION_JSON)
                        .header(HttpHeaders.IF_MATCH, detail.tag()).content("{\"reason\":\" \"}")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("reason"));
        mvc.perform(as(actor("drl.round.read"), delete(PATH + "/" + id).contentType(MediaType.APPLICATION_JSON)
                        .header(HttpHeaders.IF_MATCH, detail.tag()).content("{\"reason\":\"Chọn nhầm mẫu\"}")))
                .andExpect(status().isForbidden());
        mvc.perform(as(manager, delete(PATH + "/" + id).contentType(MediaType.APPLICATION_JSON)
                        .header(HttpHeaders.IF_MATCH, detail.tag()).content("{\"reason\":\"Chọn nhầm mẫu\"}")))
                .andExpect(status().isNoContent());
        assertThat(created(create(manager, key, body.toString()), true)).isEqualTo(id);
        mvc.perform(as(manager, get(PATH + "/" + id))).andExpect(status().isNotFound());
        assertThat(jdbc.queryForList("""
                SELECT c.ten_truong FROM dbo.chi_tiet_nhat_ky_thao_tac c
                JOIN dbo.nhat_ky_thao_tac n ON n.id = c.nhat_ky_id
                WHERE n.nguoi_dung_id = ? AND n.hanh_dong = 'RL_XOA_DOT' AND n.doi_tuong_id = ?
                  AND n.ly_do = N'Chọn nhầm mẫu' AND c.trang_thai_gia_tri_cu = 'co_gia_tri'
                  AND c.trang_thai_gia_tri_moi = 'khong_ton_tai'
                """, String.class, manager, String.valueOf(id))).containsExactlyInAnyOrder(
                "MaDot", "TenDot", "HocKyID", "BieuMauID", "TrangThai", "BatDauSV", "KetThucSV", "BatDauLop", "KetThucLop");
        long replacement = created(create(manager, UUID.randomUUID(), body.toString()), false);
        assertThat(replacement).isNotEqualTo(id);
        assertThat(auditActions(manager)).containsExactly("RL_TAO_DOT", "RL_XOA_DOT", "RL_TAO_DOT");
    }

    @Test
    void rejectsCreationWhenSelfAssessmentAlreadyStarted() throws Exception {
        var source = seedSource();
        create(managerActor(), UUID.randomUUID(), createBody(source, code(), historicalSchedule()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("schedule.selfStartAt"));
    }

    @Test
    void draftReschedulesAfterExpiryAndRenamesInOneWriteButCannotRemoveAnOccupiedRound() throws Exception {
        long manager = managerActor();
        var data = roster();
        String path = PATH + "/" + data.round();
        var original = round(manager, data.round());
        var body = JSON.createObjectNode().put("title", "Chỉnh   lịch");
        body.set("schedule", futureSchedule());
        var updated = tagged(change(manager, path, original.tag(), body.toString())
                .andExpect(status().isOk()), "round", data.round());
        assertThat(updated.data().path("title").asText()).isEqualTo("Chỉnh lịch");
        var times = updated.data().path("schedule");
        for (String field : List.of("selfStartAt", "commonSelfDeadline", "classStartAt", "classDeadline")) {
            assertThat(Instant.parse(times.path(field).asText())).isEqualTo(Instant.parse(futureSchedule().path(field).asText()));
        }
        assertThat(updated.data().path("allowedActions").toString()).doesNotContain("\"delete\"");
        change(manager, path, original.tag(), body.toString()).andExpect(status().isPreconditionFailed());
        mvc.perform(as(manager, delete(path).contentType(MediaType.APPLICATION_JSON)
                        .header(HttpHeaders.IF_MATCH, updated.tag()).content("{\"reason\":\"Chọn nhầm mẫu\"}")))
                .andExpect(status().isConflict());
        assertThat(round(manager, data.round())).isEqualTo(updated);
    }

    @Test
    void draftAllowsRenamingAloneButKeepsTheSemesterAndFormPinnedAndLocksTheTitleOnOpening() throws Exception {
        long manager = managerActor();
        var data = roster();
        String path = PATH + "/" + data.round();
        var draft = round(manager, data.round());
        var body = JSON.createObjectNode().put("title", "Đợt xét bổ sung");
        body.set("schedule", draft.data().path("schedule"));
        for (String pinned : List.of("semesterId", "formVersionId")) {
            change(manager, path, draft.tag(), body.deepCopy().put(pinned, "1").toString())
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value(pinned));
        }
        var renamed = tagged(change(manager, path, draft.tag(), body.toString()).andExpect(status().isOk()),
                "round", data.round());
        assertThat(renamed.data().path("title").asText()).isEqualTo("Đợt xét bổ sung");
        assertThat(renamed.data().path("schedule")).isEqualTo(draft.data().path("schedule"));
        change(manager, path, renamed.tag(), body.toString()).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("DRL_NO_CHANGE"));
        jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", data.round());
        var open = round(manager, data.round());
        change(manager, path, open.tag(), body.put("title", "Đổi tên sau khi mở").toString())
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("DRL_ROUND_CHANGE_FORBIDDEN"));
        assertThat(round(manager, data.round())).isEqualTo(open);
        assertThat(auditActions(manager)).containsExactly("RL_SUA_DOT");
    }

    @Test
    void filtersByAcademicYearAndHalfAndShowsScopeOnlyForManagers() throws Exception {
        var data = roster();
        long semester = jdbc.queryForObject("SELECT HocKyID FROM dbo.RLDot WHERE ID=?", Long.class, data.round());
        when(STUDENTS.semesterIdentities(Set.of(semester))).thenReturn(Map.of(semester,
                new StudentReferenceSource.SemesterIdentity(semester, "2520", "Học kỳ II")));
        var path = PATH + "?semesterId=" + semester + "&academicYear=2025&semesterHalf=";
        long manager = managerActor();
        mvc.perform(as(manager, get(path + "2"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.meta.academicYears[0]").value(2025))
                .andExpect(jsonPath("$.items[0].schedule").exists())
                .andExpect(jsonPath("$.items[0].scope.studentCount").value(2))
                .andExpect(jsonPath("$.items[0].scope.facultyCount").value(1))
                .andExpect(jsonPath("$.items[0].scope.classCount").value(1));
        mvc.perform(as(manager, get(path + "1"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(0));
        mvc.perform(as(actor("drl.round.read"), get(path + "2"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].scope").doesNotHaveJsonPath());
    }

    @Test
    void pointsToTheSubmittedFormWhenTheRoundTriggerRejectsItsRatingScale() throws Exception {
        var source = fixtures.execute(status -> new Source(
                insert(jdbc, "INSERT dbo.hoc_ky(ma) VALUES (?)", code()),
                DrlFormFixture.legacyFormWithoutZeroRating(jdbc)));
        when(STUDENTS.semesterStatus(SNAPSHOT, source.semester())).thenReturn(PRESENT);
        String code = code();

        create(managerActor(), UUID.randomUUID(), createBody(source, code, futureSchedule()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DRL_ROUND_RATING_SCALE_INVALID"))
                .andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].scope").value("FIELD"))
                .andExpect(jsonPath("$.errors[0].field").value("formVersionId"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLDot WHERE MaDot=?", Integer.class, code)).isZero();
    }

    @Test
    void createsOneRoundWithRevisionZeroAndReplaysTheSameReceipt() throws Exception {
        long manager = managerActor();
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
        long manager = managerActor();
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
        long manager = managerActor();
        var source = seedSource();
        var schedule = futureSchedule();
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
            var beforePublication = tagged(change(manager, PATH + "/" + firstId + "/lich", round(manager, firstId).tag(),
                    scheduleBody(historicalSchedule())).andExpect(status().isOk()), "round", firstId);
            markPublished(firstId, manager);
            change(manager, PATH + "/" + firstId + "/lich", beforePublication.tag(), scheduleBody(schedule))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("DRL_ROUND_CHANGE_FORBIDDEN"));
            var nextBody = (ObjectNode) JSON.readTree(createBody(source, code(), schedule));
            nextBody.put("title", "  ĐỢT điểm  rèn luyện tổng hợp ");
            create(manager, UUID.randomUUID(), nextBody.toString()).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("DRL_ROUND_TITLE_EXISTS"))
                    .andExpect(jsonPath("$.errors[0].field").value("title"));
            nextBody.put("title", "Đợt điểm rèn luyện bổ sung");
            long next = created(create(manager, UUID.randomUUID(), nextBody.toString()), false);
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
        long manager = managerActor();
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
    void scheduleProtectionFreezesEarlyMilestonesOnlyOnceAnOpenRoundReachesClassScoring() throws Exception {
        long manager = managerActor();
        for (boolean open : List.of(false, true)) {
            var data = open ? openRoster() : roster();
            var current = round(manager, data.round());
            var base = (ObjectNode) current.data().path("schedule");
            Instant selfStart = Instant.parse(base.path("selfStartAt").asText());
            Instant commonEnd = Instant.parse(base.path("commonSelfDeadline").asText());
            Instant classStart = Instant.parse(base.path("classStartAt").asText());
            Instant classEnd = Instant.parse(base.path("classDeadline").asText());

            for (ObjectNode forbidden : List.of(
                    schedule(selfStart.minus(1, ChronoUnit.HOURS), commonEnd, classStart, classEnd),
                    schedule(selfStart.plus(1, ChronoUnit.HOURS), commonEnd, classStart, classEnd),
                    schedule(selfStart, commonEnd.minus(1, ChronoUnit.HOURS), classStart, classEnd),
                    schedule(selfStart, commonEnd.plus(1, ChronoUnit.HOURS), classStart.plus(1, ChronoUnit.HOURS), classEnd),
                    schedule(selfStart, commonEnd, classStart.minus(1, ChronoUnit.HOURS), classEnd),
                    schedule(selfStart, commonEnd, classStart.plus(1, ChronoUnit.HOURS), classEnd),
                    schedule(selfStart, commonEnd, classStart, classEnd.minus(1, ChronoUnit.HOURS)))) {
                var change = change(manager, PATH + "/" + data.round() + "/lich", current.tag(), scheduleBody(forbidden));
                if (open) {
                    change.andExpect(status().isConflict())
                            .andExpect(jsonPath("$.errorCode").value("DRL_PERSONAL_DEADLINE_CONFLICT"));
                } else {
                    current = tagged(change.andExpect(status().isOk()), "round", data.round());
                }
            }

            var extended = schedule(selfStart, commonEnd, classStart, classEnd.plus(2, ChronoUnit.HOURS));
            tagged(change(manager, PATH + "/" + data.round() + "/lich", current.tag(), scheduleBody(extended))
                    .andExpect(status().isOk()), "round", data.round());
        }
    }

    @Test
    void scheduleChangeBeforeClassStartProtectsActivePersonalDeadlinesAgainstCommonAndClassBounds() throws Exception {
        long manager = managerActor();
        var data = openRosterDuringSelfAssessment();
        var current = round(manager, data.round());
        var base = (ObjectNode) current.data().path("schedule");
        Instant selfStart = Instant.parse(base.path("selfStartAt").asText());
        Instant commonEnd = Instant.parse(base.path("commonSelfDeadline").asText());
        Instant classStart = Instant.parse(base.path("classStartAt").asText());
        Instant classEnd = Instant.parse(base.path("classDeadline").asText());

        var initialDeadline = deadline(manager, data);
        Instant personal = classStart.plus(2, ChronoUnit.HOURS);
        tagged(change(manager, deadlinePath(data.round(), data.first()), initialDeadline.tag(), deadlineBody(personal))
                .andExpect(status().isOk()), "deadline", data.first());

        for (Instant badCommon : List.of(personal, personal.plus(30, ChronoUnit.MINUTES))) {
            change(manager, PATH + "/" + data.round() + "/lich", current.tag(),
                    scheduleBody(schedule(selfStart, badCommon, badCommon, classEnd)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("DRL_PERSONAL_DEADLINE_CONFLICT"));
        }
        change(manager, PATH + "/" + data.round() + "/lich", current.tag(),
                scheduleBody(schedule(selfStart, commonEnd, classStart, personal.minusNanos(100))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DRL_PERSONAL_DEADLINE_CONFLICT"));
        change(manager, PATH + "/" + data.round() + "/lich", current.tag(),
                scheduleBody(schedule(commonEnd.minus(1, ChronoUnit.HOURS), commonEnd, classStart, classEnd)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DRL_PERSONAL_DEADLINE_CONFLICT"));

        Instant safeCommon = commonEnd.plus(1, ChronoUnit.HOURS);
        var updated = tagged(change(manager, PATH + "/" + data.round() + "/lich", current.tag(),
                scheduleBody(schedule(selfStart, safeCommon, classStart, personal)))
                .andExpect(status().isOk()), "round", data.round());
        assertThat(Instant.parse(updated.data().path("schedule").path("commonSelfDeadline").asText()))
                .isEqualTo(safeCommon);
        assertThat(Instant.parse(updated.data().path("schedule").path("classDeadline").asText()))
                .isEqualTo(personal);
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

        confirmByCtsv(managerActor(), data.root());
        mvc.perform(as(approver, get(path))).andExpect(status().isOk())
                .andExpect(jsonPath("$.schedule").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.allowedActions", hasSize(0)))
                .andExpect(header().doesNotExist(HttpHeaders.ETAG));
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
        mvc.perform(as(managerActor(), get(PATH + "/hoc-ky").param("keyword", "học kỳ").param("page", "1").param("size", "2")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(3))
                .andExpect(jsonPath("$.items", hasSize(1))).andExpect(jsonPath("$.items[0].semesterId").value("4"))
                .andExpect(jsonPath("$.items[0].semesterCode").value("2510"))
                .andExpect(jsonPath("$.items[0].allowedActions", hasSize(0)));
    }

    @Test
    void semesterSearchAndCreationRequireTheGrantAfterReadingTheSource() throws Exception {
        long manager = managerActor();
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
        long manager = managerActor();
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

        long manager = managerActor();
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
}
