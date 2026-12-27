package pbl6.ctsv.mghp.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.mghp.HandlerException.AuthorizationFailure;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.config.SigningOptions;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;
import pbl6.ctsv.mghp.entity.signing.SigningLink;
import pbl6.ctsv.mghp.entity.signing.SigningRequest;
import pbl6.ctsv.mghp.entity.signing.SigningStep;
import pbl6.ctsv.mghp.repository.signing.SigningRepository;
import pbl6.ctsv.mghp.service.round.IntakeConfiguration;
import pbl6.ctsv.mghp.service.signing.*;
import pbl6.ctsv.shared.files.ManagedFiles;

class SigningPreparationTest {
    private final SigningRepository repository = mock(SigningRepository.class);
    private final SigningAccess access = mock(SigningAccess.class);
    private final SigningOptions options = mock(SigningOptions.class);
    private final SigningDocuments documents = mock(SigningDocuments.class);
    private final SigningReads reads = mock(SigningReads.class);
    private final ManagedFiles files = mock(ManagedFiles.class);
    private final SigningService service = new SigningService(repository, access, documents, reads, options,
            mock(IntakeConfiguration.class), files, mock(PlatformTransactionManager.class),
            mock(SigningSupportJournal.class));

    private void configureMinutes() {
        when(access.specialist(null)).thenReturn(new FoundationAccess.Identity(20021L, null, null));
        var link = new SigningLink();
        link.state = "current";
        link.minutesId = 9L;
        when(repository.link(10L)).thenReturn(link);
        when(repository.minutesCompleted(link)).thenReturn(true);
        when(options.plan(true)).thenReturn(new SigningOptions.Plan("TEST", 2L, UUID.randomUUID(), List.of(
                new SigningOptions.Signer(20021L, "chuyen_vien", "first@example.invalid", "fixture first"),
                new SigningOptions.Signer(5L, "pho_hieu_truong", "last@example.invalid", "fixture final"))));
        when(access.canSignStep(20021L, "chuyen_vien")).thenReturn(true);
    }

    @Test
    void staleConfiguredSignerIsAConfigurationFailureBeforeAnySigningDataIsWritten() {
        configureMinutes();
        doThrow(new AuthorizationFailure(403, "PERMISSION_DENIED", "NONE"))
                .when(access).require(5L, "pho_hieu_truong");

        assertThatThrownBy(() -> service.prepare(null, 10L, new ObjectMapper().createObjectNode()))
                .isInstanceOfSatisfying(IntakeProblem.class, error -> {
                    assertThat(error.status).isEqualTo(503);
                    assertThat(error.getMessage()).isEqualTo("SIGNING_CONFIGURATION_REQUIRED");
                });
        verify(repository, never()).save(any());
        verifyNoInteractions(files);
    }

    @Test
    void callerWithoutPreparePermissionStillReceivesTheOriginalDenial() {
        var denial = new AuthorizationFailure(403, "PERMISSION_DENIED", "NONE");
        when(access.specialist(null)).thenThrow(denial);

        assertThatThrownBy(() -> service.prepare(null, 10L, new ObjectMapper().createObjectNode()))
                .isSameAs(denial);
        verifyNoInteractions(repository, options, files);
    }

    @Test
    void validPlanCreatesTwoWaitingStepsWithoutCallingExternalSigning() {
        configureMinutes();
        when(access.canSignStep(5L, "pho_hieu_truong")).thenReturn(true);
        when(documents.now()).thenReturn(OffsetDateTime.parse("2026-12-26T00:00:00Z"));
        when(repository.save(any(SigningRequest.class))).thenAnswer(call -> {
            SigningRequest request = call.getArgument(0);
            request.id = 77L;
            return request;
        });
        when(reads.request(77L, 20021L)).thenReturn(new ApplicationDetail(Map.of("id", "77"), "\"tag\""));

        var result = service.prepare(null, 10L, new ObjectMapper().createObjectNode());

        assertThat(result.created()).isTrue();
        verify(repository, times(2)).save(any(SigningStep.class));
        verifyNoInteractions(files);
    }
}
