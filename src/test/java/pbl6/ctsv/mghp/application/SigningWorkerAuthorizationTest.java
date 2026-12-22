package pbl6.ctsv.mghp.application;
import java.time.*;import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.authz.MghpAuthorization;
import pbl6.ctsv.mghp.configuration.IntakeConfiguration;
import pbl6.ctsv.shared.ca.*;import pbl6.ctsv.shared.files.ManagedFiles;
import static org.mockito.Mockito.*;import static org.junit.jupiter.api.Assertions.*;
class SigningWorkerAuthorizationTest {
 @Test void revokedPermissionBeforeDispatchLeavesDurableFailureWithoutAnyCaCall(){check("queued");}
 @Test void revokedPermissionAfterUploadDoesNotLeaveAnEndlesslyQueuedWorkItem(){check("uploaded");}
 void check(String phase){
  var repository=mock(SigningRepository.class);var access=mock(SigningAccess.class);var ca=mock(SigningProvider.class);var config=mock(IntakeConfiguration.class);var files=mock(ManagedFiles.class);var journal=mock(SigningSupportJournal.class);var spool=mock(SigningResultSpool.class);var manager=mock(PlatformTransactionManager.class);
  when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());when(journal.spool()).thenReturn(spool);when(spool.read(any())).thenReturn(Optional.empty());
  var principal=new AuthAccess.Principal("local",UUID.randomUUID(),1);var work=new SigningRepository.Work(1,2,3,UUID.randomUUID(),4,"a".repeat(64),phase,null,null,principal);when(repository.work(2)).thenReturn(work);
  var worker=spy(new SigningWorker(repository,access,config,ca,files,mock(SigningArtifacts.class),manager,Clock.systemUTC(),journal));
  doThrow(new MghpAuthorization.Failure(403,"PERMISSION_REVOKED_OR_CHANGED","RELOAD_CAPABILITIES")).when(worker).dispatchPermission(work);
  assertTrue(worker.runRequest(2));verify(repository).error(work,null,"failed","SIGNING_AUTHORIZATION_REVOKED",false);verify(journal).report(eq(work),eq("queued"),any(CaFailure.class));verify(repository,never()).claim(any(),any());verifyNoInteractions(ca,files);
 }
}
