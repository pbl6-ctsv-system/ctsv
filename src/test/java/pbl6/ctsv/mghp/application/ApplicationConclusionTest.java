package pbl6.ctsv.mghp.application;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.foundation.api.FoundationAccess.Identity;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.entity.intake.*;
import pbl6.ctsv.mghp.repository.intake.IntakeRepository;
import pbl6.ctsv.mghp.repository.intake.OnlineChecklistRepository;
import pbl6.ctsv.mghp.service.intake.*;
import pbl6.ctsv.mghp.service.round.IntakeConfiguration;

class ApplicationConclusionTest {
    private final IntakeRepository repository = mock(IntakeRepository.class);
    private final ApplicationReads reads = mock(ApplicationReads.class);
    private final IntakeConfiguration configuration = mock(IntakeConfiguration.class);
    private final OnlineChecklistRepository checklists = mock(OnlineChecklistRepository.class);
    private final InboxService inbox = mock(InboxService.class);
    private final Instant now = Instant.parse("2026-12-26T00:00:00Z");
    private final Identity actor = new Identity(9, null, null);
    private final ApplicationService service = new ApplicationService(repository, reads, configuration,
            new ObjectMapper(), Clock.fixed(now, ZoneOffset.UTC), inbox, checklists, null);
    private final IntakeApplication root = new IntakeApplication();
    private final IntakeSubmission submission = new IntakeSubmission();
    private final IntakeDocument paper = new IntakeDocument();

    @BeforeEach void pendingApplication() {
        root.id = 41L;
        root.roundId = 31L;
        root.studentId = 21L;
        root.status = "submitted";
        submission.id = 51L;
        paper.id = 61L;
        when(repository.findHoSoForApplicationConclude(41)).thenReturn(Map.of("dot_xet_id", 31L));
        when(repository.root(41)).thenReturn(root);
        when(repository.versions(41)).thenReturn(List.of(submission));
        when(repository.children(IntakeDocument.class, "versionId", 51L, "id")).thenReturn(List.of(paper));
        when(repository.findSinhVienForApplicationConclude(21L)).thenReturn(Map.of("nguoi_dung_id", 11L));
    }

    @Test void missingPdfConclusionDoesNotApproveTheChecklistOrMutateTheApplication() {
        assertThatThrownBy(() -> service.conclude(actor, 41, "\"fresh\"", "approved", null, now))
                .isInstanceOfSatisfying(IntakeProblem.class, error -> {
                    assertThat(error.status).isEqualTo(409);
                    assertThat(error.getMessage()).isEqualTo("APPLICATION_REVIEW_INCOMPLETE");
                });
        verifyNoInteractions(checklists, inbox);
        verify(repository, never()).change(any(), anyString(), any(), any());
    }

    @Test void acceptedContentAllowsApprovalWithoutAddingRetiredPaperChecks() {
        var content = new IntakeDocumentCheck();
        content.kind = "content";
        content.result = "pass";
        when(repository.children(IntakeDocumentCheck.class, "documentId", 61L, "id desc")).thenReturn(List.of(content));
        service.conclude(actor, 41, "\"fresh\"", "approved", null, now);
        verify(checklists).approve(root, submission, 9, now.atOffset(ZoneOffset.UTC));
        verify(repository).change(root, "approved", now.atOffset(ZoneOffset.UTC), null);
        verify(inbox).publish(root, 9, 11, "Hồ sơ đã được đồng ý", now.atOffset(ZoneOffset.UTC));
    }

    @Test void openSupplementPreventsPrematureApprovalEvenIfPdfPassed() {
        var content = new IntakeDocumentCheck();
        content.kind = "content";
        content.result = "pass";
        when(repository.children(IntakeDocumentCheck.class, "documentId", 61L, "id desc")).thenReturn(List.of(content));
        var supplement = new IntakeSupplement();
        supplement.id = 71L;
        supplement.status = "open";
        when(repository.children(IntakeSupplement.class, "applicationId", 41L, "id")).thenReturn(List.of(supplement));
        assertThatThrownBy(() -> service.conclude(actor, 41, "\"fresh\"", "approved", null, now))
                .hasMessage("APPLICATION_REVIEW_INCOMPLETE");
        verifyNoInteractions(checklists, inbox);
    }

    @Test void terminalApplicationCannotBeReviewedAgain() {
        root.status = "withdrawn";
        assertThatThrownBy(() -> service.conclude(actor, 41, "\"fresh\"", "approved", null, now))
                .hasMessage("APPLICATION_NOT_REVIEWABLE");
        verifyNoInteractions(checklists, inbox);
        verify(repository, never()).change(any(), anyString(), any(), any());
    }
}
