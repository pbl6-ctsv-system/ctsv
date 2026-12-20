package pbl6.ctsv.drl.round;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlFormFixture;
import pbl6.ctsv.drl.fixture.DrlManagementWebFixture;
import pbl6.ctsv.drl.round.DrlRoundTestSupport.DeadlineAudit;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.drl.fixture.DrlDossierFixture.insert;
import static pbl6.ctsv.drl.fixture.DrlFormWebFixture.as;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.JSON;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.STUDENTS;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.fixtures;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.jdbc;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.mvc;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.PATH;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.REASON;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.UTC;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.actor;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.auditActions;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.change;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.changeDeadline;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.code;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.create;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.createBody;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.deadline;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.deadlineAudit;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.deadlineBody;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.deadlinePath;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.futureSchedule;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.managerActor;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.markPublished;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.openRoster;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.roster;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.round;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.scheduleBody;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.seedSource;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.deadlineResponse;

/** Real SQL Server and MockMvc IT for personal self-assessment deadlines, bounds, audit trail, and isolation. */
@Tag("drl-sql")
class DrlPersonalDeadlineApiIT {
    @BeforeAll
    static void start() throws Exception {
        DrlManagementWebFixture.start();
    }

    @BeforeEach
    void resetDefaults() {
        DrlRoundTestSupport.resetDefaults();
    }

    @Test
    void acceptsDeadlineWithoutPreconditionAndDoesNotIssueABallotTag() throws Exception {
        long manager = managerActor();
        var data = openRoster();
        String path = deadlinePath(data.round(), data.first());
        mvc.perform(as(manager, patch(path).contentType(MediaType.APPLICATION_JSON)
                        .content(deadlineBody(Instant.now().truncatedTo(ChronoUnit.SECONDS).plus(1, ChronoUnit.HOURS)))))
                .andExpect(status().isOk()).andExpect(header().doesNotExist(HttpHeaders.ETAG));
        mvc.perform(as(manager, get(path))).andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.ETAG))
                .andExpect(jsonPath("$.extendedSelfDeadline").isString());
        assertThat(auditActions(manager)).containsExactly("CAP_HAN_SV");
    }

    @Test
    void personalDeadlineUsesTheLatestScheduleAndStrictC5Bounds() throws Exception {
        long manager = managerActor();
        var roster = openRoster();
        String path = deadlinePath(roster.round(), roster.first());
        var initial = deadline(manager, roster);
        assertThat(initial.path("extendedSelfDeadline").isNull()).isTrue();
        assertThat(initial.path("effectiveSelfDeadline")).isEqualTo(initial.path("commonSelfDeadline"));
        assertThat(initial.path("allowedActions").get(0).asText()).isEqualTo("grantDeadline");

        var oldRound = round(manager, roster.round());
        var schedule = ((ObjectNode) oldRound.data().path("schedule")).deepCopy();
        var classEnd = Instant.parse(schedule.path("classDeadline").asText()).plus(1, ChronoUnit.DAYS);
        schedule.put("classDeadline", UTC.format(classEnd));
        change(manager, PATH + "/" + roster.round() + "/lich", oldRound.scheduleTag(),
                scheduleBody(schedule)).andExpect(status().isOk());
        var afterSchedule = deadline(manager, roster);
        assertThat(Instant.parse(afterSchedule.path("classDeadline").asText())).isEqualTo(classEnd);
        for (Instant invalid : List.of(Instant.parse(afterSchedule.path("commonSelfDeadline").asText()),
                classEnd.plusNanos(100))) {
            changeDeadline(manager, path, deadlineBody(invalid)).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("DRL_PERSONAL_DEADLINE_CONFLICT"));
        }
        var granted = deadlineResponse(changeDeadline(manager, path, deadlineBody(classEnd))
                .andExpect(jsonPath("$.allowedActions").value(contains("updateDeadline", "revokeDeadline"))));
        assertThat(Instant.parse(granted.path("effectiveSelfDeadline").asText())).isEqualTo(classEnd);

        Instant shorter = classEnd.minus(1, ChronoUnit.HOURS);
        var revised = deadlineResponse(changeDeadline(manager, path, deadlineBody(shorter)));
        assertThat(Instant.parse(revised.path("effectiveSelfDeadline").asText())).isEqualTo(shorter);
        var revoked = deadlineResponse(changeDeadline(manager, path, deadlineBody(null))
                .andExpect(jsonPath("$.extendedSelfDeadline").value(nullValue())));
        assertThat(revoked.path("effectiveSelfDeadline")).isEqualTo(revoked.path("commonSelfDeadline"));
        assertThat(deadline(manager, roster)).isEqualTo(revoked);
        assertThat(auditActions(manager)).containsExactly("RL_SUA_LICH", "CAP_HAN_SV", "SUA_HAN_SV", "HUY_HAN_SV");
        assertThat(deadlineAudit(manager, roster.first(), "HanGiaHanSV")).containsExactly(
                new DeadlineAudit("CAP_HAN_SV", REASON, "thoi_diem", "null", "co_gia_tri", null, classEnd),
                new DeadlineAudit("SUA_HAN_SV", REASON, "thoi_diem", "co_gia_tri", "co_gia_tri", classEnd, shorter),
                new DeadlineAudit("HUY_HAN_SV", REASON, "thoi_diem", "co_gia_tri", "null", shorter, null));
        var common = Instant.parse(afterSchedule.path("commonSelfDeadline").asText());
        assertThat(deadlineAudit(manager, roster.first(), "HanHieuLucSV")).containsExactly(
                new DeadlineAudit("CAP_HAN_SV", REASON, "thoi_diem", "co_gia_tri", "co_gia_tri", common, classEnd),
                new DeadlineAudit("SUA_HAN_SV", REASON, "thoi_diem", "co_gia_tri", "co_gia_tri", classEnd, shorter),
                new DeadlineAudit("HUY_HAN_SV", REASON, "thoi_diem", "co_gia_tri", "co_gia_tri", shorter, common));
    }

    @Test
    void draftAndPublishedRoundsForbidPersonalDeadlineChanges() throws Exception {
        long manager = managerActor();
        var draft = roster();
        String draftPath = deadlinePath(draft.round(), draft.first());
        mvc.perform(as(manager, get(PATH + "/" + draft.round() + "/han-tu-danh-gia")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].allowedActions", hasSize(0)));
        mvc.perform(as(manager, get(draftPath)))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.ETAG))
                .andExpect(jsonPath("$.allowedActions", hasSize(0)));
        changeDeadline(manager, draftPath,
                deadlineBody(Instant.now().truncatedTo(ChronoUnit.SECONDS).plus(2, ChronoUnit.HOURS)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DRL_ROUND_CHANGE_FORBIDDEN"));

        markPublished(manager, draft);
        mvc.perform(as(manager, get(draftPath)))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.ETAG))
                .andExpect(jsonPath("$.allowedActions", hasSize(0)));
        changeDeadline(manager, draftPath,
                deadlineBody(Instant.now().truncatedTo(ChronoUnit.SECONDS).plus(2, ChronoUnit.HOURS)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DRL_ROUND_CHANGE_FORBIDDEN"));
        assertThat(auditActions(manager)).isEmpty();
    }

    @Test
    void personalDeadlineRejectsConfirmedBallotLockedClassAndNoOpOnOpenRound() throws Exception {
        long manager = managerActor();
        var data = openRoster();
        var initial = deadline(manager, data);
        String path = deadlinePath(data.round(), data.first());
        changeDeadline(manager, path, deadlineBody(null))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("DRL_NO_CHANGE"));

        fixtures.executeWithoutResult(status ->
                jdbc.update("UPDATE dbo.RLPhieu SET XacNhanSV=1, NgayXNSV=SYSUTCDATETIME() WHERE ID=?", data.first()));
        mvc.perform(as(manager, get(path))).andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.ETAG))
                .andExpect(jsonPath("$.allowedActions", hasSize(0)));
        changeDeadline(manager, path,
                deadlineBody(Instant.parse(initial.path("classDeadline").asText())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DRL_PERSONAL_DEADLINE_CONFLICT"));

        var locked = openRoster();
        var lockedInitial = deadline(manager, locked);
        fixtures.executeWithoutResult(status -> DrlDossierFixture.closeClass(jdbc, locked.root()));
        mvc.perform(as(manager, get(deadlinePath(locked.round(), locked.first())))).andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.ETAG))
                .andExpect(jsonPath("$.allowedActions", hasSize(0)));
        changeDeadline(manager, deadlinePath(locked.round(), locked.first()),
                deadlineBody(Instant.parse(lockedInitial.path("classDeadline").asText())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DRL_CLASS_RESULT_LOCKED"));
        assertThat(auditActions(manager)).isEmpty();
    }

    @Test
    void personalDeadlineEnforcesNowLowerBoundAndAllowsRevokingAfterClassDeadline() throws Exception {
        long manager = managerActor();
        var active = openRoster();
        Instant pastNowButAfterCommon = Instant.now().minus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
        changeDeadline(manager, deadlinePath(active.round(), active.first()),
                deadlineBody(pastNowButAfterCommon))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DRL_PERSONAL_DEADLINE_CONFLICT"));

        long[] ids = fixtures.execute(status -> {
            String code = "D103-END-" + UUID.randomUUID();
            long term = insert(jdbc, "INSERT dbo.hoc_ky (ma) VALUES (?)", code);
            long faculty = insert(jdbc, "INSERT dbo.don_vi (ma) VALUES (?)", code);
            long classroom = insert(jdbc, "INSERT dbo.lop_sinh_hoat (ma, khoa_quan_ly_id) VALUES (?, ?)", code, faculty);
            long form = DrlFormFixture.call(jdbc, null, DrlFormFixture.createPayload(DrlFormFixture.newCode())).id();
            long round = insert(jdbc, """
                    INSERT dbo.RLDot (MaDot, TenDot, HocKyID, BieuMauID, TrangThai,
                        BatDauSV, KetThucSV, BatDauLop, KetThucLop)
                    SELECT ?, N'Ended Open Round', ?, ?, 1,
                        DATEADD(day, -6, t), DATEADD(day, -4, t), DATEADD(day, -2, t), DATEADD(millisecond, 600, t)
                    FROM (VALUES (SYSUTCDATETIME())) AS s(t)
                    """, code, term, form);
            jdbc.update("INSERT dbo.RLDotPhienBanKetQua (DotID) VALUES (?)", round);
            long facultyRound = insert(jdbc, "INSERT dbo.RLKhoaDot (DotID, KhoaID) VALUES (?, ?)", round, faculty);
            long classRound = insert(jdbc, "INSERT dbo.RLLopDot (KhoaDotID, LopID) VALUES (?, ?)", facultyRound, classroom);
            long st1 = insert(jdbc, "INSERT dbo.sinh_vien (mssv, lop_hien_tai_id) VALUES (?, ?)", "S1-" + UUID.randomUUID(), classroom);
            long st2 = insert(jdbc, "INSERT dbo.sinh_vien (mssv, lop_hien_tai_id) VALUES (?, ?)", "S2-" + UUID.randomUUID(), classroom);
            long withExt = insert(jdbc, """
                    INSERT dbo.RLPhieu (LopDotID, SinhVienID, HocKyID, HanGiaHanSV)
                    SELECT ?, ?, HocKyID, DATEADD(millisecond, -100, KetThucLop) FROM dbo.RLDot WHERE ID = ?
                    """, classRound, st1, round);
            long withoutExt = insert(jdbc, "INSERT dbo.RLPhieu (LopDotID, SinhVienID, HocKyID) VALUES (?, ?, ?)",
                    classRound, st2, term);
            return new long[]{round, withExt, withoutExt};
        });
        Thread.sleep(900);

        String withExtPath = deadlinePath(ids[0], ids[1]);
        String withoutExtPath = deadlinePath(ids[0], ids[2]);

        mvc.perform(as(manager, get(withoutExtPath))).andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.ETAG))
                .andExpect(jsonPath("$.allowedActions", hasSize(0)));

        deadlineResponse(mvc.perform(as(manager, get(withExtPath)))
                .andExpect(jsonPath("$.allowedActions", contains("revokeDeadline"))));

        changeDeadline(manager, withExtPath, deadlineBody(null))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.ETAG))
                .andExpect(jsonPath("$.extendedSelfDeadline").value(nullValue()))
                .andExpect(jsonPath("$.allowedActions", hasSize(0)));
    }

    @Test
    void rejectsCrossRoundBallotIdsAndMasksSchedulesForAuxiliaryReaders() throws Exception {
        long manager = managerActor();
        long reviewer = actor("drl.record.review");
        var first = openRoster();
        var other = openRoster();
        String crossRound = deadlinePath(other.round(), first.first());
        mvc.perform(as(manager, get(crossRound))).andExpect(status().isNotFound());
        changeDeadline(manager, crossRound, deadlineBody(Instant.now().truncatedTo(ChronoUnit.MILLIS).plus(1, ChronoUnit.HOURS)))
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
        long manager = managerActor();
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
        long manager = managerActor();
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
    void nonBreakingSpacesCannotStandInForRoundFieldsOrAnAuditReason() throws Exception {
        long manager = managerActor();
        String empty = "\u00a0\u202f\u2007\u00a0\u202f";
        ObjectNode body = (ObjectNode) JSON.readTree(createBody(seedSource(), code(), futureSchedule()));
        for (String field : List.of("roundCode", "title")) {
            create(manager, UUID.randomUUID(), body.deepCopy().put(field, empty).toString())
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value(field));
        }
        var data = openRoster();
        var original = deadline(manager, data);
        var end = Instant.parse(original.path("classDeadline").asText());
        changeDeadline(manager, deadlinePath(data.round(), data.first()), deadlineBody(end).replace(REASON, empty))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("reason"));
        assertThat(deadline(manager, data)).isEqualTo(original);
        assertThat(auditActions(manager)).isEmpty();
    }
}
