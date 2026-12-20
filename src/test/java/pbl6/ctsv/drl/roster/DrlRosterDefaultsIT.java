package pbl6.ctsv.drl.roster;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlManagementWebFixture;
import pbl6.ctsv.drl.fixture.DrlManagementWebFixture.OpenWindow;
import pbl6.ctsv.drl.roster.DrlRosterTestSupport.Counts;
import pbl6.ctsv.foundation.api.StaffReferenceSource.FacultyPosition;
import pbl6.ctsv.foundation.api.StaffReferenceSource.Staff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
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
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.createStudent;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.eligible;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.jdbc;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.leaderFacts;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.manager;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.requireGateFailure;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.seed;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.staffFor;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.students;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.submit;
import static pbl6.ctsv.drl.roster.DrlRosterTestSupport.ballotStudents;
import static pbl6.ctsv.drl.roster.DrlRosterTestSupport.counts;

/** Real SQL Server / MockMvc coverage for default assignments on newly created roster scopes. */
@Tag("drl-sql")
class DrlRosterDefaultsIT {
    @BeforeAll
    static void start() throws Exception {
        DrlManagementWebFixture.start();
    }

    @BeforeEach
    void resetSourceAndPermissions() {
        DrlManagementWebFixture.resetSourceAndPermissions();
    }

    @AfterAll
    static void stop() {
        DrlManagementWebFixture.stop();
    }

    @Test
    void draftAdditionAutoPrefillsUniqueSourceDefaultsLeavesAmbiguousEmptyAndHonorsExplicitInput() throws Exception {
        var fixture = seed(false, OpenWindow.ACTIVE);
        long actor = manager();
        var main = fixture.classroom();
        var other = fixture.otherClassroom();
        long secondDeanOther = DrlDossierFixture.insert(jdbc,
                "INSERT dbo.can_bo(ma_cb,don_vi_nguon_id) VALUES (?,?)",
                DrlManagementWebFixture.code(), other.faculty());
        long secondAdvisorOther = DrlDossierFixture.insert(jdbc,
                "INSERT dbo.can_bo(ma_cb,don_vi_nguon_id) VALUES (?,?)",
                DrlManagementWebFixture.code(), other.faculty());
        candidateSource(fixture, List.of(eligible(fixture.first(), main), eligible(fixture.second(), other)));
        assignable(fixture);

        var mainStaff = staffFor(main);
        var otherStaff = staffFor(other);
        var extraDean = new Staff(secondDeanOther, "CB-K2", "Trưởng khoa phụ", null, other.faculty(),
                FacultyPosition.TRUONG_KHOA, true, "199");
        var extraAdvisor = new Staff(secondAdvisorOther, "CB-A2", "GVCN phụ", null, other.faculty(),
                FacultyPosition.NONE, true, "199");
        when(STAFF.findServingStaffByUnitGroup(SNAPSHOT, "199"))
                .thenReturn(List.of(mainStaff.getFirst(), mainStaff.getLast(),
                        otherStaff.getFirst(), otherStaff.getLast(), extraDean, extraAdvisor));
        when(STAFF.findAssignedHomeroomTeachers(SNAPSHOT, fixture.semester(), Set.of(main.id(), other.id())))
                .thenReturn(Map.of(
                        main.id(), List.of(mainStaff.getFirst()),
                        other.id(), List.of(otherStaff.getFirst(), extraAdvisor)));
        when(STUDENTS.findAssignedClassLeaders(SNAPSHOT, fixture.semester(), Set.of(main.id(), other.id())))
                .thenReturn(Map.of(
                        main.id(), List.of(fixture.leader()),
                        other.id(), List.of(fixture.otherLeader(), fixture.second())));

        // Empty assignments on DRAFT: unique defaults fill `main`, ambiguous defaults stay NULL on `other`.
        add(actor, fixture.round(), UUID.randomUUID(), students(fixture.first(), fixture.second()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.addedCount").value(2));

        assertThat(jdbc.queryForObject("SELECT DaiDienKhoaID FROM dbo.RLKhoaDot WHERE DotID=? AND KhoaID=?",
                Long.class, fixture.round(), main.faculty())).isEqualTo(main.representative());
        assertThat(jdbc.queryForObject("SELECT DaiDienKhoaID FROM dbo.RLKhoaDot WHERE DotID=? AND KhoaID=?",
                Long.class, fixture.round(), other.faculty())).isNull();
        var mainClass = jdbc.queryForMap("""
                SELECT l.LopTruongID, l.GVCNID FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                WHERE k.DotID=? AND l.LopID=?
                """, fixture.round(), main.id());
        assertThat(mainClass.get("LopTruongID")).isEqualTo(fixture.leader());
        assertThat(mainClass.get("GVCNID")).isEqualTo(main.advisor());
        var otherClass = jdbc.queryForMap("""
                SELECT l.LopTruongID, l.GVCNID FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                WHERE k.DotID=? AND l.LopID=?
                """, fixture.round(), other.id());
        assertThat(otherClass.get("LopTruongID")).isNull();
        assertThat(otherClass.get("GVCNID")).isNull();

        // Explicit assignment on a fresh DRAFT round takes precedence over source default, while omitted field still fills.
        var explicit = seed(false, OpenWindow.ACTIVE);
        var expMain = explicit.classroom();
        long alternateAdvisor = DrlDossierFixture.insert(jdbc,
                "INSERT dbo.can_bo(ma_cb,don_vi_nguon_id) VALUES (?,?)",
                DrlManagementWebFixture.code(), expMain.faculty());
        candidateSource(explicit, List.of(eligible(explicit.first(), expMain)));
        assignable(explicit);
        var expStaff = staffFor(expMain);
        var altAdvisorRow = new Staff(alternateAdvisor, "CB-ALT", "GVCN chỉ định", null, expMain.faculty(),
                FacultyPosition.NONE, true, "199");
        when(STAFF.findServingStaffByUnitGroup(SNAPSHOT, "199"))
                .thenReturn(List.of(expStaff.getFirst(), expStaff.getLast(), altAdvisorRow));
        when(STAFF.findAssignedHomeroomTeachers(SNAPSHOT, explicit.semester(), Set.of(expMain.id())))
                .thenReturn(Map.of(expMain.id(), List.of(expStaff.getFirst())));
        when(STUDENTS.findAssignedClassLeaders(SNAPSHOT, explicit.semester(), Set.of(expMain.id())))
                .thenReturn(Map.of(expMain.id(), List.of(explicit.leader())));
        var req = command(students(explicit.first()));
        req.withObjectProperty("classAssignments").putObject(Long.toString(expMain.id()))
                .put("advisorStaffId", Long.toString(alternateAdvisor));
        submit(actor, explicit.round(), UUID.randomUUID(), req)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.addedCount").value(1));

        assertThat(jdbc.queryForObject("SELECT DaiDienKhoaID FROM dbo.RLKhoaDot WHERE DotID=? AND KhoaID=?",
                Long.class, explicit.round(), expMain.faculty())).isEqualTo(expMain.representative());
        var expSaved = jdbc.queryForMap("""
                SELECT l.LopTruongID, l.GVCNID FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                WHERE k.DotID=? AND l.LopID=?
                """, explicit.round(), expMain.id());
        assertThat(expSaved.get("LopTruongID")).isEqualTo(explicit.leader());
        assertThat(expSaved.get("GVCNID")).isEqualTo(alternateAdvisor);
    }

    @Test
    void draftAdditionKeepsAllThreeColumnsNullWhenSourceReturnsNoDefaults() throws Exception {
        var fixture = seed(false, OpenWindow.ACTIVE);
        long actor = manager();
        var main = fixture.classroom();
        candidateSource(fixture, List.of(eligible(fixture.first(), main)));
        when(STAFF.findServingStaffByUnitGroup(SNAPSHOT, "199")).thenReturn(List.of());
        when(STAFF.findAssignedHomeroomTeachers(SNAPSHOT, fixture.semester(), Set.of(main.id()))).thenReturn(Map.of());
        when(STUDENTS.findAssignedClassLeaders(SNAPSHOT, fixture.semester(), Set.of(main.id()))).thenReturn(Map.of());

        add(actor, fixture.round(), UUID.randomUUID(), students(fixture.first()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.addedCount").value(1));

        assertThat(storedRepresentative(fixture.round(), main.faculty())).isNull();
        var saved = storedClassAssignments(fixture.round(), main.id());
        assertThat(saved.get("LopTruongID")).isNull();
        assertThat(saved.get("GVCNID")).isNull();
    }

    @Test
    void draftAdditionHonorsExplicitLeaderRepresentativeAndFullExplicitShortCircuit() throws Exception {
        long actor = manager();
        var partial = seed(false, OpenWindow.ACTIVE);
        var main = partial.classroom();
        long deputyId = DrlDossierFixture.insert(jdbc,
                "INSERT dbo.can_bo(ma_cb,don_vi_nguon_id) VALUES (?,?)",
                DrlManagementWebFixture.code(), main.faculty());
        candidateSource(partial, List.of(eligible(partial.first(), main)));
        assignable(partial);
        var mainStaff = staffFor(main);
        var deputy = new Staff(deputyId, "CB-PTK", "Phó trưởng khoa", null, main.faculty(),
                FacultyPosition.PHO_TRUONG_KHOA, true, "199");
        when(STAFF.findServingStaffByUnitGroup(SNAPSHOT, "199"))
                .thenReturn(List.of(mainStaff.getFirst(), mainStaff.getLast(), deputy));
        when(STAFF.findAssignedHomeroomTeachers(SNAPSHOT, partial.semester(), Set.of(main.id())))
                .thenReturn(Map.of(main.id(), List.of(mainStaff.getFirst())));
        when(STUDENTS.findAssignedClassLeaders(SNAPSHOT, partial.semester(), Set.of(main.id())))
                .thenReturn(Map.of(main.id(), List.of(partial.leader())));
        when(STUDENTS.findClassFacts(SNAPSHOT, partial.semester(), List.of(partial.first())))
                .thenReturn(List.of(leaderFacts(partial.first(), main)));

        var partialReq = command(students(partial.first()));
        partialReq.withObjectProperty("classAssignments").putObject(Long.toString(main.id()))
                .put("leaderStudentId", Long.toString(partial.first()));
        partialReq.withObjectProperty("facultyAssignments").putObject(Long.toString(main.faculty()))
                .put("representativeStaffId", Long.toString(deputyId));
        submit(actor, partial.round(), UUID.randomUUID(), partialReq)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.addedCount").value(1));

        assertThat(storedRepresentative(partial.round(), main.faculty())).isEqualTo(deputyId);
        var partialSaved = storedClassAssignments(partial.round(), main.id());
        assertThat(partialSaved.get("LopTruongID")).isEqualTo(partial.first());
        assertThat(partialSaved.get("GVCNID")).isEqualTo(main.advisor());

        var full = seed(false, OpenWindow.ACTIVE);
        var fullMain = full.classroom();
        long altAdvisorId = DrlDossierFixture.insert(jdbc,
                "INSERT dbo.can_bo(ma_cb,don_vi_nguon_id) VALUES (?,?)",
                DrlManagementWebFixture.code(), fullMain.faculty());
        long fullDeputyId = DrlDossierFixture.insert(jdbc,
                "INSERT dbo.can_bo(ma_cb,don_vi_nguon_id) VALUES (?,?)",
                DrlManagementWebFixture.code(), fullMain.faculty());
        candidateSource(full, List.of(eligible(full.first(), fullMain)));
        assignable(full);
        var fullStaff = staffFor(fullMain);
        var altAdvisor = new Staff(altAdvisorId, "CB-ALT2", "GVCN chỉ định 2", null, fullMain.faculty(),
                FacultyPosition.NONE, true, "199");
        var fullDeputy = new Staff(fullDeputyId, "CB-PTK2", "Phó trưởng khoa 2", null, fullMain.faculty(),
                FacultyPosition.PHO_TRUONG_KHOA, true, "199");
        when(STAFF.findServingStaffByUnitGroup(SNAPSHOT, "199"))
                .thenReturn(List.of(fullStaff.getFirst(), fullStaff.getLast(), altAdvisor, fullDeputy));
        when(STAFF.findAssignedHomeroomTeachers(SNAPSHOT, full.semester(), Set.of(fullMain.id())))
                .thenReturn(Map.of(fullMain.id(), List.of(fullStaff.getFirst())));
        when(STUDENTS.findAssignedClassLeaders(SNAPSHOT, full.semester(), Set.of(fullMain.id())))
                .thenReturn(Map.of(fullMain.id(), List.of(full.leader())));
        when(STUDENTS.findClassFacts(SNAPSHOT, full.semester(), List.of(full.first())))
                .thenReturn(List.of(leaderFacts(full.first(), fullMain)));
        clearInvocations(STUDENTS);

        var fullReq = command(students(full.first()));
        fullReq.withObjectProperty("classAssignments").putObject(Long.toString(fullMain.id()))
                .put("leaderStudentId", Long.toString(full.first()))
                .put("advisorStaffId", Long.toString(altAdvisorId));
        fullReq.withObjectProperty("facultyAssignments").putObject(Long.toString(fullMain.faculty()))
                .put("representativeStaffId", Long.toString(fullDeputyId));
        submit(actor, full.round(), UUID.randomUUID(), fullReq)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.addedCount").value(1));

        verify(STUDENTS, never()).findAssignedClassLeaders(eq(SNAPSHOT), eq(full.semester()), anySet());
        assertThat(storedRepresentative(full.round(), fullMain.faculty())).isEqualTo(fullDeputyId);
        var fullSaved = storedClassAssignments(full.round(), fullMain.id());
        assertThat(fullSaved.get("LopTruongID")).isEqualTo(full.first());
        assertThat(fullSaved.get("GVCNID")).isEqualTo(altAdvisorId);
    }

    @Test
    void openRoundStillRequiresAllThreeAssignmentsEvenWhenSourceHasUniqueDefaults() throws Exception {
        var fixture = seed(true, OpenWindow.ACTIVE);
        long actor = manager();
        var main = fixture.classroom();
        candidateSource(fixture, List.of(eligible(fixture.first(), main)));
        assignable(fixture);
        when(STAFF.findAssignedHomeroomTeachers(SNAPSHOT, fixture.semester(), Set.of(main.id())))
                .thenReturn(Map.of(main.id(), List.of(staffFor(main).getFirst())));
        when(STUDENTS.findAssignedClassLeaders(SNAPSHOT, fixture.semester(), Set.of(main.id())))
                .thenReturn(Map.of(main.id(), List.of(fixture.leader())));

        add(actor, fixture.round(), UUID.randomUUID(), students(fixture.first()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_ASSIGNMENT_REQUIRED"))
                .andExpect(jsonPath("$.errors[*].field", containsInAnyOrder(
                        "classAssignments." + main.id() + ".leaderStudentId",
                        "classAssignments." + main.id() + ".advisorStaffId",
                        "facultyAssignments." + main.faculty() + ".representativeStaffId")));
        assertThat(counts(fixture.round())).isEqualTo(Counts.EMPTY);
    }

    @Test
    void draftAdditionPreservesExistingNullAndAssignedScopesWhenAppendingMoreStudents() throws Exception {
        long actor = manager();
        var existingNull = seed(false, OpenWindow.ACTIVE);
        var nullMain = existingNull.classroom();
        long extraNullStudent = createStudent(nullMain);
        candidateSource(existingNull, List.of(
                eligible(existingNull.first(), nullMain),
                eligible(extraNullStudent, nullMain)));
        when(STAFF.findServingStaffByUnitGroup(SNAPSHOT, "199")).thenReturn(List.of());
        when(STAFF.findAssignedHomeroomTeachers(SNAPSHOT, existingNull.semester(), Set.of(nullMain.id())))
                .thenReturn(Map.of());
        when(STUDENTS.findAssignedClassLeaders(SNAPSHOT, existingNull.semester(), Set.of(nullMain.id())))
                .thenReturn(Map.of());

        add(actor, existingNull.round(), UUID.randomUUID(), students(existingNull.first()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.addedCount").value(1));
        assertThat(storedRepresentative(existingNull.round(), nullMain.faculty())).isNull();

        assignable(existingNull);
        when(STAFF.findAssignedHomeroomTeachers(SNAPSHOT, existingNull.semester(), Set.of(nullMain.id())))
                .thenReturn(Map.of(nullMain.id(), List.of(staffFor(nullMain).getFirst())));
        when(STUDENTS.findAssignedClassLeaders(SNAPSHOT, existingNull.semester(), Set.of(nullMain.id())))
                .thenReturn(Map.of(nullMain.id(), List.of(existingNull.leader())));
        add(actor, existingNull.round(), UUID.randomUUID(), students(extraNullStudent))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.addedCount").value(1));

        assertThat(storedRepresentative(existingNull.round(), nullMain.faculty())).isNull();
        var nullSaved = storedClassAssignments(existingNull.round(), nullMain.id());
        assertThat(nullSaved.get("LopTruongID")).isNull();
        assertThat(nullSaved.get("GVCNID")).isNull();
        assertThat(ballotStudents(existingNull.round()))
                .containsExactlyInAnyOrder(existingNull.first(), extraNullStudent);

        var existingAssigned = seed(false, OpenWindow.ACTIVE);
        var assignedMain = existingAssigned.classroom();
        long extraAssignedStudent = createStudent(assignedMain);
        long altAdvisorId = DrlDossierFixture.insert(jdbc,
                "INSERT dbo.can_bo(ma_cb,don_vi_nguon_id) VALUES (?,?)",
                DrlManagementWebFixture.code(), assignedMain.faculty());
        long deputyId = DrlDossierFixture.insert(jdbc,
                "INSERT dbo.can_bo(ma_cb,don_vi_nguon_id) VALUES (?,?)",
                DrlManagementWebFixture.code(), assignedMain.faculty());
        candidateSource(existingAssigned, List.of(
                eligible(existingAssigned.first(), assignedMain),
                eligible(extraAssignedStudent, assignedMain)));
        assignable(existingAssigned);
        var assignedStaff = staffFor(assignedMain);
        var altAdvisor = new Staff(altAdvisorId, "CB-A3", "GVCN cũ", null, assignedMain.faculty(),
                FacultyPosition.NONE, true, "199");
        var deputy = new Staff(deputyId, "CB-P3", "Phó khoa cũ", null, assignedMain.faculty(),
                FacultyPosition.PHO_TRUONG_KHOA, true, "199");
        when(STAFF.findServingStaffByUnitGroup(SNAPSHOT, "199"))
                .thenReturn(List.of(assignedStaff.getFirst(), assignedStaff.getLast(), altAdvisor, deputy));
        when(STAFF.findAssignedHomeroomTeachers(SNAPSHOT, existingAssigned.semester(), Set.of(assignedMain.id())))
                .thenReturn(Map.of(assignedMain.id(), List.of(assignedStaff.getFirst())));
        when(STUDENTS.findAssignedClassLeaders(SNAPSHOT, existingAssigned.semester(), Set.of(assignedMain.id())))
                .thenReturn(Map.of(assignedMain.id(), List.of(existingAssigned.leader())));
        when(STUDENTS.findClassFacts(SNAPSHOT, existingAssigned.semester(), List.of(existingAssigned.first())))
                .thenReturn(List.of(leaderFacts(existingAssigned.first(), assignedMain)));

        var initialReq = command(students(existingAssigned.first()));
        initialReq.withObjectProperty("classAssignments").putObject(Long.toString(assignedMain.id()))
                .put("leaderStudentId", Long.toString(existingAssigned.first()))
                .put("advisorStaffId", Long.toString(altAdvisorId));
        initialReq.withObjectProperty("facultyAssignments").putObject(Long.toString(assignedMain.faculty()))
                .put("representativeStaffId", Long.toString(deputyId));
        submit(actor, existingAssigned.round(), UUID.randomUUID(), initialReq)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.addedCount").value(1));

        add(actor, existingAssigned.round(), UUID.randomUUID(), students(extraAssignedStudent))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.addedCount").value(1));

        assertThat(storedRepresentative(existingAssigned.round(), assignedMain.faculty())).isEqualTo(deputyId);
        var assignedSaved = storedClassAssignments(existingAssigned.round(), assignedMain.id());
        assertThat(assignedSaved.get("LopTruongID")).isEqualTo(existingAssigned.first());
        assertThat(assignedSaved.get("GVCNID")).isEqualTo(altAdvisorId);
        assertThat(ballotStudents(existingAssigned.round()))
                .containsExactlyInAnyOrder(existingAssigned.first(), extraAssignedStudent);
    }

    @Test
    void draftAdditionRejectsInvalidExplicitAssignmentsWithoutFallingBackToSourceDefaults() throws Exception {
        var fixture = seed(false, OpenWindow.ACTIVE);
        long actor = manager();
        var main = fixture.classroom();
        candidateSource(fixture, List.of(eligible(fixture.first(), main)));
        assignable(fixture);
        when(STAFF.findAssignedHomeroomTeachers(SNAPSHOT, fixture.semester(), Set.of(main.id())))
                .thenReturn(Map.of(main.id(), List.of(staffFor(main).getFirst())));
        when(STUDENTS.findAssignedClassLeaders(SNAPSHOT, fixture.semester(), Set.of(main.id())))
                .thenReturn(Map.of(main.id(), List.of(fixture.leader())));

        var allInvalid = command(students(fixture.first()));
        allInvalid.withObjectProperty("classAssignments").putObject(Long.toString(main.id()))
                .put("leaderStudentId", Long.toString(fixture.otherLeader()))
                .put("advisorStaffId", Long.toString(Long.MAX_VALUE));
        allInvalid.withObjectProperty("facultyAssignments").putObject(Long.toString(main.faculty()))
                .put("representativeStaffId", Long.toString(main.advisor()));
        submit(actor, fixture.round(), UUID.randomUUID(), allInvalid)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_ASSIGNMENT_INVALID"))
                .andExpect(jsonPath("$.errors[*].field", containsInAnyOrder(
                        "classAssignments." + main.id() + ".leaderStudentId",
                        "classAssignments." + main.id() + ".advisorStaffId",
                        "facultyAssignments." + main.faculty() + ".representativeStaffId")));
        assertThat(counts(fixture.round())).isEqualTo(Counts.EMPTY);

        var partialInvalid = command(students(fixture.first()));
        partialInvalid.withObjectProperty("classAssignments").putObject(Long.toString(main.id()))
                .put("advisorStaffId", Long.toString(Long.MAX_VALUE));
        submit(actor, fixture.round(), UUID.randomUUID(), partialInvalid)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("DRL_ROSTER_ASSIGNMENT_INVALID"))
                .andExpect(jsonPath("$.errors[*].field", contains(
                        "classAssignments." + main.id() + ".advisorStaffId")));
        assertThat(counts(fixture.round())).isEqualTo(Counts.EMPTY);
    }

    @Test
    void draftAutoFillReplaysOriginalReceiptOfflineAndRejectsSameAutoFilledIdsSentExplicitly() throws Exception {
        var fixture = seed(false, OpenWindow.ACTIVE);
        long actor = manager();
        var main = fixture.classroom();
        candidateSource(fixture, List.of(eligible(fixture.first(), main)));
        assignable(fixture);
        when(STAFF.findAssignedHomeroomTeachers(SNAPSHOT, fixture.semester(), Set.of(main.id())))
                .thenReturn(Map.of(main.id(), List.of(staffFor(main).getFirst())));
        when(STUDENTS.findAssignedClassLeaders(SNAPSHOT, fixture.semester(), Set.of(main.id())))
                .thenReturn(Map.of(main.id(), List.of(fixture.leader())));
        clearInvocations(STAFF);

        UUID key = UUID.randomUUID();
        var selection = students(fixture.first());
        var original = add(actor, fixture.round(), key, selection)
                .andExpect(status().isOk())
                .andExpect(header().string(REPLAYED, "false"))
                .andExpect(jsonPath("$.addedCount").value(1))
                .andReturn().getResponse();
        verify(STAFF, times(1)).findServingStaffByUnitGroup(SNAPSHOT, "199");
        assertThat(storedRepresentative(fixture.round(), main.faculty())).isEqualTo(main.representative());
        var saved = storedClassAssignments(fixture.round(), main.id());
        assertThat(saved.get("LopTruongID")).isEqualTo(fixture.leader());
        assertThat(saved.get("GVCNID")).isEqualTo(main.advisor());

        requireGateFailure("SYNC_DATA_INCONSISTENT");
        var replayed = add(actor, fixture.round(), key, selection)
                .andExpect(status().isOk())
                .andExpect(header().string(REPLAYED, "true"));
        assertThat(body(replayed)).isEqualTo(body(original));
        assertThat(storedRepresentative(fixture.round(), main.faculty())).isEqualTo(main.representative());
        assertThat(storedClassAssignments(fixture.round(), main.id())).isEqualTo(saved);

        var explicitSameValues = command(selection);
        assign(explicitSameValues, main, fixture.leader());
        submit(actor, fixture.round(), key, explicitSameValues)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_KEY_REUSED"));
    }

    private static Long storedRepresentative(long roundId, long facultyId) {
        return jdbc.queryForObject("SELECT DaiDienKhoaID FROM dbo.RLKhoaDot WHERE DotID=? AND KhoaID=?",
                Long.class, roundId, facultyId);
    }

    private static Map<String, Object> storedClassAssignments(long roundId, long classId) {
        return jdbc.queryForMap("""
                SELECT l.LopTruongID, l.GVCNID FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                WHERE k.DotID=? AND l.LopID=?
                """, roundId, classId);
    }

}
