package pbl6.ctsv.shcn.thongbaodot;

import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shared.ca.*;
import pbl6.ctsv.shared.ca.CaProviderDtos.*;
import pbl6.ctsv.shared.files.*;
import pbl6.ctsv.shcn.thongbaodot.reference.ThongBaoDotReferencePort.Actor;
import pbl6.ctsv.shcn.thongbaodot.signing.*;
import pbl6.ctsv.shcn.thongbaodot.signing.PhoPhongSigningRepository.*;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningGateway;
import static pbl6.ctsv.shcn.thongbaodot.PhoPhongSigningServiceTest.*;
import static pbl6.ctsv.shcn.thongbaodot.exception.ThongBaoDotFailure.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** BGH-WRK: real worker and CMS verification; repository, CA and private storage are isolated doubles. */
class PhoPhongSigningWorkerTest {
    final PhoPhongSigningServiceTest f=new PhoPhongSigningServiceTest();
    final PhanCongSigningGateway ca=mock(PhanCongSigningGateway.class);
    final AuthAccess auth=mock(AuthAccess.class);
    final AtomicReference<WorkRow> work=new AtomicReference<>();
    final AtomicReference<Receipt> receipt=new AtomicReference<>();
    final List<String> calls=new ArrayList<>();
    final UUID external=UUID.randomUUID(),certificate=UUID.randomUUID();
    PhoPhongSigningWorker worker;
    byte[] signed;
    Certificate cert;
    @BeforeEach void setup()throws Exception{
        f.setup();signed=pbl6.ctsv.ca.CaPdfSignatureVerifierTest.signed(f.bytes,101);
        cert=new Certificate(certificate,UUID.randomUUID(),"Synthetic CA signer","65","active",CLOCK.instant().minusSeconds(600),CLOCK.instant().plusSeconds(600),true,true);
        f.request.set(f.request("queued",null,null));f.step.set(f.step("queued"));work.set(f.work("queued",null));
        when(f.repo.latestWork(30)).thenAnswer(a->Optional.of(work.get()));when(f.repo.linkByRequest(30)).thenReturn(Optional.of(new Link(1,9)));
        when(f.repo.claim(any(),any())).thenAnswer(a->{var w=work.get();if(w.leaseUntil()!=null&&w.leaseUntil().toInstant().isAfter(CLOCK.instant()))return false;work.set(copy(w,w.phase(),a.getArgument(1),OffsetDateTime.now(CLOCK).plusMinutes(5),null,false));return true;});
        doAnswer(a->{var w=work.get();work.set(copy(w,a.getArgument(2),a.getArgument(1),OffsetDateTime.now(CLOCK).plusMinutes(5),null,Set.of("upload_intent","sign_intent").contains(a.getArgument(2,String.class))));return null;}).when(f.repo).updatePhase(any(),any(),any());
        when(f.repo.findReceipt(anyLong())).thenAnswer(a->Optional.ofNullable(receipt.get()));
        doAnswer(a->{receipt.set(a.getArgument(3));return null;}).when(f.repo).recordReceipt(any(),any(),anyLong(),any());
        doAnswer(a->{receipt.set(a.getArgument(3));return null;}).when(f.repo).recordRecoveredReceipt(any(),any(),anyLong(),any());
        doAnswer(a->{outside();calls.add("certificates");return new Certificates("staff.c@dut.udn.vn",List.of(cert));}).when(ca).certificates(any());
        when(ca.upload(any(),any(),any())).thenAnswer(a->{outside();assertThat(work.get().phase()).isEqualTo("upload_intent");calls.add("upload");return new Uploaded(external,f.hash,CATEGORY,1,"draft",false);});
        when(ca.sign(any(),any(),any(),any(),any())).thenAnswer(a->{outside();assertThat(work.get().phase()).isEqualTo("sign_intent");calls.add("sign");return validReceipt();});
        when(ca.download(any())).thenAnswer(a->{outside();calls.add("download");return signed;});
        when(f.files.committed(any(),anyLong(),any())).thenAnswer(a->{outside();return Optional.empty();});
        when(f.files.store(any(),anyLong(),any(),any())).thenAnswer(a->{outside();calls.add("store");assertThat(a.getArgument(0,UUID.class)).isEqualTo(work.get().operation());assertThat(a.getArgument(2,byte[].class)).isEqualTo(signed);return new ManagedFiles.Info(91,7L,"signed.pdf",signed.length,CaPdfPreflight.sha256(signed),true);});
        doAnswer(a->{f.state.set("DA_DUYET_KY");work.set(copy(work.get(),"completed",null,null,null,false));return null;}).when(f.repo).completeSigning(any(),any(),eq(9L),eq(1L),eq(91L),any());
        doAnswer(a->{var w=work.get();boolean unknown=a.getArgument(4);work.set(copy(w,unknown?"unknown":a.getArgument(2),w.lease(),null,a.getArgument(3),unknown));return null;}).when(f.repo).recordError(any(),nullable(UUID.class),any(),any(),anyBoolean());
        doAnswer(a->{f.request.set(f.request("signing",a.getArgument(2),null));return null;}).when(f.repo).recordUploaded(any(),any(),any());
        worker=new PhoPhongSigningWorker(f.manager,auth,f.identities,f.ref,f.roots,f.repo,ca,f.files,CLOCK);
    }
    Receipt validReceipt(){return new Receipt(UUID.randomUUID(),external,certificate,cert.serialNumber(),"staff.c@dut.udn.vn","Synthetic CA signer",f.hash,CaPdfPreflight.sha256(signed),CLOCK.instant(),"valid");}
    static WorkRow copy(WorkRow w,String phase,UUID lease,OffsetDateTime until,String error,boolean uncertain){return new WorkRow(w.id(),w.requestId(),w.stepId(),w.operation(),w.inputFileId(),w.inputHash(),phase,uncertain,lease,until,w.principal(),error);}
    @Test void completeVerifiesRealCmsAndActivatesOnlyAfterStore(){
        assertThat(worker.runRequest(30)).isTrue();assertThat(f.state.get()).isEqualTo("DA_DUYET_KY");
        assertThat(calls).containsExactly("certificates","upload","sign","download","store");
        verify(f.repo).completeSigning(any(),any(),eq(9L),eq(1L),eq(91L),eq(CaPdfPreflight.sha256(signed)));
        verify(auth,atLeast(3)).requireAcceptedWorkAccess(f.principal,f.principal.accountId());
        assertThat(worker.runRequest(30)).isFalse();verify(ca,times(1)).sign(any(),any(),any(),any(),any());
    }
    @Test void revokedQueuedPermissionStopsBeforeAnyCaCall(){
        when(f.ref.permissions(any())).thenReturn(new Actor(7,"revoked",true,false,false,false,false));worker.runRequest(30);
        assertThat(work.get().error()).isEqualTo("SIGNING_AUTHORIZATION_REVOKED");assertWaiting();verifyNoInteractions(ca);
    }
    @Test void authorizationLocksPrecedeRootLocksToMatchHttpTransactions(){
        var order=new ArrayList<String>();
        when(f.identities.identify(f.principal,false)).thenAnswer(a->{order.add("identity");return new pbl6.ctsv.foundation.api.FoundationAccess.Identity(7,null,f.principal);});
        when(f.roots.find(1,true)).thenAnswer(a->{order.add("root");return f.root;});
        worker.runRequest(30);assertThat(order.getFirst()).isEqualTo("identity");assertThat(f.state.get()).isEqualTo("DA_DUYET_KY");
    }
    @Test void postReceiptPhaseWithoutReceiptNeverFallsBackToSigning(){
        work.set(copy(work.get(),"storage",null,null,null,false));worker.runRequest(30);
        assertThat(work.get().phase()).isEqualTo("unknown");assertWaiting();verifyNoInteractions(ca,f.files);
    }
    @Test void permissionRevokedAfterCertificateLookupStopsBeforeUpload(){
        when(ca.certificates(any())).thenAnswer(a->{when(f.ref.permissions(any())).thenReturn(new Actor(7,"revoked",true,false,false,false,false));return new Certificates("staff.c@dut.udn.vn",List.of(cert));});
        worker.runRequest(30);assertWaiting();verify(ca,never()).upload(any(),any(),any());assertThat(work.get().error()).isEqualTo("SIGNING_AUTHORIZATION_REVOKED");
    }
    @Test void permissionRevokedDuringOriginalDownloadStopsBeforeCertificateLookup(){
        doAnswer(a->{outside();when(f.ref.permissions(any())).thenReturn(new Actor(7,"revoked",true,false,false,false,false));return new ManagedFiles.Pdf(90,"input.pdf",f.hash,f.bytes);}).when(f.files).read(90);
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
        worker.runRequest(30);assertThat(f.state.get()).isEqualTo("DA_DUYET_KY");verify(ca,times(1)).upload(any(),any(),any());verify(ca,times(1)).sign(any(),any(),any(),any(),any());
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
        doReturn(new Receipt(UUID.randomUUID(),UUID.randomUUID(),certificate,"65","staff.c@dut.udn.vn","Synthetic CA signer",f.hash,CaPdfPreflight.sha256(signed),CLOCK.instant(),"valid")).when(ca).sign(any(),any(),any(),any(),any());
        worker.runRequest(30);assertThat(receipt.get()).isNull();assertThat(work.get().phase()).isEqualTo("unknown");assertWaiting();
    }
    @Test void committedStorageOutputIsRecoveredWithoutAnyCaCall(){
        receipt.set(validReceipt());work.set(copy(work.get(),"storage",null,null,null,false));
        when(f.files.committed(any(),eq(7L),any())).thenReturn(Optional.of(new ManagedFiles.Info(91,7L,"signed.pdf",signed.length,CaPdfPreflight.sha256(signed),true)));
        when(f.files.read(91)).thenReturn(new ManagedFiles.Pdf(91,"signed.pdf",CaPdfPreflight.sha256(signed),signed));
        worker.runRequest(30);assertThat(f.state.get()).isEqualTo("DA_DUYET_KY");verifyNoInteractions(ca);verify(f.files,never()).store(any(),anyLong(),any(),any());
    }
    @Test void lostLeaseCannotPublishOrOverwriteNewWorkersState(){
        doThrow(conflict("SIGNING_LEASE_LOST")).when(f.repo).owned(anyLong(),any(),eq(true));
        worker.runRequest(30);assertWaiting();verifyNoInteractions(ca);verify(f.repo,never()).recordError(any(),any(),any(),any(),anyBoolean());
    }
    @Test void unknownAfterCaSignedIsRecoveredByGetWithoutAnotherPost(){
        f.request.set(f.request("queued",external,"CA_TIMEOUT"));
        f.step.set(new StepRow(40,7L,"Synthetic CA signer","staff.c@dut.udn.vn",certificate,"65",BOX,"queued"));
        work.set(copy(work.get(),"reconcile",null,null,"CA_TIMEOUT",true));
        var summary=new CaDutClient.SignatureSummary(UUID.randomUUID(),"staff.c@dut.udn.vn","Synthetic CA signer","65",1,CLOCK.instant(),"valid");
        when(ca.recover(external)).thenAnswer(a->{outside();return new CaDutClient.Recovery(external,f.hash,CaPdfPreflight.sha256(signed),List.of(summary));});
        assertThat(worker.runRequest(30)).isTrue();assertThat(f.state.get()).isEqualTo("DA_DUYET_KY");
        verify(ca,never()).sign(any(),any(),any(),any(),any());verify(ca,never()).upload(any(),any(),any());verify(ca).recover(external);
    }
    @Test void malformedRecoveryDoesNotReleaseUnknownForNewConsent(){
        f.request.set(f.request("queued",external,"CA_TIMEOUT"));work.set(copy(work.get(),"reconcile",null,null,"CA_TIMEOUT",true));
        when(ca.recover(external)).thenThrow(new CaFailure("CA_SCHEMA_INVALID"));worker.runRequest(30);
        assertThat(work.get().phase()).isEqualTo("unknown");assertThat(work.get().externalMayHaveChanged()).isTrue();assertWaiting();
    }
    @Test void knownRejectionIsDefiniteAndDoesNotCreateReceipt(){
        doThrow(new CaFailure("CA_GEOMETRY_INVALID",400,false)).when(ca).sign(any(),any(),any(),any(),any());worker.runRequest(30);
        assertThat(work.get().phase()).isEqualTo("failed");assertThat(work.get().externalMayHaveChanged()).isFalse();assertThat(receipt.get()).isNull();assertWaiting();
    }
    @Test void providerOpaqueSerialIsNotMistakenForAnX509HexPin(){
        cert=new Certificate(certificate,cert.user(),cert.userDisplay(),"DUT-SEED-STAFF.C-OPAQUE","active",cert.validFrom(),cert.validTo(),true,true);
        worker.runRequest(30);assertThat(f.state.get()).isEqualTo("DA_DUYET_KY");assertThat(receipt.get().certificateSerial()).isEqualTo("DUT-SEED-STAFF.C-OPAQUE");
    }
    @Test void actualProviderSerialMismatchStillRejectsReceipt(){
        doReturn(new Receipt(UUID.randomUUID(),external,certificate,"OTHER-CA-CERTIFICATE","staff.c@dut.udn.vn","Synthetic CA signer",f.hash,CaPdfPreflight.sha256(signed),CLOCK.instant(),"valid")).when(ca).sign(any(),any(),any(),any(),any());
        worker.runRequest(30);assertThat(work.get().phase()).isEqualTo("unknown");assertThat(receipt.get()).isNull();assertWaiting();
    }
    @Test void recoveryPreservesConsentCertificateWhenSummaryHasNoSerial(){
        f.request.set(f.request("queued",external,"CA_TIMEOUT"));f.step.set(new StepRow(40,7L,"Synthetic CA signer","staff.c@dut.udn.vn",certificate,"DUT-SEED-OPAQUE",BOX,"queued"));work.set(copy(work.get(),"reconcile",null,null,"CA_TIMEOUT",true));
        var summary=new CaDutClient.SignatureSummary(UUID.randomUUID(),"staff.c@dut.udn.vn","Synthetic CA signer","",1,CLOCK.instant(),"valid");when(ca.recover(external)).thenReturn(new CaDutClient.Recovery(external,f.hash,CaPdfPreflight.sha256(signed),List.of(summary)));
        worker.runRequest(30);assertThat(f.state.get()).isEqualTo("DA_DUYET_KY");assertThat(receipt.get().certificateSerial()).isEqualTo("DUT-SEED-OPAQUE");verify(f.repo).recordRecoveredReceipt(any(),any(),anyLong(),any());verify(ca,never()).sign(any(),any(),any(),any(),any());
    }
    @Test void recoveryAcceptsProvidersCurrentSignedHashButStillPinsOriginalBytes(){
        f.request.set(f.request("queued",external,"CA_TIMEOUT"));f.step.set(new StepRow(40,7L,"Synthetic CA signer","staff.c@dut.udn.vn",certificate,"DUT-SEED-OPAQUE",BOX,"queued"));work.set(copy(work.get(),"reconcile",null,null,"CA_TIMEOUT",true));
        String signedHash=CaPdfPreflight.sha256(signed);var summary=new CaDutClient.SignatureSummary(UUID.randomUUID(),"staff.c@dut.udn.vn","Synthetic CA signer","",1,CLOCK.instant(),"valid");when(ca.recover(external)).thenReturn(new CaDutClient.Recovery(external,signedHash,signedHash,List.of(summary)));
        worker.runRequest(30);assertThat(f.state.get()).isEqualTo("DA_DUYET_KY");assertThat(receipt.get().documentHash()).isEqualTo(f.hash);verify(ca,never()).sign(any(),any(),any(),any(),any());
    }
    @Test void recoveryCannotAdoptUnrelatedProviderFileHash(){
        f.request.set(f.request("queued",external,"CA_TIMEOUT"));work.set(copy(work.get(),"reconcile",null,null,"CA_TIMEOUT",true));var summary=new CaDutClient.SignatureSummary(UUID.randomUUID(),"staff.c@dut.udn.vn","Synthetic CA signer","",1,CLOCK.instant(),"valid");when(ca.recover(external)).thenReturn(new CaDutClient.Recovery(external,"f".repeat(64),CaPdfPreflight.sha256(signed),List.of(summary)));
        worker.runRequest(30);assertWaiting();assertThat(work.get().phase()).isEqualTo("unknown");verify(f.files,never()).store(any(),anyLong(),any(),any());
    }
    void assertWaiting(){assertThat(f.state.get()).isEqualTo("CHO_PHO_PHONG_DUYET_KY");verify(f.repo,never()).completeSigning(any(),any(),anyLong(),anyLong(),anyLong(),any());}
}
