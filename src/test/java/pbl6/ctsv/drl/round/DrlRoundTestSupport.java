package pbl6.ctsv.drl.round;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlManagementWebFixture;
import pbl6.ctsv.drl.fixture.DrlSqlTestSupport;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.EffectivePermissionView;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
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
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;
import static pbl6.ctsv.foundation.api.StudentReferenceSource.SemesterStatus.PRESENT;

/** Shared real-SQL / MockMvc helpers for round and personal-deadline API IT suites. */
final class DrlRoundTestSupport {
    static final String PATH = "/api/ctsv/drl/quan-ly/dot";
    static final String REASON = "Điều chỉnh lịch đã thống nhất";
    static final Set<String> PLANS = Set.of("plans");
    // Instant.toString() pads nanoseconds to 9 digits; appendInstant(-1) emits <= 7 digits for datetimeoffset(7).
    static final DateTimeFormatter UTC = new DateTimeFormatterBuilder().appendInstant(-1).toFormatter();

    private DrlRoundTestSupport() {}

    record Source(long semester, long form) {}
    record Tagged(JsonNode data, String tag, String scheduleTag) {}
    record DeadlineAudit(String action, String reason, String kind, String oldState, String newState,
                         Instant oldValue, Instant newValue) {}

    static void resetDefaults() {
        DrlManagementWebFixture.resetSourceAndPermissions();
        when(ACCESS.resolveManagementPermissions(anyLong(), eq(DRL))).thenReturn(new EffectivePermissionView(Set.of()));
        when(SYNC.acquireVerifiedSnapshotGate(PLANS)).thenReturn(SNAPSHOT);
        when(SEMESTERS.findById(anyLong())).thenAnswer(call -> lockedSemester(call.getArgument(0)));
    }

    static AcademicSemesterSource.Semester term(long id, String code) {
        return new AcademicSemesterSource.Semester(id, code, "Học kỳ giả lập", null, null, null, null, true, null);
    }

    static Optional<AcademicSemesterSource.Semester> lockedSemester(long semester) {
        // The stub models the public source port's locking contract in the transaction under test.
        return jdbc.query("SELECT id FROM dbo.hoc_ky WITH (UPDLOCK,HOLDLOCK) WHERE id=?",
                (rs, row) -> term(rs.getLong(1), "2520"), semester).stream().findFirst();
    }

    static long actor(String permission) {
        long actor = insert(jdbc, "INSERT dbo.nguoi_dung(ho_ten) VALUES (N'DRL103 round API test')");
        allow(actor, permission);
        return actor;
    }

    static void allow(long actor, String permission) {
        when(ACCESS.checkManagement(actor, DRL, permission)).thenReturn(AuthorizationDecision.allow());
        when(ACCESS.resolveManagementPermissions(actor, DRL)).thenReturn(new EffectivePermissionView(Set.of(permission)));
    }

    static Source seedSource() {
        long semester = insert(jdbc, "INSERT dbo.hoc_ky(ma) VALUES (?)", code());
        when(STUDENTS.semesterStatus(SNAPSHOT, semester)).thenReturn(PRESENT);
        return new Source(semester, DrlManagementWebFixture.sealedFormId());
    }

    static DrlDossierFixture.ClassData roster() {
        return fixtures.execute(status -> DrlDossierFixture.createWithRevision(jdbc));
    }

    static DrlDossierFixture.ClassData openRoster() {
        return fixtures.execute(status -> {
            var created = DrlDossierFixture.createWithRevision(jdbc);
            jdbc.update("UPDATE dbo.RLDot SET TrangThai = 1 WHERE ID = ?", created.round());
            return created;
        });
    }

    static DrlDossierFixture.ClassData openRosterDuringSelfAssessment() {
        return fixtures.execute(status -> {
            var created = DrlDossierFixture.createDuringSelfAssessment(jdbc);
            jdbc.update("INSERT dbo.RLDotPhienBanKetQua (DotID) VALUES (?)", created.round());
            jdbc.update("UPDATE dbo.RLDot SET TrangThai = 1 WHERE ID = ?", created.round());
            return created;
        });
    }

    static ObjectNode schedule(Instant selfStart, Instant commonEnd, Instant classStart, Instant classEnd) {
        return JSON.createObjectNode().put("selfStartAt", UTC.format(selfStart))
                .put("commonSelfDeadline", UTC.format(commonEnd))
                .put("classStartAt", UTC.format(classStart))
                .put("classDeadline", UTC.format(classEnd));
    }

    static String code() {
        return "DRL103-" + UUID.randomUUID();
    }

    static ObjectNode futureSchedule() {
        return schedule("2099-01-30T17:00:00.1234567Z", "2099-02-01T01:00:00Z", "2099-02-02T17:00:00Z");
    }

    static ObjectNode historicalSchedule() {
        return schedule("2020-01-01T00:00:00Z", "2020-01-02T00:00:00Z", "2020-01-03T00:00:00Z");
    }

    static ObjectNode schedule(String start, String middle, String end) {
        return JSON.createObjectNode().put("selfStartAt", start).put("commonSelfDeadline", middle)
                .put("classStartAt", middle).put("classDeadline", end);
    }

    static String createBody(Source source, String code, JsonNode schedule) {
        var body = JSON.createObjectNode().put("roundCode", code).put("title", "Đợt điểm rèn luyện tổng hợp")
                .put("semesterId", Long.toString(source.semester())).put("formVersionId", Long.toString(source.form()));
        body.set("schedule", schedule);
        return body.toString();
    }

    static String scheduleBody(JsonNode schedule) {
        var body = JSON.createObjectNode().put("reason", REASON);
        body.set("schedule", schedule);
        return body.toString();
    }

    static String deadlineBody(Instant deadline) {
        var body = JSON.createObjectNode().put("reason", REASON);
        if (deadline == null) {
            body.putNull("extendedSelfDeadline");
        } else {
            body.put("extendedSelfDeadline", UTC.format(deadline));
        }
        return body.toString();
    }

    static ResultActions create(long actor, UUID key, String content) throws Exception {
        return mvc.perform(as(actor, post(PATH).contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", key.toString()).content(content)));
    }

    static ResultActions change(long actor, String path, String tag, String content) throws Exception {
        return mvc.perform(as(actor, patch(path).contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.IF_MATCH, tag).content(content)));
    }

    static long created(ResultActions actions, boolean replayed) throws Exception {
        var response = actions.andExpect(status().isCreated()).andExpect(jsonPath("$.roundId").isString())
                .andExpect(header().string("Idempotency-Replayed", Boolean.toString(replayed))).andReturn().getResponse();
        long id = Long.parseLong(JSON.readTree(response.getContentAsByteArray()).path("roundId").textValue());
        assertThat(response.getHeader(HttpHeaders.LOCATION)).isEqualTo(PATH + "/" + id);
        return id;
    }

    static Tagged tagged(ResultActions actions, long id) throws Exception {
        var response = actions.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store, private"))
                .andExpect(header().string(HttpHeaders.VARY, HttpHeaders.AUTHORIZATION)).andReturn().getResponse();
        byte[] body = response.getContentAsByteArray();
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        String tag = response.getHeader(HttpHeaders.ETAG);
        String token = HexFormat.of().formatHex(jdbc.queryForObject(
                "SELECT PhienBan FROM dbo.RLDot WHERE ID=?", byte[].class, id));
        assertThat(tag).isEqualTo("\"drl-round-" + id + "-v1-" + token + "-" + digest + "\"");
        var data = JSON.readTree(body);
        String scheduleTag = data.path("scheduleTag").textValue();
        assertThat(scheduleTag).isNotBlank().startsWith("\"").endsWith("\"");
        assertThat(data.has("hasEverHadStudents")).isFalse();
        return new Tagged(data, tag, scheduleTag);
    }

    static Tagged round(long actor, long round) throws Exception {
        return tagged(mvc.perform(as(actor, get(PATH + "/" + round))).andExpect(status().isOk()), round);
    }

    static JsonNode deadline(long actor, DrlDossierFixture.ClassData roster) throws Exception {
        return deadlineResponse(mvc.perform(as(actor, get(deadlinePath(roster.round(), roster.first())))));
    }

    static JsonNode deadlineResponse(ResultActions actions) throws Exception {
        var response = actions.andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store, private"))
                .andExpect(header().string(HttpHeaders.VARY, HttpHeaders.AUTHORIZATION))
                .andExpect(header().doesNotExist(HttpHeaders.ETAG)).andReturn().getResponse();
        return JSON.readTree(response.getContentAsByteArray());
    }

    static ResultActions changeDeadline(long actor, String path, String content) throws Exception {
        return mvc.perform(as(actor, patch(path).contentType(MediaType.APPLICATION_JSON).content(content)));
    }

    static String deadlinePath(long round, long ballot) {
        return PATH + "/" + round + "/phieu/" + ballot + "/han-tu-danh-gia";
    }

    static List<String> auditActions(long actor) {
        return jdbc.queryForList("SELECT hanh_dong FROM dbo.nhat_ky_thao_tac WHERE nguoi_dung_id=? ORDER BY id",
                String.class, actor);
    }

    static List<DeadlineAudit> deadlineAudit(long actor, long ballot, String field) {
        return jdbc.query("""
                SELECT a.hanh_dong,a.ly_do,d.kieu_gia_tri,d.trang_thai_gia_tri_cu,d.trang_thai_gia_tri_moi,
                       d.thoi_diem_cu,d.thoi_diem_moi
                FROM dbo.nhat_ky_thao_tac AS a
                JOIN dbo.chi_tiet_nhat_ky_thao_tac AS d ON d.nhat_ky_id=a.id
                WHERE a.nguoi_dung_id=? AND a.loai_doi_tuong=N'RLPhieu' AND a.doi_tuong_id=?
                  AND d.ten_truong=?
                ORDER BY a.id
                """, (row, index) -> new DeadlineAudit(row.getString(1), row.getString(2), row.getString(3),
                row.getString(4), row.getString(5), instant(row.getObject(6, OffsetDateTime.class)),
                instant(row.getObject(7, OffsetDateTime.class))), actor, Long.toString(ballot), field);
    }

    private static Instant instant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }

    static void markPublished(long round, long manager) {
        fixtures.executeWithoutResult(status -> {
            String code = code();
            long unit = insert(jdbc, "INSERT dbo.don_vi(ma) VALUES (?)", code);
            long classroom = insert(jdbc, "INSERT dbo.lop_sinh_hoat(ma,khoa_quan_ly_id) VALUES (?,?)", code, unit);
            long faculty = insert(jdbc, "INSERT dbo.RLKhoaDot(DotID,KhoaID) VALUES (?,?)", round, unit);
            long root = insert(jdbc, "INSERT dbo.RLLopDot(KhoaDotID,LopID) VALUES (?,?)", faculty, classroom);
            DrlSqlTestSupport.publishDossier(jdbc, round, faculty, root, manager);
        });
    }

    static void markPublished(long manager, DrlDossierFixture.ClassData roster) {
        fixtures.executeWithoutResult(status ->
                DrlSqlTestSupport.publishDossier(jdbc, roster.round(), roster.facultyRound(), roster.root(), manager));
    }

    static void signByFaculty(long round, long root) {
        jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", round);
        DrlDossierFixture.closeClass(jdbc, root);
        DrlDossierFixture.pair(jdbc, root);
        DrlDossierFixture.complete(jdbc, root);
        jdbc.update("UPDATE dbo.RLLopDot SET NgayGuiKhoa=SYSUTCDATETIME(),NgayKhoaKy=SYSUTCDATETIME() WHERE ID=?", root);
    }

    static void confirmByCtsv(long manager, long root) {
        jdbc.update("UPDATE dbo.RLLopDot SET NguoiXNCTSVID=?,NgayXNCTSV=SYSUTCDATETIME() WHERE ID=?", manager, root);
    }

    static long managerActor() {
        return actor(MANAGE);
    }
}
