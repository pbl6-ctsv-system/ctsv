package pbl6.ctsv.drl.service.publication;

import com.microsoft.sqlserver.jdbc.SQLServerError;
import com.microsoft.sqlserver.jdbc.SQLServerException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import pbl6.ctsv.drl.authz.DrlContextualRoleContributor;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.publication.DrlPublicationRepository;
import pbl6.ctsv.drl.repository.publication.DrlPublicationRepository.State;
import pbl6.ctsv.drl.repository.review.DrlReviewRepository;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;

class DrlPublicationServiceTest {
    private DrlPublicationRepository store;
    private DrlReviewRepository reviews;
    private FoundationAuthzPort authz;
    private StudentReferenceSource students;
    private PlatformTransactionManager tx;
    private DrlPublicationService service;

    @BeforeEach
    void setup() {
        store = mock(DrlPublicationRepository.class);
        reviews = mock(DrlReviewRepository.class);
        authz = mock(FoundationAuthzPort.class);
        students = mock(StudentReferenceSource.class);
        tx = mock(PlatformTransactionManager.class);
        when(tx.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        when(authz.checkManagement(anyLong(), any(), anyString())).thenReturn(AuthorizationDecision.allow());
        service = new DrlPublicationService(store, reviews, authz, students, tx, mock(DrlContextualRoleContributor.class));
    }

    @Test
    void progressPreservesReadKillSwitchWhenApprovalIsOutsideRole() {
        when(authz.checkManagement(11, DRL, "drl.round.approve"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
        when(authz.checkManagement(11, DRL, "drl.round.read"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.FEATURE_DISABLED_BY_KILLSWITCH));

        assertThatThrownBy(() -> service.progress(11, 84))
                .isInstanceOfSatisfying(DrlProblem.class, problem -> {
                    assertThat(problem.status().value()).isEqualTo(403);
                    assertThat(problem.errorCode()).isEqualTo("FEATURE_DISABLED_BY_KILLSWITCH");
                    assertThat(problem.authzAction()).isEqualTo("RELOAD_CAPABILITIES");
                });
    }

    @Test
    void publishTranslatesSqlTriggerDataAccessExceptionToDrlProblem() {
        when(store.state(84L)).thenReturn(new State(false, 1L, 1, 1, 1, 1, 1, 1, 1, 1));
        var sql = mock(SQLServerException.class);
        var meta = mock(SQLServerError.class);
        when(meta.getProcedureName()).thenReturn("TR_RLDot_PhienBan");
        when(sql.getErrorCode()).thenReturn(51703);
        when(sql.getSQLServerError()).thenReturn(meta);
        doThrow(new DataIntegrityViolationException("trigger", sql)).when(store).publish(84L, 11L, 1L);

        assertThatThrownBy(() -> service.publish(11L, 84L))
                .isInstanceOfSatisfying(DrlProblem.class, problem -> {
                    assertThat(problem.status().value()).isEqualTo(409);
                    assertThat(problem.errorCode()).isEqualTo("DRL_PUBLICATION_NOT_READY");
                });
    }

    @Test
    void classesExecutesCountAndPageInsideOneTransaction() {
        when(reviews.confirmedCount(84L)).thenReturn(1L);
        when(reviews.confirmedPage(84L, 0, 20)).thenReturn(List.of());
        when(students.classIdentities(any())).thenReturn(java.util.Map.of());

        var result = service.classes(11L, 84L, 0, 20);
        assertThat(result.page().totalElements()).isEqualTo(1L);
        verify(tx).getTransaction(any());
        verify(tx).commit(any());
    }
}
