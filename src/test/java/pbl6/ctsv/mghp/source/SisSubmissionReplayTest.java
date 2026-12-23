package pbl6.ctsv.mghp.source;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess.Identity;
import pbl6.ctsv.mghp.entity.intake.IntakeApplication;
import pbl6.ctsv.mghp.entity.intake.IntakeSubmission;
import pbl6.ctsv.mghp.service.authz.MghpActors;
import pbl6.ctsv.mghp.service.intake.ApplicationService;
import pbl6.ctsv.mghp.service.intake.ApplicationUseCases;
import pbl6.ctsv.mghp.service.source.MghpTrainingSourceService;

class SisSubmissionReplayTest {
    @Test void sisSupplementPayloadDoesNotReadTheRetiredProcessField() {
        var mapper = new ObjectMapper();
        var input = mapper.createObjectNode();
        for (String field : ApplicationService.FIELDS) input.putNull(field);
        input.put("operationId", UUID.randomUUID().toString());
        input.put("roundId", "71");
        input.put("policyVersionId", "81");
        input.put("sourceReference", "a".repeat(64));
        var principal = new AuthAccess.Principal("student", UUID.randomUUID(), 1);
        var actor = new Identity(61, 71L, principal);
        var repository = mock(pbl6.ctsv.mghp.repository.intake.IntakeRepository.class);
        var configuration = mock(pbl6.ctsv.mghp.service.round.IntakeConfiguration.class);
        var service = new pbl6.ctsv.mghp.service.intake.SupplementService(repository, null,
                mock(ApplicationService.class), configuration, null, mapper);
        // A missing request must be a scoped 404, after accepting the SIS payload shape.
        assertThatThrownBy(() -> service.respond(actor, 91, input, "tag", Instant.now()))
                .isInstanceOf(pbl6.ctsv.mghp.HandlerException.IntakeProblem.class)
                .hasFieldOrPropertyWithValue("status", 404);
        verify(repository).findYeuCauBoSungForSupplementRespond(91, actor.studentId());
    }

    @Test void anAcceptedReplayDoesNotDependOnTheCurrentSyncSource() {
        var principal = new AuthAccess.Principal("student", UUID.randomUUID(), 1);
        var actor = new Identity(61, 71L, principal);
        var actors = mock(MghpActors.class);
        when(actors.personal(principal)).thenReturn(actor);
        var writes = mock(ApplicationService.class);
        var training = mock(MghpTrainingSourceService.class);
        var manager = mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());
        var body = new ObjectMapper().createObjectNode().put("operationId", UUID.randomUUID().toString());
        var root = new IntakeApplication();
        root.id = 81L;
        var submission = new IntakeSubmission();
        submission.id = 91L;
        when(writes.acceptedReplay(actor, body, "initial", null)).thenReturn(new ApplicationService.Accepted(root, submission, true));
        var useCases = new ApplicationUseCases(actors, null, writes, null, null, null, manager, training);
        var reply = useCases.submit(principal, null, body, null, Instant.parse("2026-12-22T10:00:00Z"));
        assertThat(reply.replay()).isTrue();
        assertThat(reply.applicationId()).isEqualTo("81");
        verifyNoInteractions(training);
        verify(writes, never()).submit(any(), any(), any(), any(), any());
    }
}
