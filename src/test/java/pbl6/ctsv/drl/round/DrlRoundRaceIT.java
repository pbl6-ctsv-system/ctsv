package pbl6.ctsv.drl.round;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterAll;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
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
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;

/** Real SQL transactions and MockMvc, with a revocable Foundation grant. */
@Tag("drl-sql")
class DrlRoundRaceIT {
    private final AtomicBoolean revoked = new AtomicBoolean();
    private long actor;
    private DrlDossierFixture.ClassData data;
    private String round;
    private String deadline;
    private String tag;
    private String grant;

    @BeforeAll
    static void start() throws Exception {
        DrlManagementWebFixture.start();
    }

    @AfterAll
    static void stop() {
        DrlManagementWebFixture.stop();
    }

    @BeforeEach
    void prepareDeadline() throws Exception {
        DrlManagementWebFixture.resetSourceAndPermissions();
        actor = DrlManagementWebFixture.manager();
        when(ACCESS.checkManagement(actor, DRL, MANAGE)).thenAnswer(call -> revoked.get()
                ? AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED) : AuthorizationDecision.allow());
        data = fixtures.execute(tx -> {
            var created = DrlDossierFixture.createWithRevision(jdbc);
            jdbc.update("UPDATE dbo.RLDot SET TrangThai = 1 WHERE ID = ?", created.round());
            return created;
        });
        round = "/api/ctsv/drl/quan-ly/dot/" + data.round();
        deadline = round + "/phieu/" + data.first() + "/han-tu-danh-gia";
        var initial = read(deadline);
        tag = initial.getHeader(HttpHeaders.ETAG);
        grant = JSON.createObjectNode().put("reason", "Gia hạn cá nhân")
                .put("extendedSelfDeadline", JSON.readTree(initial.getContentAsByteArray()).get("classDeadline").asText())
                .toString();
    }

    @ParameterizedTest
    @CsvSource({"GET,true", "GET,false", "PATCH,true", "PATCH,false"})
    void revokedCallerCannotProbeBallotScopeAfterWaitingForRound(String method, boolean exists) throws Exception {
        String path = exists ? deadline : round + "/phieu/" + Long.MAX_VALUE + "/han-tu-danh-gia";
        var result = race(() -> jdbc.queryForObject("""
                        SELECT ID FROM dbo.RLDot WITH (XLOCK, HOLDLOCK, INDEX(PK_RLDot)) WHERE ID=?
                        """, Long.class, data.round()),
                () -> method.equals("GET") ? mvc.perform(as(actor, get(path))) : change(path, tag, grant), true);
        expectForbidden(result);
    }

    @ParameterizedTest
    @CsvSource({"false,false", "true,false", "false,true", "true,true"})
    void patchRechecksGrantAfterIdentityLookupBlockedBySourceUpdate(boolean schedule, boolean afterWrite) throws Exception {
        var skipPreconditionRead = new AtomicBoolean(afterWrite);
        String path = schedule ? round : deadline;
        var initial = read(path);
        var body = JSON.readTree(initial.getContentAsByteArray());
        String key = initial.getHeader(HttpHeaders.ETAG);
        String request;
        String table;
        long id;
        if (schedule) {
            table = "dbo.hoc_ky";
            id = body.get("semesterId").asLong();
            ObjectNode times = (ObjectNode) body.get("schedule");
            var end = Instant.parse(times.get("classDeadline").asText());
            times.put("classDeadline", Instant.ofEpochSecond(end.getEpochSecond() + 3600).toString());
            request = JSON.createObjectNode().put("reason", "Gia hạn lớp").set("schedule", times).toString();
            when(STUDENTS.semesterIdentities(anySet())).thenAnswer(call ->
                    skipPreconditionRead.getAndSet(false) ? Map.of() : lookup(table, id));
        } else {
            table = "dbo.sinh_vien";
            id = body.get("studentId").asLong();
            request = grant;
            when(STUDENTS.studentIdentities(anySet())).thenAnswer(call ->
                    skipPreconditionRead.getAndSet(false) ? Map.of() : lookup(table, id));
        }
        var result = race(() -> jdbc.queryForObject("SELECT id FROM " + table + " WITH (XLOCK, HOLDLOCK) WHERE id=?",
                Long.class, id), () -> change(schedule ? round + "/lich" : deadline, key, request), true);
        expectForbidden(result);
        revoked.set(false);
        assertThat(read(path).getHeader(HttpHeaders.ETAG)).isEqualTo(key);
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
            path = round + "/han-tu-danh-gia";
            table = "dbo.sinh_vien";
            id = jdbc.queryForObject("SELECT SinhVienID FROM dbo.RLPhieu WHERE ID=?", Long.class, data.first());
            when(STUDENTS.studentIdentities(anySet())).thenAnswer(call -> lookup(table, id));
        } else {
            table = "dbo.hoc_ky";
            id = jdbc.queryForObject("SELECT HocKyID FROM dbo.RLDot WHERE ID=?", Long.class, data.round());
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
    void personalDeadlineCannotOvertakeConfirmationOrClassClosure(boolean closeClass) throws Exception {
        var result = race(() -> {
            if (closeClass) {
                DrlDossierFixture.closeClass(jdbc, data.root());
            } else {
                jdbc.update("UPDATE dbo.RLPhieu SET XacNhanSV=1,NgayXNSV=SYSUTCDATETIME() WHERE ID=?", data.first());
            }
            return null;
        }, () -> change(deadline, tag, grant), false);
        expectStale(result);
        mvc.perform(as(actor, get(deadline))).andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.ETAG))
                .andExpect(jsonPath("$.allowedActions").isEmpty())
                .andExpect(jsonPath("$.extendedSelfDeadline").isEmpty());
        assertAudits(0);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void waitingGetSeesCommittedTagAndBodyWhileSecondPatchLoses(boolean write) throws Exception {
        var result = race(() -> change(deadline, tag, grant).andExpect(status().isOk()),
                () -> write ? change(deadline, tag, grant) : mvc.perform(as(actor, get(deadline))), false);
        var committed = read(deadline);
        assertThat(committed.getHeader(HttpHeaders.ETAG)).isNotEqualTo(tag);
        if (write) {
            expectStale(result);
        } else {
            result.andExpect(status().isOk()).andExpect(header().string(HttpHeaders.ETAG,
                    committed.getHeader(HttpHeaders.ETAG)));
            assertThat(result.andReturn().getResponse().getContentAsByteArray()).isEqualTo(committed.getContentAsByteArray());
        }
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
            return jdbc.update("INSERT dbo.RLPhieu (LopDotID,SinhVienID) VALUES (?,?)", classroom, draft.first());
        }, () -> mvc.perform(as(actor, delete(path).header(HttpHeaders.IF_MATCH, original)
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Chọn nhầm học kỳ\"}"))), false);
        expectStale(result);
        var current = JSON.readTree(read(path).getContentAsByteArray());
        assertThat(current.path("scope").path("studentCount").asInt()).isOne();
        assertThat(current.path("hasEverHadStudents").asBoolean()).isTrue();
        assertThat(current.path("allowedActions").toString()).doesNotContain("\"delete\"");
        assertAudits(0);
    }

    @Test
    void changingOneScoreInvalidatesAnOtherwiseIdenticalDeadline() throws Exception {
        var before = read(deadline);
        jdbc.update("INSERT dbo.RLPhieuDiemCT (PhieuID,BieuMauCTID,DiemCN) VALUES (?,?,1.0)", data.first(), data.criterion());
        var after = read(deadline);
        assertThat(after.getContentAsByteArray()).isEqualTo(before.getContentAsByteArray());
        assertThat(after.getHeader(HttpHeaders.ETAG)).isNotEqualTo(tag);
        expectStale(change(deadline, tag, grant));
        assertThat(read(deadline).getHeader(HttpHeaders.ETAG)).isEqualTo(after.getHeader(HttpHeaders.ETAG));
        assertAudits(0);
    }

    private MockHttpServletResponse read(String path) throws Exception {
        return mvc.perform(as(actor, get(path))).andExpect(status().isOk())
                .andExpect(header().exists(HttpHeaders.ETAG)).andReturn().getResponse();
    }

    private ResultActions change(String path, String key, String body) throws Exception {
        return mvc.perform(as(actor, patch(path).header(HttpHeaders.IF_MATCH, key)
                .contentType(MediaType.APPLICATION_JSON).content(body)));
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
                if (!tx.isCompleted()) manager.rollback(tx);
            }
            return waiting.get(10, TimeUnit.SECONDS);
        }
    }
}
