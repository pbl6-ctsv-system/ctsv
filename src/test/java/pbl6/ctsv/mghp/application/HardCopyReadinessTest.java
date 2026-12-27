package pbl6.ctsv.mghp.application;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.entity.evaluation.*;
import pbl6.ctsv.mghp.entity.intake.IntakeDocument;
import pbl6.ctsv.mghp.entity.intake.IntakeDocumentCheck;
import pbl6.ctsv.mghp.entity.intake.IntakeApplication;
import pbl6.ctsv.mghp.entity.intake.IntakeSubmission;
import pbl6.ctsv.mghp.entity.intake.OnlineChecklistSnapshot;
import pbl6.ctsv.mghp.repository.evaluation.EvaluationRepository;
import pbl6.ctsv.mghp.repository.intake.IntakeRepository;
import pbl6.ctsv.mghp.repository.intake.OnlineChecklistRepository;
import pbl6.ctsv.mghp.service.evaluation.EvaluationService;
import pbl6.ctsv.mghp.service.evidence.EvidenceEvaluationAccess;
import pbl6.ctsv.mghp.service.round.IntakeConfiguration;
import pbl6.ctsv.mghp.service.source.MghpTrainingSourceService;

class HardCopyReadinessTest {
    private final EvaluationRepository repository = mock(EvaluationRepository.class);
    private final IntakeRepository intake = mock(IntakeRepository.class);
    private final IntakeConfiguration configuration = mock(IntakeConfiguration.class);
    private final OnlineChecklistRepository checklists = mock(OnlineChecklistRepository.class);
    private final EvidenceEvaluationAccess evidenceSource = mock(EvidenceEvaluationAccess.class);
    private final EvaluationService service = new EvaluationService(repository, intake, configuration,
            new ObjectMapper().findAndRegisterModules(), Clock.systemUTC(), checklists, evidenceSource, mock(MghpTrainingSourceService.class));
    private final EligibilityEvaluation evaluation = new EligibilityEvaluation();
    private final EligibilityEvidence evidence = new EligibilityEvidence();
    private final EligibilityPeriod period = new EligibilityPeriod();
    private final IntakeDocument document = new IntakeDocument();

    @BeforeEach
    void completeEvidenceAndTimeWindow() {
        evaluation.id = 1L;
        evaluation.applicationId = 2L;
        evaluation.submissionId = 3L;
        evaluation.policyVersionId = 4L;
        evaluation.semesterId = 5L;
        evaluation.processId = 6L;
        evaluation.result = "dat";
        evaluation.timeEvidence = "Thời gian hưởng do chuyên viên nhập.";
        evidence.documentId = 7L;
        evidence.result = "dat";
        evidence.from = LocalDate.of(2026, 9, 1);
        evidence.to = LocalDate.of(2027, 1, 31);
        period.from = evidence.from;
        period.to = evidence.to;
        period.evidence = evaluation.timeEvidence;
        document.id = 7L;
        document.versionId = 3L;
        document.requirementId = 8L;
        when(configuration.policy(4L)).thenReturn(Map.of("criteria", List.of(),
                "effectiveFrom", "2026-01-01", "ruleVerificationStatus", "da_doi_chieu_nguon",
                "documentGroups", List.of(Map.of("minimumRequired", 1,
                        "documents", List.of(Map.of("id", "8", "hardCopyRequired", true))))));
        when(configuration.policyCode(4L)).thenReturn("M2");
        when(repository.children(EligibilityEvidence.class, 1L)).thenReturn(List.of(evidence));
        when(repository.children(EligibilityPeriod.class, 1L)).thenReturn(List.of(period));
        when(intake.find(IntakeDocument.class, 7L)).thenReturn(document);
        when(repository.findHocKyForEvaluationReady(5L)).thenReturn(Map.of("state", "verified",
                "start", evidence.from, "finish", evidence.to));
        when(repository.findQuaTrinhTheoHocForEvaluationReady(6L)).thenReturn(Map.of("state", "verified",
                "start", LocalDate.of(2025, 9, 1)));
    }

    @Test
    void v2UsesEvidenceAndPeriodsWithoutIndividualPaperChecks() {
        assertThatCode(() -> service.ready(evaluation)).doesNotThrowAnyException();
        verify(checklists).requireApproved(null, 2L, 3L, 4L);
        verify(intake, never()).children(eq(IntakeDocumentCheck.class), anyString(), anyLong(), anyString());
    }

    @Test
    void ownerAssumesEnrollmentWithoutLegacyStudyDatesOrVerifiedProcess() {
        when(repository.findQuaTrinhTheoHocForEvaluationReady(6L)).thenReturn(Map.of());
        assertThatCode(() -> service.readyForConfirmation(evaluation)).doesNotThrowAnyException();
        assertThatCode(() -> service.ready(evaluation)).doesNotThrowAnyException();
    }

    @Test
    void ownerAssumesEnrollmentWithoutSisStudyStatusOrManualResolution() {
        evaluation.studentId = 20L;
        evaluation.programId = 80L;
        evaluation.trainingSourceJson = "unchanged-source-snapshot";
        evaluation.trainingResolutionJson = null;
        assertThatCode(() -> service.readyForConfirmation(evaluation)).doesNotThrowAnyException();
        assertThatCode(() -> service.ready(evaluation)).doesNotThrowAnyException();
        assertThat(evaluation.trainingSourceJson).isEqualTo("unchanged-source-snapshot");
        assertThat(evaluation.trainingResolutionJson).isNull();
    }

    @Test
    void everyRequiredPaperMustStillBeCoveredForTheWholeBenefitPeriod() {
        evidence.to = period.to.minusDays(1);
        assertThatThrownBy(() -> service.ready(evaluation)).isInstanceOf(IntakeProblem.class);
    }

    @Test
    void hardCopyCanBeConfirmedWithoutBenefitDatesButCannotBeSealedYet() {
        when(repository.children(EligibilityPeriod.class, 1L)).thenReturn(List.of());
        evaluation.timeEvidence = null;
        evidence.from = null;
        evidence.to = null;
        assertThatCode(() -> service.readyForConfirmation(evaluation)).doesNotThrowAnyException();
        assertThatThrownBy(() -> service.ready(evaluation)).isInstanceOf(IntakeProblem.class);
    }

    @Test
    void confirmationCommandAcceptsPendingDatesWithFreshTagAndRetainsTheSourceGate() {
        var root = new IntakeApplication();
        root.id = 2L;
        root.processId = 6L;
        root.policyId = 40L;
        root.studentId = 20L;
        root.roundId = 70L;
        root.status = "approved";
        var submission = new IntakeSubmission();
        submission.id = 3L;
        submission.applicationId = 2L;
        submission.roundId = 70L;
        var checklist = new OnlineChecklistSnapshot();
        checklist.id = 80L;
        var policy = new HashMap<>(configuration.policy(4L));
        policy.put("scopeCode", "tuition");
        policy.put("policyId", "40");
        when(configuration.policy(4L)).thenReturn(policy);
        evaluation.scopeCode = "tuition";
        evaluation.status = "draft";
        evaluation.revision = 1;
        evaluation.current = false;
        evaluation.fence = new byte[8];
        evaluation.timeEvidence = null;
        evidence.from = null;
        evidence.to = null;
        when(repository.children(EligibilityPeriod.class, 1L)).thenReturn(List.of());
        when(repository.findDanhGiaDieuKienForEvaluationLocked(1L)).thenReturn(Map.of("app", 2L));
        when(repository.evaluation(1L)).thenReturn(evaluation);
        when(repository.chain(evaluation)).thenReturn(List.of(evaluation));
        when(intake.root(2L)).thenReturn(root);
        when(intake.find(IntakeSubmission.class, 3L)).thenReturn(submission);
        when(intake.versions(2L)).thenReturn(List.of(submission));
        when(intake.student(20L)).thenReturn(Map.of());
        when(repository.findQuaTrinhTheoHocForEvaluationSource(6L)).thenReturn(Map.of("student", 20L));
        when(repository.findHocKyDeNghiForEvaluationSource(3L, 5L, 4L)).thenReturn(List.of(Map.of("id", 1L)));
        when(checklists.approved(2L, 3L, 4L)).thenReturn(checklist);
        var actor = new pbl6.ctsv.foundation.api.FoundationAccess.Identity(100L, null, null);
        String tag = service.read(1L).tag();
        assertThatThrownBy(() -> service.confirm(actor, 1L, null, "\"stale\""))
            .isInstanceOf(IntakeProblem.class);
        var confirmed = service.confirm(actor, 1L, null, tag);
        assertThat(confirmed.body().get("status")).isEqualTo("confirmed");
        assertThat(confirmed.body().get("eligiblePeriods")).isEqualTo(List.of());
        assertThat(evaluation.current).isTrue();
        verify(configuration, atLeastOnce()).requireHardCopyOpen(70L);
        assertThatThrownBy(() -> service.ready(evaluation)).isInstanceOf(IntakeProblem.class);
    }

    @Test
    void undatedPaperCanSupportAnExplicitBenefitPeriodForThisAssessment() {
        evidence.from = null;
        evidence.to = null;
        assertThatCode(() -> service.readyForConfirmation(evaluation)).doesNotThrowAnyException();
        assertThatCode(() -> service.ready(evaluation)).doesNotThrowAnyException();
    }

    @Test
    void optionalPaperDateLimitsAndRealExpiryStillRestrictEnteredBenefitDates() {
        evidence.from = null;
        evidence.to = period.to.minusDays(1);
        assertThatThrownBy(() -> service.readyForConfirmation(evaluation)).isInstanceOf(IntakeProblem.class);
        evidence.to = null;
        document.expiresOn = period.to.minusDays(1);
        assertThatThrownBy(() -> service.readyForConfirmation(evaluation)).isInstanceOf(IntakeProblem.class);
    }

    @Test
    void missingBenefitDatesDoNotBypassRequiredPapersOrTheirSubmission() {
        when(repository.children(EligibilityPeriod.class, 1L)).thenReturn(List.of());
        evidence.from = null;
        evidence.to = null;
        document.requirementId = 99L;
        assertThatThrownBy(() -> service.readyForConfirmation(evaluation)).isInstanceOf(IntakeProblem.class);
        document.requirementId = 8L;
        document.versionId = 99L;
        assertThatThrownBy(() -> service.readyForConfirmation(evaluation)).isInstanceOf(IntakeProblem.class);
    }

    @Test
    void pendingBenefitDatesNoLongerRequireStudyVerificationPerOwner() {
        when(repository.children(EligibilityPeriod.class, 1L)).thenReturn(List.of());
        when(repository.findQuaTrinhTheoHocForEvaluationReady(6L)).thenReturn(Map.of("state", "unverified"));
        // Owner26/12 explicitly removed study verification; pending entitlement dates stay pending.
        assertThatCode(() -> service.readyForConfirmation(evaluation)).doesNotThrowAnyException();
        assertThatThrownBy(() -> service.ready(evaluation)).isInstanceOf(IntakeProblem.class);
    }

    @Test
    void expiredOrWrongRequirementPaperCannotCoverThePeriod() {
        document.expiresOn = period.to.minusDays(1);
        assertThatThrownBy(() -> service.ready(evaluation)).isInstanceOf(IntakeProblem.class);
        document.expiresOn = null;
        document.requirementId = 99L;
        assertThatThrownBy(() -> service.ready(evaluation)).isInstanceOf(IntakeProblem.class);
    }

    @Test
    void assumedEnrollmentStillRejectsBenefitPeriodsOutsideTheSemester() {
        when(repository.findQuaTrinhTheoHocForEvaluationReady(6L)).thenReturn(Map.of("state", "unverified"));
        assertThatCode(() -> service.ready(evaluation)).doesNotThrowAnyException();
        when(repository.findQuaTrinhTheoHocForEvaluationReady(6L)).thenReturn(Map.of("state", "verified",
                "start", LocalDate.of(2025, 9, 1)));
        period.to = period.to.plusDays(1);
        assertThatThrownBy(() -> service.ready(evaluation)).isInstanceOf(IntakeProblem.class);
    }

    @Test
    void separateBenefitAssessmentKeepsItsExistingPaperChecks() {
        evaluation.applicationId = null;
        evaluation.benefitId = 9L;
        evaluation.reason = "Rà soát quyền hưởng";
        when(repository.benefit(9L)).thenReturn(new EligibilityBenefit());
        assertThatThrownBy(() -> service.ready(evaluation)).isInstanceOf(IntakeProblem.class);
        assertThatThrownBy(() -> service.readyForConfirmation(evaluation)).isInstanceOf(IntakeProblem.class);
    }

    @Test
    void postPublicationEvidenceUsesItsOwnVerificationRules() {
        evaluation.evidenceContextId = 10L;
        service.ready(evaluation);
        verify(evidenceSource).ready(evaluation);
        service.readyForConfirmation(evaluation);
        verify(evidenceSource, times(2)).ready(evaluation);
        verifyNoInteractions(configuration);
    }
}
