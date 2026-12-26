package pbl6.ctsv.drl.service.signing;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.drl.dto.signing.DrlReconciliationResponse.QueueRow;
import pbl6.ctsv.drl.repository.signing.DrlReconciliationQueue;
import pbl6.ctsv.drl.repository.signing.DrlReconciliationQueue.Row;
import pbl6.ctsv.drl.repository.signing.DrlSigningFlowRepository;
import pbl6.ctsv.drl.repository.signing.DrlSigningFlowRepository.Step;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.when;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;

class DrlReconciliationEvidenceTest {
    @Test
    void unknownSignWithoutAuthoritativeEvidenceCannotBeAcceptedOrReopened() {
        var authz = mock(FoundationAuthzPort.class);
        when(authz.checkManagement(11L, DRL, "drl.signing.reconcile")).thenReturn(AuthorizationDecision.allow());
        var item = new QueueRow("84", "SIGN", "PENDING_RECONCILIATION", "start", "update", false, List.of(), null);
        var row = new Row(item, 42, 17, new byte[8], true, "gvcn", 12L, 13L, 12, "OPEN",
                new DrlReconciliationQueue.Scope("1", "RL", "HK", 2, 3), "BIEN_BAN");
        var step = mock(Step.class);
        when(step.fence()).thenReturn(row.fence());
        when(step.phase()).thenReturn("SIGN");
        var provider = mock(DrlSigningPort.class);
        when(provider.enabled()).thenReturn(true);
        when(provider.recoveryStatus(step.request())).thenReturn("SUMMARY_ONLY");
        try (var queue = mockConstruction(DrlReconciliationQueue.class, (q, context) ->
                when(q.find(84)).thenReturn(Optional.of(row)));
             var flow = mockConstruction(DrlSigningFlowRepository.class, (f, context) ->
                     when(f.load(84)).thenReturn(step))) {
            var service = new DrlReconciliationService(mock(JdbcTemplate.class), mock(PlatformTransactionManager.class),
                    null, null, authz, null, provider, new ObjectMapper(), Clock.systemUTC(), mock(pbl6.ctsv.foundation.api.StudentReferenceSource.class));
            var detail = service.get(new UserIdentity(11, null, 37L), 84).detail();
            assertThat(detail.recoveryStatus()).isEqualTo("SUMMARY_ONLY");
            assertThat(detail.evidenceRef()).isNull();
            assertThat(detail.allowedActions()).isEmpty();
        }
    }
}
