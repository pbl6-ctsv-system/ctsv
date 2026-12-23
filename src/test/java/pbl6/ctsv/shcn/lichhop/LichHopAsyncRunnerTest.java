package pbl6.ctsv.shcn.lichhop;

import org.junit.jupiter.api.Test;
import pbl6.ctsv.shcn.lichhop.config.LichHopSchedulingProperties;
import pbl6.ctsv.shcn.lichhop.service.*;
import static org.mockito.Mockito.*;

class LichHopAsyncRunnerTest {
    final LichHopService service=mock(LichHopService.class);
    final LichHopService.Job job=new LichHopService.Job(7,"01234567-0000-0000-0000-000000000001",31,null,null,null);
    final LichHopAsyncRunner runner=new LichHopAsyncRunner(service,Runnable::run,new LichHopSchedulingProperties());
    @Test void exceptionIsConvertedToDurableRequestFailure(){doThrow(new IllegalStateException()).when(service).process(job);runner.run(job);verify(service).fail(eq(job),anyString());}
    @Test void cleanupRetriesAreBoundedAndWatchdogRemainsAvailable(){doThrow(new IllegalStateException()).when(service).process(job);doThrow(new IllegalStateException()).when(service).fail(eq(job),anyString());runner.run(job);verify(service,times(3)).fail(eq(job),anyString());runner.tick();verify(service).recoverStale();}
    @Test void successfulRequestDoesNotInvokeFailureCleanup(){runner.submit(job);verify(service).process(job);verify(service,never()).fail(any(),anyString());}

    @Test void revokedJobRecordsPermissionReasonForItsCleanup(){
        doThrow(new pbl6.ctsv.shcn.lichhop.exception.LichHopFailure(403,"PERMISSION_REVOKED_OR_CHANGED")).when(service).process(job);
        runner.run(job);
        verify(service).fail(eq(job),contains("Quyền xếp lịch"));
    }
}
