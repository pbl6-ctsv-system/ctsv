package pbl6.ctsv.shcn.phancongtonghop;

import java.util.*;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shcn.phancongtonghop.signing.*;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningGateway;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class BghSigningSchedulerTest {
    final BghSigningServiceTest f=new BghSigningServiceTest();
    final PhanCongSigningGateway ca=mock(PhanCongSigningGateway.class);
    BghSigningWorker worker;
    @BeforeEach void setup()throws Exception{
        f.setup();worker=new BghSigningWorker(f.manager,mock(AuthAccess.class),f.identities,pbl6.ctsv.shcn.shared.signing.WorkerIdentityFixture.verified(),f.ref,f.roots,f.repo,ca,f.files,BghSigningServiceTest.CLOCK);
        when(f.repo.dueRequests()).thenAnswer(a->{assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();return List.of(30L,31L);});
    }
    @Test void schedulerDispatchesWithoutBlockingTheSharedTimerOnCa(){
        var queued=new ArrayList<Long>();new BghSigningScheduler(worker,id->{BghSigningServiceTest.outside();queued.add(id);}).tick();
        assertThat(queued).containsExactly(30L,31L);verifyNoInteractions(ca,f.files);
    }
    @Test void fullExecutorLeavesDurableRequestsForNextTick(){
        var attempts=new AtomicInteger();var scheduler=new BghSigningScheduler(worker,id->{attempts.incrementAndGet();throw new RejectedExecutionException("synthetic full queue");});
        assertThatCode(scheduler::tick).doesNotThrowAnyException();assertThat(attempts.get()).isEqualTo(1);verifyNoInteractions(ca,f.files);
    }
}
