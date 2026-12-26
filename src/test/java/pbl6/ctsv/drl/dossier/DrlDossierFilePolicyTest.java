package pbl6.ctsv.drl.dossier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository.Classroom;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository.Link;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository.State;
import pbl6.ctsv.drl.service.dossier.DrlDossierFilePolicy;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.*;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.shared.documents.ManagedDocuments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.*;

/** Real DRL file authorization, with public permission/source and database boundaries MOCK. */
class DrlDossierFilePolicyTest {
    private static final Instant NOW = Instant.parse("2026-12-22T00:00:00Z");
    private DrlClassRepository classes;
    private DrlDossierRepository store;
    private ManagedDocuments documents;
    private FoundationAuthzPort authz;
    private DrlDossierFilePolicy policy;

    @BeforeEach
    void setup() {
        classes = mock(DrlClassRepository.class);
        store = mock(DrlDossierRepository.class);
        documents = mock(ManagedDocuments.class);
        authz = mock(FoundationAuthzPort.class);
        var staff = mock(StaffReferenceSource.class);
        when(documents.findByAnyFile("DRL", 801)).thenReturn(Optional.of(document(801)));
        when(store.current(documents, document(801))).thenReturn(document(801));
        when(store.classForVersion(501)).thenReturn(Optional.of(31L));
        when(classes.find(31)).thenReturn(Optional.of(classroom(RoundStatus.OPEN)));
        when(store.state(31)).thenReturn(state(NOW, null, null, null));
        when(store.links(31)).thenReturn(List.of(new Link(1, 501, "drl-dossier-2"), new Link(2, 502, "drl-dossier-2")));
        when(staff.staffIdentities(anySet())).thenReturn(Map.of(
                121L, new StaffReferenceSource.Staff(121, "CB1", "GVCN", 22L, 91L,
                        StaffReferenceSource.FacultyPosition.NONE, true),
                122L, new StaffReferenceSource.Staff(122, "CB2", "Đại diện", 23L, 91L,
                        StaffReferenceSource.FacultyPosition.TRUONG_KHOA, true)));
        when(authz.checkDynamic(any(), eq(DRL), anyString())).thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
        when(authz.checkManagement(anyLong(), eq(DRL), anyString())).thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
        policy = new DrlDossierFilePolicy(classes, store, documents, authz, staff);
    }

    @Test
    void anUnlinkedCandidateNeverFallsBackToItsUploader() {
        when(documents.findByAnyFile("DRL", 801)).thenReturn(Optional.empty());
        assertThat(policy.canRead(801, identity(11, 21L))).isFalse();
        verifyNoInteractions(classes, store, authz);
    }

    @Test
    void onlyTheLatestSignedOutputIsReadableEvenIfItChangesDuringDownload() {
        when(documents.findByAnyFile("DRL", 900)).thenReturn(Optional.of(document(801)));
        when(documents.findByAnyFile("DRL", 901)).thenReturn(Optional.of(document(801)));
        when(store.current(documents, document(801))).thenReturn(document(900));
        when(authz.checkDynamic(LOP_TRUONG, DRL, "drl.class.read")).thenReturn(AuthorizationDecision.allow());
        assertThat(policy.canRead(801, identity(11, 21L))).isFalse();
        assertThat(policy.canRead(900, identity(11, 21L))).isTrue();
        when(store.current(documents, document(801))).thenReturn(document(901));
        assertThat(policy.canRead(900, identity(11, 21L))).isFalse();
        assertThat(policy.canRead(901, identity(11, 21L))).isTrue();
        when(authz.checkDynamic(GVCN, DRL, "drl.class.read")).thenReturn(AuthorizationDecision.allow());
        when(authz.checkDynamic(KHOA, DRL, "drl.unit.read")).thenReturn(AuthorizationDecision.allow());
        when(store.state(31)).thenReturn(state(NOW, NOW, null, null));
        assertThat(policy.canRead(900, identity(22, null))).isFalse();
        assertThat(policy.canRead(900, identity(23, null))).isFalse();
        assertThat(policy.canRead(901, identity(22, null))).isTrue();
        assertThat(policy.canRead(901, identity(23, null))).isTrue();
    }

    @Test
    void brokenSignatureChainDoesNotReExposeTheOriginal() {
        when(store.current(documents, document(801)))
                .thenThrow(new ManagedDocuments.Problem(409, "DOCUMENT_STATE_CONFLICT"));
        assertThat(policy.canRead(801, identity(11, 21L))).isFalse();
        verifyNoInteractions(authz);
    }

    @Test
    void completedClassAllowsLeaderAndAdvisorButConcealsUncompletedDraftAndOldVersion() {
        when(authz.checkDynamic(LOP_TRUONG, DRL, "drl.class.read")).thenReturn(AuthorizationDecision.allow());
        when(authz.checkDynamic(GVCN, DRL, "drl.class.read")).thenReturn(AuthorizationDecision.allow());
        assertThat(policy.canRead(801, identity(11, 21L))).isTrue();
        assertThat(policy.canRead(801, identity(22, null))).isTrue();
        when(store.state(31)).thenReturn(state(null, null, null, null));
        assertThat(policy.canRead(801, identity(11, 21L))).isFalse();
        when(store.state(31)).thenReturn(state(NOW, null, null, null));
        when(classes.find(31)).thenReturn(Optional.of(classroom(RoundStatus.DRAFT)));
        assertThat(policy.canRead(801, identity(11, 21L))).isFalse();
        when(classes.find(31)).thenReturn(Optional.of(classroom(RoundStatus.OPEN)));
        when(store.links(31)).thenReturn(List.of(new Link(1, 999, "drl-dossier-2")));
        assertThat(policy.canRead(801, identity(11, 21L))).isFalse();
    }

    @Test
    void facultyRepresentativeWaitsForClassHandover() {
        when(authz.checkDynamic(KHOA, DRL, "drl.unit.read")).thenReturn(AuthorizationDecision.allow());
        assertThat(policy.canRead(801, identity(23, null))).isFalse();
        when(store.state(31)).thenReturn(state(NOW, NOW, null, null));
        assertThat(policy.canRead(801, identity(23, null))).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"drl.record.review", "drl.record.adjust"})
    void officeReadersWaitForTheirClassFacultySignature(String permission) {
        when(authz.checkManagement(24, DRL, permission)).thenReturn(AuthorizationDecision.allow());
        assertThat(policy.canRead(801, identity(24, null))).isFalse();
        when(store.state(31)).thenReturn(state(NOW, NOW, NOW, null));
        assertThat(policy.canRead(801, identity(24, null))).isTrue();
    }

    @Test
    void approverReadsFromFacultySignatureBeforeCtsvConfirmation() {
        when(authz.checkManagement(25, DRL, "drl.round.approve")).thenReturn(AuthorizationDecision.allow());
        when(store.state(31)).thenReturn(state(NOW, NOW, null, null));
        assertThat(policy.canRead(801, identity(25, null))).isFalse();
        when(store.state(31)).thenReturn(state(NOW, NOW, NOW, null));
        assertThat(policy.canRead(801, identity(25, null))).isTrue();
        when(classes.find(31)).thenReturn(Optional.of(classroom(RoundStatus.PUBLISHED)));
        when(store.state(31)).thenReturn(state(NOW, NOW, NOW, NOW));
        assertThat(policy.canRead(801, identity(25, null))).isTrue();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void unrelatedStudentOrFormerUploaderIsConcealedAfterReviewMilestones(boolean confirmed) {
        when(store.state(31)).thenReturn(state(NOW, NOW, NOW, confirmed ? NOW : null));
        assertThat(policy.canRead(801, identity(99, 999L))).isFalse();
    }

    @Test
    void anotherValidAssignedRoleSurvivesTheLeadersDeniedPermission() {
        when(authz.checkDynamic(GVCN, DRL, "drl.class.read")).thenReturn(AuthorizationDecision.allow());
        assertThat(policy.canRead(801, identity(22, 21L))).isTrue();
    }

    @Test
    void identifiedAssigneeGetsTheCurrentDenialInsteadOfAnUploaderGrant() {
        when(authz.checkDynamic(LOP_TRUONG, DRL, "drl.class.read"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED));
        assertThatThrownBy(() -> policy.canRead(801, identity(11, 21L)))
                .isInstanceOfSatisfying(FoundationAccess.Failure.class, failure -> {
                    assertThat(failure.status()).isEqualTo(403);
                    assertThat(failure.code()).isEqualTo("PERMISSION_REVOKED_OR_CHANGED");
                });
    }

    @Test
    void eachPolicyInvocationRechecksAssignmentAndCurrentPermissions() {
        when(authz.checkDynamic(LOP_TRUONG, DRL, "drl.class.read")).thenReturn(AuthorizationDecision.allow());
        assertThat(policy.canRead(801, identity(11, 21L))).isTrue();
        when(authz.checkDynamic(LOP_TRUONG, DRL, "drl.class.read"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.FEATURE_DISABLED_BY_KILLSWITCH));
        assertThatThrownBy(() -> policy.canRead(801, identity(11, 21L)))
                .isInstanceOfSatisfying(FoundationAccess.Failure.class,
                        failure -> assertThat(failure.code()).isEqualTo("FEATURE_DISABLED_BY_KILLSWITCH"));
    }

    @Test
    void missingLegacyAssigneesDoNotTurnConcealmentIntoAServerError() {
        var row = classroom(RoundStatus.OPEN);
        when(classes.find(31)).thenReturn(Optional.of(new Classroom(row.classRoundId(), row.facultyRoundId(),
                row.roundId(), row.classId(), row.facultyId(), row.semesterId(), row.formVersionId(), null, null,
                row.roundCode(), row.roundName(), row.status(), row.selfStartAt(), row.selfDeadline(),
                row.classStartAt(), row.classDeadline(), row.classLockedAt(), row.advisorConfirmed(), row.advisorConfirmedAt())));
        when(store.state(31)).thenReturn(new State(31, null, NOW, null, null, null));
        assertThat(policy.canRead(801, identity(99, 999L))).isFalse();
    }

    @Test
    void leaderAndAdvisorCannotReadBeforeClassStartAt() {
        when(classes.serverTime()).thenReturn(NOW.minusSeconds(15));
        when(authz.checkDynamic(LOP_TRUONG, DRL, "drl.class.read")).thenReturn(AuthorizationDecision.allow());
        when(authz.checkDynamic(GVCN, DRL, "drl.class.read")).thenReturn(AuthorizationDecision.allow());
        assertThat(policy.canRead(801, identity(11, 21L))).isFalse();
        assertThat(policy.canRead(801, identity(22, null))).isFalse();
    }

    @Test
    void managementRevocationAtEligibleMilestoneThrows403InsteadOfConcealing() {
        when(store.state(31)).thenReturn(state(NOW, NOW, NOW, null));
        when(authz.checkManagement(24, DRL, "drl.record.review"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED));
        assertThatThrownBy(() -> policy.canRead(801, identity(24, null)))
                .isInstanceOfSatisfying(FoundationAccess.Failure.class, failure -> {
                    assertThat(failure.status()).isEqualTo(403);
                    assertThat(failure.code()).isEqualTo("PERMISSION_REVOKED_OR_CHANGED");
                });

        when(store.state(31)).thenReturn(state(NOW, NOW, NOW, NOW));
        when(authz.checkManagement(25, DRL, "drl.round.approve"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.FEATURE_DISABLED_BY_KILLSWITCH));
        assertThatThrownBy(() -> policy.canRead(801, identity(25, null)))
                .isInstanceOfSatisfying(FoundationAccess.Failure.class, failure -> {
                    assertThat(failure.status()).isEqualTo(403);
                    assertThat(failure.code()).isEqualTo("FEATURE_DISABLED_BY_KILLSWITCH");
                });
    }

    private static ManagedDocuments.Document document(long fileId) {
        return new ManagedDocuments.Document(601, 501, 701L, "BIEN_BAN", "Biên bản", fileId,
                "bb.pdf", 100, "a".repeat(64), 1, "b".repeat(64), List.of());
    }

    private static FoundationAccess.Identity identity(long userId, Long studentId) {
        return new FoundationAccess.Identity(userId, studentId, null);
    }
    private static State state(Instant created, Instant handedOver, Instant signed, Instant confirmed) {
        return new State(31, 122L, created, handedOver, signed, confirmed);
    }
    private static Classroom classroom(RoundStatus status) {
        return new Classroom(31, 61, 51, 81, 91, 101, 71, 21L, 121L, "DOT-TEST", "Đợt kiểm thử",
                status, NOW.minusSeconds(100), NOW.minusSeconds(20), NOW.minusSeconds(10), NOW.minusSeconds(1), NOW.minusSeconds(5), false, null);
    }
}
