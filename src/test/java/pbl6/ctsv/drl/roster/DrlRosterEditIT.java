package pbl6.ctsv.drl.roster;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.allow;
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

    @Test
    void previewAndEditSkipExistingStudentsWithoutRequiringTheWholeRosterTag() throws Exception {
        long actor = manager();
        var f = seed(false, OpenWindow.ACTIVE);
        candidateSource(f, List.of(eligible(f.first(), f.classroom()), eligible(f.second(), f.classroom())));
        add(actor, f.round(), UUID.randomUUID(), students(f.first())).andExpect(status().isOk());
        String change = """
                {"addStudentIds":["%d","%d"],"removeBallotIds":[]}""".formatted(f.first(), f.second());
        String reviewed = token(preview(actor, f.round(), change)
                .andExpect(jsonPath("$.addedCount").value(1)).andExpect(jsonPath("$.studentCount").value(2)));
        edit(actor, f.round(), change, reviewed, UUID.randomUUID()).andExpect(status().isOk())
                .andExpect(jsonPath("$.addedCount").value(1))
                .andExpect(jsonPath("$.consideredCount").value(2))
                .andExpect(jsonPath("$.skippedCount").value(1))
                .andExpect(jsonPath("$.skippedByReason.ALREADY_IN_ROUND").value(1));
        assertThat(ballotStudents(f.round())).containsExactly(f.first(), f.second());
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
        String token = token(preview(actor, round, change)
                .andExpect(jsonPath("$.removedClasses[0].id").value(Long.toString(fixture.classroom().id())))
                .andExpect(jsonPath("$.removedFaculties[0].id").value(Long.toString(fixture.classroom().faculty())))
                .andExpect(jsonPath("$.studentCount").value(1)));
        assertThat(ballotStudents(round)).containsExactly(fixture.first());
        UUID key = UUID.randomUUID();
        edit(actor, round, change, token, key).andExpect(status().isOk())
                .andExpect(header().string(REPLAYED, "false"))
                .andExpect(jsonPath("$.addedCount").value(1))
                .andExpect(jsonPath("$.removedCount").value(1))
                .andExpect(jsonPath("$.committedAt", matchesPattern(SQL_TIMESTAMP)))
                .andExpect(jsonPath("$.firstSave").value(false));
        edit(actor, round, change, token, key).andExpect(status().isOk())
                .andExpect(header().string(REPLAYED, "true"));
        // Like the former If-Match header, a preview token guards execution, not receipt lookup.
        edit(actor, round, change, "0".repeat(64), key).andExpect(status().isOk())
                .andExpect(header().string(REPLAYED, "true"));
        mvc.perform(as(actor, get(path(round) + "/bien-nhan").param("operation", "EDIT_DRAFT")
                        .header("Idempotency-Key", key.toString())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.removedCount").value(1));
        assertThat(ballotStudents(round)).containsExactly(fixture.second());
        assertThat(counts(round)).isEqualTo(new DrlRosterTestSupport.Counts(1, 1, 1, 2, 1));
        assertThat(editAuditCount(round)).isEqualTo(1);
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
        var savedAssignments = assignments(round, existing.id());
        uniqueDefaultsForOtherClass(fixture);

        String change = addition(fixture.second());
        String token = token(preview(actor, round, change));
        assertThat(counts(round)).isEqualTo(new DrlRosterTestSupport.Counts(1, 1, 1, 1, 1));
        UUID key = UUID.randomUUID();
        var original = edit(actor, round, change, token, key).andExpect(status().isOk())
                .andExpect(header().string(REPLAYED, "false"))
                .andExpect(jsonPath("$.addedCount").value(1))
                .andExpect(jsonPath("$.removedCount").value(0))
                .andExpect(jsonPath("$.firstSave").value(false)).andReturn().getResponse();
        var newAssignments = assignments(round, added.id());
        assertThat(newAssignments).containsEntry("LopTruongID", fixture.otherLeader())
                .containsEntry("GVCNID", added.advisor()).containsEntry("DaiDienKhoaID", added.representative());

        requireGateFailure("SYNC_DATA_INCONSISTENT");
        var replayed = edit(actor, round, change, token, key).andExpect(status().isOk())
                .andExpect(header().string(REPLAYED, "true"));
        assertThat(body(replayed)).isEqualTo(body(original));
        assertThat(assignments(round, existing.id())).isEqualTo(savedAssignments);
        assertThat(ballotStudents(round)).containsExactly(fixture.first(), fixture.second());
        assertThat(counts(round)).isEqualTo(new DrlRosterTestSupport.Counts(2, 2, 2, 2, 1));
        assertThat(editAuditCount(round)).isEqualTo(1);
    }

    private static int editAuditCount(long round) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE hanh_dong=N'RL_SUA_DANH_SACH_XET'
                AND doi_tuong_id=?
                """, Integer.class, Long.toString(round));
    }

    @Test
    void auditFailureRollsBackRemovedAssignmentsAndNewDraftDefaultsTogether() throws Exception {
        long actor = manager();
        var f = DrlManagementWebFixture.assignmentFixture(actor, true);
        long round = f.round();
        var added = f.otherClassroom();
        candidateSource(f, List.of(eligible(f.first(), f.classroom()), eligible(f.second(), added)));
        uniqueDefaultsForOtherClass(f);
        long originalBallot = ballot(f.first());
        var originalAssignments = assignments(round, f.classroom().id());
        String change = """
                {"addStudentIds":["%d"],"removeBallotIds":["%d"]}""".formatted(f.second(), originalBallot);
        long missingActor = Long.MAX_VALUE;
        allow(missingActor);
        String reviewed = token(preview(missingActor, round, change));
        UUID key = UUID.randomUUID();

        var failed = edit(missingActor, round, change, reviewed, key)
                .andExpect(status().isInternalServerError()).andReturn();
        assertThat(failed.getResolvedException()).hasStackTraceContaining("fk_nhat_ky_thao_tac_nguoi_dung_id");
        assertThat(counts(round)).isEqualTo(new DrlRosterTestSupport.Counts(1, 1, 1, 1, 1));
        assertThat(ballot(f.first())).isEqualTo(originalBallot);
        assertThat(assignments(round, f.classroom().id())).isEqualTo(originalAssignments);
        assertThat(editAuditCount(round)).isZero();

        edit(actor, round, change, reviewed, key).andExpect(status().isOk())
                .andExpect(jsonPath("$.addedCount").value(1)).andExpect(jsonPath("$.removedCount").value(1));
        assertThat(ballotStudents(round)).containsExactly(f.second());
        assertThat(assignments(round, added.id())).containsEntry("LopTruongID", f.otherLeader())
                .containsEntry("GVCNID", added.advisor()).containsEntry("DaiDienKhoaID", added.representative());
    }

    private static void uniqueDefaultsForOtherClass(DrlManagementWebFixture.Fixture fixture) {
        var added = fixture.otherClassroom();
        when(STUDENTS.findAssignedClassLeaders(SNAPSHOT, fixture.semester(), Set.of(added.id())))
                .thenReturn(Map.of(added.id(), List.of(fixture.otherLeader())));
        when(STAFF.findAssignedHomeroomTeachers(SNAPSHOT, fixture.semester(), Set.of(added.id())))
                .thenReturn(Map.of(added.id(), List.of(staffFor(added).getFirst())));
    }

    private static Map<String, Object> assignments(long round, long classroom) {
        return jdbc.queryForMap("""
                SELECT l.ID,l.LopTruongID,l.GVCNID,k.ID AS FacultyRoundID,k.KhoaID,k.DaiDienKhoaID
                FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                WHERE k.DotID=? AND l.LopID=?
                """, round, classroom);
    }

    @Test
    void previewWaitsForAnAppendAndRejectsOnlyTheSupersededRemovalImpact() throws Exception {
        long actor = manager();
        var f = DrlManagementWebFixture.assignmentFixture(actor, true);
        long round = f.round();
        String change = clear(f.first());
        String before = token(preview(actor, round, change).andExpect(jsonPath("$.studentCount").value(0)));
        try (var worker = Executors.newSingleThreadExecutor();
             var connection = jdbc.getDataSource().getConnection()) {
            connection.setAutoCommit(false);
            var writer = DrlSqlTestSupport.jdbc(connection);
            writer.queryForObject("""
                    SELECT ID FROM dbo.RLDot WITH (UPDLOCK, HOLDLOCK, ROWLOCK, INDEX(PK_RLDot)) WHERE ID=?
                    """, Long.class, round);
            var waiting = worker.submit(() -> preview(actor, round, change));
            DrlSqlTestSupport.awaitBlockedOnCurrentSession(writer, waiting);
            writer.update("""
                    INSERT dbo.RLPhieu (LopDotID, SinhVienID, HocKyID)
                    SELECT l.ID, ?, ? FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                    WHERE k.DotID=?
                    """, f.second(), f.semester(), round);
            connection.commit();
            String after = token(waiting.get(10, TimeUnit.SECONDS)
                    .andExpect(jsonPath("$.studentCount").value(1))
                    .andExpect(jsonPath("$.removedClasses").isEmpty()));
            assertThat(after).isNotEqualTo(before);
            edit(actor, round, change, before, UUID.randomUUID()).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_SCOPE_CHANGED"));
            assertThat(ballotStudents(round)).containsExactly(f.first(), f.second());
        }
    }

    @Test
    void independentAppendChangesTotalsWithoutInvalidatingTheReviewedAddition() throws Exception {
        long actor = manager();
        var f = seed(false, OpenWindow.ACTIVE);
        candidateSource(f, List.of(eligible(f.first(), f.classroom()), eligible(f.second(), f.otherClassroom())));
        String change = addition(f.first());
        String reviewed = token(preview(actor, f.round(), change).andExpect(jsonPath("$.studentCount").value(1)));
        add(actor, f.round(), UUID.randomUUID(), students(f.second())).andExpect(status().isOk());
        edit(actor, f.round(), change, reviewed, UUID.randomUUID()).andExpect(status().isOk())
                .andExpect(jsonPath("$.firstSave").value(false));
        assertThat(ballotStudents(f.round())).containsExactly(f.second(), f.first());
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
        String token = token(preview(actor, f.round(), change));
        addMeeting(f.round());
        assertAll(
                () -> expectLocked(preview(actor, f.round(), change)),
                () -> expectLocked(edit(actor, f.round(), change, token, UUID.randomUUID())),
                () -> expectLocked(add(actor, f.round(), UUID.randomUUID(), students(f.second()))),
                () -> assertThat(ballotStudents(f.round())).containsExactly(f.first()));
    }

    @Test
    void movingANewStudentToAnotherClassAndFacultyRequiresReviewEvenWhenTotalsMatch() throws Exception {
        long actor = manager();
        var f = seed(false, OpenWindow.ACTIVE);
        var source = candidateSource(f, List.of(eligible(f.second(), f.classroom())));
        String change = addition(f.second());
        String reviewed = token(preview(actor, f.round(), change).andExpect(jsonPath("$.addedCount").value(1)));
        var moved = f.otherClassroom();
        source.set(List.of(eligible(f.second(), moved)));
        UUID key = UUID.randomUUID();

        edit(actor, f.round(), change, reviewed, key).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_SCOPE_CHANGED"));
        assertThat(counts(f.round())).isEqualTo(DrlRosterTestSupport.Counts.EMPTY);
        assertThat(editAuditCount(f.round())).isZero();

        String current = token(preview(actor, f.round(), change).andExpect(jsonPath("$.addedCount").value(1)));
        edit(actor, f.round(), change, current, key).andExpect(status().isOk())
                .andExpect(header().string(REPLAYED, "false")).andExpect(jsonPath("$.addedCount").value(1));
        assertThat(ballotStudents(f.round())).containsExactly(f.second());
        assertThat(assignments(f.round(), moved.id())).containsEntry("KhoaID", moved.faculty());
    }

    @Test
    void draftAdditionsRejectChangedManagingFacultyBothBeforeAndAfterPreview() throws Exception {
        long actor = manager();
        var f = seed(false, OpenWindow.ACTIVE);
        var source = candidateSource(f, List.of(eligible(f.first(), f.classroom()), eligible(f.second(), f.classroom())));
        add(actor, f.round(), UUID.randomUUID(), students(f.first())).andExpect(status().isOk());
        String change = addition(f.second());
        String token = token(preview(actor, f.round(), change));
        var moved = new Classroom(f.classroom().id(), f.otherClassroom().faculty(),
                f.otherClassroom().advisor(), f.otherClassroom().representative());
        source.set(List.of(eligible(f.first(), moved), eligible(f.second(), moved)));
        assertAll(
                () -> preview(actor, f.round(), change).andExpect(status().isConflict())
                        .andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_SCOPE_CHANGED")),
                () -> edit(actor, f.round(), change, token, UUID.randomUUID()).andExpect(status().isConflict())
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
    void clearingTheLastFacultyIncludesItsLegacyEmptyClassesInTheReview() throws Exception {
        long actor = manager();
        var f = DrlManagementWebFixture.assignmentFixture(actor, true);
        String change = clear(f.first());
        String initial = token(preview(actor, f.round(), change));
        jdbc.update("""
                INSERT dbo.RLLopDot(KhoaDotID,LopID,GVCNID)
                SELECT ID,?,? FROM dbo.RLKhoaDot WHERE DotID=?
                """, f.otherClassroom().id(), f.classroom().advisor(), f.round());
        String reviewed = token(preview(actor, f.round(), change)
                .andExpect(jsonPath("$.removedClasses.length()").value(2)));
        assertThat(reviewed).isNotEqualTo(initial);
        edit(actor, f.round(), change, initial, UUID.randomUUID()).andExpect(status().isConflict());
        edit(actor, f.round(), change, reviewed, UUID.randomUUID()).andExpect(status().isOk());
        assertThat(counts(f.round())).isEqualTo(new DrlRosterTestSupport.Counts(0, 0, 0, 2, 1));
    }

    @Test
    void deletingAClearedDraftKeepsBothRosterReceiptsWithoutRecreatingTheScope() throws Exception {
        long actor = manager();
        var f = seed(false, OpenWindow.ACTIVE);
        long round = f.round();
        candidateSource(f, List.of(eligible(f.first(), f.classroom())));
        var addKey = UUID.randomUUID();
        var editKey = UUID.randomUUID();
        var added = body(add(actor, round, addKey, students(f.first())).andExpect(status().isOk()));
        String change = clear(f.first());
        String reviewed = token(preview(actor, round, change));
        var removed = body(edit(actor, round, change, reviewed, editKey).andExpect(status().isOk()));

        String detail = "/api/ctsv/drl/quan-ly/dot/" + round;
        String tag = DrlManagementWebFixture.assignmentTag(actor, detail);
        mvc.perform(as(actor, delete(detail).header(HttpHeaders.IF_MATCH, tag)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Chọn nhầm học kỳ\"}")))
                .andExpect(status().isNoContent());
        requireGateFailure("SYNC_DATA_INCONSISTENT");
        assertThat(body(add(actor, round, addKey, students(f.first())).andExpect(status().isOk())
                .andExpect(header().string(REPLAYED, "true")))).isEqualTo(added);
        assertThat(body(edit(actor, round, change, reviewed, editKey).andExpect(status().isOk())
                .andExpect(header().string(REPLAYED, "true")))).isEqualTo(removed);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLDot WHERE ID=?", Integer.class, round)).isZero();
    }

    @Test
    void clearingWithoutReasonRequiresReviewOfChangedAssignmentsAndRefillingIsAFirstSave() throws Exception {
        long actor = manager();
        var f = DrlManagementWebFixture.assignmentFixture(actor, true);
        long round = f.round();
        String change = clear(f.first());
        String reviewed = token(preview(actor, round, change).andExpect(jsonPath("$.studentCount").value(0)));
        jdbc.update("""
                UPDATE l SET LopTruongID=NULL FROM dbo.RLLopDot l
                JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID WHERE k.DotID=?""", round);
        edit(actor, round, change, reviewed, UUID.randomUUID()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_SCOPE_CHANGED"));
        assertThat(counts(round)).isEqualTo(new DrlRosterTestSupport.Counts(1, 1, 1, 1, 1));
        String current = token(preview(actor, round, change));
        edit(actor, round, change, current, UUID.randomUUID()).andExpect(status().isOk());
        assertThat(counts(round)).isEqualTo(new DrlRosterTestSupport.Counts(0, 0, 0, 2, 1));
        var key = UUID.randomUUID();
        var refill = add(actor, round, key, students(f.first())).andExpect(status().isOk())
                .andExpect(jsonPath("$.firstSave").value(true));
        var replay = add(actor, round, key, students(f.first())).andExpect(status().isOk())
                .andExpect(header().string(REPLAYED, "true"));
        assertThat(body(replay)).isEqualTo(body(refill));
    }

    private static long ballot(long student) {
        return jdbc.queryForObject("SELECT ID FROM dbo.RLPhieu WHERE SinhVienID=?", Long.class, student);
    }

    private static String clear(long student) {
        return """
                {"addStudentIds":[],"removeBallotIds":["%d"]}""".formatted(ballot(student));
    }

    private static String token(ResultActions reviewed) throws Exception {
        return body(reviewed.andExpect(status().isOk()).andExpect(header().doesNotExist(HttpHeaders.ETAG))
                .andExpect(jsonPath("$.changeToken", matchesPattern("[0-9a-f]{64}")))).required("changeToken").asText();
    }

    private static ResultActions preview(long actor, long round, String change) throws Exception {
        return mvc.perform(as(actor, post(path(round) + "/kiem-tra").contentType(MediaType.APPLICATION_JSON)
                .content(change)));
    }

    private static ResultActions edit(long actor, long round, String change, String token, UUID key) throws Exception {
        var payload = DrlManagementWebFixture.JSON.readValue(change, ObjectNode.class);
        payload.put("changeToken", token);
        return mvc.perform(as(actor, patch(path(round)).contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", key.toString()).content(payload.toString())));
    }
}
