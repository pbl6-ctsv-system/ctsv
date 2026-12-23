package pbl6.ctsv.mghp.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.mghp.HandlerException.AuthorizationFailure;
import pbl6.ctsv.mghp.service.authz.MghpActors;
import pbl6.ctsv.mghp.service.intake.ApplicationService;
import pbl6.ctsv.mghp.service.intake.ApplicationUseCases;
import pbl6.ctsv.mghp.service.intake.MghpFiles;
import pbl6.ctsv.mghp.service.intake.MghpFileUseCases;
import pbl6.ctsv.shared.files.ManagedFiles;

/** No SQL/network: verifies transaction placement around the integration boundary. */
class MghpTransactionBoundaryTest {

    final AuthAccess.Principal principal = new AuthAccess.Principal("refactor-test", UUID.randomUUID(), 1);

    final FoundationAccess.Identity actor = new FoundationAccess.Identity(3L, null, principal);

    static class Transactions extends AbstractPlatformTransactionManager {

        final List<String> events = new ArrayList<>();

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
            events.add("begin");
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
            events.add("commit");
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
            events.add("rollback");
        }

    }

    @Test
    void fileDownloadRunsBetweenTwoShortTransactionsAndChecksAccessAgain() {
        var transactions = new Transactions();
        var foundation = mock(FoundationAccess.class);
        var policy = mock(MghpFiles.class);
        var files = mock(ManagedFiles.class);
        var pdf = new ManagedFiles.Pdf(17L, "sample.pdf", "a".repeat(64), new byte[] { 1, 2 });
        when(policy.canRead(17L, actor)).thenAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            transactions.events.add("check");
            return true;
        });
        when(foundation.identify(principal, true)).thenAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            transactions.events.add("identity");
            return actor;
        });
        when(files.read(17L)).thenAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            transactions.events.add("download");
            return pdf;
        });
        var useCases = new MghpFileUseCases(foundation, null, null, policy, files, transactions, null);
        assertThat(useCases.readDocument(principal, actor, 17L)).isSameAs(pdf);
        assertThat(transactions.events).containsExactly("begin", "check", "commit", "download", "begin", "identity",
                "check", "commit");
    }

    @Test
    void accessRevokedDuringDownloadRejectsTheResult() {
        var transactions = new Transactions();
        var foundation = mock(FoundationAccess.class);
        var policy = mock(MghpFiles.class);
        var files = mock(ManagedFiles.class);
        when(policy.canRead(17L, actor)).thenReturn(true, false);
        when(foundation.identify(principal, true)).thenReturn(actor);
        when(files.read(17L)).thenReturn(new ManagedFiles.Pdf(17L, "sample.pdf", "a".repeat(64), new byte[] { 1 }));
        var useCases = new MghpFileUseCases(foundation, null, null, policy, files, transactions, null);
        assertThatThrownBy(() -> useCases.readDocument(principal, actor, 17L))
            .isInstanceOfSatisfying(AuthorizationFailure.class, failure -> assertThat(failure.status()).isEqualTo(404));
        assertThat(transactions.events).containsExactly("begin", "commit", "begin", "rollback");
        verify(policy, times(2)).canRead(17L, actor);
    }

    @Test
    void deniedReadDoesNotStartNetworkDownload() {
        var transactions = new Transactions();
        var policy = mock(MghpFiles.class);
        var files = mock(ManagedFiles.class);
        var useCases = new MghpFileUseCases(null, null, null, policy, files, transactions, null);
        assertThatThrownBy(() -> useCases.readDocument(principal, actor, 17L)).isInstanceOf(AuthorizationFailure.class);
        verifyNoInteractions(files);
        assertThat(transactions.events).containsExactly("begin", "rollback");
    }

    @Test
    void applicationConclusionKeepsItsTransactionAndPropagatesTheOriginalFailure() {
        var transactions = new Transactions();
        var actors = mock(MghpActors.class);
        var writes = mock(ApplicationService.class);
        var now = Instant.parse("2026-12-22T02:00:00Z");
        var failure = new IllegalStateException("rollback probe");
        when(actors.management(principal)).thenAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            return actor;
        });
        when(writes.conclude(actor, 17L, "\"etag\"", "approved", null, now)).thenAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            throw failure;
        });
        var useCases = new ApplicationUseCases(actors, null, writes, null, null, null, transactions, null);
        assertThatThrownBy(() -> useCases.conclude(principal, "17", "\"etag\"", "approved", null, now))
            .isSameAs(failure);
        assertThat(transactions.events).containsExactly("begin", "rollback");
    }

}
