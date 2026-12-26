package pbl6.ctsv.drl.classroom;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;
import pbl6.ctsv.drl.fixture.DrlFormFixture;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.adjustment.DrlAdjustmentRepository;
import pbl6.ctsv.drl.repository.results.DrlResultRepository;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.form.DrlFormRepository;
import pbl6.ctsv.drl.service.classroom.DrlClassService;
import pbl6.ctsv.drl.repository.personal.DrlPersonalRepository;
import pbl6.ctsv.drl.service.personal.DrlPersonalService;
import pbl6.ctsv.drl.service.scoring.DrlScoring.CellInput;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource.StudentIdentity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.GVCN;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.LOP_TRUONG;
import static pbl6.ctsv.drl.fixture.DrlDossierFixture.insert;

/** Real service/repository/SQL/TX/audit with synthetic rows and only public Foundation ports mocked. */
@Tag("drl-sql")
class DrlClassSqlIT {
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();
    private static DataSource database;
    private static JdbcTemplate jdbc;
    private static JdbcTransactionManager transactions;
    private FoundationAuthzPort access;
    private StudentReferenceSource students;
    private StaffReferenceSource staff;
    private DrlClassService service;

    @BeforeAll
    static void start() throws Exception {
        database = DrlTestDatabase.migrateFresh();
        jdbc = new JdbcTemplate(database);
        transactions = new JdbcTransactionManager(database);
    }

    @BeforeEach
    void configurePorts() {
        access = mock(FoundationAuthzPort.class);
        students = mock(StudentReferenceSource.class);
        staff = mock(StaffReferenceSource.class);
        when(access.checkDynamic(any(), any(), anyString())).thenReturn(AuthorizationDecision.allow());
        when(students.studentIdentities(anySet())).thenReturn(Map.of());
        when(students.classIdentities(anySet())).thenReturn(Map.of());
        when(students.unitIdentities(anySet())).thenReturn(Map.of());
        when(students.semesterIdentities(anySet())).thenReturn(Map.of());
        when(staff.staffIdentities(anySet())).thenReturn(Map.of());
        service = new DrlClassService(new DrlClassRepository(jdbc), new DrlFormRepository(jdbc),
                transactions, access, students, staff);
    }

    @Test
    void beforeTheClassWindowTheOverviewExposesOnlyRosterAndSelfConfirmationProgress() {
        var data = DrlClassSqlFixture.create(jdbc, new TransactionTemplate(transactions), false);
        DrlClassSqlFixture.draft(jdbc, data, data.ballot(), "3", "4");
        DrlClassSqlFixture.confirm(jdbc, data, data.studentBallot(), "1", "2");

        JsonNode overview = tree(service.overview(data.leaderIdentity(), data.classRound()));

        assertThat(overview.path("studentCount").asInt()).isEqualTo(3);
        assertThat(overview.path("selfConfirmedCount").asInt()).isEqualTo(1);
        assertThat(overview.path("scoreVisible").asBoolean()).isFalse();
        assertThat(overview.path("classScoredCount").isNull()).isTrue();
        assertThat(overview.path("handover").isNull()).isTrue();
        assertThat(overview.path("expiredUnconfirmedCount").isNull()).isTrue();
        assertThat(overview.path("completedCount").isNull()).isTrue();
        assertThat(overview.path("blockerCount").isNull()).isTrue();
        assertThat(overview.path("lockOverviewAvailable").asBoolean()).isFalse();
        assertThat(overview.path("allowedActions")).isEmpty();
    }

    @Test
    void beforeTheClassWindowRosterFiltersAndDirectUrlsCannotRevealScores() {
        var data = fixture(false);
        DrlClassSqlFixture.draft(jdbc, data, data.ballot(), "3", "4");
        confirm(data, data.studentBallot(), "1", "2");
        JsonNode listed = tree(service.ballots(data.leaderIdentity(), data.classRound(), null, "ALL", 0, 20));
        assertThat(listed.path("items")).hasSize(3);
        for (JsonNode item : listed.path("items")) {
            for (String field : List.of("selfTotal", "classTotal", "lockedClassTotal", "lockedClassScoreSource",
                    "classScored", "classScoredAt")) {
                assertThat(item.path(field).isNull()).as(field).isTrue();
            }
            assertThat(item.path("blockingReasons")).isEmpty();
            assertThat(item.path("allowedActions")).isEmpty();
        }
        assertThat(tree(service.ballots(data.leaderIdentity(), data.classRound(), null, "WAITING_SELF", 0, 20))
                .path("page").path("totalElements").asInt()).isEqualTo(2);
        for (String filter : List.of("WAITING_CLASS", "CLASS_SAVED", "BLOCKING")) {
            rejects("ACTION_FORBIDDEN_IN_STATE", () -> service.ballots(data.leaderIdentity(), data.classRound(), null, filter, 0, 20));
        }
        rejects("ACTION_FORBIDDEN_IN_STATE", () -> service.detail(data.leaderIdentity(), data.classRound(), data.ballot()));
    }

    @Test
    void theLeadersOwnUnconfirmedDraftRemainsPrivateInBothClassListAndDetail() {
        var data = fixture(true);
        DrlClassSqlFixture.draft(jdbc, data, data.ballot(), "31", "42");

        JsonNode detail = detail(data, data.ballot());
        assertThat(detail.path("selfConfirmed").asBoolean()).isFalse();
        assertThat(detail.path("selfTotal").asText()).isEqualTo("0.0");
        assertThat(detail.path("classTotal").isNull()).isTrue();
        assertThat(detail.path("scores")).hasSize(2);
        for (JsonNode score : detail.path("scores")) {
            assertThat(score.path("selfScore").isNull()).isTrue();
            assertThat(score.path("classScore").isNull()).isTrue();
        }
        JsonNode list = tree(service.ballots(data.leaderIdentity(), data.classRound(), null, "WAITING_SELF", 0, 20));
        assertThat(list.path("page").path("totalElements").asInt()).isEqualTo(3);
        assertThat(list.toString()).doesNotContain("31.0", "42.0", "73.0");
        assertThat(stored(data.ballot(), "DiemCN")).containsExactly("31.0", "42.0");
    }

    @Test
    void wrongClassOrBallotIsHiddenBeforeMalformedPayloadAndEffectivePermission() {
        var data = fixture(true);
        when(access.checkDynamic(any(), any(), anyString())).thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
        rejects("RESOURCE_NOT_FOUND", () -> service.overview(data.leaderIdentity(), data.otherClassRound()));
        rejects("RESOURCE_NOT_FOUND", () -> service.detail(data.leaderIdentity(), data.classRound(), data.otherBallot()));
        rejects("RESOURCE_NOT_FOUND", () -> service.save(data.leaderIdentity(), data.classRound(), data.otherBallot(),
                () -> { throw new AssertionError("A foreign payload was read"); }));
        assertThat(ballotAudit(data.otherBallot())).isEmpty();
    }

    @Test
    void aDualRoleReaderUsesTheUnionOfAssignedRolesWhileDeniedLeaderReadDoesNotRemoveAdvisorRead() {
        var data = fixture(true);
        jdbc.update("UPDATE dbo.RLLopDot SET GVCNID=? WHERE ID=?", data.advisor(), data.otherClassRound());
        when(access.checkDynamic(LOP_TRUONG, DRL, "drl.class.read"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
        JsonNode result = tree(service.list(data.bothIdentity(), "ACTIVE", 0, 20));
        assertThat(result.path("page").path("totalElements").asInt()).isEqualTo(2);
        assertThat(result.path("items")).hasSize(2);
        for (JsonNode item : result.path("items")) {
            assertThat(item.path("readRoles").toString()).isEqualTo("[\"gvcn\"]");
            assertThat(item.has("semesterCode")).isTrue();
        }
        when(access.checkDynamic(LOP_TRUONG, DRL, "drl.class.read"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED));
        when(access.checkDynamic(GVCN, DRL, "drl.class.read"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED));
        rejects("PERMISSION_REVOKED_OR_CHANGED", () -> service.list(data.bothIdentity(), "ACTIVE", 0, 20));
    }

    @Test
    void profilesWithoutAnyOpenOrPublishedClassAssignmentCannotEnterTheClassList() {
        var data = fixture(true);
        long unassignedStaff = insert(jdbc, "INSERT dbo.can_bo(ma_cb) VALUES (CONVERT(nvarchar(36),NEWID()))");
        for (UserIdentity actor : List.of(data.studentIdentity(), new UserIdentity(data.advisorActor(), null, unassignedStaff))) {
            for (String lifecycle : List.of("ACTIVE", "HISTORY")) {
                assertThatThrownBy(() -> service.list(actor, lifecycle, 0, 20)).isInstanceOfSatisfying(DrlProblem.class, failure -> {
                    assertThat(failure.status().value()).isEqualTo(403);
                    assertThat(failure.errorCode()).isEqualTo("PERMISSION_DENIED");
                });
            }
        }
    }

    @Test
    void anAssignedHistoricalRoleCanReadAnEmptyActiveListWithoutLosingItsClassIdentity() {
        var data = fixture(true);
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            for (long classRound : List.of(data.classRound(), data.otherClassRound())) {
                DrlDossierFixture.closeClass(jdbc, classRound);
                DrlDossierFixture.pair(jdbc, classRound);
                DrlDossierFixture.complete(jdbc, classRound);
                jdbc.update("""
                        UPDATE dbo.RLLopDot SET NgayGuiKhoa=SYSDATETIMEOFFSET(),NgayKhoaKy=SYSDATETIMEOFFSET(),
                            NguoiXNCTSVID=?,NgayXNCTSV=SYSDATETIMEOFFSET() WHERE ID=?
                        """, data.actor(), classRound);
            }
            jdbc.update("UPDATE dbo.RLKhoaDot SET NgayGuiCTSV=SYSDATETIMEOFFSET() WHERE ID=?", data.facultyRound());
            jdbc.update("UPDATE dbo.RLDot SET TrangThai=2,PhienBanKetQuaCongBo=0 WHERE ID=?", data.round());
        });
        JsonNode active = tree(service.list(data.leaderIdentity(), "ACTIVE", 0, 20));
        assertThat(active.path("items")).isEmpty();
        assertThat(active.path("page").path("totalElements").asInt()).isZero();
        JsonNode history = tree(service.list(data.leaderIdentity(), "HISTORY", 0, 20));
        assertThat(history.path("items")).hasSize(1);
        assertThat(history.path("items").get(0).path("classRoundId").asText()).isEqualTo(Long.toString(data.classRound()));
        assertThat(history.path("items").get(0).path("roundStatus").asText()).isEqualTo("PUBLISHED");
        assertThat(history.path("items").get(0).path("allowedActions")).isEmpty();
    }

    @Test
    void anUnassignedAllowedAdvisorProfileCannotRescueAnAssignedButDeniedLeaderRole() {
        var data = fixture(true);
        jdbc.update("UPDATE dbo.RLLopDot SET GVCNID=NULL WHERE ID=?", data.classRound());
        when(access.checkDynamic(LOP_TRUONG, DRL, "drl.class.read"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED));
        rejects("PERMISSION_REVOKED_OR_CHANGED", () -> service.list(data.bothIdentity(), "ACTIVE", 0, 20));
        jdbc.update("UPDATE dbo.RLLopDot SET GVCNID=? WHERE ID=?", data.advisor(), data.classRound());
        JsonNode allowedUnion = tree(service.list(data.bothIdentity(), "ACTIVE", 0, 20));
        assertThat(allowedUnion.path("items")).hasSize(1);
        assertThat(allowedUnion.path("items").get(0).path("classRoundId").asText()).isEqualTo(Long.toString(data.classRound()));
    }

    @Test
    void anAssignedAdvisorCanReadButCannotSaveOrCloseEvenWhenThePublicPermissionPortAllowsTheAction() {
        var data = fixture(true);
        confirm(data, data.ballot(), "3", "4");
        assertThat(tree(service.detail(data.advisorIdentity(), data.classRound(), data.ballot()))
                .path("allowedActions")).isEmpty();
        rejects("PERMISSION_DENIED", () -> service.save(data.advisorIdentity(), data.classRound(), data.ballot(),
                () -> { throw new AssertionError("An advisor's write payload must not be read"); }));
        rejects("PERMISSION_DENIED", () -> service.close(data.advisorIdentity(), data.classRound(),
                () -> { throw new AssertionError("An advisor's close payload must not be read"); }));
        assertThat(stored(data.ballot(), "DiemLop")).containsExactly(null, null);
        assertThat(ballotAudit(data.ballot())).isEmpty();
        assertThat(classAudit(data.classRound())).isEmpty();
        assertThat(snapshotCount(data.classRound())).isZero();
    }

    @Test
    void deniedClassWritePermissionDoesNotRemoveAnAssignedLeadersIndependentReadPermission() {
        var data = fixture(true);
        confirm(data, data.ballot(), "3", "4");
        when(access.checkDynamic(LOP_TRUONG, DRL, "drl.class.manage"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED));
        JsonNode detail = detail(data, data.ballot());
        assertThat(detail.path("selfTotal").asText()).isEqualTo("7.0");
        assertThat(detail.path("allowedActions")).isEmpty();
        assertThat(tree(service.overview(data.leaderIdentity(), data.classRound()))
                .path("lockOverviewAvailable").asBoolean()).isFalse();
        rejects("PERMISSION_REVOKED_OR_CHANGED", () -> service.save(data.leaderIdentity(), data.classRound(), data.ballot(),
                () -> { throw new AssertionError("A denied write payload must not be read"); }));
        rejects("PERMISSION_REVOKED_OR_CHANGED", () -> service.close(data.leaderIdentity(), data.classRound(), () -> {}));
        assertThat(ballotAudit(data.ballot())).isEmpty();
        assertThat(classAudit(data.classRound())).isEmpty();
    }

    @Test
    void anAssignedDraftRoundIsAbsentFromListsAndHiddenBeforeDynamicPermissionOrPayloadChecks() {
        var data = DrlClassSqlFixture.createDraft(jdbc, new TransactionTemplate(transactions));
        for (String lifecycle : List.of("ACTIVE", "HISTORY")) {
            rejects("PERMISSION_DENIED", () -> service.list(data.leaderIdentity(), lifecycle, 0, 20));
        }
        when(access.checkDynamic(any(), any(), anyString()))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
        rejects("RESOURCE_NOT_FOUND", () -> service.overview(data.leaderIdentity(), data.classRound()));
        rejects("RESOURCE_NOT_FOUND", () -> service.ballots(data.leaderIdentity(), data.classRound(), null, "ALL", 0, 20));
        rejects("RESOURCE_NOT_FOUND", () -> service.detail(data.leaderIdentity(), data.classRound(), data.ballot()));
        rejects("RESOURCE_NOT_FOUND", () -> service.save(data.leaderIdentity(), data.classRound(), data.ballot(),
                () -> { throw new AssertionError("A hidden round's payload must not be read"); }));
        rejects("RESOURCE_NOT_FOUND", () -> service.close(data.leaderIdentity(), data.classRound(), () -> {}));
        assertThat(ballotAudit(data.ballot())).isEmpty();
        assertThat(classAudit(data.classRound())).isEmpty();
    }

    @Test
    void rosterSearchPagingAndStatusUseSourceLabelsAndActualConfirmationFlagsWithoutCountingDrafts() {
        var data = fixture(true);
        when(students.studentIdentities(anySet())).thenReturn(Map.of(
                data.leader(), new StudentIdentity(data.leader(), "0003", "Nguyễn Văn An", null),
                data.student(), new StudentIdentity(data.student(), "0001", "Trần Bình", null),
                data.untouchedStudent(), new StudentIdentity(data.untouchedStudent(), "0002", "Phạm An", null)));
        DrlClassSqlFixture.draft(jdbc, data, data.ballot(), "31", "42");
        confirm(data, data.studentBallot(), "1", "2");
        JsonNode page = tree(service.ballots(data.leaderIdentity(), data.classRound(), null, "ALL", 1, 1));
        assertThat(page.path("items")).hasSize(1);
        assertThat(page.path("items").get(0).path("studentCode").asText()).isEqualTo("0002");
        assertThat(page.path("page").path("totalElements").asInt()).isEqualTo(3);
        JsonNode byName = tree(service.ballots(data.leaderIdentity(), data.classRound(), "nguyen", "ALL", 0, 20));
        assertThat(byName.path("items")).hasSize(1);
        assertThat(byName.path("items").get(0).path("ballotId").asText()).isEqualTo(Long.toString(data.ballot()));
        JsonNode byCode = tree(service.ballots(data.leaderIdentity(), data.classRound(), "0001", "WAITING_CLASS", 0, 20));
        assertThat(byCode.path("items")).hasSize(1);
        assertThat(byCode.path("items").get(0).path("ballotId").asText()).isEqualTo(Long.toString(data.studentBallot()));
        assertThat(tree(service.ballots(data.leaderIdentity(), data.classRound(), null, "WAITING_SELF", 0, 20))
                .path("page").path("totalElements").asInt()).isEqualTo(2);
        service.save(data.leaderIdentity(), data.classRound(), data.studentBallot(), () -> data.scores("4", "5"));
        JsonNode saved = tree(service.ballots(data.leaderIdentity(), data.classRound(), null, "CLASS_SAVED", 0, 20));
        assertThat(saved.path("items")).hasSize(1);
        assertThat(saved.path("items").get(0).path("classTotal").asText()).isEqualTo("9.0");
        assertThat(tree(service.ballots(data.leaderIdentity(), data.classRound(), null, "WAITING_CLASS", 0, 20))
                .path("items")).isEmpty();
        assertThat(detail(data, data.ballot()).path("selfConfirmed").asBoolean()).isFalse();
        assertThat(stored(data.ballot(), "DiemCN")).containsExactly("31.0", "42.0");
    }

    @Test
    void confirmedSelfScoresAreComparisonDataUntilAClassSaveActuallyOccurs() {
        var data = fixture(true);
        confirm(data, data.ballot(), "3", "4");
        JsonNode leader = detail(data, data.ballot());
        JsonNode advisor = tree(service.detail(data.advisorIdentity(), data.classRound(), data.ballot()));
        assertThat(leader.path("selfTotal").asText()).isEqualTo("7.0");
        assertThat(leader.path("classScored").asBoolean()).isFalse();
        assertThat(leader.path("classTotal").isNull()).isTrue();
        assertThat(leader.path("allowedActions").toString()).isEqualTo("[\"update\"]");
        assertThat(advisor.path("allowedActions")).isEmpty();
        for (JsonNode score : advisor.path("scores")) {
            assertThat(score.path("selfScore").isTextual()).isTrue();
            assertThat(score.path("classScore").isNull()).isTrue();
        }
        assertThat(stored(data.ballot(), "DiemLop")).containsExactly(null, null);
        assertThat(ballotAudit(data.ballot())).isEmpty();
    }

    @Test
    void resultViewPreservesTheLegacyClassTotalWhenTheSnapshotIsNull() {
        var data = fixture(true);
        confirm(data, data.ballot(), "3", "4");
        service.save(data.leaderIdentity(), data.classRound(), data.ballot(), () -> data.scores("45", "26.5"));

        // The pre-lock row has the same score columns as a pre-V105 ballot, without bypassing closure triggers.
        var result = new DrlResultRepository(jdbc).require(data.classRound(), data.ballot());
        assertThat(result.classTotal()).isEqualTo("71.5");
        assertThat(result.locked()).isNull();
        assertThat(result.source()).isNull();
        assertThat(result.score()).isEqualTo("71.5");
    }

    @Test
    void personalAndClassListsAndDetailsKeepZeroAdjustmentSeparateFromTheLockedClassScore() {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            status.setRollbackOnly();
            var data = DrlDossierFixture.createWithSixRatings(jdbc);
            long student = jdbc.queryForObject("SELECT SinhVienID FROM dbo.RLPhieu WHERE ID=?", Long.class, data.first());
            long user = insert(jdbc, "INSERT dbo.nguoi_dung(ho_ten) VALUES (N'Synthetic leader')");
            var leader = new UserIdentity(user, student, null);
            jdbc.update("UPDATE dbo.RLLopDot SET LopTruongID=? WHERE ID=?", student, data.root());
            jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", data.round());
            jdbc.update("INSERT dbo.RLPhieuDiemCT(PhieuID,BieuMauCTID,DiemCN) VALUES (?,?,75)",
                    data.first(), data.criterion());
            jdbc.update("UPDATE dbo.RLPhieu SET XacNhanSV=1,NgayXNSV=SYSDATETIMEOFFSET() WHERE ID=?", data.first());
            service.save(leader, data.root(), data.first(), () ->
                    List.of(new CellInput(Long.toString(data.criterion()), "70")));
            service.close(leader, data.root(), () -> {});
            DrlDossierFixture.pair(jdbc, data.root());
            DrlDossierFixture.complete(jdbc, data.root());
            jdbc.update("UPDATE dbo.RLLopDot SET NgayGuiKhoa=SYSDATETIMEOFFSET(),NgayKhoaKy=SYSDATETIMEOFFSET() WHERE ID=?",
                    data.root());
            long file = insert(jdbc, """
                    INSERT dbo.tep_dinh_kem(ten_tep,kieu_noi_dung,trang_thai_luu_tru,sha256,pham_vi_hien_thi)
                    VALUES (N'proposal.pdf',N'application/pdf',N'available',?,N'module:drl')
                    """, DrlDossierFixture.HASH);
            long form = jdbc.queryForObject("SELECT BieuMauID FROM dbo.RLDot WHERE ID=?", Long.class, data.round());
            var change = new DrlAdjustmentRepository.Change(data.first(), form, 1, "70.0", "0.0", "65", "0",
                    "Điều chỉnh về 0", file, user, UUID.randomUUID(), DrlDossierFixture.HASH, false);
            new DrlAdjustmentRepository(jdbc).append(data.round(), change);

            var personal = new DrlPersonalService(new DrlPersonalRepository(jdbc), new DrlFormRepository(jdbc),
                    transactions, access, students);
            var own = personal.detail(leader, data.first()).ballot();
            assertThat(personal.list(leader, "ACTIVE", 0, 20).items()).containsExactly(own);
            assertThat(own.officeTotal()).isEqualTo("0.0");
            assertThat(own.finalScore()).isEqualTo("0.0");
            assertThat(own.classTotal()).isEqualTo("70.0");
            assertThat(own.adjustmentReason()).isEqualTo("Điều chỉnh về 0");
            assertThat(own.adjustedAt()).isNotNull();
            assertThat(own.published()).isFalse();
            assertThat(tree(own).has("supportingFileId")).isFalse();

            var item = service.detail(leader, data.root(), data.first()).ballot();
            assertThat(service.ballots(leader, data.root(), null, "ALL", 0, 20).items()).contains(item);
            assertThat(item.officeTotal()).isEqualTo("0.0");
            assertThat(item.finalScore()).isEqualTo("0.0");
            assertThat(item.lockedClassTotal()).isEqualTo("70.0");
            assertThat(item.classRating()).isEqualTo("Khá");
            assertThat(item.finalRating()).isEqualTo("Kém");
            assertThat(item.published()).isFalse();
            assertThat(tree(item).has("supportingFileId")).isFalse();
            assertThat(tree(item).has("adjustmentReason")).isFalse();
        });
    }

    @Test
    void classSaveNormalizesItsWholeColumnPreservesSelfScoresAndMakesThePersonalTotalVisible() {
        var data = fixture(true);
        confirm(data, data.ballot(), "3", "4");
        service.save(data.leaderIdentity(), data.classRound(), data.ballot(), () -> data.scores("2.35", null));

        JsonNode detail = detail(data, data.ballot());
        assertThat(detail.path("classScored").asBoolean()).isTrue();
        assertThat(detail.path("classScoredAt").isTextual()).isTrue();
        assertThat(detail.path("classTotal").asText()).isEqualTo("2.4");
        assertThat(stored(data.ballot(), "DiemLop")).containsExactly("2.4", "0.0");
        assertThat(stored(data.ballot(), "DiemCN")).containsExactly("3.0", "4.0");
        assertThat(ballotAudit(data.ballot())).containsExactly("DRL_CLASS_SCORE_SAVED");
        assertThat(jdbc.queryForObject("SELECT nguoi_dung_id FROM dbo.nhat_ky_thao_tac WHERE loai_doi_tuong=N'RLPhieu' AND doi_tuong_id=?",
                Long.class, Long.toString(data.ballot()))).isEqualTo(data.actor());
        var personal = new DrlPersonalService(new DrlPersonalRepository(jdbc), new DrlFormRepository(jdbc), transactions, access, students);
        JsonNode own = tree(personal.detail(data.leaderIdentity(), data.ballot()));
        assertThat(own.path("classTotal").asText()).isEqualTo("2.4");
        assertThat(own.path("lockedClassTotal").isNull()).isTrue();
        JsonNode ownList = tree(personal.list(data.leaderIdentity(), "ACTIVE", 0, 20));
        assertThat(ownList.path("items")).hasSize(1);
        assertThat(ownList.path("items").get(0).path("classTotal").asText()).isEqualTo("2.4");
        var roster = service.ballots(data.advisorIdentity(), data.classRound(), null, "CLASS_SAVED", 0, 20);
        assertThat(roster.items()).singleElement().satisfies(item -> {
            assertThat(item.classTotal()).isEqualTo("2.4");
            assertThat(item.classScoredAt()).isEqualTo(detail.path("classScoredAt").asText());
        });
        service.close(data.leaderIdentity(), data.classRound(), () -> {});
        assertThat(detail(data, data.ballot()).path("lockedClassTotal").asText()).isEqualTo("2.4");
        assertThat(personal.detail(data.leaderIdentity(), data.ballot()).ballot().lockedClassTotal()).isEqualTo("2.4");
    }

    @Test
    void aSavedZeroIsAClassAssessmentAndRedistributionDoesNotExceedAnIntermediateCap() {
        var data = fixture(true);
        confirm(data, data.ballot(), "3", "4");
        service.save(data.leaderIdentity(), data.classRound(), data.ballot(), () -> data.scores(null, null));
        assertThat(detail(data, data.ballot()).path("classScored").asBoolean()).isTrue();
        assertThat(detail(data, data.ballot()).path("classTotal").asText()).isEqualTo("0.0");
        service.save(data.leaderIdentity(), data.classRound(), data.ballot(), () -> data.scores("60", "40"));
        service.save(data.leaderIdentity(), data.classRound(), data.ballot(), () -> data.scores("40", "60"));
        assertThat(stored(data.ballot(), "DiemLop")).containsExactly("40.0", "60.0");
        assertThat(detail(data, data.ballot()).path("classTotal").asText()).isEqualTo("100.0");
        assertThat(stored(data.ballot(), "DiemCN")).containsExactly("3.0", "4.0");
    }

    @Test
    void invalidClassScoresNeverPartiallyReplaceTheLastSavedClassColumn() {
        var data = fixture(true);
        confirm(data, data.ballot(), "3", "4");
        service.save(data.leaderIdentity(), data.classRound(), data.ballot(), () -> data.scores("40", "60"));
        for (List<CellInput> scores : List.of(data.scores("2.300", "0"), data.scores("100.04", "0"),
                List.of(new CellInput(Long.toString(data.firstCriterion()), "1")),
                List.of(new CellInput(Long.toString(data.firstCriterion()), "1"), new CellInput(Long.toString(data.guidance()), "2")))) {
            rejects("DRL_SCORE_DETAIL_INVALID", () -> service.save(data.leaderIdentity(), data.classRound(), data.ballot(), () -> scores));
        }
        rejects("DRL_SCORE_TOTAL_EXCEEDED", () -> service.save(data.leaderIdentity(), data.classRound(), data.ballot(), () -> data.scores("60", "60")));
        assertThat(stored(data.ballot(), "DiemLop")).containsExactly("40.0", "60.0");
        assertThat(ballotAudit(data.ballot())).containsExactly("DRL_CLASS_SCORE_SAVED");
    }

    @Test
    void unconfirmedStudentsCannotBeSavedAndTheRejectionDoesNotReadTheirPayload() {
        var data = fixture(true);
        DrlClassSqlFixture.draft(jdbc, data, data.ballot(), "3", "4");
        rejects("DRL_STUDENT_NOT_CONFIRMED", () -> service.save(data.leaderIdentity(), data.classRound(), data.ballot(),
                () -> { throw new AssertionError("Unconfirmed payload should not be read"); }));
        assertThat(stored(data.ballot(), "DiemLop")).containsExactly(null, null);
        assertThat(ballotAudit(data.ballot())).isEmpty();
    }

    @Test
    void aClassSaveAuditFailureRollsBackItsScoresFlagAndTimestamp() {
        var data = fixture(true);
        confirm(data, data.ballot(), "3", "4");
        var missingActor = new UserIdentity(-1, data.leader(), null);
        assertThatThrownBy(() -> service.save(missingActor, data.classRound(), data.ballot(), () -> data.scores("2.35", null)))
                .isInstanceOf(RuntimeException.class).hasStackTraceContaining("fk_nhat_ky_thao_tac_nguoi_dung_id");
        assertThat(stored(data.ballot(), "DiemLop")).containsExactly(null, null);
        assertThat(detail(data, data.ballot()).path("classScored").asBoolean()).isFalse();
        assertThat(detail(data, data.ballot()).path("classScoredAt").isNull()).isTrue();
        assertThat(ballotAudit(data.ballot())).isEmpty();
    }

    @Test
    void closureWritesEverySnapshotAndPreservesBothRealZeroSourcesAndPrivateDrafts() {
        var data = fixture(true);
        confirm(data, data.ballot(), "3", "4");
        service.save(data.leaderIdentity(), data.classRound(), data.ballot(), () -> data.scores(null, null));
        DrlClassSqlFixture.draft(jdbc, data, data.studentBallot(), "31", "42");
        service.close(data.leaderIdentity(), data.classRound(), () -> {});

        JsonNode overview = tree(service.overview(data.leaderIdentity(), data.classRound()));
        assertThat(overview.path("classLockedAt").isTextual()).isTrue();
        assertThat(overview.path("classScoredCount").asInt()).isEqualTo(1);
        assertThat(overview.path("handover").path("leaderMinutes").isNull()).isTrue();
        assertThat(overview.path("handover").path("leaderSummary").isNull()).isTrue();
        assertThat(overview.path("completedCount").asInt()).isEqualTo(3);
        assertThat(overview.path("blockerCount").asInt()).isZero();
        assertThat(overview.path("allowedActions")).isEmpty();
        JsonNode assessed = detail(data, data.ballot());
        assertThat(assessed.path("lockedClassTotal").asText()).isEqualTo("0.0");
        assertThat(assessed.path("lockedClassScoreSource").asText()).isEqualTo("LT_CHAM");
        JsonNode skipped = detail(data, data.studentBallot());
        assertThat(skipped.path("lockedClassTotal").asText()).isEqualTo("0.0");
        assertThat(skipped.path("lockedClassScoreSource").asText()).isEqualTo("KHONG_TU_DANH_GIA");
        assertThat(skipped.path("selfConfirmed").asBoolean()).isFalse();
        assertThat(skipped.path("classScored").asBoolean()).isFalse();
        assertThat(skipped.path("selfConfirmedAt").isNull()).isTrue();
        assertThat(skipped.path("classScoredAt").isNull()).isTrue();
        assertThat(stored(data.studentBallot(), "DiemCN")).containsExactly("31.0", "42.0");
        assertThat(stored(data.studentBallot(), "DiemLop")).containsExactly(null, null);
        assertThat(stored(data.untouchedBallot(), "DiemCN")).isEmpty();
        assertThat(classAudit(data.classRound())).containsExactly("RL_CHOT_LOP");
        assertThat(jdbc.queryForObject("SELECT nguoi_dung_id FROM dbo.nhat_ky_thao_tac WHERE loai_doi_tuong=N'RLLopDot' AND doi_tuong_id=?",
                Long.class, Long.toString(data.classRound()))).isEqualTo(data.actor());
        var personal = new DrlPersonalService(new DrlPersonalRepository(jdbc), new DrlFormRepository(jdbc), transactions, access, students);
        JsonNode ownAssessed = tree(personal.detail(data.leaderIdentity(), data.ballot()));
        assertThat(ownAssessed.path("classTotal").asText()).isEqualTo("0.0");
        assertThat(ownAssessed.path("lockedClassScoreSource").asText()).isEqualTo("LT_CHAM");
        JsonNode ownSkipped = tree(personal.detail(data.studentIdentity(), data.studentBallot()));
        assertThat(ownSkipped.path("classTotal").asText()).isEqualTo("0.0");
        assertThat(ownSkipped.path("lockedClassTotal").asText()).isEqualTo("0.0");
        assertThat(ownSkipped.path("lockedClassScoreSource").asText()).isEqualTo("KHONG_TU_DANH_GIA");
        assertThat(ownSkipped.path("selfConfirmed").asBoolean()).isFalse();
        assertThat(ownSkipped.path("draftTotal").asText()).isEqualTo("73.0");
        JsonNode ownSkippedList = tree(personal.list(data.studentIdentity(), "ACTIVE", 0, 20));
        assertThat(ownSkippedList.path("items")).hasSize(1);
        assertThat(ownSkippedList.path("items").get(0).path("classTotal").asText()).isEqualTo("0.0");
        rejects("DRL_CLASS_RESULT_LOCKED", () -> service.close(data.leaderIdentity(), data.classRound(), () -> {}));
        rejects("DRL_CLASS_RESULT_LOCKED", () -> service.save(data.leaderIdentity(), data.classRound(), data.ballot(), () -> data.scores("1", "1")));
        assertThat(classAudit(data.classRound())).hasSize(1);
    }

    @Test
    void closureBlockersUseTheWholeClassWhileTheBlockerListUsesPaging() {
        var data = fixture(true);
        confirm(data, data.ballot(), "3", "4");
        jdbc.update("UPDATE dbo.RLPhieu SET HanGiaHanSV=DATEADD(hour,4,SYSDATETIMEOFFSET()) WHERE ID=?", data.studentBallot());
        JsonNode overview = tree(service.overview(data.leaderIdentity(), data.classRound()));
        assertThat(overview.path("lockOverviewAvailable").asBoolean()).isTrue();
        assertThat(overview.path("blockerCount").asInt()).isEqualTo(2);
        assertThat(overview.path("allowedActions")).isEmpty();
        JsonNode page = tree(service.ballots(data.leaderIdentity(), data.classRound(), null, "BLOCKING", 0, 1));
        assertThat(page.path("items")).hasSize(1);
        assertThat(page.path("page").path("totalElements").asInt()).isEqualTo(2);
        rejects("DRL_CLASS_LOCK_NOT_READY", () -> service.close(data.leaderIdentity(), data.classRound(), () -> {}));
        assertThat(classAudit(data.classRound())).isEmpty();
        assertThat(snapshotCount(data.classRound())).isZero();
    }

    @Test
    void aFlagWithMissingClassCellsIsAnInvalidBlockerAndNeverBecomesZeroAtClosure() {
        var data = fixture(true);
        confirm(data, data.ballot(), "3", "4");
        jdbc.update("UPDATE dbo.RLPhieu SET XacNhanLop=1,NgayXNLop=SYSDATETIMEOFFSET() WHERE ID=?", data.ballot());
        JsonNode blockers = tree(service.ballots(data.leaderIdentity(), data.classRound(), null, "BLOCKING", 0, 20));
        assertThat(blockers.path("items")).hasSize(1);
        assertThat(blockers.path("items").get(0).path("blockingReasons").toString()).contains("CLASS_SCORE_INVALID");
        rejects("DRL_CLASS_LOCK_NOT_READY", () -> service.close(data.leaderIdentity(), data.classRound(), () -> {}));
        assertThat(snapshotCount(data.classRound())).isZero();
    }

    @Test
    void closureAfterTheClassDeadlineIsAllowedButScoreEditingRemainsClosed() {
        var data = DrlClassSqlFixture.create(jdbc, new TransactionTemplate(transactions), true, null, true);
        confirm(data, data.ballot(), "3", "4");
        jdbc.update("UPDATE dbo.RLPhieuDiemCT SET DiemLop=CASE WHEN BieuMauCTID=? THEN 2 ELSE 3 END WHERE PhieuID=?",
                data.firstCriterion(), data.ballot());
        jdbc.update("UPDATE dbo.RLPhieu SET XacNhanLop=1,NgayXNLop=DATEADD(second,-2,SYSDATETIMEOFFSET()) WHERE ID=?", data.ballot());
        rejects("ACTION_FORBIDDEN_IN_STATE", () -> service.save(data.leaderIdentity(), data.classRound(), data.ballot(), () -> data.scores("1", "1")));
        service.close(data.leaderIdentity(), data.classRound(), () -> {});
        assertThat(detail(data, data.ballot()).path("lockedClassTotal").asText()).isEqualTo("5.0");
        assertThat(classAudit(data.classRound())).containsExactly("RL_CHOT_LOP");
    }

    @Test
    void aClosureAuditFailureRestoresAllSnapshotsAndTheClassMarker() {
        var data = fixture(true);
        confirm(data, data.ballot(), "3", "4");
        service.save(data.leaderIdentity(), data.classRound(), data.ballot(), () -> data.scores("2", "3"));
        assertThatThrownBy(() -> service.close(new UserIdentity(-1, data.leader(), null), data.classRound(), () -> {}))
                .isInstanceOf(RuntimeException.class).hasStackTraceContaining("fk_nhat_ky_thao_tac_nguoi_dung_id");
        assertThat(snapshotCount(data.classRound())).isZero();
        assertThat(tree(service.overview(data.leaderIdentity(), data.classRound())).path("classLockedAt").isNull()).isTrue();
        assertThat(classAudit(data.classRound())).isEmpty();
        assertThat(stored(data.ballot(), "DiemLop")).containsExactly("2.0", "3.0");
    }

    @Test
    void thePinnedLegacyCeilingRejectsRoundingAboveTheOriginalClassCap() {
        long legacy = new TransactionTemplate(transactions).execute(tx -> DrlFormFixture.legacyFormWithCeiling(jdbc, "2.35"));
        var data = DrlClassSqlFixture.create(jdbc, new TransactionTemplate(transactions), true, legacy);
        confirm(data, data.ballot(), "2.3", null);
        service.save(data.leaderIdentity(), data.classRound(), data.ballot(), () -> List.of(new CellInput(Long.toString(data.firstCriterion()), "2.3")));
        rejects("DRL_SCORE_DETAIL_INVALID", () -> service.save(data.leaderIdentity(), data.classRound(), data.ballot(),
                () -> List.of(new CellInput(Long.toString(data.firstCriterion()), "2.35"))));
        assertThat(stored(data.ballot(), "DiemLop")).containsExactly("2.3");
        assertThat(ballotAudit(data.ballot())).hasSize(1);
    }

    private DrlClassSqlFixture.Data fixture(boolean classStarted) {
        return DrlClassSqlFixture.create(jdbc, new TransactionTemplate(transactions), classStarted);
    }

    private static void confirm(DrlClassSqlFixture.Data data, long ballot, String first, String second) {
        new TransactionTemplate(transactions).executeWithoutResult(tx -> DrlClassSqlFixture.confirm(jdbc, data, ballot, first, second));
    }

    private JsonNode detail(DrlClassSqlFixture.Data data, long ballot) {
        return tree(service.detail(data.leaderIdentity(), data.classRound(), ballot));
    }

    private static int snapshotCount(long classRound) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLPhieu WHERE LopDotID=? AND TongDiemLopChot IS NOT NULL", Integer.class, classRound);
    }

    private static List<String> stored(long ballot, String column) {
        if (!List.of("DiemCN", "DiemLop").contains(column)) {
            throw new IllegalArgumentException("Unexpected score column");
        }
        return jdbc.query("SELECT " + column + " FROM dbo.RLPhieuDiemCT WHERE PhieuID=? ORDER BY BieuMauCTID",
                (row, index) -> {
                    BigDecimal value = row.getBigDecimal(1);
                    return value == null ? null : value.setScale(1).toPlainString();
                }, ballot);
    }

    private static List<String> ballotAudit(long ballot) {
        return audit("RLPhieu", ballot);
    }

    private static List<String> classAudit(long classRound) {
        return audit("RLLopDot", classRound);
    }

    private static List<String> audit(String type, long id) {
        return jdbc.queryForList("SELECT hanh_dong FROM dbo.nhat_ky_thao_tac WHERE loai_doi_tuong=? AND doi_tuong_id=? ORDER BY id",
                String.class, type, Long.toString(id));
    }

    private static void rejects(String code, Runnable operation) {
        assertThatThrownBy(operation::run).isInstanceOfSatisfying(DrlProblem.class,
                failure -> assertThat(failure.errorCode()).isEqualTo(code));
    }

    private static JsonNode tree(Object value) {
        return JSON.valueToTree(value);
    }
}
