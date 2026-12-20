package pbl6.ctsv.drl.fixture;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.Collectors;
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
import pbl6.ctsv.drl.authz.DrlContextualRoleContributor;
import pbl6.ctsv.drl.config.DrlAssignmentConfiguration;
import pbl6.ctsv.drl.config.DrlFormConfiguration;
import pbl6.ctsv.drl.config.DrlRosterConfiguration;
import pbl6.ctsv.drl.config.DrlRoundConfiguration;
import pbl6.ctsv.drl.controller.DrlAssignmentController;
import pbl6.ctsv.drl.controller.DrlFormController;
import pbl6.ctsv.drl.controller.DrlRosterController;
import pbl6.ctsv.drl.controller.DrlRoundController;
import pbl6.ctsv.drl.exception.DrlPathErrorResolver;
import pbl6.ctsv.drl.exception.DrlProblemAdvice;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.EffectivePermissionView;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.drl.fixture.DrlDossierFixture.insert;
import static pbl6.ctsv.drl.fixture.DrlFormWebFixture.as;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;
import static pbl6.ctsv.foundation.api.StaffReferenceSource.FacultyPosition.NONE;
import static pbl6.ctsv.foundation.api.StaffReferenceSource.FacultyPosition.TRUONG_KHOA;
import static pbl6.ctsv.foundation.api.StudentReferenceSource.AcademicLoadStatus.POSITIVE;
import static pbl6.ctsv.foundation.api.StudentReferenceSource.SemesterStatus.PRESENT;

/** Shared real-SQL / MockMvc web harness for DRL roster and assignment IT suites. */
public final class DrlManagementWebFixture {
    private static final String PATH = "/api/ctsv/drl/quan-ly/dot/%d/danh-sach-xet";
    public static final String ASSIGNMENTS = "/api/ctsv/drl/quan-ly/dot/%d/phan-cong";
    public static final String MANAGE = "drl.round.manage";
    private static final String KEY_HEADER = "Idempotency-Key";
    public static final String REPLAYED = "Idempotency-Replayed";
    public static final String AUDIT = "RL_THEM_DANH_SACH_XET";
    public static final ObjectMapper JSON = new ObjectMapper();
    public static final FoundationAuthzPort ACCESS = mock(FoundationAuthzPort.class);
    public static final FoundationSyncReadPort SYNC = mock(FoundationSyncReadPort.class);
    public static final StudentReferenceSource STUDENTS = mock(StudentReferenceSource.class);
    public static final StaffReferenceSource STAFF = mock(StaffReferenceSource.class);
    public static final AcademicSemesterSource SEMESTERS = mock(AcademicSemesterSource.class);
    public static final FoundationSyncReadPort.VerifiedSourceContext SNAPSHOT =
            new FoundationSyncReadPort.VerifiedSourceContext(1L, UUID.randomUUID(), null);
    public static JdbcTemplate jdbc;
    public static TransactionTemplate fixtures;
    public static AnnotationConfigWebApplicationContext web;
    public static MockMvc mvc;
    private static long sealedFormId;

    private DrlManagementWebFixture() {}

    @TestConfiguration(proxyBeanMethods = false)
    @EnableWebMvc
    @Import({DrlRoundConfiguration.class, DrlRosterConfiguration.class, DrlRosterController.class, DrlProblemAdvice.class,
            DrlPathErrorResolver.class, DrlReferenceData.class, DrlFormConfiguration.class, DrlFormController.class,
            DrlAssignmentConfiguration.class, DrlAssignmentController.class, DrlRoundController.class})
    private static class WebConfig {}

    public static synchronized void start() throws Exception {
        if (web != null && web.isActive()) {
            return;
        }
        var database = DrlTestDatabase.migrateFresh();
        jdbc = new JdbcTemplate(database);
        var transactions = new JdbcTransactionManager(database);
        fixtures = new TransactionTemplate(transactions);
        // Only the immutable template is shared. Each test owns its semester, round and receipts.
        sealedFormId = fixtures.execute(tx -> DrlFormFixture.call(jdbc, null, DrlFormFixture.createPayload(code())).id());
        var context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        TestPropertyValues.of("ctsv.foundation.enabled=true", "ctsv.auth.enabled=true").applyTo(context);
        context.addBeanFactoryPostProcessor(factory -> {
            factory.registerSingleton("objectMapper", JSON);
            factory.registerSingleton("jdbcTemplate", jdbc);
            factory.registerSingleton("transactionManager", transactions);
            factory.registerSingleton("foundationAuthzPort", ACCESS);
            factory.registerSingleton("foundationSyncReadPort", SYNC);
            factory.registerSingleton("studentReferenceSource", STUDENTS);
            factory.registerSingleton("staffReferenceSource", STAFF);
            factory.registerSingleton("academicSemesterSource", SEMESTERS);
            factory.registerSingleton("drlContextualRoleContributor",
                    new DrlContextualRoleContributor(database, Clock.systemUTC()));
        });
        context.register(WebConfig.class);
        context.refresh();
        web = context;
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        Runtime.getRuntime().addShutdownHook(new Thread(context::close, "drl-management-web-fixture-shutdown"));
    }

    public static void resetSourceAndPermissions() {
        reset(ACCESS, SYNC, STUDENTS, STAFF, SEMESTERS);
        if (web != null && web.isActive()) {
            web.getBean(DrlContextualRoleContributor.class).invalidate();
        }
        when(ACCESS.checkManagement(anyLong(), eq(DRL), anyString()))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
        when(SYNC.acquireVerifiedSnapshotGate(DrlReferenceData.REQUIRED_RESOURCES)).thenReturn(SNAPSHOT);
    }

    public static String assignmentTag(long actor, String path) throws Exception {
        var response = mvc.perform(as(actor, get(path))).andExpect(status().isOk())
                .andExpect(header().exists(HttpHeaders.ETAG)).andReturn().getResponse();
        String tag = response.getHeader(HttpHeaders.ETAG);
        var digest = MessageDigest.getInstance("SHA-256").digest(response.getContentAsByteArray());
        assertThat(tag).startsWith("\"").endsWith("-" + HexFormat.of().formatHex(digest) + "\"");
        return tag;
    }

    public static JsonNode body(ResultActions actions) throws Exception {
        return body(actions.andReturn().getResponse());
    }

    public static JsonNode body(MockHttpServletResponse response) throws Exception {
        return JSON.readTree(response.getContentAsByteArray());
    }

    public static ResultActions add(long actor, long round, UUID key, ObjectNode selection) throws Exception {
        return submit(actor, round, key, command(selection));
    }

    public static ResultActions submit(long actor, long round, UUID key, ObjectNode body) throws Exception {
        return mvc.perform(as(actor, post(path(round)).header(KEY_HEADER, key.toString())
                .contentType(MediaType.APPLICATION_JSON).content(body.toString())));
    }

    public static ResultActions receipt(long actor, long round, UUID key) throws Exception {
        return mvc.perform(as(actor, get(path(round) + "/bien-nhan").header(KEY_HEADER, key.toString())));
    }

    public static String path(long round) {
        return PATH.formatted(round);
    }

    public static ObjectNode command(ObjectNode selection) {
        return JSON.createObjectNode().set("selection", selection);
    }

    public static ObjectNode students(long... ids) {
        var selection = JSON.createObjectNode().put("mode", "STUDENTS");
        var studentIds = selection.putArray("studentIds");
        Arrays.stream(ids).mapToObj(Long::toString).forEach(studentIds::add);
        return selection;
    }

    public static void assign(ObjectNode body, Classroom classroom, long leader) {
        body.withObjectProperty("classAssignments").putObject(Long.toString(classroom.id()))
                .put("leaderStudentId", Long.toString(leader)).put("advisorStaffId", Long.toString(classroom.advisor()));
        body.withObjectProperty("facultyAssignments").putObject(Long.toString(classroom.faculty()))
                .put("representativeStaffId", Long.toString(classroom.representative()));
    }

    public static void requireGateFailure(String errorCode) {
        when(SYNC.acquireVerifiedSnapshotGate(DrlReferenceData.REQUIRED_RESOURCES))
                .thenThrow(new FoundationSyncReadPort.ReadUnavailable(errorCode, "Synthetic unavailable source"));
    }

    public static long manager() {
        long actor = insert(jdbc, "INSERT dbo.nguoi_dung(ho_ten) VALUES (N'DRL104 API synthetic')");
        allow(actor);
        return actor;
    }

    public static void allow(long actor) {
        when(ACCESS.checkManagement(actor, DRL, MANAGE)).thenReturn(AuthorizationDecision.allow());
        when(ACCESS.resolveManagementPermissions(actor, DRL)).thenReturn(new EffectivePermissionView(Set.of(MANAGE)));
    }

    public static List<Long> storedLeaders(long round) {
        return jdbc.queryForList("""
                SELECT l.LopTruongID FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                WHERE k.DotID=? ORDER BY l.ID
                """, Long.class, round);
    }

    public enum OpenWindow {
        BEFORE(1, 2), ACTIVE(-1, 1), AFTER(-3, -2);

        final int startsInHours;
        final int endsInHours;

        OpenWindow(int startsInHours, int endsInHours) {
            this.startsInHours = startsInHours;
            this.endsInHours = endsInHours;
        }
    }

    public record Classroom(long id, long faculty, long advisor, long representative) {}
    public record Fixture(long round, long semester, Classroom classroom, Classroom otherClassroom, long first,
                          long second, long leader, long otherLeader) {}
    public record ScopeIds(String classRound, String facultyRound) {}

    public static ScopeIds scopeIds(long round) {
        return jdbc.queryForObject("""
                SELECT l.ID, k.ID FROM dbo.RLKhoaDot k JOIN dbo.RLLopDot l ON l.KhoaDotID=k.ID WHERE k.DotID=?
                """, (row, index) -> new ScopeIds(row.getString(1), row.getString(2)), round);
    }

    public static Fixture assignmentFixture(long actor, boolean assigned) throws Exception {
        return assignmentFixture(actor, assigned, OpenWindow.BEFORE);
    }

    public static void assignmentSource(Fixture fixture) {
        Classroom classroom = fixture.classroom();
        assignable(fixture);
        var staff = staffFor(classroom);
        when(STAFF.staffIdentities(anySet())).thenReturn(Map.of(classroom.advisor(), staff.getFirst(),
                classroom.representative(), staff.getLast()));
        when(STUDENTS.findManagingUnitsForClasses(SNAPSHOT, List.of(classroom.id())))
                .thenReturn(List.of(new ManagingUnit(classroom.faculty(), "K", "Khoa synthetic", "199")));
        when(STUDENTS.findAssignedClassLeaders(SNAPSHOT, fixture.semester(), Set.of(classroom.id())))
                .thenReturn(Map.of(classroom.id(), List.of(fixture.leader())));
        when(STAFF.findAssignedHomeroomTeachers(SNAPSHOT, fixture.semester(), Set.of(classroom.id())))
                .thenReturn(Map.of(classroom.id(), List.of(staff.getFirst())));
    }

    public static Fixture assignmentFixture(long actor, boolean assigned, OpenWindow window) throws Exception {
        var fixture = seed(false, window);
        Classroom classroom = fixture.classroom();
        candidateSource(fixture, List.of(eligible(fixture.first(), classroom)));
        assignmentSource(fixture);
        var request = command(students(fixture.first()));
        if (assigned) {
            assign(request, classroom, fixture.leader());
        }
        submit(actor, fixture.round(), UUID.randomUUID(), request).andExpect(status().isOk())
                .andExpect(jsonPath("$.addedCount").value(1));
        if (!assigned) {
            fixtures.executeWithoutResult(status -> {
                jdbc.update("UPDATE dbo.RLKhoaDot SET DaiDienKhoaID=NULL WHERE DotID=?", fixture.round());
                jdbc.update("""
                        UPDATE l SET l.LopTruongID=NULL, l.GVCNID=NULL
                        FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID WHERE k.DotID=?
                        """, fixture.round());
            });
        }
        return fixture;
    }

    public static long sealedFormId() {
        return sealedFormId;
    }

    public static Fixture seed(boolean open, OpenWindow window) {
        return fixtures.execute(status -> {
            long semester = insert(jdbc, "INSERT dbo.hoc_ky(ma) VALUES (?)", code());
            long round = insertRound(semester, sealedFormId, window, "DRL104 API synthetic");
            if (open) {
                jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", round);
            }
            return seedStudents(round, semester);
        });
    }

    public static Fixture seedStudents(long round, long semester) {
        Classroom classroom = classroom();
        Classroom other = classroom();
        return new Fixture(round, semester, classroom, other, createStudent(classroom), createStudent(other),
                createStudent(classroom), createStudent(other));
    }

    public static long insertRound(long semester, long form, OpenWindow window) {
        return insertRound(semester, form, window, "DRL104 API synthetic " + code());
    }

    private static long insertRound(long semester, long form, OpenWindow window, String title) {
        long round = insert(jdbc, """
                INSERT dbo.RLDot(MaDot,TenDot,HocKyID,BieuMauID,BatDauSV,KetThucSV,BatDauLop,KetThucLop)
                SELECT ?,?,?,?,DATEADD(hour, ?, t),DATEADD(hour, ?, t),
                       DATEADD(hour, ?, t),DATEADD(hour, ?, t)
                FROM (VALUES (SYSDATETIMEOFFSET())) AS now(t)
                """, code(), title, semester, form, window.startsInHours, window.endsInHours,
                window.endsInHours, window.endsInHours + 1);
        jdbc.update("INSERT dbo.RLDotPhienBanKetQua(DotID) VALUES (?)", round);
        return round;
    }

    public static long publish(Fixture fixture, long actor) {
        return fixtures.execute(transaction -> {
            long round = fixture.round();
            long facultyRound = jdbc.queryForObject("SELECT ID FROM dbo.RLKhoaDot WHERE DotID=?", Long.class, round);
            long classRound = jdbc.queryForObject("SELECT ID FROM dbo.RLLopDot WHERE KhoaDotID=?", Long.class, facultyRound);
            DrlSqlTestSupport.publishDossier(jdbc, round, facultyRound, classRound, actor);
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

    public static long createStudent(Classroom classroom) {
        return insert(jdbc, """
                INSERT dbo.sinh_vien(mssv,ho_ten,lop_hien_tai_id) VALUES (?,N'SV synthetic',?)
                """, code(), classroom.id());
    }

    public static String code() {
        return "M104-" + UUID.randomUUID();
    }

    public static Candidate eligible(long studentId, Classroom classroom) {
        return candidate(studentId, classroom, POSITIVE, ClassStatus.RESOLVED, "CN");
    }

    public static Candidate candidate(long studentId, Classroom classroom, AcademicLoadStatus academic,
                                      ClassStatus placement, String curriculum) {
        return new Candidate(new Selection(studentId, classroom.id(), classroom.faculty(),
                new Classification(academic, placement, false, false, false)), "MSSV-" + studentId,
                "Sinh viên synthetic", classroom.id(), null, curriculum, null);
    }

    public static AtomicReference<List<Candidate>> candidateSource(Fixture fixture, List<Candidate> candidates) {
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
                    || !matchesCurriculum(filter.curriculumType(), row.curriculumType())) {
                continue;
            }
            var facts = selection.classification();
            var marked = new Classification(facts.academic(), facts.placement(), facts.missingTrainingClass(),
                    facts.missingFaculty(), filter.markedStudentIds().contains(selection.studentId()));
            if (filter.criteria().eligibleOnly() && !marked.marked()
                    && !(marked.academic() == POSITIVE && marked.placement() == ClassStatus.RESOLVED
                        && !marked.missingTrainingClass() && !marked.missingFaculty())) {
                continue;
            }
            result.add(new Candidate(new Selection(selection.studentId(), selection.evaluationClassId(), selection.facultyId(),
                    marked), row.mssv(), row.fullName(), row.trainingClassId(), row.cohortId(), row.curriculumType(),
                    row.registeredCourseLoad()));
        }
        result.sort(Comparator.comparingLong(row -> row.selection().studentId()));
        return result;
    }

    private static boolean matchesCurriculum(String expected, String actual) {
        if (expected == null) {
            return true;
        }
        if (StudentReferenceSource.CURRICULUM_UNSPECIFIED.equals(expected)) {
            return !"CN".equals(actual) && !"KS".equals(actual);
        }
        return expected.equals(actual);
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

    public static List<Staff> staffFor(Classroom classroom) {
        return List.of(new Staff(classroom.advisor(), "CB-A", "GVCN synthetic", null, classroom.faculty(), NONE, true, "199"),
                new Staff(classroom.representative(), "CB-K", "Trưởng khoa synthetic", null, classroom.faculty(),
                        TRUONG_KHOA, true, "199"));
    }

    public static StudentClassFacts leaderFacts(long leader, Classroom classroom) {
        return new StudentClassFacts(leader, "MSSV-" + leader, "LT synthetic", null,
                new ClassReference(classroom.id(), "L-" + classroom.id(), "Lớp synthetic",
                        new ManagingUnit(classroom.faculty(), "K-" + classroom.faculty(), "Khoa synthetic")), List.of());
    }

    public static void assignable(Fixture fixture) {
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
        when(STAFF.findServingStaffByUnitGroup(SNAPSHOT, "199")).thenReturn(List.copyOf(staff));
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
