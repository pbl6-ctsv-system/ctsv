package pbl6.ctsv.hocbong.access;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.auth.AuthFailure;
import pbl6.ctsv.foundation.api.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class HocBongDataReadTest {
    final PlatformTransactionManager manager=mock(PlatformTransactionManager.class);
    final FoundationAccess identities=mock(FoundationAccess.class);
    final FoundationRoleAccess roles=mock(FoundationRoleAccess.class);
    final AuthAccess auth=mock(AuthAccess.class);
    final AuthAccess.Principal principal=new AuthAccess.Principal("SYN-timeout",UUID.randomUUID(),0);
    final AtomicReference<FoundationAccess.Identity> identity=new AtomicReference<>(new FoundationAccess.Identity(301,null,principal));
    final AtomicBoolean granted=new AtomicBoolean(true);
    final AtomicLong ticks=new AtomicLong();
    final ThreadLocal<Boolean> identityLock=ThreadLocal.withInitial(()->false);
    final List<String> events=new CopyOnWriteArrayList<>();
    HocBongAccess access;
    @BeforeEach void setup(){
        when(manager.getTransaction(any())).thenAnswer(c->{TransactionSynchronizationManager.setActualTransactionActive(true);TransactionDefinition d=c.getArgument(0);events.add("begin:"+d.getTimeout());return new SimpleTransactionStatus();});
        doAnswer(c->{identityLock.set(false);TransactionSynchronizationManager.setActualTransactionActive(false);events.add("commit");return null;}).when(manager).commit(any());
        doAnswer(c->{identityLock.set(false);TransactionSynchronizationManager.setActualTransactionActive(false);events.add("rollback");return null;}).when(manager).rollback(any());
        when(auth.requireCtsvAccess(principal,principal.accountId())).thenAnswer(c->{assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();events.add("online");return new AuthAccess.State(principal.accountId(),true,"0",true);});
        when(identities.identify(eq(principal),anyBoolean())).thenAnswer(c->{assertThat((boolean)c.getArgument(1)).as("online Auth must be outside the local TX").isFalse();identityLock.set(true);events.add("identity");return identity.get();});
        when(roles.findActiveGlobalRole(anyLong(),eq("HOC_BONG"),eq("cv_ctsv"))).thenAnswer(c->granted.get()?Optional.of(new FoundationRoleAccess.ActiveRole(74)):Optional.empty());
        access=new HocBongAccess(manager,identities,roles,pbl6.ctsv.hocbong.access.HocBongAuthzFixture.port(user->granted.get()),ticks::get);
    }
    @AfterEach void clear(){TransactionSynchronizationManager.clear();identityLock.remove();}
    @Test void onlineChecksAreOutsideTxAndIdentityIsUnlockedForTheEntireSourceTx(){
        assertThat(access.docDuLieu(auth,principal,()->{assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();assertThat(identityLock.get()).isFalse();events.add("facts");return "data";})).isEqualTo("data");
        assertThat(events).containsExactly("online","begin:2","identity","commit","begin:15","facts","commit","online","begin:2","identity","commit");
    }
    @Test void missingCapabilityCannotReadFacts(){granted.set(false);var calls=new AtomicInteger();assertThatThrownBy(()->access.docDuLieu(auth,principal,()->calls.incrementAndGet())).hasMessage("PERMISSION_DENIED");assertThat(calls).hasValue(0);}
    @Test void revokedCapabilityAfterReadDoesNotReturnTheData()throws Exception{assertThatThrownBy(()->access.docDuLieu(auth,principal,()->{granted.set(false);return "private data";})).hasMessage("PERMISSION_DENIED");granted.set(true);assertFullCapacity();}
    @Test void changedBindingOrStudentAfterReadDoesNotReturnData(){assertThatThrownBy(()->access.docDuLieu(auth,principal,()->{identity.set(new FoundationAccess.Identity(301,99L,principal));return "private data";})).hasMessage("FORBIDDEN");}
    @Test void readPermissionDoesNotDependOnHistoricalRoleIdentifier(){when(roles.findActiveGlobalRole(301,"HOC_BONG","cv_ctsv")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(74)),Optional.of(new FoundationRoleAccess.ActiveRole(75)));assertThat(access.docDuLieu(auth,principal,()->"private data")).isEqualTo("private data");verifyNoInteractions(roles);}
    @Test void onlineRevocationAfterReadDoesNotReturnData(){var failure=mock(AuthFailure.class);when(auth.requireCtsvAccess(principal,principal.accountId())).thenReturn(new AuthAccess.State(principal.accountId(),true,"0",true)).thenThrow(failure);assertThatThrownBy(()->access.docDuLieu(auth,principal,()->"private data")).isSameAs(failure);}
    @Test void originalOnlineAuthorizationFailureIsPreserved(){var failure=mock(AuthFailure.class);when(auth.requireCtsvAccess(principal,principal.accountId())).thenThrow(failure);assertThatThrownBy(()->access.docDuLieu(auth,principal,()->"never")).isSameAs(failure);verifyNoInteractions(manager,identities,roles);}
    @Test void sourceExceptionRollsBackWithoutReauthAndReleasesAdmission()throws Exception{var failure=new IllegalStateException("SYN source failed");assertThatThrownBy(()->access.docDuLieu(auth,principal,()->{throw failure;})).isSameAs(failure);verify(auth,times(1)).requireCtsvAccess(principal,principal.accountId());assertThat(events).contains("rollback");assertFullCapacity();}
    @Test void callerTransactionIsRejectedBeforeAnyAuthorization(){TransactionSynchronizationManager.setActualTransactionActive(true);assertThatThrownBy(()->access.docDuLieu(auth,principal,()->"never")).isInstanceOf(IllegalStateException.class);verifyNoInteractions(auth,manager,identities,roles);}
    @Test void cpuResultPastBudgetIsNotReturnedAndDoesNotStartAnotherAuthorization()throws Exception{assertThatThrownBy(()->access.docDuLieu(auth,principal,()->{ticks.set(TimeUnit.SECONDS.toNanos(20));return "late";})).hasMessage("DEPENDENCY_UNAVAILABLE");verify(auth,times(1)).requireCtsvAccess(principal,principal.accountId());assertFullCapacity();}
    @Test void thirdHeavyReadFailsWithoutQueueingAndPermitsAreReturned()throws Exception{assertFullCapacity();}
    void assertFullCapacity()throws Exception{
        var entered=new CountDownLatch(2);var release=new CountDownLatch(1);var executor=Executors.newFixedThreadPool(2);
        Callable<String> held=()->access.docDuLieu(auth,principal,()->{entered.countDown();try{if(!release.await(5,TimeUnit.SECONDS))throw new AssertionError("test did not release read");}catch(InterruptedException e){Thread.currentThread().interrupt();throw new AssertionError(e);}return "done";});
        var first=executor.submit(held);var second=executor.submit(held);
        try{assertThat(entered.await(3,TimeUnit.SECONDS)).isTrue();assertThatThrownBy(()->access.docDuLieu(auth,principal,()->{throw new AssertionError("third source must not start");})).hasMessage("DEPENDENCY_UNAVAILABLE");}
        finally{release.countDown();executor.shutdown();}
        assertThat(first.get(3,TimeUnit.SECONDS)).isEqualTo("done");assertThat(second.get(3,TimeUnit.SECONDS)).isEqualTo("done");assertThat(access.docDuLieu(auth,principal,()->"next")).isEqualTo("next");
    }
}
