package pbl6.ctsv.drl.personal;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Criterion;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Detail;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Group;
import pbl6.ctsv.drl.dto.form.DrlFormResponse.Rating;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.form.DrlFormRepository;
import pbl6.ctsv.drl.repository.personal.DrlPersonalRepository;
import pbl6.ctsv.drl.repository.personal.DrlPersonalRepository.Row;
import pbl6.ctsv.drl.service.personal.DrlPersonalService;
import pbl6.ctsv.drl.service.scoring.DrlScoring.CellInput;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.SINH_VIEN;

class DrlPersonalServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-21T12:00:00Z");
    private static final UserIdentity OWNER = new UserIdentity(11, 21L, null);
    private DrlPersonalRepository repository;
    private DrlFormRepository forms;
    private FoundationAuthzPort authz;
    private final StudentReferenceSource students = mock(StudentReferenceSource.class);
    private DrlPersonalService service;

    @BeforeEach
    void setup() {
        repository = mock(DrlPersonalRepository.class);
        forms = mock(DrlFormRepository.class);
        authz = mock(FoundationAuthzPort.class);
        var transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        when(authz.checkDynamic(eq(SINH_VIEN), eq(DRL), any())).thenReturn(AuthorizationDecision.allow());
        when(repository.serverTime()).thenReturn(NOW);
        when(repository.find(31)).thenReturn(Optional.of(row(RoundStatus.OPEN, false, null, 0, null)));
        when(forms.load(71)).thenReturn(form());
        service = new DrlPersonalService(repository, forms, transactions, authz, students);
    }

    @Test
    void resolvesSemesterCodeWithoutParsingTheLabel() {
        when(students.semesterIdentities(java.util.Set.of(91L))).thenReturn(
                Map.of(91L, new StudentReferenceSource.SemesterIdentity(91, "2510", "Tên cũ")));
        assertThat(service.detail(OWNER, 31).ballot()).extracting("semesterCode", "semesterName")
                .containsExactly("2510", "Tên cũ");
    }

    @Test
    void blankDraftIsDistinctFromUntouchedAndDoesNotBecomeAComparisonTotal() {
        when(repository.find(31)).thenReturn(Optional.of(row(RoundStatus.OPEN, false, null, 1, "0.0")));
        var detail = service.detail(OWNER, 31);
        assertThat(detail.ballot().draftState()).isEqualTo("SAVED");
        assertThat(detail.draftTotal()).isEqualTo("0.0");
        assertThat(detail.ballot().selfTotal()).isNull();
        assertThat(detail.scores()).hasSize(1);
        assertThat(detail.scores().getFirst().selfScore()).isNull();
    }

    @Test
    void foreignAndDraftBallotsAreHiddenBeforePermissionOrPayloadChecks() {
        assertThatThrownBy(() -> service.detail(new UserIdentity(12, 22L, null), 31))
                .isInstanceOfSatisfying(DrlProblem.class, error -> assertThat(error.errorCode()).isEqualTo("RESOURCE_NOT_FOUND"));
        when(repository.find(31)).thenReturn(Optional.of(row(RoundStatus.DRAFT, false, null, 0, null)));
        assertThatThrownBy(() -> service.write(OWNER, 31, false, () -> { throw new AssertionError("body read"); }))
                .isInstanceOfSatisfying(DrlProblem.class, error -> assertThat(error.errorCode()).isEqualTo("RESOURCE_NOT_FOUND"));
        verifyNoInteractions(authz, forms);
    }

    @Test
    void shiftedFutureScheduleHidesEvenConfirmedScoresButKeepsTheConfirmationFlag() {
        Row old = row(RoundStatus.OPEN, true, null, 1, "2.4");
        when(repository.find(31)).thenReturn(Optional.of(new Row(old.ballotId(), old.studentId(), old.roundId(),
                old.facultyRoundId(), old.classRoundId(), old.classId(), old.semesterId(), old.formVersionId(),
                old.roundCode(), old.roundName(), old.status(), NOW.plusSeconds(10), NOW.plusSeconds(100), null,
                true, NOW.minusSeconds(100), null, 1, "2.4")));
        when(repository.scores(31)).thenReturn(Map.of("101", "2.4"));
        var detail = service.detail(OWNER, 31);
        assertThat(detail.ballot().selfConfirmed()).isTrue();
        assertThat(detail.ballot().selfConfirmedAt()).isNotNull();
        assertThat(detail.ballot().draftState()).isEqualTo("HIDDEN");
        assertThat(detail.ballot().selfTotal()).isNull();
        assertThat(detail.draftTotal()).isNull();
        assertThat(detail.scores().getFirst().selfScore()).isNull();
    }

    @Test
    void confirmDirectlyNormalizesTheWholeColumnAndNullsWithoutRequiringReadPermission() {
        when(authz.checkDynamic(SINH_VIEN, DRL, "drl.self.read"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
        service.write(OWNER, 31, true, () -> List.of(new CellInput("101", null)));
        verify(repository).save(eq(11L), any(), argThat(score -> score.total().equals("0.0")
                && score.scores().getFirst().value().equals("0.0")), eq(true), eq(NOW));
    }

    @Test
    void deadlineReachedWhileWaitingRejectsWithoutWritingOrReadingInvalidBodyInsideTransaction() {
        when(repository.serverTime()).thenReturn(NOW, NOW.plusSeconds(100));
        assertThatThrownBy(() -> service.write(OWNER, 31, false, () -> List.of(new CellInput("101", "2.35"))))
                .isInstanceOfSatisfying(DrlProblem.class, error -> assertThat(error.errorCode()).isEqualTo("ACTION_FORBIDDEN_IN_STATE"));
        verify(repository, never()).save(anyLong(), any(), any(), anyBoolean(), any());
    }

    @Test
    void permissionRevokedAfterWaitingRetainsTheFoundationDecision() {
        when(authz.checkDynamic(SINH_VIEN, DRL, "drl.self.interact"))
                .thenReturn(AuthorizationDecision.allow(), AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED));
        assertThatThrownBy(() -> service.write(OWNER, 31, false, () -> List.of(new CellInput("101", "2.35"))))
                .isInstanceOfSatisfying(DrlProblem.class, error -> {
                    assertThat(error.errorCode()).isEqualTo("PERMISSION_REVOKED_OR_CHANGED");
                    assertThat(error.authzAction()).isEqualTo("RELOAD_CAPABILITIES");
                });
        verify(repository, never()).save(anyLong(), any(), any(), anyBoolean(), any());
    }

    @Test
    void lockedClassTakesPrecedenceOverConfirmationAndTimeBeforePayloadIsRead() {
        when(repository.find(31)).thenReturn(Optional.of(row(RoundStatus.OPEN, true, NOW, 1, "0.0")));
        assertThatThrownBy(() -> service.write(OWNER, 31, false, () -> { throw new AssertionError("body read"); }))
                .isInstanceOfSatisfying(DrlProblem.class, error -> assertThat(error.errorCode()).isEqualTo("DRL_CLASS_RESULT_LOCKED"));
    }

    @Test
    void ownLiveClassTotalIsVisibleEvenWhenSelfScoresAreHiddenByTheSchedule() {
        var row = new Row(31, 21, 41, 51, 61, 81, 91, 71, "DRL-2510-01", "Đợt 2510", RoundStatus.OPEN,
                NOW.plusSeconds(10), NOW.plusSeconds(100), null, true, NOW.minusSeconds(10),
                null, 1, "2.4", "6.7", null, null, null, null, null, null, null);
        when(repository.find(31)).thenReturn(Optional.of(row));
        when(repository.list(21, RoundStatus.OPEN, 0, 20)).thenReturn(new DrlPersonalRepository.Page(List.of(row), 1));
        var detail = service.detail(OWNER, 31);
        assertThat(detail.ballot().selfTotal()).isNull();
        assertThat(detail.ballot().classTotal()).isEqualTo("6.7");
        assertThat(detail.ballot().lockedClassTotal()).isNull();
        assertThat(service.list(OWNER, "ACTIVE", 0, 20).items().getFirst().classTotal()).isEqualTo("6.7");
    }

    @Test
    void ownLockedZeroPreservesItsSourceAndTakesPrecedenceOverLiveScores() {
        var row = new Row(31, 21, 41, 51, 61, 81, 91, 71, "DRL-2510-01", "Đợt 2510", RoundStatus.OPEN,
                NOW.minusSeconds(100), NOW.minusSeconds(10), null, false, null,
                NOW.minusSeconds(1), 1, "9.0", null, "0.0", "KHONG_TU_DANH_GIA", null, null, null, null, null);
        when(repository.find(31)).thenReturn(Optional.of(row));
        var detail = service.detail(OWNER, 31);
        assertThat(detail.ballot().classTotal()).isEqualTo("0.0");
        assertThat(detail.ballot().lockedClassTotal()).isEqualTo("0.0");
        assertThat(detail.ballot().lockedClassScoreSource()).isEqualTo("KHONG_TU_DANH_GIA");
        assertThat(detail.ballot().selfConfirmed()).isFalse();
        assertThat(detail.ballot().selfTotal()).isEqualTo("0.0");
    }

    @Test
    void actualSavedClassZeroIsVisibleWithoutInventingASnapshotSource() {
        var row = new Row(31, 21, 41, 51, 61, 81, 91, 71, "DRL-2510-01", "Đợt 2510", RoundStatus.OPEN,
                NOW.minusSeconds(100), NOW.plusSeconds(100), null, true, NOW.minusSeconds(10),
                null, 1, "2.4", "0.0", null, null, null, null, null, null, null);
        when(repository.find(31)).thenReturn(Optional.of(row));
        var detail = service.detail(OWNER, 31);
        assertThat(detail.ballot().classTotal()).isEqualTo("0.0");
        assertThat(detail.ballot().lockedClassTotal()).isNull();
        assertThat(detail.ballot().lockedClassScoreSource()).isNull();
    }

    @Test
    void finalRatingUsesFinalScoreWhenOfficeTotalExistsWithoutClassTotal() {
        var row = new Row(31, 21, 41, 51, 61, 81, 91, 71, "DRL-2510-01", "Đợt 2510", RoundStatus.PUBLISHED,
                NOW.minusSeconds(100), NOW.minusSeconds(50), null, true, NOW.minusSeconds(60),
                NOW.minusSeconds(10), 1, "2.4", null, null, null, "85.0", null, "Tốt", "Điều chỉnh", NOW.minusSeconds(5));
        when(repository.find(31)).thenReturn(Optional.of(row));
        var detail = service.detail(OWNER, 31);
        assertThat(detail.ballot().classTotal()).isNull();
        assertThat(detail.ballot().classRating()).isNull();
        assertThat(detail.ballot().finalScore()).isEqualTo("85.0");
        assertThat(detail.ballot().finalRating()).isEqualTo("Tốt");
    }

    static Row row(RoundStatus status, boolean confirmed, Instant locked, int count, String total) {
        return new Row(31, 21, 41, 51, 61, 81, 91, 71, "DRL-2510-01", "Đợt 2510", status,
                NOW.minusSeconds(100), NOW.plusSeconds(100), null, confirmed, confirmed ? NOW.minusSeconds(10) : null,
                locked, count, total);
    }

    static Detail form() {
        return new Detail("71", "TEST", 1, null, null, "Mẫu kiểm thử", "10.0", "Hướng dẫn",
                List.of(new Group("201", 1, "Nhóm", "10.0", List.of(
                        new Criterion("101", "1", "SCORING", 1, "Tiêu chí", "1", "10.0", null)))),
                List.of(new Rating("0.0", "Mức")));
    }
}
