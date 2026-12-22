package pbl6.ctsv.drl.assignment;

import org.junit.jupiter.api.Tag;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlManagementWebFixture;
import pbl6.ctsv.drl.fixture.DrlSqlTestSupport;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import pbl6.ctsv.drl.fixture.DrlManagementWebFixture.Fixture;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ManagingUnit;
import pbl6.ctsv.foundation.api.StudentReferenceSource.SemesterStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.drl.fixture.DrlFormWebFixture.as;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.ACCESS;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.ASSIGNMENTS;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.SNAPSHOT;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.STUDENTS;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.assignmentFixture;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.assignmentTag;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.fixtures;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.jdbc;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.manager;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.mvc;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.scopeIds;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;

/** Observe actual SQL lock waits before committing the winning MockMvc request. */
@Tag("drl-sql")
class DrlAssignmentRaceIT {
    private long first;
    private long second;
    private Fixture fixture;
    private String round;
    private String overviewTag;

    @BeforeAll
    static void start() throws Exception {
        DrlManagementWebFixture.start();
    }

    @BeforeEach
    void assignedDraftBeforeTheSelfWindow() throws Exception {
        DrlManagementWebFixture.resetSourceAndPermissions();
        first = manager();
        second = manager();
        fixture = assignmentFixture(first, true);
        round = "/api/ctsv/drl/quan-ly/dot/" + fixture.round();
        overviewTag = assignmentTag(first, ASSIGNMENTS.formatted(fixture.round()));
    }

    @Test
    void twoOpenRequestsWithOneTagCommitOneTransitionAndOneAudit() throws Exception {
        expectStale(race(() -> open(first), () -> open(second)));
        assertRoundAndOpenAudits(1, 1);
    }

    @Test
    void assignmentReadDoesNotReturnDataOrTagIfAccessIsRevokedDuringSourceLookup() throws Exception {
        var revoked = new AtomicBoolean();
        when(ACCESS.checkManagement(second, DRL, "drl.round.manage")).thenAnswer(call -> revoked.get()
                ? AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED) : AuthorizationDecision.allow());
        when(STUDENTS.semesterStatus(SNAPSHOT, fixture.semester())).thenAnswer(call -> {
            revoked.set(true);
            return SemesterStatus.PRESENT;
        });

        mvc.perform(as(second, get(ASSIGNMENTS.formatted(fixture.round()))))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"))
                .andExpect(header().doesNotExist(HttpHeaders.ETAG)).andExpect(jsonPath("$.classScopes").doesNotExist());
    }

    @Test
    void revokingAccessAfterAssignmentWriteRollsBackTheChangeAndAudit() throws Exception {
        String path = classroomPath();
        String tag = assignmentTag(second, path);
        long classId = Long.parseLong(scopeIds(fixture.round()).classRound());
        var revoked = new AtomicBoolean();
        when(STUDENTS.semesterStatus(SNAPSHOT, fixture.semester())).thenAnswer(call -> {
            long advisor = jdbc.queryForObject("SELECT GVCNID FROM dbo.RLLopDot WHERE ID=?", Long.class, classId);
            if (advisor == fixture.classroom().representative()) {
                revoked.set(true);
            }
            return SemesterStatus.PRESENT;
        });
        when(ACCESS.checkManagement(second, DRL, "drl.round.manage")).thenAnswer(call -> revoked.get()
                ? AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED) : AuthorizationDecision.allow());

        changeAdvisor(second, path, tag).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"))
                .andExpect(header().doesNotExist(HttpHeaders.ETAG));
        assertThat(revoked.get()).isTrue();
        assertStoredAdvisor(fixture.classroom().advisor());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE nguoi_dung_id=?",
                Integer.class, second)).isZero();
    }

    @Test
    void waitingManagerWhoseGrantWasRevokedGetsNoTagOrStateInformation() throws Exception {
        String path = classroomPath();
        String tag = assignmentTag(first, path);
        var revoked = new AtomicBoolean();
        when(ACCESS.checkManagement(second, DRL, "drl.round.manage")).thenAnswer(call -> revoked.get()
                ? AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED) : AuthorizationDecision.allow());

        // The class edit keeps a shared round lock, compatible with preflight but not the open X lock.
        race(() -> changeAdvisor(first, path, tag), () -> open(second), () -> revoked.set(true))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"))
                .andExpect(header().doesNotExist(HttpHeaders.ETAG)).andExpect(jsonPath("$.status").value(403));
        assertRoundAndOpenAudits(0, 0);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void revokedPutCannotDistinguishAMissingClassAfterWaitingForTheRound(boolean exists) throws Exception {
        String path = classroomPath();
        String tag = assignmentTag(first, path);
        String requested = exists ? path : ASSIGNMENTS.formatted(fixture.round()) + "/lop/" + Long.MAX_VALUE;
        var revoked = new AtomicBoolean();
        when(ACCESS.checkManagement(second, DRL, "drl.round.manage")).thenAnswer(call -> revoked.get()
                ? AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED) : AuthorizationDecision.allow());

        // Class writes now keep S parent locks. Hold an explicit X round fence in
        // this outer fixture TX to exercise revocation after a real round wait,
        // independently of whether the requested child exists.
        race(() -> {
            jdbc.queryForObject("SELECT ID FROM dbo.RLDot WITH(XLOCK,HOLDLOCK,INDEX(PK_RLDot)) WHERE ID=?",
                    Long.class, fixture.round());
            return changeAdvisor(first, path, tag);
        }, () -> changeAdvisor(second, requested, tag), () -> revoked.set(true))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"))
                .andExpect(header().doesNotExist(HttpHeaders.ETAG));
        assertSingleAssignmentAudit("RLLopDot", scopeIds(fixture.round()).classRound());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE nguoi_dung_id=?",
                Integer.class, second)).isZero();
    }

    @Test
    void twoTabsSavingOneClassDetectTheStaleTagEvenWhenTheSecondEditWouldBeANoop() throws Exception {
        String path = classroomPath();
        String tag = assignmentTag(first, path);
        expectStale(race(() -> changeAdvisor(first, path, tag), () -> changeAdvisor(second, path, tag)));
        assertStoredAdvisor(fixture.classroom().representative());
        assertSingleAssignmentAudit("RLLopDot", scopeIds(fixture.round()).classRound());
    }

    @Test
    void twoTabsClearingOneFacultyCommitOnlyOneChangeAndAudit() throws Exception {
        String id = scopeIds(fixture.round()).facultyRound();
        String path = ASSIGNMENTS.formatted(fixture.round()) + "/khoa/" + id;
        String tag = assignmentTag(first, path);
        expectStale(race(() -> clearRepresentative(first, path, tag), () -> clearRepresentative(second, path, tag)));
        assertThat(jdbc.queryForObject("SELECT DaiDienKhoaID FROM dbo.RLKhoaDot WHERE ID=?", Long.class,
                Long.parseLong(id))).isNull();
        assertSingleAssignmentAudit("RLKhoaDot", id);
    }

    @Test
    void waitingDraftPutChecksItsOldTagBeforeDemandingAnOpenRoundReason() throws Exception {
        String path = classroomPath();
        String tag = assignmentTag(second, path);
        expectStale(race(() -> open(first), () -> changeAdvisor(second, path, tag)));
        assertRoundAndOpenAudits(1, 1);
        assertStoredAdvisor(fixture.classroom().advisor());
    }

    @Test
    void waitingOpenChecksTheChangedClassEvenWhenTheRoundVersionIsStable() throws Exception {
        String path = classroomPath();
        String tag = assignmentTag(first, path);
        String versionSql = "SELECT PhienBan FROM dbo.RLDot WHERE ID=?";
        byte[] before = jdbc.queryForObject(versionSql, byte[].class, fixture.round());

        expectStale(race(() -> changeAdvisor(first, path, tag), () -> open(second)));

        assertThat(jdbc.queryForObject(versionSql, byte[].class, fixture.round())).isEqualTo(before);
        assertRoundAndOpenAudits(0, 0);
        assertStoredAdvisor(fixture.classroom().representative());
    }

    @Test
    void waitingOpenChecksTheChangedScheduleVersionEvenWhenAssignmentsStayTheSame() throws Exception {
        String scheduleTag = scheduleTag();
        String schedule = """
                {"reason":"Điều chỉnh lịch đợt nháp","schedule":{
                    "selfStartAt":"2099-01-01T00:00:00Z","commonSelfDeadline":"2099-01-02T00:00:00Z",
                    "classStartAt":"2099-01-02T00:00:00Z","classDeadline":"2099-01-03T00:00:00Z"}}
                """;
        expectStale(race(() -> mvc.perform(as(first, patch(round + "/lich").header(HttpHeaders.IF_MATCH, scheduleTag)
                .contentType(MediaType.APPLICATION_JSON).content(schedule))), () -> open(second)));
        assertRoundAndOpenAudits(0, 0);
        assertThat(scheduleTag()).isNotEqualTo(scheduleTag);
    }

    private String scheduleTag() throws Exception {
        return DrlManagementWebFixture.body(mvc.perform(as(first, get(round))).andExpect(status().isOk()))
                .required("scheduleTag").asText();
    }

    @Test
    void waitingRosterAdditionRechecksOpenAssignmentRequirementAfterConcurrentOpening() throws Exception {
        DrlManagementWebFixture.candidateSource(fixture, List.of(
                DrlManagementWebFixture.eligible(fixture.second(), fixture.otherClassroom())));
        var request = DrlManagementWebFixture.command(DrlManagementWebFixture.students(fixture.second()));

        race(() -> open(first), () -> DrlManagementWebFixture.submit(second, fixture.round(), UUID.randomUUID(), request))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_ASSIGNMENT_REQUIRED"));

        assertRoundAndOpenAudits(1, 1);
        assertThat(jdbc.queryForList("""
                SELECT p.SinhVienID FROM dbo.RLPhieu p JOIN dbo.RLLopDot l ON l.ID=p.LopDotID
                JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID WHERE k.DotID=?
                """, Long.class, fixture.round())).containsExactly(fixture.first());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLDanhSachXetBienNhan WHERE DotID=?",
                Integer.class, fixture.round())).isEqualTo(1);
    }

    @Test
    void concurrentEditsOnDifferentClassesAndFacultyInSameRoundSerializeCleanlyWithIndependentTags() throws Exception {
        var ids = scopeIds(fixture.round());
        long firstClassId = Long.parseLong(ids.classRound());
        long firstFacultyId = Long.parseLong(ids.facultyRound());
        var other = fixture.otherClassroom();
        long otherFaculty = DrlDossierFixture.insert(jdbc, """
                INSERT dbo.RLKhoaDot(DotID,KhoaID,DaiDienKhoaID) VALUES (?,?,?)
                """, fixture.round(), other.faculty(), other.representative());
        long otherClass = DrlDossierFixture.insert(jdbc, """
                INSERT dbo.RLLopDot(KhoaDotID,LopID,LopTruongID,GVCNID) VALUES (?,?,?,?)
                """, otherFaculty, other.id(), fixture.otherLeader(), other.advisor());
        when(STUDENTS.findManagingUnitsForClasses(SNAPSHOT, List.of(other.id())))
                .thenReturn(List.of(new ManagingUnit(other.faculty(), "K2", "Khoa khác", "199")));
        String firstPath = ASSIGNMENTS.formatted(fixture.round()) + "/lop/" + firstClassId;
        String otherPath = ASSIGNMENTS.formatted(fixture.round()) + "/lop/" + otherClass;
        String facultyPath = ASSIGNMENTS.formatted(fixture.round()) + "/khoa/" + firstFacultyId;
        String firstTag = assignmentTag(first, firstPath);
        String otherTag = assignmentTag(second, otherPath);

        race(() -> changeAdvisor(first, firstPath, firstTag),
                () -> mvc.perform(as(second, put(otherPath).header(HttpHeaders.IF_MATCH, otherTag)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"leaderStudentId\":\"%d\",\"advisorStaffId\":null}"
                                .formatted(fixture.otherLeader())))))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT GVCNID FROM dbo.RLLopDot WHERE ID=?", Long.class, firstClassId))
                .isEqualTo(fixture.classroom().representative());
        assertThat(jdbc.queryForObject("SELECT GVCNID FROM dbo.RLLopDot WHERE ID=?", Long.class, otherClass)).isNull();

        String facultyTag = assignmentTag(first, facultyPath);
        String nextClassTag = assignmentTag(second, firstPath);
        race(() -> clearRepresentative(first, facultyPath, facultyTag),
                () -> mvc.perform(as(second, put(firstPath).header(HttpHeaders.IF_MATCH, nextClassTag)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"leaderStudentId\":\"%d\",\"advisorStaffId\":\"%d\"}"
                                .formatted(fixture.leader(), fixture.classroom().advisor())))))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT GVCNID FROM dbo.RLLopDot WHERE ID=?", Long.class, firstClassId))
                .isEqualTo(fixture.classroom().advisor());
        assertThat(jdbc.queryForObject("SELECT DaiDienKhoaID FROM dbo.RLKhoaDot WHERE ID=?", Long.class,
                firstFacultyId)).isNull();
    }

    @Test
    void concurrentDossierCreationBlocksWaitingOpenClassReassignment() throws Exception {
        var ids = scopeIds(fixture.round());
        long classRoundId = Long.parseLong(ids.classRound());
        String path = ASSIGNMENTS.formatted(fixture.round()) + "/lop/" + ids.classRound();
        open(first).andExpect(status().isOk());
        jdbc.update("""
                UPDATE dbo.RLDot SET BatDauSV=DATEADD(hour,-1,SYSDATETIMEOFFSET()),
                    KetThucSV=SYSDATETIMEOFFSET(), BatDauLop=SYSDATETIMEOFFSET()
                WHERE ID=?
                """, fixture.round());
        String openTag = assignmentTag(second, path);
        String body = """
                {"leaderStudentId":"%d","advisorStaffId":"%d","reason":"Thay GVCN khi lập hồ sơ"}
                """.formatted(fixture.leader(), fixture.classroom().representative());

        try (var worker = Executors.newSingleThreadExecutor()) {
            var manager = fixtures.getTransactionManager();
            var tx = manager.getTransaction(new DefaultTransactionDefinition());
            Future<ResultActions> waiting;
            try {
                DrlDossierFixture.closeClass(jdbc, classRoundId);
                DrlDossierFixture.pair(jdbc, classRoundId);
                waiting = worker.submit(() -> mvc.perform(as(second, put(path).header(HttpHeaders.IF_MATCH, openTag)
                        .contentType(MediaType.APPLICATION_JSON).content(body))));
                DrlSqlTestSupport.awaitBlockedOnCurrentSession(jdbc, waiting);
                manager.commit(tx);
            } finally {
                if (!tx.isCompleted()) {
                    manager.rollback(tx);
                }
            }
            expectStale(waiting.get(10, TimeUnit.SECONDS));
        }

        mvc.perform(as(second, put(path).header(HttpHeaders.IF_MATCH, assignmentTag(second, path))
                        .contentType(MediaType.APPLICATION_JSON).content(body)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DRL_REASSIGNMENT_BLOCKED"))
                .andExpect(jsonPath("$.errors[0].field").value("advisorStaffId"))
                .andExpect(jsonPath("$.errors[0].code").value("SIGNING_UNVERIFIED"));
        assertThat(jdbc.queryForObject("SELECT GVCNID FROM dbo.RLLopDot WHERE ID=?", Long.class, classRoundId))
                .isEqualTo(fixture.classroom().advisor());
    }

    private String classroomPath() {
        return ASSIGNMENTS.formatted(fixture.round()) + "/lop/" + scopeIds(fixture.round()).classRound();
    }

    private ResultActions changeAdvisor(long actor, String path, String tag) throws Exception {
        String body = """
                {"leaderStudentId":"%d","advisorStaffId":"%d"}
                """.formatted(fixture.leader(), fixture.classroom().representative());
        return mvc.perform(as(actor, put(path).header(HttpHeaders.IF_MATCH, tag)
                .contentType(MediaType.APPLICATION_JSON).content(body)));
    }

    private static ResultActions clearRepresentative(long actor, String path, String tag) throws Exception {
        return mvc.perform(as(actor, put(path).header(HttpHeaders.IF_MATCH, tag)
                .contentType(MediaType.APPLICATION_JSON).content("{\"representativeStaffId\":null}")));
    }

    private static void assertSingleAssignmentAudit(String type, String id) {
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac
                WHERE hanh_dong = N'RL_PHAN_CONG' AND loai_doi_tuong = ? AND doi_tuong_id = ?
                """, Integer.class, type, id)).isEqualTo(1);
    }

    private void assertStoredAdvisor(long expected) {
        long id = Long.parseLong(scopeIds(fixture.round()).classRound());
        assertThat(jdbc.queryForObject("SELECT GVCNID FROM dbo.RLLopDot WHERE ID=?", Long.class, id))
                .isEqualTo(expected);
    }

    private ResultActions open(long actor) throws Exception {
        return mvc.perform(as(actor, post(round + "/mo").header(HttpHeaders.IF_MATCH, overviewTag)));
    }

    private void assertRoundAndOpenAudits(int state, int opens) {
        assertThat(jdbc.queryForObject("SELECT TrangThai FROM dbo.RLDot WHERE ID=?", Integer.class, fixture.round()))
                .isEqualTo(state);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac
                WHERE hanh_dong=N'RL_MO_DOT' AND loai_doi_tuong=N'RLDot' AND doi_tuong_id=?
                """, Integer.class, Long.toString(fixture.round()))).isEqualTo(opens);
    }

    private static void expectStale(ResultActions response) throws Exception {
        response.andExpect(status().isPreconditionFailed()).andExpect(jsonPath("$.errorCode").value("ETAG_MISMATCH"));
    }

    private static ResultActions race(Callable<ResultActions> winner, Callable<ResultActions> contender) throws Exception {
        return race(winner, contender, () -> {});
    }

    private static ResultActions race(Callable<ResultActions> winner, Callable<ResultActions> contender,
                                      Runnable whileBlocked) throws Exception {
        try (var worker = Executors.newSingleThreadExecutor()) {
            var manager = fixtures.getTransactionManager();
            var tx = manager.getTransaction(new DefaultTransactionDefinition());
            Future<ResultActions> waiting;
            try {
                winner.call().andExpect(status().isOk());
                waiting = worker.submit(contender);
                DrlSqlTestSupport.awaitBlockedOnCurrentSession(jdbc, waiting);
                whileBlocked.run();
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
