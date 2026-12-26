package pbl6.ctsv.drl.service.classroom;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Criterion;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Detail;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Group;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Rating;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository.AssignmentRoles;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository.Ballot;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository.Cell;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository.Classroom;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository.Snapshot;
import pbl6.ctsv.drl.repository.form.DrlFormRepository;
import pbl6.ctsv.drl.service.scoring.DrlScoring.CellInput;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.LOP_TRUONG;

class DrlClassServiceTest {
    static final Instant NOW = Instant.parse("2026-12-21T10:00:00Z");
    static final UserIdentity LEADER = new UserIdentity(11, 21L, null);
    private DrlClassRepository store;
    private DrlFormRepository forms;
    private FoundationAuthzPort authz;
    private DrlClassService service;
    private StudentReferenceSource students;
    private StaffReferenceSource staff;

    @BeforeEach
    void setup() {
        store = mock(DrlClassRepository.class);
        forms = mock(DrlFormRepository.class);
        authz = mock(FoundationAuthzPort.class);
        var transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        when(authz.checkDynamic(any(), eq(DRL), anyString())).thenReturn(AuthorizationDecision.allow());
        when(store.find(31)).thenReturn(Optional.of(classroom(NOW.minusSeconds(10), null)));
        when(store.assignedRoles(21L, null)).thenReturn(new AssignmentRoles(true, false));
        when(store.serverTime()).thenReturn(NOW);
        when(store.ballots(31)).thenReturn(List.of(ballot(false, false)));
        when(store.findBallot(31, 41)).thenReturn(Optional.of(ballot(false, false)));
        when(store.cells(31)).thenReturn(List.of());
        when(forms.load(71)).thenReturn(form());
        students = mock(StudentReferenceSource.class);
        staff = mock(StaffReferenceSource.class);
        service = new DrlClassService(store, forms, transactions, authz, students, staff);
    }

    @Test
    void beforeClassStartTheOverviewDoesNotReadScoresOrRevealClassProgress() {
        when(store.find(31)).thenReturn(Optional.of(classroom(NOW.plusSeconds(1), null)));
        var result = service.overview(LEADER, 31);
        assertThat(result.readRoles()).containsExactly("lop_truong");
        assertThat(result.handover()).isNull();
        assertThat(result.scoreVisible()).isFalse();
        assertThat(result.classScoredCount()).isNull();
        assertThat(result.blockerCount()).isNull();
        assertThat(result.studentCount()).isEqualTo(1);
        verify(store, never()).cells(anyLong());
        verify(store, never()).scoredRoster(anyLong());
    }

    @Test
    void foreignClassAndBallotAreHiddenBeforePermissionAndPayload() {
        assertThatThrownBy(() -> service.overview(new UserIdentity(12, 22L, null), 31)).isInstanceOfSatisfying(DrlProblem.class,
                error -> assertThat(error.errorCode()).isEqualTo("RESOURCE_NOT_FOUND"));
        assertThatThrownBy(() -> service.save(LEADER, 31, 999, () -> {
            throw new AssertionError("body read");
        })).isInstanceOfSatisfying(DrlProblem.class,
                error -> assertThat(error.errorCode()).isEqualTo("RESOURCE_NOT_FOUND"));
        verifyNoInteractions(authz);
    }

    @Test
    void unconfirmedSelfScoresRemainHiddenEvenOnTheLeadersOwnRow() {
        when(store.scoredRoster(31)).thenReturn(List.of(ballot(false, false)));
        when(store.ballotCells(31, 41)).thenReturn(List.of(new Cell(41, "101", "5.0", null)));
        var result = service.detail(LEADER, 31, 41);
        assertThat(result.scores().getFirst().selfScore()).isNull();
        assertThat(result.ballot().selfTotal()).isEqualTo("0.0");
        assertThat(result.ballot().allowedActions()).isEmpty();
        verify(store, never()).cells(31);
    }

    @Test
    void classSaveRechecksPermissionAfterWaiting() {
        when(store.ballots(31)).thenReturn(List.of(ballot(true, false)));
        when(store.findBallot(31, 41)).thenReturn(Optional.of(ballot(true, false)));
        when(authz.checkDynamic(LOP_TRUONG, DRL, "drl.class.manage")).thenReturn(AuthorizationDecision.allow(),
                AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED));
        assertThatThrownBy(() -> service.save(LEADER, 31, 41, () -> List.of(new CellInput("101", "2.35"))))
                .isInstanceOfSatisfying(DrlProblem.class,
                        error -> assertThat(error.authzAction()).isEqualTo("RELOAD_CAPABILITIES"));
        verify(store, never()).save(anyLong(), any(), any(), any());
    }

    @Test
    void closingExpiredUnconfirmedBallotsWritesOnlySnapshotsWithTheCorrectSource() {
        service.close(LEADER, 31, () -> {});
        verify(store).close(eq(11L), any(), eq(List.of(new Snapshot(41, "0.0", "KHONG_TU_DANH_GIA"))), eq(NOW));
        verifyNoInteractions(students, staff);
        verify(store, never()).save(anyLong(), any(), any(), any());
    }

    @Test
    void confirmedBallotWithMissingClassDetailsBlocksClosureAndIsNotConvertedToZero() {
        when(store.ballots(31)).thenReturn(List.of(ballot(true, true)));
        assertThatThrownBy(() -> service.close(LEADER, 31, () -> {})).isInstanceOfSatisfying(DrlProblem.class,
                error -> assertThat(error.errorCode()).isEqualTo("DRL_CLASS_LOCK_NOT_READY"));
        verify(store, never()).close(anyLong(), any(), anyList(), any());
    }

    @Test
    void assignedListRechecksReadPermissionAfterLoadingTheProjection() {
        when(store.assigned(21L, null, true, false, RoundStatus.OPEN))
                .thenReturn(List.of(classroom(NOW.minusSeconds(10), null)));
        when(authz.checkDynamic(LOP_TRUONG, DRL, "drl.class.read")).thenReturn(AuthorizationDecision.allow(),
                AuthorizationDecision.allow(), AuthorizationDecision.allow(),
                AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED));
        assertThatThrownBy(() -> service.list(LEADER, "ACTIVE", 0, 20)).isInstanceOfSatisfying(DrlProblem.class,
                error -> assertThat(error.errorCode()).isEqualTo("PERMISSION_REVOKED_OR_CHANGED"));
    }

    @Test
    void anAssignmentRemovedAfterTheListQueryDoesNotExposeTheStaleClass() {
        when(store.assigned(21L, null, true, false, RoundStatus.OPEN))
                .thenReturn(List.of(classroom(NOW.minusSeconds(10), null)));
        when(store.find(31)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.list(LEADER, "ACTIVE", 0, 20)).isInstanceOfSatisfying(DrlProblem.class,
                error -> assertThat(error.errorCode()).isEqualTo("RESOURCE_NOT_FOUND"));
    }

    @Test
    void closeUsesTheSameSqlTimeForDeadlineEligibilityAndTheStoredClassMarker() {
        var row = classroom(NOW.minusSeconds(10), null);
        when(store.find(31)).thenReturn(Optional.of(row));
        when(store.ballots(31)).thenReturn(List.of(new Ballot(41, 31, 21, false, null, NOW.plusSeconds(1),
                false, null, null, null, null, null, null, null, null)));
        when(store.serverTime()).thenReturn(NOW, NOW, NOW.plusSeconds(2));
        service.close(LEADER, 31, () -> {});
        verify(store).close(eq(11L), eq(row), eq(List.of(new Snapshot(41, "0.0", "KHONG_TU_DANH_GIA"))),
                eq(NOW.plusSeconds(2)));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"0", "0.00", "11.0"})
    void invalidSavedClassScoreBlocksClosureWithoutWritingSnapshots(String score) {
        when(store.ballots(31)).thenReturn(List.of(ballot(true, true)));
        when(store.cells(31)).thenReturn(List.of(new Cell(41, "101", "5.0", score)));

        assertThatThrownBy(() -> service.close(LEADER, 31, () -> {}))
                .isInstanceOfSatisfying(DrlProblem.class,
                        error -> assertThat(error.errorCode()).isEqualTo("DRL_CLASS_LOCK_NOT_READY"));
        verify(store, never()).close(anyLong(), any(), anyList(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.0", "2.4"})
    void validSavedClassScoreKeepsItsValueAndLeaderSourceWhenClosing(String score) {
        when(store.ballots(31)).thenReturn(List.of(ballot(true, true)));
        when(store.cells(31)).thenReturn(List.of(new Cell(41, "101", "5.0", score)));

        service.close(LEADER, 31, () -> {});

        verify(store).close(eq(11L), any(), eq(List.of(new Snapshot(41, score, "LT_CHAM"))), eq(NOW));
    }

    @Test
    void ballotFinalRatingUsesFinalScoreWhenOfficeTotalExistsWithoutClassTotal() {
        var row = new Ballot(41, 31, 21, true, NOW.minusSeconds(100), null, false, null,
                null, null, "80.0", null, "85.0", null, "Tốt");
        when(store.scoredRoster(31)).thenReturn(List.of(row));
        when(store.findBallot(31, 41)).thenReturn(Optional.of(row));
        var detail = service.detail(LEADER, 31, 41);
        assertThat(detail.ballot().classTotal()).isNull();
        assertThat(detail.ballot().classRating()).isNull();
        assertThat(detail.ballot().finalScore()).isEqualTo("85.0");
        assertThat(detail.ballot().finalRating()).isEqualTo("Tốt");
    }

    static Classroom classroom(Instant start, Instant locked) {
        return new Classroom(31, 51, 61, 81, 91, 101, 71, 21L, 121L, "DRL-T", "Đợt", RoundStatus.OPEN,
                NOW.minusSeconds(200), NOW.minusSeconds(100), start, NOW.plusSeconds(100), locked, false, null);
    }

    static Ballot ballot(boolean self, boolean scored) {
        return new Ballot(41, 31, 21, self, self ? NOW.minusSeconds(100) : null, null, scored,
                scored ? NOW.minusSeconds(10) : null, null, null, null, null, null, null, null);
    }

    static Detail form() {
        return new Detail("71", "TEST", 1, null, null, "Mẫu", "10.0", null,
                List.of(new Group("201", 1, "Nhóm", "10.0", List.of(
                        new Criterion("101", "1", "SCORING", 1, "Tiêu chí", "1", "10.0", null)))),
                List.of(new Rating("0.0", "Mức")));
    }
}
