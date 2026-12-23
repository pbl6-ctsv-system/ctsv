package pbl6.ctsv.mghp.application;

import java.time.*;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.repository.signing.SigningRepository;
import pbl6.ctsv.mghp.service.authz.MghpAuthorization;
import pbl6.ctsv.mghp.service.round.IntakeConfiguration;
import pbl6.ctsv.mghp.service.signing.SigningAccess;
import pbl6.ctsv.mghp.service.signing.SigningArtifacts;
import pbl6.ctsv.mghp.service.signing.SigningProvider;
import pbl6.ctsv.mghp.service.signing.SigningResultSpool;
import pbl6.ctsv.mghp.service.signing.SigningSupportJournal;
import pbl6.ctsv.mghp.service.signing.SigningWorker;
import pbl6.ctsv.shared.ca.*;
import static org.mockito.Mockito.*;


import java.util.*;
import pbl6.ctsv.shared.files.ManagedFiles;
import static org.junit.jupiter.api.Assertions.*;
class SigningWorkerAuthorizationTest {
 @Test void revokedPermissionBeforeDispatchLeavesDurableFailureWithoutAnyCaCall(){check("queued");}
 @Test void revokedPermissionAfterUploadDoesNotLeaveAnEndlesslyQueuedWorkItem(){check("uploaded");}
 void check(String phase){
  var repository=mock(SigningRepository.class);var access=mock(SigningAccess.class);var ca=mock(SigningProvider.class);var config=mock(IntakeConfiguration.class);var files=mock(ManagedFiles.class);var journal=mock(SigningSupportJournal.class);var spool=mock(SigningResultSpool.class);var manager=mock(PlatformTransactionManager.class);
  when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());when(journal.spool()).thenReturn(spool);when(spool.read(any())).thenReturn(Optional.empty());
  var principal=new AuthAccess.Principal("local",UUID.randomUUID(),1);var work=new SigningRepository.Work(1,2,3,UUID.randomUUID(),4,"a".repeat(64),phase,null,null,principal);when(repository.work(2)).thenReturn(work);
  var worker=spy(new SigningWorker(repository,access,config,ca,files,mock(SigningArtifacts.class),manager,Clock.systemUTC(),journal));
  doThrow(new pbl6.ctsv.mghp.HandlerException.AuthorizationFailure(403,"PERMISSION_REVOKED_OR_CHANGED","RELOAD_CAPABILITIES")).when(worker).dispatchPermission(work);
  assertTrue(worker.runRequest(2));verify(repository).error(work,null,"failed","SIGNING_AUTHORIZATION_REVOKED",false);verify(journal).report(eq(work),eq("queued"),any(CaFailure.class));verify(repository,never()).claim(any(),any());verifyNoInteractions(ca,files);
 }
}
