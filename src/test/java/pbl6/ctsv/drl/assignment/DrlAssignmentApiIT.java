package pbl6.ctsv.drl.assignment;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import pbl6.ctsv.drl.authz.DrlContextualRoleContributor;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlManagementWebFixture.Fixture;
import pbl6.ctsv.drl.fixture.DrlManagementWebFixture.OpenWindow;
import pbl6.ctsv.drl.fixture.DrlManagementWebFixture;
import pbl6.ctsv.drl.repository.assignment.DrlAssignmentRepository;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.StaffReferenceSource.FacultyPosition;
import pbl6.ctsv.foundation.api.StaffReferenceSource.Staff;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ManagingUnit;
import pbl6.ctsv.foundation.api.StudentReferenceSource.SemesterIdentity;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRolePresence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.drl.fixture.DrlFormWebFixture.as;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.ASSIGNMENTS;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.SNAPSHOT;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.STAFF;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.STUDENTS;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.allow;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.assignmentFixture;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.assignmentTag;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.candidateSource;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.fixtures;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.jdbc;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.leaderFacts;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.manager;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.mvc;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.publish;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.requireGateFailure;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.scopeIds;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.seed;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.staffFor;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.web;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.AccessMode.ACTIVE;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.GVCN;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.KHOA;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.LOP_TRUONG;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.SINH_VIEN;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicScope.CA_NHAN;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicScope.DON_VI;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicScope.LOP;

@Tag("drl-sql")
class DrlAssignmentApiIT {
    private static final String ROUND = "/api/ctsv/drl/quan-ly/dot/%d";

    @BeforeAll
    static void start() throws Exception {
        DrlManagementWebFixture.start();
    }

    @BeforeEach
    void reset() {
        DrlManagementWebFixture.resetSourceAndPermissions();
    }

    @Test
    void openingWriteRequiresAReviewedStartWarningWhenTheWindowHasJustStarted() throws Exception {
        long actor = manager();
        long round = assignmentFixture(actor, true, OpenWindow.ACTIVE).round();
        var store = new DrlAssignmentRepository(jdbc);
        // Simulate a preview taken just before BatDauSV with the same round version.
        fixtures.executeWithoutResult(tx -> {
            var version = store.version(round, null, null);
            assertThatThrownBy(() -> store.open(actor, round, version, false))
                    .isInstanceOfSatisfying(DrlProblem.class, ex -> assertThat(ex.errorCode()).isEqualTo("ETAG_MISMATCH"));
        });
        assertThat(jdbc.queryForObject("SELECT TrangThai FROM dbo.RLDot WHERE ID=?", Integer.class, round)).isZero();
        assertThat(actions(actor)).isEmpty();
    }

    @Test
    void expiredDraftRefusesOpeningEvenWithTheCurrentTagAndCompletePeople() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true, OpenWindow.AFTER);
        String base = ASSIGNMENTS.formatted(fixture.round());
        String tag = assignmentTag(actor, base);
        open(actor, fixture.round(), tag).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DRL_ROUND_SELF_DEADLINE_PASSED"));
        mvc.perform(as(actor, get(base))).andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, tag))
                .andExpect(jsonPath("$.opening.expired").value(true))
                .andExpect(jsonPath("$.allowedActions").isEmpty())
                .andExpect(jsonPath("$.status").value("DRAFT"));
        assertThat(actions(actor)).isEmpty();
    }

    @Test
    void openingSummaryBindsThePinnedFormAndActiveScheduleToTheOverviewTag() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true, OpenWindow.ACTIVE);
        String base = ASSIGNMENTS.formatted(fixture.round());
        when(STUDENTS.semesterIdentities(Set.of(fixture.semester()))).thenReturn(Map.of(fixture.semester(),
                new SemesterIdentity(fixture.semester(), "2520", "Học kỳ II")));
        var ready = mvc.perform(as(actor, get(base))).andExpect(status().isOk())
                .andExpect(jsonPath("$.opening.title").value("DRL104 API synthetic"))
                .andExpect(jsonPath("$.opening.semesterCode").value("2520"))
                .andExpect(jsonPath("$.opening.semesterName").value("Học kỳ II"))
                .andExpect(jsonPath("$.opening.formCode").isNotEmpty())
                .andExpect(jsonPath("$.opening.formVersion").value(1))
                .andExpect(jsonPath("$.opening.schedule.selfStartAt").isNotEmpty())
                .andExpect(jsonPath("$.opening.schedule.commonSelfDeadline").isNotEmpty())
                .andExpect(jsonPath("$.opening.schedule.classStartAt").isNotEmpty())
                .andExpect(jsonPath("$.opening.schedule.classDeadline").isNotEmpty())
                .andExpect(jsonPath("$.opening.started").value(true))
                .andExpect(jsonPath("$.opening.expired").value(false))
                .andExpect(jsonPath("$.allowedActions[0]").value("open"))
                .andReturn().getResponse();
        open(actor, fixture.round(), ready.getHeader(HttpHeaders.ETAG)).andExpect(status().isOk());
        mvc.perform(as(actor, get(base))).andExpect(status().isOk())
                .andExpect(jsonPath("$.opening").doesNotExist());
    }

    @Test
    void draftCanCorrectAnAdvisorWhileTheUnchangedLeaderIsInvalidButCannotOpen() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true);
        String base = ASSIGNMENTS.formatted(fixture.round());
        String classroom = base + "/lop/" + scopeIds(fixture.round()).classRound();
        when(STUDENTS.findClassFacts(SNAPSHOT, fixture.semester(), List.of(fixture.leader())))
                .thenReturn(List.of(leaderFacts(fixture.leader(), fixture.otherClassroom())));
        long newAdvisor = fixture.classroom().representative();
        String body = """
                {"leaderStudentId":"%d","advisorStaffId":"%d"}
                """.formatted(fixture.leader(), newAdvisor);
        save(actor, classroom, assignmentTag(actor, classroom), body).andExpect(status().isOk())
                .andExpect(jsonPath("$.leader.issue").value("INVALID"))
                .andExpect(jsonPath("$.advisor.assigned.id").value(Long.toString(newAdvisor)));
        open(actor, fixture.round(), assignmentTag(actor, base)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_ASSIGNMENT_INVALID"));
        assertThat(actions(actor)).containsExactly("RL_PHAN_CONG");
    }

    @Test
    void savesBothScopesAndOpensBeforeSelfAssessmentWithTheRoundDetailTag() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, false);
        var ids = scopeIds(fixture.round());
        String base = ASSIGNMENTS.formatted(fixture.round());
        String classroom = base + "/lop/" + ids.classRound();
        String faculty = base + "/khoa/" + ids.facultyRound();
        String initial = assignmentTag(actor, base);
        String classTag = assignmentTag(actor, classroom);
        String facultyTag = assignmentTag(actor, faculty);
        clearInvocations(STAFF, STUDENTS);
        var saved = save(actor, classroom, classTag, classroomBody(fixture)).andExpect(status().isOk())
                .andExpect(jsonPath("$.leader.assigned.id").value(Long.toString(fixture.leader())))
                .andReturn().getResponse();
        verify(STAFF, times(1)).findServingStaffByUnitGroup(SNAPSHOT, "199");
        verify(STUDENTS, never()).unitIdentities(anySet());
        assertThat(saved.getHeader(HttpHeaders.ETAG)).isNotEqualTo(classTag).isEqualTo(assignmentTag(actor, classroom));
        clearInvocations(STAFF);
        var savedFaculty = save(actor, faculty, facultyTag, facultyBody(fixture)).andExpect(status().isOk())
                .andExpect(jsonPath("$.representative.assigned.id")
                        .value(Long.toString(fixture.classroom().representative())))
                .andReturn().getResponse();
        verify(STAFF, times(1)).findServingStaffByUnitGroup(SNAPSHOT, "199");
        assertThat(savedFaculty.getHeader(HttpHeaders.ETAG)).isEqualTo(assignmentTag(actor, faculty));
        open(actor, fixture.round(), initial).andExpect(status().isPreconditionFailed());
        String readyTag = assignmentTag(actor, base);
        clearInvocations(STAFF);
        var opened = open(actor, fixture.round(), readyTag).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OPEN")).andReturn().getResponse();
        verify(STAFF, times(1)).findServingStaffByUnitGroup(SNAPSHOT, "199");
        var detail = mvc.perform(as(actor, get(ROUND.formatted(fixture.round())))).andExpect(status().isOk())
                .andExpect(header().exists(HttpHeaders.ETAG)).andReturn().getResponse();
        assertThat(opened.getContentAsByteArray()).isEqualTo(detail.getContentAsByteArray());
        assertThat(opened.getHeader(HttpHeaders.ETAG)).isEqualTo(detail.getHeader(HttpHeaders.ETAG));
        assertThat(actions(actor)).containsExactly("RL_PHAN_CONG", "RL_PHAN_CONG", "RL_MO_DOT");
        assertThat(changes(actor, "RLLopDot", ids.classRound())).containsExactlyInAnyOrder(
                new Change("LopTruongID", null, Long.toString(fixture.leader()), null),
                new Change("GVCNID", null, Long.toString(fixture.classroom().advisor()), null));
        assertThat(changes(actor, "RLKhoaDot", ids.facultyRound())).containsExactly(
                new Change("DaiDienKhoaID", null, Long.toString(fixture.classroom().representative()), null));
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac
                WHERE nguoi_dung_id=? AND hanh_dong='RL_MO_DOT' AND loai_doi_tuong='RLDot' AND doi_tuong_id=?
                """, Integer.class, actor, Long.toString(fixture.round()))).isOne();
    }

    @Test
    void draftEditsLeaveTheTagsOfAnIndependentClassAndFacultyUsable() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true);
        var ids = scopeIds(fixture.round());
        String base = ASSIGNMENTS.formatted(fixture.round());
        var other = fixture.otherClassroom();
        long faculty = DrlDossierFixture.insert(jdbc, """
                INSERT dbo.RLKhoaDot(DotID,KhoaID,DaiDienKhoaID) VALUES (?,?,?)
                """, fixture.round(), other.faculty(), other.representative());
        long classroom = DrlDossierFixture.insert(jdbc, """
                INSERT dbo.RLLopDot(KhoaDotID,LopID,LopTruongID,GVCNID) VALUES (?,?,?,?)
                """, faculty, other.id(), fixture.otherLeader(), other.advisor());
        when(STUDENTS.findManagingUnitsForClasses(SNAPSHOT, List.of(other.id())))
                .thenReturn(List.of(new ManagingUnit(other.faculty(), "K2", "Khoa khác", "199")));
        String firstClass = base + "/lop/" + ids.classRound();
        String firstFaculty = base + "/khoa/" + ids.facultyRound();
        String otherClass = base + "/lop/" + classroom;
        String otherFaculty = base + "/khoa/" + faculty;
        String classTag = assignmentTag(actor, otherClass);
        String facultyTag = assignmentTag(actor, otherFaculty);
        String clearClass = """
                {"leaderStudentId":null,"advisorStaffId":null}
                """;
        String clearFaculty = """
                {"representativeStaffId":null}
                """;
        save(actor, firstClass, assignmentTag(actor, firstClass), clearClass).andExpect(status().isOk());
        save(actor, firstFaculty, assignmentTag(actor, firstFaculty), clearFaculty).andExpect(status().isOk());
        save(actor, otherClass, classTag, clearClass).andExpect(status().isOk());
        save(actor, otherFaculty, facultyTag, clearFaculty).andExpect(status().isOk());
        assertThat(actions(actor)).containsExactly("RL_PHAN_CONG", "RL_PHAN_CONG", "RL_PHAN_CONG", "RL_PHAN_CONG");
    }

    @Test
    void replacingOnlyTheAdvisorPreservesAnIneligibleLeaderAndOtherDynamicRoles() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true);
        var ids = scopeIds(fixture.round());
        String base = ASSIGNMENTS.formatted(fixture.round());
        String classroom = base + "/lop/" + ids.classRound();
        long advisor = fixture.classroom().advisor();
        long dean = fixture.classroom().representative();
        var oldUser = staffIdentity(advisor);
        var newUser = staffIdentity(dean);
        var roles = web.getBean(DrlContextualRoleContributor.class);
        assertThat(roles.findDynamicRoles(oldUser)).isEmpty();
        assertThat(roles.findDynamicRoles(newUser)).isEmpty();
        String draftTag = assignmentTag(actor, classroom);
        open(actor, fixture.round(), assignmentTag(actor, base)).andExpect(status().isOk());
        assertThat(roles.findDynamicRoles(oldUser)).containsExactly(new DynamicRolePresence(LOP, GVCN, ACTIVE));
        assertThat(roles.findDynamicRoles(newUser)).containsExactly(new DynamicRolePresence(DON_VI, KHOA, ACTIVE));
        save(actor, classroom, draftTag, classroomBody(fixture)).andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.errorCode").value("ETAG_MISMATCH"));
        when(STUDENTS.findClassFacts(SNAPSHOT, fixture.semester(), List.of(fixture.leader())))
                .thenReturn(List.of(leaderFacts(fixture.leader(), fixture.otherClassroom())));
        String current = assignmentTag(actor, classroom);
        String body = """
                {"leaderStudentId":"%d","advisorStaffId":"%d","reason":"  Thay giáo viên  "}
                """.formatted(fixture.leader(), dean);
        save(actor, classroom, current, body).andExpect(status().isOk())
                .andExpect(jsonPath("$.leader.issue").value("INVALID"))
                .andExpect(jsonPath("$.leader.assigned.id").value(Long.toString(fixture.leader())))
                .andExpect(jsonPath("$.advisor.assigned.id").value(Long.toString(dean)));
        assertThat(roles.findDynamicRoles(oldUser)).isEmpty();
        assertThat(roles.findDynamicRoles(newUser)).containsExactlyInAnyOrder(
                new DynamicRolePresence(LOP, GVCN, ACTIVE), new DynamicRolePresence(DON_VI, KHOA, ACTIVE));
        assertThat(actions(actor)).containsExactly("RL_MO_DOT", "RL_THAY_NGUOI");
        assertThat(changes(actor, "RLLopDot", ids.classRound())).containsExactly(
                new Change("GVCNID", Long.toString(advisor), Long.toString(dean), "Thay giáo viên"));
    }

    @Test
    void openClassRejectsAnIneligibleAdvisorOrLeaderButAcceptsATeacherFromAnotherFaculty() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true);
        String base = ASSIGNMENTS.formatted(fixture.round());
        String path = base + "/lop/" + scopeIds(fixture.round()).classRound();
        open(actor, fixture.round(), assignmentTag(actor, base)).andExpect(status().isOk());
        String tag = assignmentTag(actor, path);
        String body = """
                {"leaderStudentId":"%d","advisorStaffId":"%d","reason":"Điều chỉnh phân công"}
                """;
        save(actor, path, tag, body.formatted(fixture.leader(), Long.MAX_VALUE))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_ASSIGNMENT_INVALID"))
                .andExpect(jsonPath("$.errors[0].field").value("advisorStaffId"));
        save(actor, path, tag, body.formatted(fixture.otherLeader(), fixture.classroom().representative()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_ASSIGNMENT_INVALID"))
                .andExpect(jsonPath("$.errors[0].field").value("leaderStudentId"));
        assertThat(assignmentTag(actor, path)).isEqualTo(tag);
        assertThat(actions(actor)).containsExactly("RL_MO_DOT");
        long otherAdvisor = fixture.otherClassroom().advisor();
        save(actor, path, tag, body.formatted(fixture.leader(), otherAdvisor)).andExpect(status().isOk())
                .andExpect(jsonPath("$.advisor.assigned.id").value(Long.toString(otherAdvisor)))
                .andExpect(jsonPath("$.advisor.issue").isEmpty());
        assertThat(jdbc.queryForObject("SELECT GVCNID FROM dbo.RLLopDot WHERE ID=?", Long.class,
                Long.parseLong(scopeIds(fixture.round()).classRound()))).isEqualTo(otherAdvisor);
    }

    @Test
    void allowsAServingNonFacultyTeacherOnlyWhileAssignedToTheClassAndSemester() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true);
        var main = fixture.classroom();
        var office = new Staff(fixture.otherClassroom().advisor(), "OFF", "Minh", null,
                fixture.otherClassroom().faculty(), FacultyPosition.NONE, true, "120");
        when(STAFF.findServingStaffByUnitGroup(SNAPSHOT, "199")).thenReturn(staffFor(main));
        String base = ASSIGNMENTS.formatted(fixture.round());
        String classRound = scopeIds(fixture.round()).classRound();
        String path = base + "/lop/" + classRound;
        String input = """
                {"leaderStudentId":"%d","advisorStaffId":"%d"}
                """.formatted(fixture.leader(), office.id());
        save(actor, path, assignmentTag(actor, path), input).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_ASSIGNMENT_INVALID"));

        when(STAFF.findAssignedHomeroomTeachers(SNAPSHOT, fixture.semester(), Set.of(main.id())))
                .thenReturn(Map.of(main.id(), List.of(office)));
        for (String scope : List.of("MANAGING_FACULTY", "ALL_FACULTIES")) {
            mvc.perform(as(actor, get(base + "/lua-chon").param("classRoundId", classRound)
                    .param("role", "ADVISOR").param("advisorScope", scope).param("keyword", "OFF")))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.page.totalElements").value(1))
                    .andExpect(jsonPath("$.items[0].sourceAssigned").value(true))
                    .andExpect(jsonPath("$.items[0].id").value(Long.toString(office.id())));
        }
        save(actor, path, assignmentTag(actor, path), input).andExpect(status().isOk())
                .andExpect(jsonPath("$.advisor.assigned.id").value(Long.toString(office.id())))
                .andExpect(jsonPath("$.advisor.assigned.sourceAssigned").doesNotExist());
        open(actor, fixture.round(), assignmentTag(actor, base)).andExpect(status().isOk());
    }

    @Test
    void openRequiresActualBallotsAndSavedPeopleEvenWhenSourceDefaultsAreAvailable() throws Exception {
        long actor = manager();
        var empty = seed(false, OpenWindow.ACTIVE);
        candidateSource(empty, List.of());
        open(actor, empty.round(), assignmentTag(actor, ASSIGNMENTS.formatted(empty.round())))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.errorCode").value("DRL_ROUND_EMPTY"));
        var fixture = assignmentFixture(actor, false);
        String base = ASSIGNMENTS.formatted(fixture.round());
        String tag = assignmentTag(actor, base);
        open(actor, fixture.round(), tag).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_ASSIGNMENT_REQUIRED"))
                .andExpect(jsonPath("$.errors[*].field",
                        hasItem("classAssignments." + fixture.classroom().id() + ".leaderStudentId")))
                .andExpect(jsonPath("$.errors[*].field",
                        hasItem("facultyAssignments." + fixture.classroom().faculty() + ".representativeStaffId")));
        assertThat(assignmentTag(actor, base)).isEqualTo(tag);
        assertThat(actions(actor)).isEmpty();
    }

    @Test
    void scopeAndPermissionPrecedeTagComparisonAndRejectedWritesLeaveNoAudit() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true);
        var ids = scopeIds(fixture.round());
        String base = ASSIGNMENTS.formatted(fixture.round());
        String classroom = base + "/lop/" + ids.classRound();
        String faculty = base + "/khoa/" + ids.facultyRound();
        String tag = assignmentTag(actor, classroom);
        String another = ASSIGNMENTS.formatted(seed(false, OpenWindow.ACTIVE).round());
        save(Long.MAX_VALUE, classroom, tag, classroomBody(fixture)).andExpect(status().isForbidden());
        save(actor, another + "/lop/" + ids.classRound(), tag, classroomBody(fixture)).andExpect(status().isNotFound());
        save(actor, another + "/khoa/" + ids.facultyRound(), tag, facultyBody(fixture)).andExpect(status().isNotFound());
        mvc.perform(as(actor, put(classroom).contentType(MediaType.APPLICATION_JSON).content(classroomBody(fixture))))
                .andExpect(status().isPreconditionRequired());
        save(actor, classroom, assignmentTag(actor, faculty), classroomBody(fixture))
                .andExpect(status().isPreconditionFailed());
        open(actor, fixture.round(), assignmentTag(actor, ROUND.formatted(fixture.round())))
                .andExpect(status().isPreconditionFailed());
        save(actor, classroom, tag, classroomBody(fixture)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("DRL_NO_CHANGE"));
        assertThat(assignmentTag(actor, classroom)).isEqualTo(tag);
        assertThat(actions(actor)).isEmpty();
    }

    @Test
    void draftAllowsClearingButRejectsAnOutsiderOrAnIneligibleRepresentative() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true);
        var ids = scopeIds(fixture.round());
        String base = ASSIGNMENTS.formatted(fixture.round());
        String classroom = base + "/lop/" + ids.classRound();
        String faculty = base + "/khoa/" + ids.facultyRound();
        String tag = assignmentTag(actor, classroom);
        String invalidLeader = """
                {"leaderStudentId":"%d","advisorStaffId":null}
                """.formatted(fixture.otherLeader());
        save(actor, classroom, tag, invalidLeader).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_ASSIGNMENT_INVALID"))
                .andExpect(jsonPath("$.errors[0].field").value("leaderStudentId"));
        String invalidDean = """
                {"representativeStaffId":"%d"}
                """.formatted(fixture.classroom().advisor());
        save(actor, faculty, assignmentTag(actor, faculty), invalidDean).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errors[0].field").value("representativeStaffId"));
        save(actor, classroom, tag, """
                {"leaderStudentId":null,"advisorStaffId":"%d"}
                """.formatted(fixture.classroom().advisor())).andExpect(status().isOk())
                .andExpect(jsonPath("$.leader.issue").value("MISSING"))
                .andExpect(jsonPath("$.leader.suggested").doesNotHaveJsonPath());
        assertThat(changes(actor, "RLLopDot", ids.classRound())).containsExactly(
                new Change("LopTruongID", Long.toString(fixture.leader()), null, null));
        assertThat(actions(actor)).containsExactly("RL_PHAN_CONG");
    }

    @Test
    void openRejectsMissingOrShortReasonsAndClearingAnAssignment() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true);
        String base = ASSIGNMENTS.formatted(fixture.round());
        String faculty = base + "/khoa/" + scopeIds(fixture.round()).facultyRound();
        open(actor, fixture.round(), assignmentTag(actor, base)).andExpect(status().isOk());
        String current = assignmentTag(actor, faculty);
        save(actor, faculty, current, facultyBody(fixture)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("reason"));
        for (String reason : List.of("  abcd  ", "a".repeat(501))) {
            save(actor, faculty, current, """
                    {"representativeStaffId":"%d","reason":"%s"}
                    """.formatted(fixture.classroom().representative(), reason)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("reason"));
        }
        save(actor, faculty, current, """
                {"representativeStaffId":null,"reason":"Không còn công tác"}
                """).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_ASSIGNMENT_REQUIRED"))
                .andExpect(jsonPath("$.errors[0].field").value("representativeStaffId"));
        assertThat(assignmentTag(actor, faculty)).isEqualTo(current);
        assertThat(actions(actor)).containsExactly("RL_MO_DOT");
    }

    @Test
    void refusesToReplaceAnAdvisorAfterDocumentsAppearAndChecksTheOldTagFirst() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true, OpenWindow.ACTIVE);
        var ids = scopeIds(fixture.round());
        long classId = Long.parseLong(ids.classRound());
        String base = ASSIGNMENTS.formatted(fixture.round());
        String classroom = base + "/lop/" + ids.classRound();
        open(actor, fixture.round(), assignmentTag(actor, base)).andExpect(status().isOk());
        jdbc.update("UPDATE dbo.RLDot SET KetThucSV=SYSDATETIMEOFFSET(), BatDauLop=SYSDATETIMEOFFSET() WHERE ID=?",
                fixture.round());
        String old = assignmentTag(actor, classroom);
        String body = """
                {"leaderStudentId":"%d","advisorStaffId":"%d","reason":"Thay giáo viên"}
                """.formatted(fixture.leader(), fixture.classroom().representative());
        fixtures.executeWithoutResult(tx -> {
            DrlDossierFixture.closeClass(jdbc, classId);
            DrlDossierFixture.pair(jdbc, classId);
            DrlDossierFixture.complete(jdbc, classId);
        });
        save(actor, classroom, old, body).andExpect(status().isPreconditionFailed());
        save(actor, classroom, assignmentTag(actor, classroom), body).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DRL_REASSIGNMENT_BLOCKED"))
                .andExpect(jsonPath("$.errors[0].field").value("advisorStaffId"))
                .andExpect(jsonPath("$.errors[0].code").value("SIGNING_UNVERIFIED"));
        jdbc.update("UPDATE dbo.RLLopDot SET XacNhanGVCN=1,NgayXNGVCN=SYSDATETIMEOFFSET() WHERE ID=?", classId);
        save(actor, classroom, assignmentTag(actor, classroom), body).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("SIGNED"));
        jdbc.update("UPDATE dbo.RLLopDot SET NgayGuiKhoa=SYSUTCDATETIME(), NgayKhoaKy=SYSUTCDATETIME() WHERE ID=?",
                classId);
        String faculty = base + "/khoa/" + ids.facultyRound();
        save(actor, faculty, assignmentTag(actor, faculty), """
                {"representativeStaffId":"%d","reason":"Thay đại diện"}
                """.formatted(fixture.classroom().advisor())).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].field").value("representativeStaffId"))
                .andExpect(jsonPath("$.errors[0].code").value("SIGNED"));
        save(actor, classroom, assignmentTag(actor, classroom), """
                {"leaderStudentId":"%d","advisorStaffId":"%d","reason":"Thay hai người"}
                """.formatted(fixture.first(), fixture.classroom().representative())).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].field").value("leaderStudentId"))
                .andExpect(jsonPath("$.errors[0].code").value("SIGNED"));
        assertThat(jdbc.queryForObject("SELECT GVCNID FROM dbo.RLLopDot WHERE ID=?", Long.class, classId))
                .isEqualTo(fixture.classroom().advisor());
        assertThat(actions(actor)).containsExactly("RL_MO_DOT");
    }

    @Test
    void failureToRecordTheActorRollsBackBothTheDataAndRowversions() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true);
        String base = ASSIGNMENTS.formatted(fixture.round());
        String classroom = base + "/lop/" + scopeIds(fixture.round()).classRound();
        String classTag = assignmentTag(actor, classroom);
        String overviewTag = assignmentTag(actor, base);
        long missingActor = Long.MAX_VALUE;
        allow(missingActor);
        save(missingActor, classroom, classTag, """
                {"leaderStudentId":null,"advisorStaffId":null}
                """).andExpect(status().isInternalServerError());
        assertThat(assignmentTag(actor, classroom)).isEqualTo(classTag);
        open(missingActor, fixture.round(), overviewTag).andExpect(status().isInternalServerError());
        assertThat(assignmentTag(actor, base)).isEqualTo(overviewTag);
        assertThat(web.getBean(DrlContextualRoleContributor.class)
                .findDynamicRoles(staffIdentity(fixture.classroom().advisor()))).isEmpty();
        assertThat(actions(missingActor)).isEmpty();
    }

    @Test
    void theDeputyCanTakeOverTheFacultyWhileKeepingTheAdvisorRole() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true);
        String base = ASSIGNMENTS.formatted(fixture.round());
        String facultyId = scopeIds(fixture.round()).facultyRound();
        String faculty = base + "/khoa/" + facultyId;
        var classroom = fixture.classroom();
        var deputy = new Staff(classroom.advisor(), "CB-A", "GVCN synthetic", null, classroom.faculty(),
                FacultyPosition.PHO_TRUONG_KHOA, true);
        when(STAFF.findServingStaffByUnitGroup(SNAPSHOT, "199"))
                .thenReturn(List.of(deputy, staffFor(classroom).getLast()));
        open(actor, fixture.round(), assignmentTag(actor, base)).andExpect(status().isOk());
        String before = assignmentTag(actor, faculty);
        var result = save(actor, faculty, before, """
                {"representativeStaffId":"%d","reason":"abcde"}
                """.formatted(deputy.id())).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(result.getHeader(HttpHeaders.ETAG)).isNotEqualTo(before).isEqualTo(assignmentTag(actor, faculty));
        var roles = web.getBean(DrlContextualRoleContributor.class);
        assertThat(roles.findDynamicRoles(staffIdentity(classroom.representative()))).isEmpty();
        assertThat(roles.findDynamicRoles(staffIdentity(deputy.id()))).containsExactlyInAnyOrder(
                new DynamicRolePresence(LOP, GVCN, ACTIVE), new DynamicRolePresence(DON_VI, KHOA, ACTIVE));
        assertThat(changes(actor, "RLKhoaDot", facultyId)).containsExactly(
                new Change("DaiDienKhoaID", Long.toString(classroom.representative()), Long.toString(deputy.id()), "abcde"));
    }

    @Test
    void sourceDriftInvalidatesTheTagThenBlocksBothClassAssignmentAndOpening() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true);
        String base = ASSIGNMENTS.formatted(fixture.round());
        String classroom = base + "/lop/" + scopeIds(fixture.round()).classRound();
        String initial = assignmentTag(actor, classroom);
        when(STUDENTS.findManagingUnitsForClasses(SNAPSHOT, List.of(fixture.classroom().id()))).thenReturn(List.of());
        save(actor, classroom, initial, classroomBody(fixture)).andExpect(status().isPreconditionFailed());
        save(actor, classroom, assignmentTag(actor, classroom), classroomBody(fixture))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_SCOPE_CHANGED"));
        String overview = assignmentTag(actor, base);
        open(actor, fixture.round(), overview).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_SCOPE_CHANGED"));
        requireGateFailure("SYNC_DATA_INCONSISTENT");
        open(actor, fixture.round(), overview).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("SYNC_DATA_INCONSISTENT"));
        assertThat(actions(actor)).isEmpty();
    }

    @Test
    void publishingInvalidatesTheDraftTagsEvenWithNoLiveSource() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true, OpenWindow.AFTER);
        String base = ASSIGNMENTS.formatted(fixture.round());
        String faculty = base + "/khoa/" + scopeIds(fixture.round()).facultyRound();
        String draft = assignmentTag(actor, faculty);
        String overview = assignmentTag(actor, base);
        publish(fixture, actor);
        requireGateFailure("SYNC_DATA_INCONSISTENT");
        save(actor, faculty, draft, facultyBody(fixture)).andExpect(status().isPreconditionFailed());
        open(actor, fixture.round(), overview).andExpect(status().isPreconditionFailed());
        assertThat(actions(actor)).isEmpty();
    }

    @Test
    void replacingLeaderInOpenRoundSwitchesDynamicRolesAndPreservesIneligibleAdvisor() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true);
        var ids = scopeIds(fixture.round());
        String base = ASSIGNMENTS.formatted(fixture.round());
        String classroom = base + "/lop/" + ids.classRound();
        var oldLeader = studentIdentity(fixture.leader());
        var newLeader = studentIdentity(fixture.first());
        var roles = web.getBean(DrlContextualRoleContributor.class);
        open(actor, fixture.round(), assignmentTag(actor, base)).andExpect(status().isOk());
        assertThat(roles.findDynamicRoles(oldLeader)).containsExactlyInAnyOrder(
                new DynamicRolePresence(CA_NHAN, SINH_VIEN, ACTIVE),
                new DynamicRolePresence(LOP, LOP_TRUONG, ACTIVE));
        assertThat(roles.findDynamicRoles(newLeader)).containsExactly(new DynamicRolePresence(CA_NHAN, SINH_VIEN, ACTIVE));

        when(STAFF.findServingStaffByUnitGroup(SNAPSHOT, "199")).thenReturn(List.of());
        when(STAFF.findAssignedHomeroomTeachers(SNAPSHOT, fixture.semester(), Set.of(fixture.classroom().id())))
                .thenReturn(Map.of());
        when(STUDENTS.findClassFacts(SNAPSHOT, fixture.semester(), List.of(fixture.first())))
                .thenReturn(List.of(leaderFacts(fixture.first(), fixture.classroom())));
        String body = """
                {"leaderStudentId":"%d","advisorStaffId":"%d","reason":"  \u00A0Thay lớp trưởng\u00A0 "}
                """.formatted(fixture.first(), fixture.classroom().advisor());
        save(actor, classroom, assignmentTag(actor, classroom), body).andExpect(status().isOk())
                .andExpect(jsonPath("$.leader.assigned.id").value(Long.toString(fixture.first())))
                .andExpect(jsonPath("$.leader.issue").isEmpty())
                .andExpect(jsonPath("$.advisor.assigned.id").value(Long.toString(fixture.classroom().advisor())))
                .andExpect(jsonPath("$.advisor.issue").value("INVALID"));
        assertThat(roles.findDynamicRoles(oldLeader)).containsExactly(
                new DynamicRolePresence(CA_NHAN, SINH_VIEN, ACTIVE));
        assertThat(roles.findDynamicRoles(newLeader)).containsExactlyInAnyOrder(
                new DynamicRolePresence(CA_NHAN, SINH_VIEN, ACTIVE),
                new DynamicRolePresence(LOP, LOP_TRUONG, ACTIVE));
        assertThat(changes(actor, "RLLopDot", ids.classRound())).containsExactly(
                new Change("LopTruongID", Long.toString(fixture.leader()),
                        Long.toString(fixture.first()), "Thay lớp trưởng"));
    }

    @Test
    void draftReasonBoundariesAndOpenClearingBothFieldsReportCompleteValidationErrors() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true);
        var ids = scopeIds(fixture.round());
        String base = ASSIGNMENTS.formatted(fixture.round());
        String classroom = base + "/lop/" + ids.classRound();
        String faculty = base + "/khoa/" + ids.facultyRound();

        save(actor, faculty, assignmentTag(actor, faculty), """
                {"representativeStaffId":null,"reason":"abcd"}
                """).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("reason"));
        save(actor, faculty, assignmentTag(actor, faculty), """
                {"representativeStaffId":null,"reason":" \u00A0 "}
                """).andExpect(status().isOk());
        save(actor, faculty, assignmentTag(actor, faculty), """
                {"representativeStaffId":"%d","reason":"Điều chỉnh nháp"}
                """.formatted(fixture.classroom().representative())).andExpect(status().isOk());
        assertThat(changes(actor, "RLKhoaDot", ids.facultyRound())).containsExactlyInAnyOrder(
                new Change("DaiDienKhoaID", Long.toString(fixture.classroom().representative()), null, null),
                new Change("DaiDienKhoaID", null, Long.toString(fixture.classroom().representative()), "Điều chỉnh nháp"));

        open(actor, fixture.round(), assignmentTag(actor, base)).andExpect(status().isOk());
        save(actor, classroom, assignmentTag(actor, classroom), """
                {"leaderStudentId":null,"advisorStaffId":null,"reason":"Bỏ trống hai vị trí"}
                """).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_ASSIGNMENT_REQUIRED"))
                .andExpect(jsonPath("$.errors[*].field", containsInAnyOrder("leaderStudentId", "advisorStaffId")));
    }

    @Test
    void unchangedDraftRepresentativeIsNotRevalidatedAfterLeavingService() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true);
        String faculty = ASSIGNMENTS.formatted(fixture.round()) + "/khoa/" + scopeIds(fixture.round()).facultyRound();
        when(STAFF.findServingStaffByUnitGroup(SNAPSHOT, "199")).thenReturn(List.of());
        String tag = assignmentTag(actor, faculty);
        save(actor, faculty, tag, facultyBody(fixture))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("DRL_NO_CHANGE"));
        assertThat(assignmentTag(actor, faculty)).isEqualTo(tag);
        assertThat(actions(actor)).isEmpty();
    }

    @Test
    void facultyAndOpenClassNoOpEditsReturnNoChangeWithoutAdvancingTagsOrAudits() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true);
        var ids = scopeIds(fixture.round());
        String base = ASSIGNMENTS.formatted(fixture.round());
        String classroom = base + "/lop/" + ids.classRound();
        String faculty = base + "/khoa/" + ids.facultyRound();

        String draftFacultyTag = assignmentTag(actor, faculty);
        save(actor, faculty, draftFacultyTag, facultyBody(fixture))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("DRL_NO_CHANGE"));
        assertThat(assignmentTag(actor, faculty)).isEqualTo(draftFacultyTag);
        assertThat(actions(actor)).isEmpty();

        open(actor, fixture.round(), assignmentTag(actor, base)).andExpect(status().isOk());
        String openFacultyTag = assignmentTag(actor, faculty);
        String openClassTag = assignmentTag(actor, classroom);
        save(actor, faculty, openFacultyTag, """
                {"representativeStaffId":"%d","reason":"Không đổi đại diện"}
                """.formatted(fixture.classroom().representative()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("DRL_NO_CHANGE"));
        save(actor, classroom, openClassTag, """
                {"leaderStudentId":"%d","advisorStaffId":"%d","reason":"Không đổi lớp"}
                """.formatted(fixture.leader(), fixture.classroom().advisor()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("DRL_NO_CHANGE"));
        assertThat(assignmentTag(actor, faculty)).isEqualTo(openFacultyTag);
        assertThat(assignmentTag(actor, classroom)).isEqualTo(openClassTag);
        assertThat(actions(actor)).containsExactly("RL_MO_DOT");
    }

    private static UserIdentity studentIdentity(long student) {
        long user = DrlDossierFixture.insert(jdbc, "INSERT dbo.nguoi_dung(ho_ten) VALUES (N'DRL-105 synthetic sv')");
        jdbc.update("UPDATE dbo.sinh_vien SET nguoi_dung_id=? WHERE id=?", user, student);
        return new UserIdentity(user, student, null);
    }

    private static UserIdentity staffIdentity(long staff) {
        long user = DrlDossierFixture.insert(jdbc, "INSERT dbo.nguoi_dung(ho_ten) VALUES (N'DRL-105 synthetic')");
        jdbc.update("UPDATE dbo.can_bo SET nguoi_dung_id=? WHERE id=?", user, staff);
        return new UserIdentity(user, null, staff);
    }

    private record Change(String field, String before, String after, String reason) {}

    private static List<Change> changes(long actor, String type, String objectId) {
        return jdbc.query("""
                SELECT d.ten_truong, d.tham_chieu_cu, d.tham_chieu_moi, a.ly_do
                FROM dbo.nhat_ky_thao_tac a JOIN dbo.chi_tiet_nhat_ky_thao_tac d ON d.nhat_ky_id=a.id
                WHERE a.nguoi_dung_id=? AND a.loai_doi_tuong=? AND a.doi_tuong_id=? AND d.kieu_gia_tri='tham_chieu'
                """, (row, index) -> new Change(row.getString(1), row.getString(2), row.getString(3), row.getString(4)),
                actor, type, objectId);
    }

    private static List<String> actions(long actor) {
        return jdbc.queryForList("""
                SELECT hanh_dong FROM dbo.nhat_ky_thao_tac WHERE nguoi_dung_id=?
                    AND hanh_dong IN ('RL_PHAN_CONG','RL_THAY_NGUOI','RL_MO_DOT') ORDER BY id
                """, String.class, actor);
    }

    private static String classroomBody(Fixture fixture) {
        return """
                {"leaderStudentId":"%d","advisorStaffId":"%d"}
                """.formatted(fixture.leader(), fixture.classroom().advisor());
    }

    private static String facultyBody(Fixture fixture) {
        return """
                {"representativeStaffId":"%d"}
                """.formatted(fixture.classroom().representative());
    }

    private static ResultActions save(long actor, String path, String tag, String json) throws Exception {
        return mvc.perform(as(actor, put(path).header(HttpHeaders.IF_MATCH, tag)
                .contentType(MediaType.APPLICATION_JSON).content(json)));
    }

    private static ResultActions open(long actor, long roundId, String tag) throws Exception {
        return mvc.perform(as(actor, post(ROUND.formatted(roundId) + "/mo").header(HttpHeaders.IF_MATCH, tag)));
    }
}
