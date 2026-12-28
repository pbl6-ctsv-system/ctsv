package pbl6.ctsv.shcn.phancongtonghop;

import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shared.ca.*;
import pbl6.ctsv.shared.ca.CaProviderDtos.*;
import pbl6.ctsv.shared.files.*;
import pbl6.ctsv.shcn.phancongtonghop.reference.PhanCongTongHopReferencePort.Actor;
import pbl6.ctsv.shcn.phancongtonghop.signing.*;
import pbl6.ctsv.shcn.phancongtonghop.signing.BghSigningRepository.*;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningGateway;
import static pbl6.ctsv.shcn.phancongtonghop.BghSigningServiceTest.*;
import static pbl6.ctsv.shcn.phancongtonghop.exception.PhanCongTongHopFailure.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** BGH-WRK: real worker and CMS verification; repository, CA and private storage are isolated doubles. */
class BghSigningWorkerTest {
    final BghSigningServiceTest f=new BghSigningServiceTest();
    final PhanCongSigningGateway ca=mock(PhanCongSigningGateway.class);
    final AuthAccess auth=mock(AuthAccess.class);
    final AtomicReference<WorkRow> work=new AtomicReference<>();
    final AtomicReference<Receipt> receipt=new AtomicReference<>();
    final List<String> calls=new ArrayList<>();
    final UUID external=UUID.randomUUID(),certificate=UUID.randomUUID();
    BghSigningWorker worker;
    byte[] signed;
    Certificate cert;
    @BeforeEach void setup()throws Exception{
        f.setup();signed=pbl6.ctsv.ca.CaPdfSignatureVerifierTest.signed(f.bytes,101);
        cert=new Certificate(certificate,UUID.randomUUID(),"Synthetic CA signer","CA-101","active",CLOCK.instant().minusSeconds(600),CLOCK.instant().plusSeconds(600),true,true);
        f.request.set(f.request("queued",null,null));f.step.set(f.step("queued"));work.set(f.work("queued",null));
        when(f.repo.latestWork(30)).thenAnswer(a->Optional.of(work.get()));when(f.repo.danhSachIdByRequest(30)).thenReturn(Optional.of(1L));
        when(f.repo.claim(any(),any())).thenAnswer(a->{var w=work.get();if(w.leaseUntil()!=null&&w.leaseUntil().toInstant().isAfter(CLOCK.instant()))return false;work.set(copy(w,w.phase(),a.getArgument(1),OffsetDateTime.now(CLOCK).plusMinutes(5),null,false));return true;});
        doAnswer(a->{var w=work.get();work.set(copy(w,a.getArgument(2),a.getArgument(1),OffsetDateTime.now(CLOCK).plusMinutes(5),null,Set.of("upload_intent","sign_intent").contains(a.getArgument(2,String.class))));return null;}).when(f.repo).updatePhase(any(),any(),any());
        when(f.repo.findReceipt(anyLong())).thenAnswer(a->Optional.ofNullable(receipt.get()));
        doAnswer(a->{receipt.set(a.getArgument(3));return null;}).when(f.repo).recordReceipt(any(),any(),anyLong(),any());
        doAnswer(a->{outside();calls.add("certificates");return new Certificates("staff.c@dut.udn.vn",List.of(cert));}).when(ca).certificates(any());
        when(ca.upload(any(),any(),any())).thenAnswer(a->{outside();assertThat(work.get().phase()).isEqualTo("upload_intent");calls.add("upload");return new Uploaded(external,f.hash,CATEGORY,1,"draft",false);});
        when(ca.sign(any(),any(),any(),any(),any())).thenAnswer(a->{outside();assertThat(work.get().phase()).isEqualTo("sign_intent");calls.add("sign");return validReceipt();});
        when(ca.download(any())).thenAnswer(a->{outside();calls.add("download");return signed;});
        when(f.files.committed(any(),anyLong(),any())).thenAnswer(a->{outside();return Optional.empty();});
        when(f.files.store(any(),anyLong(),any(),any())).thenAnswer(a->{outside();calls.add("store");assertThat(a.getArgument(0,UUID.class)).isEqualTo(work.get().operation());assertThat(a.getArgument(2,byte[].class)).isEqualTo(signed);return new ManagedFiles.Info(91,7L,"signed.pdf",signed.length,CaPdfPreflight.sha256(signed),true);});
        doAnswer(a->{f.state.set("CO_HIEU_LUC");work.set(copy(work.get(),"completed",null,null,null,false));return null;}).when(f.repo).completeSigning(any(),any(),eq(1L),eq("2026-2027"),eq(91L),any());
        doAnswer(a->{var w=work.get();boolean unknown=a.getArgument(4);work.set(copy(w,unknown?"unknown":a.getArgument(2),w.lease(),null,a.getArgument(3),unknown));return null;}).when(f.repo).recordError(any(),nullable(UUID.class),any(),any(),anyBoolean());
        worker=new BghSigningWorker(f.manager,auth,f.identities,pbl6.ctsv.shcn.shared.signing.WorkerIdentityFixture.verified(),f.ref,f.roots,f.repo,ca,f.files,CLOCK);
    }
    Receipt validReceipt(){return new Receipt(UUID.randomUUID(),external,certificate,"CA-101","staff.c@dut.udn.vn","Synthetic CA signer",f.hash,CaPdfPreflight.sha256(signed),CLOCK.instant(),"valid");}
    static WorkRow copy(WorkRow w,String phase,UUID lease,OffsetDateTime until,String error,boolean uncertain){return new WorkRow(w.id(),w.requestId(),w.stepId(),w.operation(),w.inputFileId(),w.inputHash(),phase,uncertain,lease,until,w.principal(),error);}
    @Test void completeVerifiesRealCmsAndActivatesOnlyAfterStore(){
        assertThat(worker.runRequest(30)).isTrue();assertThat(f.state.get()).isEqualTo("CO_HIEU_LUC");
        assertThat(calls).containsExactly("certificates","upload","sign","download","store");
        var order=inOrder(f.repo,f.roots);order.verify(f.repo).lockYear("2026-2027");order.verify(f.repo).completeSigning(any(),any(),eq(1L),eq("2026-2027"),eq(91L),eq(CaPdfPreflight.sha256(signed)));order.verify(f.roots).audit(7,"SHCN_TONG_HOP_BGH_SIGN_COMPLETED",1,null);
        verify(auth,atLeast(3)).requireAcceptedWorkAccess(f.principal,f.principal.accountId());
        assertThat(worker.runRequest(30)).isFalse();verify(ca,times(1)).sign(any(),any(),any(),any(),any());
    }
    @Test void revokedQueuedPermissionStopsBeforeAnyCaCall(){
        when(f.ref.quyen(any())).thenReturn(new Actor(7,"revoked",true,false,false,false,false));worker.runRequest(30);
        assertThat(work.get().error()).isEqualTo("SIGNING_AUTHORIZATION_REVOKED");assertWaiting();verifyNoInteractions(ca);
    }
    @Test void authorizationLocksPrecedeRootLocksToMatchHttpTransactions(){
        var order=new ArrayList<String>();
        when(f.identities.identify(f.principal,false)).thenAnswer(a->{order.add("identity");return new pbl6.ctsv.foundation.api.FoundationAccess.Identity(7,null,f.principal);});
        when(f.roots.lock(1)).thenAnswer(a->{order.add("root");return Optional.of(f.root);});
        worker.runRequest(30);assertThat(order.getFirst()).isEqualTo("identity");assertThat(f.state.get()).isEqualTo("CO_HIEU_LUC");
    }
    @Test void postReceiptPhaseWithoutReceiptNeverFallsBackToSigning(){
        work.set(copy(work.get(),"storage",null,null,null,false));worker.runRequest(30);
        assertThat(work.get().phase()).isEqualTo("unknown");assertWaiting();verifyNoInteractions(ca,f.files);
    }
    @Test void permissionRevokedAfterCertificateLookupStopsBeforeUpload(){
        when(ca.certificates(any())).thenAnswer(a->{when(f.ref.quyen(any())).thenReturn(new Actor(7,"revoked",true,false,false,false,false));return new Certificates("staff.c@dut.udn.vn",List.of(cert));});
        worker.runRequest(30);assertWaiting();verify(ca,never()).upload(any(),any(),any());assertThat(work.get().error()).isEqualTo("SIGNING_AUTHORIZATION_REVOKED");
    }
    @Test void permissionRevokedDuringOriginalDownloadStopsBeforeCertificateLookup(){
        doAnswer(a->{outside();when(f.ref.quyen(any())).thenReturn(new Actor(7,"revoked",true,false,false,false,false));return new ManagedFiles.Pdf(90,"input.pdf",f.hash,f.bytes);}).when(f.files).read(90);
        worker.runRequest(30);assertWaiting();verifyNoInteractions(ca);assertThat(work.get().error()).isEqualTo("SIGNING_AUTHORIZATION_REVOKED");
    }
    @Test void ambiguousCertificateIsSafeFailureBeforeDispatch(){
        when(ca.certificates(any())).thenReturn(new Certificates("staff.c@dut.udn.vn",List.of(cert,cert)));worker.runRequest(30);
        assertWaiting();assertThat(work.get().error()).isEqualTo("CA_CERTIFICATE_SELECTION_REQUIRED");verify(ca,never()).upload(any(),any(),any());
    }
    @Test void signTimeoutBecomesUnknownAndCannotBeAutomaticallyReplayed(){
        doThrow(new CaFailure("CA_TIMEOUT",0,true)).when(ca).sign(any(),any(),any(),any(),any());worker.runRequest(30);
        assertWaiting();assertThat(work.get().phase()).isEqualTo("unknown");assertThat(work.get().externalMayHaveChanged()).isTrue();
        assertThat(worker.runRequest(30)).isFalse();verify(ca,times(1)).sign(any(),any(),any(),any(),any());verify(ca,never()).download(any());
    }
    @Test void expiredSignIntentWithoutReceiptBecomesUnknownWithoutPosting(){
        work.set(copy(work.get(),"sign_intent",UUID.randomUUID(),OffsetDateTime.now(CLOCK).minusSeconds(1),null,true));
        assertThat(worker.runRequest(30)).isFalse();assertThat(work.get().phase()).isEqualTo("unknown");assertWaiting();verifyNoInteractions(ca);
    }
    @Test void liveLeaseIsNotClaimedByAnotherWorker(){
        work.set(copy(work.get(),"queued",UUID.randomUUID(),OffsetDateTime.now(CLOCK).plusMinutes(1),null,false));
        assertThat(worker.runRequest(30)).isFalse();verifyNoInteractions(ca,f.files);assertWaiting();
    }
    @Test void storageFailureKeepsReceiptAndResumeNeverSignsAgain(){
        doThrow(FileProblem.unavailable()).when(f.files).store(any(),anyLong(),any(),any());worker.runRequest(30);
        assertWaiting();assertThat(receipt.get()).isNotNull();assertThat(work.get().phase()).isEqualTo("storage");
        // Simulates the existing-attempt reset performed by the authorized reconciliation transaction.
        work.set(copy(work.get(),"download",null,null,null,false));
        doReturn(new ManagedFiles.Info(91,7L,"signed.pdf",signed.length,CaPdfPreflight.sha256(signed),true)).when(f.files).store(any(),anyLong(),any(),any());
        worker.runRequest(30);assertThat(f.state.get()).isEqualTo("CO_HIEU_LUC");verify(ca,times(1)).upload(any(),any(),any());verify(ca,times(1)).sign(any(),any(),any(),any(),any());
    }
    @Test void wrongSignedHashPreventsStoreAndActivation(){
        when(ca.download(any())).thenReturn(new byte[]{1,2,3});worker.runRequest(30);
        assertThat(work.get().error()).isEqualTo("CA_SIGNED_HASH_MISMATCH");assertWaiting();verify(f.files,never()).store(any(),anyLong(),any(),any());
    }
    @Test void rewrittenOriginalEvenWithValidCmsIsRejected()throws Exception{
        signed=pbl6.ctsv.ca.CaPdfSignatureVerifierTest.signed(pdf(),102);worker.runRequest(30);
        assertThat(work.get().error()).isEqualTo("CA_REVISION_MISMATCH");assertWaiting();verify(f.files,never()).store(any(),anyLong(),any(),any());
    }
    @Test void invalidCmsWithMatchingReceiptHashIsRejected(){
        signed[signed.length-10]^=1;worker.runRequest(30);
        assertThat(work.get().error()).isEqualTo("CA_CRYPTO_NOT_VERIFIED");assertWaiting();verify(f.files,never()).store(any(),anyLong(),any(),any());
    }
    @Test void mismatchedReceiptIsUnknownAndNotAdopted(){
        doReturn(new Receipt(UUID.randomUUID(),UUID.randomUUID(),certificate,"CA-101","staff.c@dut.udn.vn","Synthetic CA signer",f.hash,CaPdfPreflight.sha256(signed),CLOCK.instant(),"valid")).when(ca).sign(any(),any(),any(),any(),any());
        worker.runRequest(30);assertThat(receipt.get()).isNull();assertThat(work.get().phase()).isEqualTo("unknown");assertWaiting();
    }
    @Test void committedStorageOutputIsRecoveredWithoutAnyCaCall(){
        receipt.set(validReceipt());work.set(copy(work.get(),"storage",null,null,null,false));
        when(f.files.committed(any(),eq(7L),any())).thenReturn(Optional.of(new ManagedFiles.Info(91,7L,"signed.pdf",signed.length,CaPdfPreflight.sha256(signed),true)));
        when(f.files.read(91)).thenReturn(new ManagedFiles.Pdf(91,"signed.pdf",CaPdfPreflight.sha256(signed),signed));
        worker.runRequest(30);assertThat(f.state.get()).isEqualTo("CO_HIEU_LUC");verifyNoInteractions(ca);verify(f.files,never()).store(any(),anyLong(),any(),any());
    }
    @Test void lostLeaseCannotPublishOrOverwriteNewWorkersState(){
        doThrow(conflict("SIGNING_LEASE_LOST")).when(f.repo).owned(anyLong(),any(),eq(true));
        worker.runRequest(30);assertWaiting();verifyNoInteractions(ca);verify(f.repo,never()).recordError(any(),any(),any(),any(),anyBoolean());
    }
    void assertWaiting(){assertThat(f.state.get()).isEqualTo("CHO_BGH_KY");verify(f.repo,never()).completeSigning(any(),any(),anyLong(),any(),anyLong(),any());}
}
