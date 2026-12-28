package pbl6.ctsv.shcn.baocaokhoa;

import java.io.ByteArrayOutputStream;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.shared.ca.*;
import pbl6.ctsv.shared.ca.CaProviderDtos.*;
import pbl6.ctsv.shared.files.*;
import pbl6.ctsv.shcn.baocaokhoa.signing.*;
import pbl6.ctsv.shcn.baocaokhoa.signing.BaoCaoKhoaSigningRepository.*;
import pbl6.ctsv.shcn.phathanh.repository.ShcnNotificationWriter;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningGateway;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** BCK02-WORKER: real worker/preflight/CMS, synthetic CA + persistence/storage ports. No SQL or CA REAL claim. */
class BaoCaoKhoaSigningWorkerTest {
    static final Clock CLOCK=Clock.fixed(Instant.parse("2026-12-14T00:00:00Z"),ZoneOffset.UTC);
    static final UUID EXTERNAL=UUID.randomUUID(),CATEGORY=UUID.randomUUID();
    static byte[] original,first,second;
    final BaoCaoKhoaServiceTest f=new BaoCaoKhoaServiceTest();
    final BaoCaoKhoaSigningRepository repo=mock(BaoCaoKhoaSigningRepository.class);
    final BaoCaoKhoaSigningAccess access=mock(BaoCaoKhoaSigningAccess.class);
    final AuthAccess auth=mock(AuthAccess.class);
    final ManagedFiles files=mock(ManagedFiles.class);
    final PhanCongSigningGateway ca=mock(PhanCongSigningGateway.class);
    final ShcnNotificationWriter notifications=mock(ShcnNotificationWriter.class);
    final AtomicReference<WorkRow> work=new AtomicReference<>();
    final AtomicReference<RequestRow> request=new AtomicReference<>();
    final AtomicReference<String> state=new AtomicReference<>("CHO_THU_KY_KHOA_KY");
    final Map<Long,Receipt> receipts=new HashMap<>();final Map<Integer,StepRow> steps=new HashMap<>();final Map<Integer,Long> outputs=new HashMap<>();
    final List<String> calls=new ArrayList<>();final List<Certificate> certs=new ArrayList<>();
    BaoCaoKhoaSigningWorker worker;
    @BeforeAll static void signatures()throws Exception{
        try(var doc=new PDDocument();var out=new ByteArrayOutputStream()){doc.addPage(new PDPage(PDRectangle.A4));doc.save(out);original=out.toByteArray();}
        first=pbl6.ctsv.ca.CaPdfSignatureVerifierTest.signed(original,101);second=pbl6.ctsv.ca.CaPdfSignatureVerifierTest.signed(first,202);
    }
    @BeforeEach void setup(){
        f.setup();certs.add(new Certificate(UUID.randomUUID(),UUID.randomUUID(),"CA E","65","active",CLOCK.instant().minusSeconds(600),CLOCK.instant().plusSeconds(600),true,true));
        certs.add(new Certificate(UUID.randomUUID(),UUID.randomUUID(),"CA C","ca","active",CLOCK.instant().minusSeconds(600),CLOCK.instant().plusSeconds(600),true,true));
        steps.put(1,new StepRow(40,1,31L,null,"Lớp trưởng","officer.e@dut.udn.vn",null,null,new CaPdfPreflight.Box(1,60,60,180,70),"queued"));
        steps.put(2,new StepRow(41,2,41L,null,"Giảng viên","staff.c@dut.udn.vn",null,null,null,"pending"));
        request.set(new RequestRow(30,20,1,"TEST",null,CATEGORY,"queued",null));work.set(attempt(1,"queued"));
        when(repo.latestWork(30)).thenAnswer(a->Optional.of(work.get()));when(repo.linkByRequest(30)).thenReturn(Optional.of(new Link(90)));
        when(repo.lockRequest(30)).thenAnswer(a->request.get());when(repo.steps(30)).thenAnswer(a->List.of(steps.get(1),steps.get(2)));
        when(repo.step(eq(30L),anyInt())).thenAnswer(a->steps.get(a.getArgument(1,Integer.class)));
        var doc=new DocVersionRow(20,"Biên bản lớp",80,CaPdfPreflight.sha256(original),"a".repeat(64),"locked");
        when(repo.docVersion(20)).thenReturn(doc);when(repo.latestDocument(90)).thenReturn(Optional.of(doc));
        when(repo.output(eq(30L),anyInt())).thenAnswer(a->Optional.ofNullable(outputs.get(a.getArgument(1,Integer.class))));
        when(f.repo.find(90,true)).thenAnswer(a->f.root(state.get()));
        when(f.identity.identify(f.principal,false)).thenReturn(f.who);
        when(access.actor(any(),any())).thenAnswer(a->new BaoCaoKhoaSigningAccess.Actor(current().userId(),true,true,true,"CB"+current().userId(),true,true));
        when(repo.findReceipt(anyLong())).thenAnswer(a->Optional.ofNullable(receipts.get(a.getArgument(0,Long.class))));
        when(repo.claim(any(),any())).thenAnswer(a->{work.set(copy(work.get(),work.get().phase(),a.getArgument(1),OffsetDateTime.now(CLOCK).plusMinutes(5),false));return true;});
        doAnswer(a->{work.set(copy(work.get(),a.getArgument(2),a.getArgument(1),OffsetDateTime.now(CLOCK).plusMinutes(5),Set.of("upload_intent","sign_intent").contains(a.getArgument(2,String.class))));return null;}).when(repo).updatePhase(any(),any(),any());
        doAnswer(a->{request.set(new RequestRow(30,20,1,"TEST",a.getArgument(2),CATEGORY,"signing",null));return null;}).when(repo).recordUploaded(any(),any(),any());
        doAnswer(a->{Certificate cert=a.getArgument(1);var s=current();steps.put(s.order(),new StepRow(s.id(),s.order(),s.userId(),cert.user(),cert.userDisplay(),s.email(),cert.id(),cert.serialNumber(),s.box(),s.state()));return null;}).when(repo).recordCertificate(anyLong(),any());
        doAnswer(a->{receipts.put(work.get().id(),a.getArgument(3));return null;}).when(repo).recordReceipt(any(),any(),anyLong(),any());
        doAnswer(a->{receipts.put(work.get().id(),a.getArgument(3));return null;}).when(repo).recordRecoveredReceipt(any(),any(),anyLong(),any());
        when(ca.certificates(anyString())).thenAnswer(a->{outside();calls.add("certificates");int order=current().order();return new Certificates(current().email(),List.of(certs.get(order-1)));});
        when(ca.upload(any(),any(),any())).thenAnswer(a->{outside();calls.add("upload");assertThat(work.get().phase()).isEqualTo("upload_intent");return new Uploaded(EXTERNAL,CaPdfPreflight.sha256(original),CATEGORY,1,"draft",false);});
        when(ca.sign(any(),any(),any(),any(),any())).thenAnswer(a->{outside();calls.add("sign"+current().order());assertThat(a.getArgument(0,UUID.class)).isEqualTo(EXTERNAL);assertThat(work.get().phase()).isEqualTo("sign_intent");return receipt();});
        when(ca.download(any())).thenAnswer(a->{outside();calls.add("download");return current().order()==1?first:second;});
        when(files.read(anyLong())).thenAnswer(a->{outside();long id=a.getArgument(0);byte[] b=id==80?original:id==81?first:second;return new ManagedFiles.Pdf(id,"test.pdf",CaPdfPreflight.sha256(b),b);});
        when(files.committed(any(),anyLong(),any())).thenAnswer(a->{outside();return Optional.empty();});
        when(files.store(any(),anyLong(),any(),any())).thenAnswer(a->{outside();calls.add("store");byte[] bytes=a.getArgument(2);return new ManagedFiles.Info(current().order()==1?81:82,current().userId(),"signed.pdf",bytes.length,CaPdfPreflight.sha256(bytes),true);});
        doAnswer(a->{int order=a.getArgument(3);outputs.put(order,a.getArgument(4));state.set(order==1?"CHO_TRUONG_KHOA_KY":"HOAN_TAT_DA_GUI_CTSV");var s=current();steps.put(order,new StepRow(s.id(),order,s.userId(),s.caUser(),s.name(),s.email(),s.certificate(),s.serial(),s.box(),"completed"));work.set(copy(work.get(),"completed",null,null,false));request.set(new RequestRow(30,20,1,"TEST",EXTERNAL,CATEGORY,order==1?"prepared":"completed",null));return null;}).when(repo).completeSigning(any(),any(),eq(90L),anyInt(),anyLong(),any(),any());
        doAnswer(a->{boolean unknown=a.getArgument(4);String phase=a.getArgument(2);if(!unknown&&"failed".equals(phase)&&current().order()==1)state.set("DANG_SOAN");work.set(copy(work.get(),unknown?"unknown":phase,work.get().lease(),null,unknown));return null;}).when(repo).recordError(any(),nullable(UUID.class),any(),any(),anyBoolean());
        when(repo.staffCode(eq(5L),anyLong())).thenAnswer(a->"CB"+a.getArgument(1));
        when(repo.recipients(eq(5L),eq("CNTT"),anyBoolean(),eq("ctsv"))).thenAnswer(a->a.getArgument(2,Boolean.class)?List.of(41L):List.of(51L));
        worker=new BaoCaoKhoaSigningWorker(f.tx,auth,f.identity,pbl6.ctsv.shcn.shared.signing.WorkerIdentityFixture.verified(),access,f.repo,f.participants,repo,ca,files,notifications,CLOCK);
    }
    static void outside(){assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();}
    StepRow current(){return steps.get(work.get().stepId()==40?1:2);}
    WorkRow attempt(int order,String phase){byte[] input=order==1?original:first;return new WorkRow(order==1?50:51,30,order==1?40:41,UUID.randomUUID(),order==1?80:81,CaPdfPreflight.sha256(input),phase,false,null,null,f.principal,null);}
    static WorkRow copy(WorkRow w,String phase,UUID lease,OffsetDateTime until,boolean uncertain){return new WorkRow(w.id(),w.requestId(),w.stepId(),w.operation(),w.inputFileId(),w.inputHash(),phase,uncertain,lease,until,w.principal(),null);}
    Receipt receipt(){int order=current().order();var cert=certs.get(order-1);return new Receipt(UUID.randomUUID(),EXTERNAL,cert.id(),cert.serialNumber(),current().email(),cert.userDisplay(),work.get().inputHash(),CaPdfPreflight.sha256(order==1?first:second),CLOCK.instant(),"valid");}
    void secondStep(){assertThat(worker.runRequest(30)).isTrue();work.set(attempt(2,"queued"));var c=steps.get(2);steps.put(2,new StepRow(c.id(),2,c.userId(),null,c.name(),c.email(),null,null,new CaPdfPreflight.Box(1,320,60,180,70),"queued"));request.set(new RequestRow(30,20,1,"TEST",EXTERNAL,CATEGORY,"queued",null));}
    @Test void BCK02_WORKER_twoStepsUploadOnceKeepTwoCmsAndNotifyHeadThenCtsv(){
        secondStep();assertThat(state.get()).isEqualTo("CHO_TRUONG_KHOA_KY");assertThat(worker.runRequest(30)).isTrue();assertThat(state.get()).isEqualTo("HOAN_TAT_DA_GUI_CTSV");
        assertThat(calls).containsExactly("certificates","upload","sign1","download","store","certificates","sign2","download","store");
        assertThat(receipts).hasSize(2);assertThat(outputs).containsEntry(1,81L).containsEntry(2,82L);
        verify(notifications,times(1)).facultyReport(eq(90L),eq(31L),eq(f.c.tenKhoa()),eq(true),eq(List.of(41L)),any());
        verify(notifications,times(1)).facultyReport(eq(90L),eq(41L),eq(f.c.tenKhoa()),eq(false),eq(List.of(51L)),any());
        assertThat(worker.runRequest(30)).isFalse();assertThat(CaPdfSignatureVerifier.verify(second).signatures()).hasSize(2);
    }
    @Test void BCK_LOCK_secondCompletionPreservesFrozenOriginalsBeforeCtsvNotification(){
        secondStep();verify(f.repo,never()).forwardAllOriginals(anyLong(),anyString(),anyLong(),any());
        // V80 rejects changing selection after first consent. Completion must not attempt that write.
        doThrow(new IllegalStateException("V80 52115: selection is frozen"))
            .when(f.repo).forwardAllOriginals(anyLong(),anyString(),anyLong(),any());
        worker.runRequest(30);var order=inOrder(repo,notifications);
        order.verify(repo).completeSigning(any(),any(),eq(90L),eq(2),eq(82L),anyString(),eq("CB41"));
        order.verify(notifications).facultyReport(eq(90L),eq(41L),eq(f.c.tenKhoa()),eq(false),eq(List.of(51L)),any());
        verify(f.repo,never()).forwardAllOriginals(anyLong(),anyString(),anyLong(),any());
        verify(repo,never()).recordError(any(),any(),any(),any(),anyBoolean());
        assertThat(state.get()).isEqualTo("HOAN_TAT_DA_GUI_CTSV");assertThat(work.get().phase()).isEqualTo("completed");
    }
    @Test void BCK_LOCK_recoveredSecondSignatureKeepsSelectionAndReusesCommittedPdfWithoutSigningAgain(){
        secondStep();doThrow(FileProblem.unavailable()).when(files).store(any(),anyLong(),any(),any());worker.runRequest(30);
        assertThat(work.get().phase()).isEqualTo("storage");assertThat(receipts).hasSize(2);assertThat(outputs).containsOnlyKeys(1);
        var signed=new ManagedFiles.Info(82,41L,"signed.pdf",second.length,CaPdfPreflight.sha256(second),true);
        when(files.committed(work.get().operation(),41,signed.sha256())).thenReturn(Optional.of(signed));
        work.set(copy(work.get(),"download",null,null,false));clearInvocations(repo,f.repo,ca,files);
        doThrow(new IllegalStateException("V80 52115: legacy selection is frozen"))
            .when(f.repo).forwardAllOriginals(anyLong(),anyString(),anyLong(),any());
        worker.runRequest(30);
        assertThat(state.get()).isEqualTo("HOAN_TAT_DA_GUI_CTSV");assertThat(work.get().phase()).isEqualTo("completed");
        verify(f.repo,never()).forwardAllOriginals(anyLong(),anyString(),anyLong(),any());
        verify(repo,never()).recordError(any(),any(),any(),any(),anyBoolean());
        verifyNoInteractions(ca);verify(files,never()).store(any(),anyLong(),any(),any());
        assertThat(receipts).hasSize(2);assertThat(outputs).containsEntry(1,81L).containsEntry(2,82L);
    }
    @Test void firstKnownRejectionReturnsDraftWithoutNotification(){doThrow(new CaFailure("CA_GEOMETRY_INVALID",400,false)).when(ca).sign(any(),any(),any(),any(),any());worker.runRequest(30);assertThat(state.get()).isEqualTo("DANG_SOAN");verify(repo).recordError(any(),any(),eq("failed"),eq("CA_GEOMETRY_INVALID"),eq(false));verifyNoInteractions(notifications);}
    @Test void secondKnownRejectionPreservesFirstSignedFileAndWaitingState(){secondStep();doThrow(new CaFailure("CA_GEOMETRY_INVALID",400,false)).when(ca).sign(any(),any(),any(),any(),any());worker.runRequest(30);assertThat(state.get()).isEqualTo("CHO_TRUONG_KHOA_KY");assertThat(outputs).containsOnlyKeys(1);verify(ca,times(1)).upload(any(),any(),any());}
    @ParameterizedTest @ValueSource(ints={1,2}) void timeoutLocksInsteadOfReplaying(int step){if(step==2)secondStep();doThrow(new CaFailure("CA_TIMEOUT",0,true)).when(ca).sign(any(),any(),any(),any(),any());worker.runRequest(30);assertThat(work.get().phase()).isEqualTo("unknown");assertThat(worker.runRequest(30)).isFalse();verify(repo).recordError(any(),any(),eq("failed"),eq("CA_TIMEOUT"),eq(true));}
    @ParameterizedTest @ValueSource(strings={"serial","certificate","user"}) void duplicateCertificateIdentityStopsSecondBeforeSign(String field){secondStep();var a=certs.getFirst();var b=certs.get(1);certs.set(1,new Certificate(field.equals("certificate")?a.id():b.id(),field.equals("user")?a.user():b.user(),b.userDisplay(),field.equals("serial")?a.serialNumber():b.serialNumber(),b.status(),b.validFrom(),b.validTo(),true,true));worker.runRequest(30);verify(repo).recordError(any(),any(),eq("failed"),eq("CA_SIGNERS_NOT_DISTINCT"),eq(false));verify(ca,times(1)).sign(any(),any(),any(),any(),any());assertThat(outputs).containsOnlyKeys(1);}
    @Test void postReceiptStorageResumeDoesNotCallSignOrUploadAgain(){doThrow(FileProblem.unavailable()).when(files).store(any(),anyLong(),any(),any());worker.runRequest(30);assertThat(receipts).hasSize(1);assertThat(work.get().phase()).isEqualTo("storage");work.set(copy(work.get(),"download",null,null,false));doReturn(new ManagedFiles.Info(81,31L,"signed.pdf",first.length,CaPdfPreflight.sha256(first),true)).when(files).store(any(),anyLong(),any(),any());worker.runRequest(30);assertThat(state.get()).isEqualTo("CHO_TRUONG_KHOA_KY");verify(ca,times(1)).sign(any(),any(),any(),any(),any());verify(ca,times(1)).upload(any(),any(),any());}
    @Test void expiredSignIntentIsMarkedUnknownWithoutCa(){work.set(copy(work.get(),"sign_intent",UUID.randomUUID(),OffsetDateTime.now(CLOCK).minusSeconds(1),true));worker.runRequest(30);assertThat(work.get().phase()).isEqualTo("unknown");verifyNoInteractions(ca,files,notifications);}
    @Test void liveLeaseCannotDispatch(){work.set(copy(work.get(),"queued",UUID.randomUUID(),OffsetDateTime.now(CLOCK).plusMinutes(1),false));assertThat(worker.runRequest(30)).isFalse();verifyNoInteractions(ca,files);}
    @Test void lostLeaseDoesNotOverwriteAnotherWorkersState(){doThrow(new pbl6.ctsv.shcn.baocaokhoa.exception.BaoCaoKhoaFailure(409,"SIGNING_LEASE_LOST")).when(repo).owned(anyLong(),any(),eq(true));worker.runRequest(30);verify(repo,never()).recordError(any(),any(),any(),any(),anyBoolean());verifyNoInteractions(ca,files);}
    @Test void invalidOutputHashStopsBeforeStore(){when(ca.download(any())).thenReturn(new byte[]{1,2,3});worker.runRequest(30);verify(repo).recordError(any(),any(),eq("storage"),eq("CA_SIGNED_HASH_MISMATCH"),eq(false));verify(files,never()).store(any(),anyLong(),any(),any());verifyNoInteractions(notifications);}
    @Test void unknownSecondRecoversByGetWithoutPostingAgain(){
        secondStep();var cert=certs.get(1);var s=steps.get(2);steps.put(2,new StepRow(s.id(),2,s.userId(),cert.user(),cert.userDisplay(),s.email(),cert.id(),cert.serialNumber(),s.box(),"queued"));work.set(copy(work.get(),"reconcile",null,null,true));
        var firstSummary=new CaDutClient.SignatureSummary(receipts.get(50L).id(),steps.get(1).email(),steps.get(1).name(),steps.get(1).serial(),1,CLOCK.instant(),"valid");
        var last=new CaDutClient.SignatureSummary(UUID.randomUUID(),s.email(),cert.userDisplay(),"",1,CLOCK.instant(),"valid");when(ca.recover(EXTERNAL)).thenReturn(new CaDutClient.Recovery(EXTERNAL,CaPdfPreflight.sha256(second),CaPdfPreflight.sha256(second),List.of(firstSummary,last)));
        worker.runRequest(30);assertThat(state.get()).isEqualTo("HOAN_TAT_DA_GUI_CTSV");verify(ca,times(1)).sign(any(),any(),any(),any(),any());verify(ca,times(1)).upload(any(),any(),any());verify(repo).recordRecoveredReceipt(any(),any(),eq(1L),any());
    }
    @Test void revokedAuthorityStopsBeforeAnyExternalIo(){doThrow(new pbl6.ctsv.shcn.baocaokhoa.exception.BaoCaoKhoaFailure(403,"FORBIDDEN")).when(access).require(any(),eq(1));worker.runRequest(30);assertThat(state.get()).isEqualTo("DANG_SOAN");verifyNoInteractions(ca,files,notifications);}
    @Test void twoStepsThroughRealHttpClientAgainstLoopbackProvider()throws Exception{
        try(var loopback=new pbl6.ctsv.ca.BienBanSigningLoopback(original,first,second,certs,EXTERNAL,CATEGORY)){
            worker=new BaoCaoKhoaSigningWorker(f.tx,auth,f.identity,pbl6.ctsv.shcn.shared.signing.WorkerIdentityFixture.verified(),access,f.repo,f.participants,repo,loopback.gateway,files,notifications,CLOCK);
            secondStep();assertThat(state.get()).isEqualTo("CHO_TRUONG_KHOA_KY");worker.runRequest(30);
            assertThat(state.get()).isEqualTo("HOAN_TAT_DA_GUI_CTSV");assertThat(loopback.uploads.get()).isEqualTo(1);assertThat(loopback.signs.get()).isEqualTo(2);
            assertThat(receipts).hasSize(2);assertThat(outputs).hasSize(2);
        }
    }
    @Test void secondCannotDispatchOnAnInvalidFirstCms(){
        secondStep();byte[] tampered=first.clone();tampered[10]^=1;var w=work.get();
        work.set(new WorkRow(w.id(),w.requestId(),w.stepId(),w.operation(),w.inputFileId(),CaPdfPreflight.sha256(tampered),w.phase(),false,null,null,w.principal(),null));
        when(files.read(81)).thenReturn(new ManagedFiles.Pdf(81,"first.pdf",CaPdfPreflight.sha256(tampered),tampered));
        worker.runRequest(30);verify(repo).recordError(any(),any(),eq("failed"),eq("CA_SOURCE_SIGNATURE_INVALID"),eq(false));verify(ca,times(1)).sign(any(),any(),any(),any(),any());
    }
    @Test void valid250CharacterAdministrativeTitleFitsProviders200CharacterLimit(){
        String title="Báo cáo sinh hoạt lớp ".repeat(12).substring(0,250);var doc=new DocVersionRow(20,title,80,CaPdfPreflight.sha256(original),"a".repeat(64),"locked");when(repo.docVersion(20)).thenReturn(doc);when(repo.latestDocument(90)).thenReturn(Optional.of(doc));
        worker.runRequest(30);assertThat(state.get()).isEqualTo("CHO_TRUONG_KHOA_KY");verify(ca).upload(any(),argThat(t->t.length()<=200&&title.startsWith(t)),eq(CATEGORY));
    }
}
