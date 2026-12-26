package pbl6.ctsv.drl.assignment;

import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.ACCESS;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlManagementWebFixture;
import pbl6.ctsv.drl.fixture.DrlManagementWebFixture.OpenWindow;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ClassPage;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ClassSummary;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ManagingUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.drl.fixture.DrlDossierFixture.insert;
import static pbl6.ctsv.drl.fixture.DrlFormWebFixture.as;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.ASSIGNMENTS;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.SNAPSHOT;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.STUDENTS;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.assignmentFixture;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.assignmentTag;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.candidateSource;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.code;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.fixtures;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.jdbc;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.manager;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.mvc;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.path;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.publish;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.requireGateFailure;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.scopeIds;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.seed;

/** Read-side, ETag, scope-drift and signing-block ITs for DRL round assignments. */
@Tag("drl-sql")
class DrlAssignmentReadApiIT {
    @BeforeAll
    static void start() throws Exception {
        DrlManagementWebFixture.start();
    }

    @BeforeEach
    void resetSourceAndPermissions() {
        DrlManagementWebFixture.resetSourceAndPermissions();
    }

    @Test
    void emptyDraftHasAnAssignmentOverviewButCannotOpen() throws Exception {
        var fixture = seed(false, OpenWindow.ACTIVE);
        long actor = manager();
        candidateSource(fixture, List.of());
        mvc.perform(as(actor, get(ASSIGNMENTS.formatted(fixture.round()))))
                .andExpect(status().isOk())
                .andExpect(header().exists(HttpHeaders.ETAG))
                .andExpect(jsonPath("$.roundId").value(Long.toString(fixture.round())))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.ballotCount").value(0))
                .andExpect(jsonPath("$.facultyScopes", hasSize(0)))
                .andExpect(jsonPath("$.classScopes", hasSize(0)))
                .andExpect(jsonPath("$.allowedActions", hasSize(0)));
    }

    @Test
    void assignmentClassMarksCombinedStudentsFromAttachedBallotsOnly() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true);
        String base = ASSIGNMENTS.formatted(fixture.round());
        String classRound = scopeIds(fixture.round()).classRound();
        mvc.perform(as(actor, get(base))).andExpect(status().isOk())
                .andExpect(jsonPath("$.classScopes[0].hasCombinedStudents").value(false));
        jdbc.update("UPDATE dbo.RLPhieu SET LoaiLopGhep=1 WHERE LopDotID=?", Long.parseLong(classRound));
        mvc.perform(as(actor, get(base + "/lop/" + classRound))).andExpect(status().isOk())
                .andExpect(jsonPath("$.hasCombinedStudents").value(true));
    }

    @Test
    void deputyReadsSavedScopesOnlyWithBothGrantsAndNoWriteActions() throws Exception {
        var fixture = assignmentFixture(manager(), true);
        var ids = scopeIds(fixture.round());
        String base = ASSIGNMENTS.formatted(fixture.round());
        String roster = base.replace("/phan-cong", "/danh-sach-xet");
        long deputy = Long.MAX_VALUE;
        when(ACCESS.checkManagement(deputy, DRL, "drl.round.read")).thenReturn(AuthorizationDecision.allow());
        mvc.perform(as(deputy, get(base))).andExpect(status().isForbidden());
        mvc.perform(as(deputy, get(roster))).andExpect(status().isForbidden());
        when(ACCESS.checkManagement(deputy, DRL, "drl.round.approve")).thenReturn(AuthorizationDecision.allow());
        mvc.perform(as(deputy, get(base))).andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.ETAG))
                .andExpect(jsonPath("$.allowedActions", hasSize(0)))
                .andExpect(jsonPath("$.classScopes[0].leader.allowedActions", hasSize(0)))
                .andExpect(jsonPath("$.facultyScopes[0].representative.allowedActions", hasSize(0)));
        for (String path : List.of(base + "/lop/" + ids.classRound(), base + "/khoa/" + ids.facultyRound())) {
            mvc.perform(as(deputy, get(path))).andExpect(status().isOk())
                    .andExpect(header().doesNotExist(HttpHeaders.ETAG))
                    .andExpect(jsonPath("$.allowedActions", hasSize(0)));
        }
        mvc.perform(as(deputy, get(roster))).andExpect(status().isOk());
        mvc.perform(as(deputy, get(roster + "/tong-hop"))).andExpect(status().isOk());
        mvc.perform(as(deputy, get(roster + "/ung-vien"))).andExpect(status().isForbidden());
        mvc.perform(as(deputy, get(base + "/lua-chon"))).andExpect(status().isForbidden());
        when(ACCESS.checkManagement(deputy, DRL, "drl.round.read"))
                .thenReturn(AuthorizationDecision.deny(pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
        mvc.perform(as(deputy, get(base))).andExpect(status().isForbidden());
        mvc.perform(as(deputy, get(roster))).andExpect(status().isForbidden());
    }

    @Test
    void draftOverviewShowsSavedNamesWithoutAnotherAssignmentStep() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true);
        mvc.perform(as(actor, get(ASSIGNMENTS.formatted(fixture.round()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.classScopes[0].leader.assigned.name").value("Sinh viên synthetic"))
                .andExpect(jsonPath("$.classScopes[0].advisor.assigned.name").value("GVCN synthetic"))
                .andExpect(jsonPath("$.facultyScopes[0].representative.assigned.name").value("Trưởng khoa synthetic"))
                .andExpect(jsonPath("$.allowedActions", contains("open")))
                .andExpect(jsonPath("$.classScopes[0].leader.suggested").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.classScopes[0].advisor.suggested").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.facultyScopes[0].representative.suggested").doesNotHaveJsonPath());
    }

    @Test
    void readingAnExistingDraftKeepsAllVacanciesEmptyEvenWhenSourceDefaultsAreAvailable() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, false);
        mvc.perform(as(actor, get(ASSIGNMENTS.formatted(fixture.round()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ballotCount").value(1))
                .andExpect(jsonPath("$.allowedActions", hasSize(0)))
                .andExpect(jsonPath("$.classScopes[0].leader.issue").value("MISSING"))
                .andExpect(jsonPath("$.classScopes[0].advisor.issue").value("MISSING"))
                .andExpect(jsonPath("$.facultyScopes[0].representative.issue").value("MISSING"))
                .andExpect(jsonPath("$.classScopes[0].leader.suggested").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.classScopes[0].advisor.suggested").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.facultyScopes[0].representative.suggested").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.classScopes[0].allowedActions", contains("update")));
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID = l.KhoaDotID
                WHERE k.DotID = ? AND l.LopTruongID IS NULL AND l.GVCNID IS NULL AND k.DaiDienKhoaID IS NULL
                """, Integer.class, fixture.round())).isOne();
    }

    @Test
    void allThreeAssignmentLookupsWorkWhenTheRosterHasNoEligibleStudentLeft() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, false);
        var ids = scopeIds(fixture.round());
        String options = ASSIGNMENTS.formatted(fixture.round()) + "/lua-chon";
        mvc.perform(as(actor, get(path(fixture.round()) + "/lua-chon-phan-cong")
                        .param("role", "LEADER").param("scopeId", Long.toString(fixture.classroom().id()))))
                .andExpect(status().isNotFound());
        mvc.perform(as(actor, get(options).param("role", "LEADER").param("classRoundId", ids.classRound())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.classRoundId").value(ids.classRound()))
                .andExpect(jsonPath("$.items[0].description").value("Ngoài danh sách xét"))
                .andExpect(jsonPath("$.items[*].id", contains(Long.toString(fixture.leader()))));
        mvc.perform(as(actor, get(options).param("role", "ADVISOR").param("classRoundId", ids.classRound())
                        .param("page", "1").param("size", "1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.role").value("ADVISOR"))
                .andExpect(jsonPath("$.items[0].description").value("Khoa synthetic"))
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.items[*].id", contains(Long.toString(fixture.classroom().representative()))));
        mvc.perform(as(actor, get(options).param("role", "REPRESENTATIVE").param("facultyRoundId", ids.facultyRound())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.facultyRoundId").value(ids.facultyRound()))
                .andExpect(jsonPath("$.items[0].description").value("Trưởng khoa"))
                .andExpect(jsonPath("$.items[*].id", contains(Long.toString(fixture.classroom().representative()))));
    }

    @Test
    void assignmentLookupRejectsWrongScopeKindsDuplicateParametersAndInvalidBounds() throws Exception {
        long actor = manager();
        String url = ASSIGNMENTS.formatted(1) + "/lua-chon";
        for (String query : List.of("role=LEADER", "role=REPRESENTATIVE&classRoundId=1",
                "role=ADVISOR&facultyRoundId=1", "role=LEADER&classRoundId=1&facultyRoundId=2",
                "role=ADVISOR&classRoundId=1&classRoundId=1", "role=ADVISOR&classRoundId=1&size=101",
                "role=ADVISOR&classRoundId=1&page=-1", "role=ADVISOR&classRoundId=1&keyword=" + "a".repeat(201),
                "role=ADVISOR&classRoundId=0", "role=UNKNOWN&classRoundId=1", "role=LEADER&scopeId=1")) {
            mvc.perform(as(actor, get(url + "?" + query)))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
        }
        mvc.perform(as(Long.MAX_VALUE, get(url))).andExpect(status().isForbidden());
    }

    @Test
    void assignmentAccessChecksPermissionAndRoundMembershipBeforeExposingScopes() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true);
        var ids = scopeIds(fixture.round());
        var other = seed(false, OpenWindow.ACTIVE);
        candidateSource(other, List.of());
        String base = ASSIGNMENTS.formatted(other.round());
        mvc.perform(as(Long.MAX_VALUE, get(base + "/lop/" + ids.classRound())))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
        mvc.perform(as(actor, get(base + "/lop/" + ids.classRound())))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));
        mvc.perform(as(actor, get(base + "/khoa/" + ids.facultyRound()))).andExpect(status().isNotFound());
        mvc.perform(as(actor, get(base + "/lua-chon").param("role", "LEADER").param("classRoundId", ids.classRound())))
                .andExpect(status().isNotFound());
        when(STUDENTS.semesterStatus(SNAPSHOT, fixture.semester()))
                .thenReturn(StudentReferenceSource.SemesterStatus.ABSENT_FROM_SOURCE);
        mvc.perform(as(actor, get(ASSIGNMENTS.formatted(fixture.round()))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("DRL_SEMESTER_NOT_PRESENT"));
        requireGateFailure("SYNC_DATA_INCONSISTENT");
        mvc.perform(as(actor, get(ASSIGNMENTS.formatted(fixture.round()))))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("SYNC_DATA_INCONSISTENT"));
    }

    @Test
    void savedClassEditChangesOverviewTagEvenWhenRoundVersionAndFacultyTagAreStable() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true);
        var ids = scopeIds(fixture.round());
        String base = ASSIGNMENTS.formatted(fixture.round());
        String classroom = base + "/lop/" + ids.classRound();
        String faculty = base + "/khoa/" + ids.facultyRound();
        String versionSql = "SELECT PhienBan FROM dbo.RLDot WHERE ID=?";
        byte[] initialVersion = jdbc.queryForObject(versionSql, byte[].class, fixture.round());
        String overviewTag = assignmentTag(actor, base);
        String classTag = assignmentTag(actor, classroom);
        String facultyTag = assignmentTag(actor, faculty);
        assertThat(overviewTag).isNotIn(classTag, facultyTag);
        assertThat(classTag).isNotEqualTo(facultyTag);

        long dean = fixture.classroom().representative();
        jdbc.update("UPDATE dbo.RLLopDot SET GVCNID=? WHERE ID=?", dean, Long.parseLong(ids.classRound()));
        assertThat(jdbc.queryForObject(versionSql, byte[].class, fixture.round())).isEqualTo(initialVersion);
        mvc.perform(as(actor, get(base)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowedActions", contains("open")))
                .andExpect(jsonPath("$.classScopes[0].advisor.assigned.id").value(Long.toString(dean)))
                .andExpect(jsonPath("$.classScopes[0].advisor.suggested").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.facultyScopes[0].representative.assigned.id").value(Long.toString(dean)));
        assertThat(assignmentTag(actor, base)).isNotEqualTo(overviewTag);
        assertThat(assignmentTag(actor, classroom)).isNotEqualTo(classTag);
        assertThat(assignmentTag(actor, faculty)).isEqualTo(facultyTag);
    }

    @Test
    void scopeDriftBlocksTheClassButKeepsTheSavedAssignmentsAndIndependentFaculty() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true);
        var ids = scopeIds(fixture.round());
        String base = ASSIGNMENTS.formatted(fixture.round());
        when(STUDENTS.findManagingUnitsForClasses(SNAPSHOT, List.of(fixture.classroom().id()))).thenReturn(List.of());
        mvc.perform(as(actor, get(base)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.classScopes[0].leader.issue").value("SCOPE_CHANGED"))
                .andExpect(jsonPath("$.classScopes[0].leader.assigned.id").value(Long.toString(fixture.leader())))
                .andExpect(jsonPath("$.classScopes[0].advisor.issue").value("SCOPE_CHANGED"))
                .andExpect(jsonPath("$.classScopes[0].allowedActions", hasSize(0)))
                .andExpect(jsonPath("$.facultyScopes[0].allowedActions", contains("update")))
                .andExpect(jsonPath("$.allowedActions", hasSize(0)));
        mvc.perform(as(actor, get(base + "/lua-chon").param("role", "ADVISOR").param("classRoundId", ids.classRound())))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_SCOPE_CHANGED"));
    }

    @Test
    void publishedAssignmentsKeepHistoricalNamesWhenTheLiveGateIsDown() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true, OpenWindow.AFTER);
        var ids = scopeIds(fixture.round());
        publish(fixture, actor);
        requireGateFailure("SYNC_DATA_INCONSISTENT");
        String base = ASSIGNMENTS.formatted(fixture.round());
        mvc.perform(as(actor, get(base)))
                .andExpect(status().isOk()).andExpect(header().doesNotExist(HttpHeaders.ETAG))
                .andExpect(jsonPath("$.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.classScopes[0].advisor.assigned.name").value("GVCN synthetic"))
                .andExpect(jsonPath("$.classScopes[0].advisor.issue").value(nullValue()))
                .andExpect(jsonPath("$.classScopes[0].advisor.blockedBy").value(nullValue()))
                .andExpect(jsonPath("$.classScopes[0].advisor.allowedActions", hasSize(0)))
                .andExpect(jsonPath("$.allowedActions", hasSize(0)));
        mvc.perform(as(actor, get(base + "/khoa/" + ids.facultyRound())))
                .andExpect(status().isOk()).andExpect(header().doesNotExist(HttpHeaders.ETAG))
                .andExpect(jsonPath("$.allowedActions", hasSize(0)));
        mvc.perform(as(actor, get(base + "/lua-chon").param("role", "LEADER").param("classRoundId", ids.classRound())))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("DRL_PUBLISHED_ROSTER_LOCKED"));
    }

    @Test
    void openRoundAllowsReassignmentOutsideTheWindowUntilDocumentsOrSignatureMilestonesBlockTheRole() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true, OpenWindow.AFTER);
        var ids = scopeIds(fixture.round());
        long classRound = Long.parseLong(ids.classRound());
        String base = ASSIGNMENTS.formatted(fixture.round());
        jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", fixture.round());
        mvc.perform(as(actor, get(base)))
                .andExpect(status().isOk()).andExpect(header().doesNotExist(HttpHeaders.ETAG))
                .andExpect(jsonPath("$.classScopes[0].allowedActions", contains("reassign")))
                .andExpect(jsonPath("$.facultyScopes[0].allowedActions", contains("reassign")));
        mvc.perform(as(actor, get(base + "/lua-chon").param("role", "ADVISOR").param("classRoundId", ids.classRound())))
                .andExpect(status().isOk());
        fixtures.executeWithoutResult(transaction -> {
            DrlDossierFixture.closeClass(jdbc, classRound);
            DrlDossierFixture.pair(jdbc, classRound);
            DrlDossierFixture.complete(jdbc, classRound);
            jdbc.update("UPDATE dbo.RLLopDot SET XacNhanGVCN=1, NgayXNGVCN=SYSUTCDATETIME() WHERE ID=?", classRound);
        });
        mvc.perform(as(actor, get(base + "/lop/" + ids.classRound())))
                .andExpect(status().isOk()).andExpect(header().exists(HttpHeaders.ETAG))
                .andExpect(jsonPath("$.advisorConfirmed").value(true))
                .andExpect(jsonPath("$.advisorConfirmedAt").isNotEmpty())
                .andExpect(jsonPath("$.advisor.blockedBy").value("SIGNED"))
                .andExpect(jsonPath("$.leader.blockedBy").value("SIGNING_UNVERIFIED"))
                .andExpect(jsonPath("$.allowedActions", hasSize(0)));
        mvc.perform(as(actor, get(base + "/khoa/" + ids.facultyRound())))
                .andExpect(status().isOk()).andExpect(header().exists(HttpHeaders.ETAG))
                .andExpect(jsonPath("$.representative.blockedBy").value("SIGNING_UNVERIFIED"));
        mvc.perform(as(actor, get(base + "/lua-chon").param("role", "ADVISOR").param("classRoundId", ids.classRound())))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("DRL_REASSIGNMENT_BLOCKED"))
                .andExpect(jsonPath("$.errors[0].code").value("SIGNED"));
    }

    @Test
    void oneSignedClassBlocksTheFacultyRepresentativeButDoesNotBlockItsSiblingClass() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, true, OpenWindow.AFTER);
        var ids = scopeIds(fixture.round());
        long signed = Long.parseLong(ids.classRound());
        long facultyRound = Long.parseLong(ids.facultyRound());
        var original = fixture.classroom();
        long sibling = insert(jdbc, "INSERT dbo.lop_sinh_hoat(ma,khoa_quan_ly_id) VALUES (?,?)",
                code(), original.faculty());
        long other = insert(jdbc, "INSERT dbo.RLLopDot(KhoaDotID,LopID) VALUES (?,?)", facultyRound, sibling);
        var unit = new ManagingUnit(original.faculty(), "K", "Khoa synthetic", "199");
        when(STUDENTS.findClasses(SNAPSHOT, null, 0, 100)).thenReturn(new ClassPage(List.of(
                new ClassSummary(original.id(), "A", "A", true, unit, "0"),
                new ClassSummary(sibling, "B", "B", true, unit, "0")), 0, 100, 2));
        fixtures.executeWithoutResult(tx -> {
            jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", fixture.round());
            DrlDossierFixture.closeClass(jdbc, signed);
            DrlDossierFixture.pair(jdbc, signed);
            DrlDossierFixture.complete(jdbc, signed);
            jdbc.update("UPDATE dbo.RLLopDot SET NgayGuiKhoa=SYSUTCDATETIME(), NgayKhoaKy=SYSUTCDATETIME() WHERE ID=?",
                    signed);
        });
        String base = ASSIGNMENTS.formatted(fixture.round());
        mvc.perform(as(actor, get(base))).andExpect(status().isOk())
                .andExpect(jsonPath("$.classScopes[*].classRoundId", contains(ids.classRound(), Long.toString(other))))
                .andExpect(jsonPath("$.classScopes[0].leader.blockedBy").value("SIGNED"))
                .andExpect(jsonPath("$.classScopes[0].advisor.blockedBy").value("SIGNED"))
                .andExpect(jsonPath("$.classScopes[1].allowedActions", contains("reassign")))
                .andExpect(jsonPath("$.facultyScopes", hasSize(1)))
                .andExpect(jsonPath("$.facultyScopes[0].representative.blockedBy").value("SIGNED"));
        mvc.perform(as(actor, get(base + "/khoa/" + ids.facultyRound()))).andExpect(status().isOk())
                .andExpect(jsonPath("$.representative.blockedBy").value("SIGNED"))
                .andExpect(jsonPath("$.allowedActions", hasSize(0)));
        mvc.perform(as(actor, get(base + "/lua-chon").param("role", "REPRESENTATIVE")
                        .param("facultyRoundId", ids.facultyRound())))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errors[0].code").value("SIGNED"))
                .andExpect(jsonPath("$.errors[0].field").value("representativeStaffId"));
    }

    @Test
    void advisorLookupSeparatesManagingFacultyFromAllFacultiesAndRejectsInvalidScope() throws Exception {
        long actor = manager();
        var fixture = assignmentFixture(actor, false);
        var ids = scopeIds(fixture.round());
        String options = ASSIGNMENTS.formatted(fixture.round()) + "/lua-chon";
        mvc.perform(as(actor, get(options).param("role", "ADVISOR").param("classRoundId", ids.classRound())
                        .param("advisorScope", "MANAGING_FACULTY")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.items[*].id", containsInAnyOrder(
                        Long.toString(fixture.classroom().advisor()),
                        Long.toString(fixture.classroom().representative()))));
        mvc.perform(as(actor, get(options).param("role", "ADVISOR").param("classRoundId", ids.classRound())
                        .param("advisorScope", "ALL_FACULTIES")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(4))
                .andExpect(jsonPath("$.items[*].id", containsInAnyOrder(
                        Long.toString(fixture.classroom().advisor()),
                        Long.toString(fixture.classroom().representative()),
                        Long.toString(fixture.otherClassroom().advisor()),
                        Long.toString(fixture.otherClassroom().representative()))));
        mvc.perform(as(actor, get(options).param("role", "ADVISOR").param("classRoundId", ids.classRound())
                        .param("advisorScope", "INVALID_SCOPE")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("advisorScope"));
    }

    @Test
    void zeroClassFacultyRendersCleanlyAndBlocksRepresentativeWhenSubmittedToCtsv() throws Exception {
        long actor = manager();
        var fixture = seed(false, OpenWindow.AFTER);
        candidateSource(fixture, List.of());
        long facultyRound = insert(jdbc, "INSERT dbo.RLKhoaDot(DotID,KhoaID,DaiDienKhoaID) VALUES (?,?,?)",
                fixture.round(), fixture.classroom().faculty(), fixture.classroom().representative());
        String base = ASSIGNMENTS.formatted(fixture.round());
        mvc.perform(as(actor, get(base)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ballotCount").value(0))
                .andExpect(jsonPath("$.facultyScopes", hasSize(1)))
                .andExpect(jsonPath("$.facultyScopes[0].facultyRoundId").value(Long.toString(facultyRound)))
                .andExpect(jsonPath("$.classScopes", hasSize(0)))
                .andExpect(jsonPath("$.allowedActions", hasSize(0)));
        jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", fixture.round());
        jdbc.update("UPDATE dbo.RLKhoaDot SET NgayGuiCTSV=SYSUTCDATETIME() WHERE ID=?", facultyRound);
        mvc.perform(as(actor, get(base + "/khoa/" + facultyRound)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.representative.blockedBy").value("SIGNED"))
                .andExpect(jsonPath("$.allowedActions", hasSize(0)));
    }
}
