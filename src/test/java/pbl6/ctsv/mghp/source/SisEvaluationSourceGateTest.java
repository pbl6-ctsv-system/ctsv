package pbl6.ctsv.mghp.source;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.mghp.service.authz.MghpActors;
import pbl6.ctsv.mghp.service.evaluation.EvaluationService;
import pbl6.ctsv.mghp.service.evaluation.EvaluationUseCases;
import pbl6.ctsv.mghp.service.source.MghpTrainingSourceService;

class SisEvaluationSourceGateTest {
    @Test void editingAnAlreadyConvertedLegacyAssessmentStillOpensItsSisGate() {
        var access = mock(MghpActors.class);
        var service = mock(EvaluationService.class);
        var training = mock(MghpTrainingSourceService.class);
        when(service.hasSisSource(17L)).thenReturn(true);
        var manager = new AbstractPlatformTransactionManager() {
            protected Object doGetTransaction() { return new Object(); }
            protected void doBegin(Object transaction, TransactionDefinition definition) {}
            protected void doCommit(DefaultTransactionStatus status) {}
            protected void doRollback(DefaultTransactionStatus status) {}
        };
        doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            return null;
        }).when(training).openRead();
        var body = new ObjectMapper().createObjectNode().put("processId", "81").putNull("trainingResolution");
        new EvaluationUseCases(access, service, manager, training).update(null, "17", body, "etag");
        var order = inOrder(service, training);
        order.verify(service).hasSisSource(17L);
        order.verify(training).openRead();
        order.verify(service).update(null, 17L, body, "etag");
    }
}
