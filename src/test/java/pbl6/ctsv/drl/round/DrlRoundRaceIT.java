package pbl6.ctsv.drl.round;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlManagementWebFixture;
import pbl6.ctsv.drl.fixture.DrlSqlTestSupport;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.EffectivePermissionView;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.drl.fixture.DrlFormWebFixture.as;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.ACCESS;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.JSON;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.MANAGE;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.STUDENTS;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.fixtures;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.jdbc;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.mvc;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.changeDeadline;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.deadlineAudit;
import static pbl6.ctsv.drl.round.DrlRoundTestSupport.deadlineBody;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;

/** Real SQL transactions and MockMvc, with a revocable Foundation grant. */
@Tag("drl-sql")
class DrlRoundRaceIT {
    private final AtomicBoolean revoked = new AtomicBoolean();
    private long actor;
    private DrlDossierFixture.ClassData data;
    private String round;
    private String deadline;

    @BeforeAll
    static void start() throws Exception {
        DrlManagementWebFixture.start();
    }

    @BeforeEach
    void prepareManager() {
        DrlRoundTestSupport.resetDefaults();
        actor = DrlManagementWebFixture.manager();
        when(ACCESS.checkManagement(actor, DRL, MANAGE)).thenAnswer(call -> revoked.get()
                ? AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED) : AuthorizationDecision.allow());
    }

    @Test
    void revokedManagerCannotReplayRoundAfterWaitingForItsReceipt() throws Exception {
        UUID key = UUID.randomUUID();
        String body = DrlRoundTestSupport.createBody(DrlRoundTestSupport.seedSource(), DrlRoundTestSupport.code(),
                DrlRoundTestSupport.futureSchedule());
        DrlRoundTestSupport.created(DrlRoundTestSupport.create(actor, key, body), false);
        race(() -> jdbc.queryForObject("""
                        SELECT DotID FROM dbo.RLDotBienNhan WITH (XLOCK, HOLDLOCK)
                        WHERE NguoiDungID=? AND MaChongTrung=?
                        """, Long.class, actor, key.toString()),
                () -> DrlRoundTestSupport.create(actor, key, body), true)
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.roundId").doesNotExist())
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
        assertAudits(1);
    }

    @Test
    void revokedManagerCannotReplayRosterAfterWaitingForItsReceipt() throws Exception {
        var draft = DrlManagementWebFixture.seed(false, DrlManagementWebFixture.OpenWindow.BEFORE);
        DrlManagementWebFixture.candidateSource(draft,
                List.of(DrlManagementWebFixture.eligible(draft.first(), draft.classroom())));
        UUID key = UUID.randomUUID();
        var selection = DrlManagementWebFixture.students(draft.first());
        Callable<ResultActions> add = () -> DrlManagementWebFixture.add(actor, draft.round(), key, selection);
        add.call().andExpect(status().isOk());
        race(() -> jdbc.queryForObject("""
                        SELECT DotID FROM dbo.RLDanhSachXetBienNhan WITH (XLOCK, HOLDLOCK)
                        WHERE NguoiDungID=? AND DotID=? AND MaChongTrung=?
                        """, Long.class, actor, draft.round(), key.toString()), add, true)
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.addedCount").doesNotExist());
        assertAudits(1);
    }

    private void prepareOpenRound() {
        data = DrlRoundTestSupport.openRoster();
        round = DrlRoundTestSupport.PATH + "/" + data.round();
        deadline = DrlRoundTestSupport.deadlinePath(data.round(), data.first());
    }

    private static Instant classDeadline(MockHttpServletResponse initial) throws Exception {
        assertThat(initial.getHeader(HttpHeaders.ETAG)).isNull();
        return Instant.parse(JSON.readTree(initial.getContentAsByteArray()).required("classDeadline").asText());
    }

    @ParameterizedTest
    @CsvSource({"GET,true", "GET,false", "PATCH,true", "PATCH,false"})
    void revokedCallerCannotProbeBallotScopeAfterWaitingForRound(String method, boolean exists) throws Exception {
        prepareOpenRound();
        String grant = deadlineBody(classDeadline(read(deadline)));
        String path = exists ? deadline : round + "/phieu/" + Long.MAX_VALUE + "/han-tu-danh-gia";
        var result = race(() -> jdbc.queryForObject("""
                        SELECT ID FROM dbo.RLDot WITH (XLOCK, HOLDLOCK, INDEX(PK_RLDot)) WHERE ID=?
                        """, Long.class, data.round()),
                () -> method.equals("GET") ? mvc.perform(as(actor, get(path))) : changeDeadline(actor, path, grant), true);
        expectForbidden(result);
    }

    @ParameterizedTest
    @CsvSource({"false,false", "true,false", "false,true", "true,true"})
    void patchRechecksGrantAfterWaitingBeforeOrAfterWrite(boolean schedule, boolean afterWrite) throws Exception {
        prepareOpenRound();
        String path = schedule ? round : deadline;
        var initial = read(path);
        var body = JSON.readTree(initial.getContentAsByteArray());
        String request;
        String table;
        long id;
        if (schedule) {
            table = afterWrite ? "dbo.hoc_ky" : "dbo.RLDot";
            id = afterWrite ? body.get("semesterId").asLong() : data.round();
            ObjectNode times = (ObjectNode) body.get("schedule");
            var end = Instant.parse(times.get("classDeadline").asText());
            times.put("classDeadline", Instant.ofEpochSecond(end.getEpochSecond() + 3600).toString());
            request = JSON.createObjectNode().put("reason", "Gia hạn lớp").set("schedule", times).toString();
            if (afterWrite) {
                when(STUDENTS.semesterIdentities(anySet())).thenAnswer(call -> lookup(table, id));
            }
        } else {
            table = afterWrite ? "dbo.sinh_vien" : "dbo.RLPhieu";
            id = afterWrite ? body.get("studentId").asLong() : data.first();
            request = deadlineBody(Instant.parse(body.required("classDeadline").asText()));
            assertThat(initial.getHeader(HttpHeaders.ETAG)).isNull();
            if (afterWrite) {
                when(STUDENTS.studentIdentities(anySet())).thenAnswer(call -> lookup(table, id));
            }
        }
        var result = race(() -> jdbc.queryForObject("SELECT id FROM " + table + " WITH (XLOCK, HOLDLOCK) WHERE id=?",
                Long.class, id), () -> schedule
                ? DrlRoundTestSupport.change(actor, round + "/lich", body.required("scheduleTag").asText(), request)
                : changeDeadline(actor, deadline, request), true);
        expectForbidden(result);
        revoked.set(false);
        assertThat(read(path).getContentAsByteArray()).isEqualTo(initial.getContentAsByteArray());
    }

    // Use the same SQL transaction as the controller. Metadata stays identical after the wait.
    private static Map<?, ?> lookup(String table, long id) {
        jdbc.queryForObject("SELECT id FROM " + table + " WITH (HOLDLOCK) WHERE id=?", Long.class, id);
        return Map.of();
    }

    @ParameterizedTest
    @CsvSource({"true,false", "false,false", "false,true"})
    void blockedListCannotReturnIdentitiesAfterRevocation(boolean ballots, boolean keepRead) throws Exception {
        String path;
        String table;
        long id;
        if (ballots) {
            prepareOpenRound();
            path = round + "/han-tu-danh-gia";
            table = "dbo.sinh_vien";
            id = jdbc.queryForObject("SELECT SinhVienID FROM dbo.RLPhieu WHERE ID=?", Long.class, data.first());
            when(STUDENTS.studentIdentities(anySet())).thenAnswer(call -> lookup(table, id));
        } else {
            table = "dbo.hoc_ky";
            var source = DrlRoundTestSupport.seedSource();
            id = source.semester();
            fixtures.executeWithoutResult(tx -> {
                long draft = DrlManagementWebFixture.insertRound(id, source.form(), DrlManagementWebFixture.OpenWindow.ACTIVE);
                jdbc.update("UPDATE dbo.RLDot SET TrangThai = 1 WHERE ID=?", draft);
            });
            path = "/api/ctsv/drl/quan-ly/dot?semesterId=" + id;
            when(STUDENTS.semesterIdentities(anySet())).thenAnswer(call -> lookup(table, id));
            Set<String> remaining = keepRead ? Set.of("drl.round.read") : Set.of();
            when(ACCESS.resolveManagementPermissions(actor, DRL)).thenAnswer(call ->
                    new EffectivePermissionView(revoked.get() ? remaining : Set.of(MANAGE)));
        }
        var result = race(() -> jdbc.queryForObject("SELECT id FROM " + table + " WITH (XLOCK, HOLDLOCK) WHERE id=?",
                Long.class, id), () -> mvc.perform(as(actor, get(path))), true);
        result.andExpect(status().isForbidden()).andExpect(jsonPath("$.items").doesNotExist())
                .andExpect(header().doesNotExist(HttpHeaders.ETAG))
                .andExpect(jsonPath("$.errorCode").value(keepRead ? "PERMISSION_REVOKED_OR_CHANGED" : "PERMISSION_DENIED"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void bulkDeadlineRechecksConfirmationOrClosureAfterWaiting(boolean closeClass) throws Exception {
        prepareOpenRound();
        var body = JSON.readTree(deadlineBody(classDeadline(read(deadline))));
        ((ObjectNode) body).putArray("ballotIds").add(Long.toString(data.first())).add(Long.toString(data.second()));
        String path = round + "/han-tu-danh-gia";
        var result = race(() -> {
            if (closeClass) {
                DrlDossierFixture.closeClass(jdbc, data.root());
            } else {
                jdbc.update("UPDATE dbo.RLPhieu SET XacNhanSV=1,NgayXNSV=SYSUTCDATETIME() WHERE ID=?", data.first());
            }
            return null;
        }, () -> changeDeadline(actor, path, body.toString()), false);
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.selectedCount").value(2))
                .andExpect(jsonPath("$.confirmedCount").value(closeClass ? 0 : 1))
                .andExpect(jsonPath("$.lockedCount").value(closeClass ? 2 : 0))
                .andExpect(jsonPath("$.eligibleCount").value(closeClass ? 0 : 1))
                .andExpect(jsonPath("$.updatedCount").value(closeClass ? 0 : 1));
        assertThat(jdbc.queryForObject("SELECT COUNT(HanGiaHanSV) FROM dbo.RLPhieu WHERE ID=?",
                Integer.class, data.first())).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(HanGiaHanSV) FROM dbo.RLPhieu WHERE ID=?",
                Integer.class, data.second())).isEqualTo(closeClass ? 0 : 1);
        assertAudits(closeClass ? 0 : 1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void personalDeadlineCannotOvertakeConfirmationOrClassClosure(boolean closeClass) throws Exception {
        prepareOpenRound();
        String grant = deadlineBody(classDeadline(read(deadline)));
        var result = race(() -> {
            if (closeClass) {
                DrlDossierFixture.closeClass(jdbc, data.root());
            } else {
                jdbc.update("UPDATE dbo.RLPhieu SET XacNhanSV=1,NgayXNSV=SYSUTCDATETIME() WHERE ID=?", data.first());
            }
            return null;
        }, () -> changeDeadline(actor, deadline, grant), false);
        result.andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value(
                closeClass ? "DRL_CLASS_RESULT_LOCKED" : "DRL_PERSONAL_DEADLINE_CONFLICT"));
        mvc.perform(as(actor, get(deadline))).andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.ETAG))
                .andExpect(jsonPath("$.allowedActions").isEmpty())
                .andExpect(jsonPath("$.extendedSelfDeadline").isEmpty());
        assertAudits(0);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void waitingRequestSeesTheCommittedDeadlineAndCanReplaceItWithAudit(boolean write) throws Exception {
        prepareOpenRound();
        var first = classDeadline(read(deadline));
        String grant = deadlineBody(first);
        var second = first.minusSeconds(3600);
        var result = race(() -> changeDeadline(actor, deadline, grant).andExpect(status().isOk()),
                () -> write ? changeDeadline(actor, deadline, deadlineBody(second)) : mvc.perform(as(actor, get(deadline))), false);
        var committed = read(deadline);
        result.andExpect(status().isOk()).andExpect(header().doesNotExist(HttpHeaders.ETAG));
        assertThat(result.andReturn().getResponse().getContentAsByteArray()).isEqualTo(committed.getContentAsByteArray());
        assertThat(Instant.parse(JSON.readTree(committed.getContentAsByteArray()).required("extendedSelfDeadline").asText()))
                .isEqualTo(write ? second : first);
        if (write) {
            var audit = deadlineAudit(actor, data.first(), "HanGiaHanSV");
            assertThat(audit).hasSize(2);
            assertThat(audit.getLast().oldValue()).isEqualTo(first);
            assertThat(audit.getLast().newValue()).isEqualTo(second);
        }
        assertAudits(write ? 2 : 1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void scheduleAndPersonalDeadlineRevalidateAfterTheOtherCommits(boolean scheduleFirst) throws Exception {
        data = DrlRoundTestSupport.openRosterDuringSelfAssessment();
        round = DrlRoundTestSupport.PATH + "/" + data.round();
        deadline = DrlRoundTestSupport.deadlinePath(data.round(), data.first());
        var detail = JSON.readTree(read(round).getContentAsByteArray());
        var schedule = (ObjectNode) detail.required("schedule");
        Instant end = classDeadline(read(deadline));
        Instant shorter = end.minusSeconds(3600);
        schedule.put("classDeadline", DrlRoundTestSupport.UTC.format(shorter));
        Callable<ResultActions> shorten = () -> DrlRoundTestSupport.change(actor, round + "/lich",
                detail.required("scheduleTag").asText(), DrlRoundTestSupport.scheduleBody(schedule));
        Callable<ResultActions> grant = () -> changeDeadline(actor, deadline, deadlineBody(end));

        var winner = scheduleFirst ? shorten : grant;
        race(() -> winner.call().andExpect(status().isOk()), scheduleFirst ? grant : shorten, false)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DRL_PERSONAL_DEADLINE_CONFLICT"));
        var saved = read(deadline);
        assertThat(classDeadline(saved)).isEqualTo(scheduleFirst ? shorter : end);
        var extension = JSON.readTree(saved.getContentAsByteArray()).required("extendedSelfDeadline");
        if (scheduleFirst) {
            assertThat(extension.isNull()).isTrue();
        } else {
            assertThat(Instant.parse(extension.asText())).isEqualTo(end);
        }
        assertAudits(1);
    }

    @Test
    void addingAfterDraftDeletionCannotRecreateScopeOrRecordAReceipt() throws Exception {
        var draft = DrlManagementWebFixture.seed(false, DrlManagementWebFixture.OpenWindow.BEFORE);
        DrlManagementWebFixture.candidateSource(draft,
                List.of(DrlManagementWebFixture.eligible(draft.first(), draft.classroom())));
        String path = DrlRoundTestSupport.PATH + "/" + draft.round();
        String tag = read(path).getHeader(HttpHeaders.ETAG);
        race(() -> mvc.perform(as(actor, delete(path).header(HttpHeaders.IF_MATCH, tag)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Chọn nhầm học kỳ\"}")))
                        .andExpect(status().isNoContent()),
                () -> DrlManagementWebFixture.add(actor, draft.round(), UUID.randomUUID(),
                        DrlManagementWebFixture.students(draft.first())), false)
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLDanhSachXetBienNhan WHERE DotID=?",
                Integer.class, draft.round())).isZero();
        assertAudits(1);
    }

    @Test
    void deletingAfterWaitingForTheFirstStudentSeesANewVersionAndKeepsTheRoster() throws Exception {
        var draft = DrlManagementWebFixture.seed(false, DrlManagementWebFixture.OpenWindow.BEFORE);
        String path = DrlRoundTestSupport.PATH + "/" + draft.round();
        String original = read(path).getHeader(HttpHeaders.ETAG);
        var result = race(() -> {
            jdbc.queryForObject("""
                    SELECT ID FROM dbo.RLDot WITH (XLOCK, HOLDLOCK, INDEX(PK_RLDot)) WHERE ID=?
                    """, Long.class, draft.round());
            long faculty = DrlDossierFixture.insert(jdbc,
                    "INSERT dbo.RLKhoaDot (DotID,KhoaID) VALUES (?,?)", draft.round(), draft.classroom().faculty());
            long classroom = DrlDossierFixture.insert(jdbc,
                    "INSERT dbo.RLLopDot (KhoaDotID,LopID) VALUES (?,?)", faculty, draft.classroom().id());
            return jdbc.update("INSERT dbo.RLPhieu (LopDotID, SinhVienID, HocKyID) VALUES (?, ?, ?)",
                    classroom, draft.first(), draft.semester());
        }, () -> mvc.perform(as(actor, delete(path).header(HttpHeaders.IF_MATCH, original)
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Chọn nhầm học kỳ\"}"))), false);
        expectStale(result);
        var current = JSON.readTree(read(path).getContentAsByteArray());
        assertThat(current.path("scope").path("studentCount").asInt()).isOne();
        assertThat(current.has("hasEverHadStudents")).isFalse();
        assertThat(current.path("allowedActions").toString()).doesNotContain("\"delete\"");
        assertAudits(0);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void draftScoresDoNotInvalidateDeadlinesOrClassAssignments(boolean sameBallot) throws Exception {
        prepareOpenRound();
        var before = read(deadline);
        String grant = deadlineBody(classDeadline(before));
        String classVersion = "SELECT PhienBan FROM dbo.RLLopDot WHERE ID = ?";
        var version = jdbc.queryForObject(classVersion, byte[].class, data.root());
        jdbc.update("INSERT dbo.RLPhieuDiemCT (PhieuID,BieuMauCTID,DiemCN) VALUES (?,?,1.0)",
                sameBallot ? data.first() : data.second(), data.criterion());
        var after = read(deadline);
        assertThat(after.getContentAsByteArray()).isEqualTo(before.getContentAsByteArray());
        assertThat(after.getHeader(HttpHeaders.ETAG)).isNull();
        changeDeadline(actor, deadline, grant).andExpect(status().isOk());
        assertThat(jdbc.queryForObject(classVersion, byte[].class, data.root())).isEqualTo(version);
        assertAudits(1);
    }

    private MockHttpServletResponse read(String path) throws Exception {
        return mvc.perform(as(actor, get(path))).andExpect(status().isOk()).andReturn().getResponse();
    }

    private void expectForbidden(ResultActions result) throws Exception {
        result.andExpect(status().isForbidden()).andExpect(header().doesNotExist(HttpHeaders.ETAG))
                .andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
        assertAudits(0);
    }

    private static void expectStale(ResultActions result) throws Exception {
        result.andExpect(status().isPreconditionFailed()).andExpect(jsonPath("$.errorCode").value("ETAG_MISMATCH"));
    }

    private void assertAudits(int count) {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE nguoi_dung_id=?",
                Integer.class, actor)).isEqualTo(count);
    }

    private ResultActions race(Callable<?> winner, Callable<ResultActions> contender, boolean revoke) throws Exception {
        try (var worker = Executors.newSingleThreadExecutor()) {
            var manager = fixtures.getTransactionManager();
            var tx = manager.getTransaction(new DefaultTransactionDefinition());
            Future<ResultActions> waiting;
            try {
                winner.call();
                waiting = worker.submit(contender);
                DrlSqlTestSupport.awaitBlockedOnCurrentSession(jdbc, waiting);
                revoked.set(revoke);
                manager.commit(tx);
            } finally {
                if (!tx.isCompleted()) {
                    manager.rollback(tx);
                }
            }
            return waiting.get(10, TimeUnit.SECONDS);
        }
    }
}
