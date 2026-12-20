package pbl6.ctsv.drl.roster;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import pbl6.ctsv.drl.fixture.DrlManagementWebFixture;
import pbl6.ctsv.drl.fixture.DrlManagementWebFixture.Classroom;
import pbl6.ctsv.drl.fixture.DrlManagementWebFixture.OpenWindow;
import pbl6.ctsv.drl.fixture.DrlSqlTestSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.drl.fixture.DrlFormWebFixture.as;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.REPLAYED;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.SNAPSHOT;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.STAFF;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.STUDENTS;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.add;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.assign;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.assignable;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.body;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.candidateSource;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.command;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.eligible;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.jdbc;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.leaderFacts;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.manager;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.mvc;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.path;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.requireGateFailure;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.seed;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.staffFor;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.students;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.submit;
import static pbl6.ctsv.drl.roster.DrlRosterTestSupport.ballotStudents;
import static pbl6.ctsv.drl.roster.DrlRosterTestSupport.counts;

@Tag("drl-sql")
class DrlRosterEditIT {
    private static final String SQL_TIMESTAMP = "[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}[.][0-9]{7}Z";

    @BeforeAll
    static void start() throws Exception {
        DrlManagementWebFixture.start();
    }

    @BeforeEach
    void reset() {
        DrlManagementWebFixture.resetSourceAndPermissions();
    }

    @AfterAll
    static void stop() {
        DrlManagementWebFixture.stop();
    }

    @Test
    void draftEditPrunesOnlyEmptiedScopesAndReplaysWithoutRepeatingChanges() throws Exception {
        var fixture = seed(false, OpenWindow.ACTIVE);
        long actor = manager();
        long round = fixture.round();
        candidateSource(fixture, List.of(eligible(fixture.first(), fixture.classroom()),
                eligible(fixture.second(), fixture.otherClassroom())));
        add(actor, round, UUID.randomUUID(), students(fixture.first())).andExpect(status().isOk())
                .andExpect(jsonPath("$.committedAt", matchesPattern(SQL_TIMESTAMP)))
                .andExpect(jsonPath("$.firstSave").value(true));
        var change = """
                {"addStudentIds":["%d"],"removeBallotIds":["%d"]}
                """.formatted(fixture.second(), ballot(fixture.first()));
        String tag = preview(actor, round, change)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.removedClasses[0].id").value(Long.toString(fixture.classroom().id())))
                .andExpect(jsonPath("$.removedFaculties[0].id").value(Long.toString(fixture.classroom().faculty())))
                .andExpect(jsonPath("$.studentCount").value(1))
                .andReturn().getResponse().getHeader(HttpHeaders.ETAG);
        assertThat(ballotStudents(round)).containsExactly(fixture.first());
        UUID key = UUID.randomUUID();
        edit(actor, round, change, tag, key).andExpect(status().isOk())
                .andExpect(header().string(REPLAYED, "false"))
                .andExpect(jsonPath("$.addedCount").value(1))
                .andExpect(jsonPath("$.removedCount").value(1))
                .andExpect(jsonPath("$.committedAt", matchesPattern(SQL_TIMESTAMP)))
                .andExpect(jsonPath("$.firstSave").value(false));
        edit(actor, round, change, tag, key).andExpect(status().isOk())
                .andExpect(header().string(REPLAYED, "true"));
        mvc.perform(as(actor, get(path(round) + "/bien-nhan").param("operation", "EDIT_DRAFT")
                        .header("Idempotency-Key", key.toString())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.removedCount").value(1));
        assertThat(ballotStudents(round)).containsExactly(fixture.second());
        assertThat(counts(round)).isEqualTo(new DrlRosterTestSupport.Counts(1, 1, 1, 2, 1));
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE hanh_dong=N'RL_SUA_DANH_SACH_XET'
                AND doi_tuong_id=?""", Integer.class, Long.toString(round))).isEqualTo(1);
    }

    @Test
    void draftEditFillsNewScopeDefaultsPreservesSavedAssignmentsAndReplaysTheCommittedReceipt() throws Exception {
        var fixture = seed(false, OpenWindow.ACTIVE);
        long actor = manager();
        long round = fixture.round();
        var existing = fixture.classroom();
        var added = fixture.otherClassroom();
        candidateSource(fixture, List.of(eligible(fixture.first(), existing), eligible(fixture.second(), added)));
        assignable(fixture);
        when(STUDENTS.findClassFacts(SNAPSHOT, fixture.semester(), List.of(fixture.first())))
                .thenReturn(List.of(leaderFacts(fixture.first(), existing)));
        var initial = command(students(fixture.first()));
        assign(initial, existing, fixture.first());
        submit(actor, round, UUID.randomUUID(), initial).andExpect(status().isOk());
        var savedAssignments = jdbc.queryForMap("""
                SELECT l.ID,l.LopTruongID,l.GVCNID,k.ID AS FacultyRoundID,k.DaiDienKhoaID
                FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                WHERE k.DotID=? AND l.LopID=?
                """, round, existing.id());
        when(STUDENTS.findAssignedClassLeaders(SNAPSHOT, fixture.semester(), Set.of(added.id())))
                .thenReturn(Map.of(added.id(), List.of(fixture.otherLeader())));
        when(STAFF.findAssignedHomeroomTeachers(SNAPSHOT, fixture.semester(), Set.of(added.id())))
                .thenReturn(Map.of(added.id(), List.of(staffFor(added).getFirst())));

        String change = addition(fixture.second());
        String tag = preview(actor, round, change).andExpect(status().isOk())
                .andReturn().getResponse().getHeader(HttpHeaders.ETAG);
        assertThat(counts(round)).isEqualTo(new DrlRosterTestSupport.Counts(1, 1, 1, 1, 1));
        UUID key = UUID.randomUUID();
        var original = edit(actor, round, change, tag, key).andExpect(status().isOk())
                .andExpect(header().string(REPLAYED, "false"))
                .andExpect(jsonPath("$.addedCount").value(1))
                .andExpect(jsonPath("$.removedCount").value(0))
                .andExpect(jsonPath("$.firstSave").value(false)).andReturn().getResponse();
        var newAssignments = jdbc.queryForMap("""
                SELECT l.LopTruongID,l.GVCNID,k.DaiDienKhoaID
                FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                WHERE k.DotID=? AND l.LopID=?
                """, round, added.id());
        assertThat(newAssignments).containsEntry("LopTruongID", fixture.otherLeader())
                .containsEntry("GVCNID", added.advisor()).containsEntry("DaiDienKhoaID", added.representative());

        requireGateFailure("SYNC_DATA_INCONSISTENT");
        var replayed = edit(actor, round, change, tag, key).andExpect(status().isOk())
                .andExpect(header().string(REPLAYED, "true"));
        assertThat(body(replayed)).isEqualTo(body(original));
        assertThat(jdbc.queryForMap("""
                SELECT l.ID,l.LopTruongID,l.GVCNID,k.ID AS FacultyRoundID,k.DaiDienKhoaID
                FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                WHERE k.DotID=? AND l.LopID=?
                """, round, existing.id())).isEqualTo(savedAssignments);
        assertThat(ballotStudents(round)).containsExactly(fixture.first(), fixture.second());
        assertThat(counts(round)).isEqualTo(new DrlRosterTestSupport.Counts(2, 2, 2, 2, 1));
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE hanh_dong=N'RL_SUA_DANH_SACH_XET'
                AND doi_tuong_id=?
                """, Integer.class, Long.toString(round))).isEqualTo(1);
    }

    @Test
    void previewWaitsForAnAppendThenRejectsTheOldRosterTag() throws Exception {
        long actor = manager();
        var f = DrlManagementWebFixture.assignmentFixture(actor, true);
        long round = f.round();
        String change = clear(f.first());
        String base = summaryTag(actor, round);
        try (var worker = Executors.newSingleThreadExecutor();
             var connection = jdbc.getDataSource().getConnection()) {
            connection.setAutoCommit(false);
            var writer = DrlSqlTestSupport.jdbc(connection);
            writer.queryForObject("""
                    SELECT ID FROM dbo.RLDot WITH (UPDLOCK, HOLDLOCK, ROWLOCK, INDEX(PK_RLDot)) WHERE ID=?
                    """, Long.class, round);
            var waiting = worker.submit(() -> preview(actor, round, change, base));
            DrlSqlTestSupport.awaitBlockedOnCurrentSession(writer, waiting);
            writer.update("""
                    INSERT dbo.RLPhieu (LopDotID, SinhVienID)
                    SELECT l.ID, ? FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                    WHERE k.DotID=?
                    """, f.second(), round);
            connection.commit();
            waiting.get(10, TimeUnit.SECONDS).andExpect(status().isPreconditionFailed())
                    .andExpect(jsonPath("$.errorCode").value("ETAG_MISMATCH"));
        }
    }

    @Test
    void previewRefusesToRemoveAClassWithMeetingData() throws Exception {
        long actor = manager();
        var f = DrlManagementWebFixture.assignmentFixture(actor, true);
        addMeeting(f.round());
        preview(actor, f.round(), clear(f.first())).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DRL_CLASS_RESULT_LOCKED"));
    }

    @Test
    void draftAdditionsCannotBypassMeetingLockInPreviewEditOrAppend() throws Exception {
        long actor = manager();
        var f = seed(false, OpenWindow.ACTIVE);
        candidateSource(f, List.of(eligible(f.first(), f.classroom()), eligible(f.second(), f.classroom())));
        add(actor, f.round(), UUID.randomUUID(), students(f.first())).andExpect(status().isOk());
        String change = addition(f.second());
        String tag = preview(actor, f.round(), change).andExpect(status().isOk())
                .andReturn().getResponse().getHeader(HttpHeaders.ETAG);
        addMeeting(f.round());
        assertAll(
                () -> expectLocked(preview(actor, f.round(), change)),
                () -> expectLocked(edit(actor, f.round(), change, tag, UUID.randomUUID())),
                () -> expectLocked(add(actor, f.round(), UUID.randomUUID(), students(f.second()))),
                () -> assertThat(ballotStudents(f.round())).containsExactly(f.first()));
    }

    @Test
    void draftAdditionsRejectChangedManagingFacultyBothBeforeAndAfterPreview() throws Exception {
        long actor = manager();
        var f = seed(false, OpenWindow.ACTIVE);
        var source = candidateSource(f, List.of(eligible(f.first(), f.classroom()), eligible(f.second(), f.classroom())));
        add(actor, f.round(), UUID.randomUUID(), students(f.first())).andExpect(status().isOk());
        String change = addition(f.second());
        String tag = preview(actor, f.round(), change).andExpect(status().isOk())
                .andReturn().getResponse().getHeader(HttpHeaders.ETAG);
        var moved = new Classroom(f.classroom().id(), f.otherClassroom().faculty(),
                f.otherClassroom().advisor(), f.otherClassroom().representative());
        source.set(List.of(eligible(f.first(), moved), eligible(f.second(), moved)));
        assertAll(
                () -> preview(actor, f.round(), change).andExpect(status().isConflict())
                        .andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_SCOPE_CHANGED")),
                () -> edit(actor, f.round(), change, tag, UUID.randomUUID()).andExpect(status().isConflict())
                        .andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_SCOPE_CHANGED")),
                () -> assertThat(ballotStudents(f.round())).containsExactly(f.first()));
    }

    private static void expectLocked(ResultActions result) throws Exception {
        result.andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("DRL_CLASS_RESULT_LOCKED"));
    }

    private static String addition(long student) {
        return """
                {"addStudentIds":["%d"],"removeBallotIds":[]}""".formatted(student);
    }

    private static void addMeeting(long round) {
        jdbc.update("""
                INSERT dbo.RLHopLop (LopDotID, DiaDiem)
                SELECT l.ID, N'Phòng họp' FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                WHERE k.DotID=?
                """, round);
    }

    @Test
    void clearingRequiresReasonAndCannotDeleteAnAssignmentChangedAfterPreview() throws Exception {
        long actor = manager();
        var f = DrlManagementWebFixture.assignmentFixture(actor, true);
        long round = f.round();
        String change = clear(f.first());
        String withReason = change.replace("}", ",\"reason\":\"Chọn lại danh sách\"}");
        String tag = preview(actor, round, change).andExpect(status().isOk())
                .andExpect(jsonPath("$.studentCount").value(0)).andReturn().getResponse().getHeader(HttpHeaders.ETAG);
        edit(actor, round, change, tag, UUID.randomUUID()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("reason"));
        jdbc.update("""
                UPDATE l SET LopTruongID=NULL FROM dbo.RLLopDot l
                JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID WHERE k.DotID=?""", round);
        edit(actor, round, withReason, tag, UUID.randomUUID()).andExpect(status().isPreconditionFailed());
        assertThat(counts(round)).isEqualTo(new DrlRosterTestSupport.Counts(1, 1, 1, 1, 1));
        String current = preview(actor, round, change).andExpect(status().isOk())
                .andReturn().getResponse().getHeader(HttpHeaders.ETAG);
        edit(actor, round, withReason, current, UUID.randomUUID()).andExpect(status().isOk());
        assertThat(counts(round)).isEqualTo(new DrlRosterTestSupport.Counts(0, 0, 0, 2, 1));
        add(actor, round, UUID.randomUUID(), students(f.first())).andExpect(status().isOk())
                .andExpect(jsonPath("$.firstSave").value(false));
    }

    private static long ballot(long student) {
        return jdbc.queryForObject("SELECT ID FROM dbo.RLPhieu WHERE SinhVienID=?", Long.class, student);
    }

    private static String clear(long student) {
        return """
                {"addStudentIds":[],"removeBallotIds":["%d"]}""".formatted(ballot(student));
    }

    private static String summaryTag(long actor, long round) throws Exception {
        return mvc.perform(as(actor, get(path(round) + "/tong-hop"))).andExpect(status().isOk())
                .andExpect(header().exists(HttpHeaders.ETAG)).andReturn().getResponse().getHeader(HttpHeaders.ETAG);
    }

    private static ResultActions preview(long actor, long round, String change) throws Exception {
        return preview(actor, round, change, summaryTag(actor, round));
    }

    private static ResultActions preview(long actor, long round, String change, String tag) throws Exception {
        return mvc.perform(as(actor, post(path(round) + "/kiem-tra").contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.IF_MATCH, tag).content(change)));
    }

    private static ResultActions edit(long actor, long round, String change, String tag, UUID key) throws Exception {
        return mvc.perform(as(actor, patch(path(round)).contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", key.toString()).header(HttpHeaders.IF_MATCH, tag).content(change)));
    }
}
