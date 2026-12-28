package pbl6.ctsv.shcn.baocaokhoa;

import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shared.ca.*;
import pbl6.ctsv.shared.files.*;
import pbl6.ctsv.shcn.baocaokhoa.dto.BaoCaoKhoaSigningDtos.*;
import pbl6.ctsv.shcn.baocaokhoa.exception.BaoCaoKhoaFailure;
import pbl6.ctsv.shcn.baocaokhoa.pdf.BaoCaoKhoaPdfGenerator;
import pbl6.ctsv.shcn.baocaokhoa.signing.*;
import pbl6.ctsv.shcn.baocaokhoa.signing.BaoCaoKhoaSigningRepository.*;
import pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort.StaffIdentity;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningOptions;
import static pbl6.ctsv.shcn.baocaokhoa.dto.BaoCaoKhoaSigningDtos.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Real orchestration and role/scope access; synthetic ports, no SQL or CA service. */
class BaoCaoKhoaSigningServiceTest {
    final BaoCaoKhoaServiceTest f=new BaoCaoKhoaServiceTest();
    final BaoCaoKhoaSigningRepository repo=mock(BaoCaoKhoaSigningRepository.class);
    final pbl6.ctsv.shcn.shared.signing.PhanCongSigningGateway ca=mock(pbl6.ctsv.shcn.shared.signing.PhanCongSigningGateway.class);
    final ManagedFiles files=mock(ManagedFiles.class);
    final BaoCaoKhoaPdfGenerator pdf=mock(BaoCaoKhoaPdfGenerator.class);
    final AtomicReference<DocVersionRow> doc=new AtomicReference<>();
    final AtomicReference<RequestRow> request=new AtomicReference<>();
    final Map<Integer,StepRow> steps=new HashMap<>();final List<Long> dispatched=new ArrayList<>();
    final UUID category=UUID.randomUUID();
    pbl6.ctsv.shcn.baocaokhoa.entity.BaoCaoKhoa root;
    BaoCaoKhoaSigningService service;
    static byte[] original,first;
    @BeforeAll static void pdfs()throws Exception{BaoCaoKhoaSigningWorkerTest.signatures();original=BaoCaoKhoaSigningWorkerTest.original;first=BaoCaoKhoaSigningWorkerTest.first;}
    @BeforeEach void setup() {
        f.setup();root=f.root;ReflectionTestUtils.setField(root,"mucITongHop",f.snapshot.build("2","Thông báo",List.of(f.source(1,"HOAN_TAT"))).toString());
        when(f.repo.find(eq(90L),anyBoolean())).thenAnswer(a->root);
        when(repo.facultyScopes(eq(f.who),eq(5L),eq("shcn_thu_ky_khoa"),eq(FIRST))).thenReturn(Set.of("CNTT"));
        when(repo.facultyReader(f.who,5,"CNTT")).thenReturn(true);
        when(repo.latestDocument(90)).thenAnswer(a->Optional.ofNullable(doc.get()));
        when(repo.requestByVersion(20)).thenAnswer(a->Optional.ofNullable(request.get()));when(repo.lockRequest(30)).thenAnswer(a->request.get());
        when(repo.steps(30)).thenAnswer(a->List.of(steps.get(1),steps.get(2)));when(repo.step(eq(30L),anyInt())).thenAnswer(a->steps.get(a.getArgument(1,Integer.class)));
        when(pdf.render(any())).thenAnswer(a->{BaoCaoKhoaSigningWorkerTest.outside();return original;});
        when(files.store(any(),eq(31L),any(),any())).thenAnswer(a->{BaoCaoKhoaSigningWorkerTest.outside();return new ManagedFiles.Info(80,31L,"preview.pdf",original.length,CaPdfPreflight.sha256(original),true);});
        when(files.read(80)).thenAnswer(a->{BaoCaoKhoaSigningWorkerTest.outside();return new ManagedFiles.Pdf(80,"preview.pdf",CaPdfPreflight.sha256(original),original);});
        when(files.read(81)).thenAnswer(a->{BaoCaoKhoaSigningWorkerTest.outside();return new ManagedFiles.Pdf(81,"first.pdf",CaPdfPreflight.sha256(first),first);});
        when(files.describe(anyLong())).thenAnswer(a->{BaoCaoKhoaSigningWorkerTest.outside();return new ManagedFiles.Info(a.getArgument(0),31L,"file.pdf",original.length,"a".repeat(64),true);});
        doAnswer(a->{doc.set(new DocVersionRow(20,BaoCaoKhoaPdfGenerator.TITLE,80,CaPdfPreflight.sha256(original),a.getArgument(4),"draft"));touch();return null;}).when(repo).preview(eq(90L),any(),eq(31L),eq(80L),any(),any());
        when(repo.profile(eq(5L),anyLong())).thenAnswer(a->new PhanCongSigningOptions.SignerProfile("Cán bộ "+a.getArgument(1),"cb"+a.getArgument(1)+"@example.test"));
        when(repo.prepare(any(),eq(31L),any())).thenAnswer(a->{request.set(new RequestRow(30,20,1,"TEST",null,category,"prepared",null));
            steps.put(1,new StepRow(40,1,31L,null,"Thư ký","officer.e@dut.udn.vn",null,null,null,"waiting"));
            steps.put(2,new StepRow(41,2,null,null,null,null,null,null,null,"pending"));return 30L;});
        doAnswer(a->{StepRow s=a.getArgument(3);ReflectionTestUtils.setField(root,"trangThai",s.order()==1?"CHO_THU_KY_KHOA_KY":"CHO_TRUONG_KHOA_KY");touch();
            var q=request.get();request.set(new RequestRow(q.id(),q.versionId(),q.providerId(),q.mode(),q.externalId(),q.categoryId(),"queued",null));return null;
        }).when(repo).enqueue(anyLong(),any(),any(),any(),anyLong(),any(),any(),any(),any(),anyLong(),any());
        when(ca.certificates("staff.c@dut.udn.vn")).thenAnswer(a->{BaoCaoKhoaSigningWorkerTest.outside();return new pbl6.ctsv.shared.ca.CaProviderDtos.Certificates("staff.c@dut.udn.vn",List.of(new pbl6.ctsv.shared.ca.CaProviderDtos.Certificate(UUID.randomUUID(),UUID.randomUUID(),"CA Head","different","active",f.now.minusDays(1).toInstant(),f.now.plusDays(1).toInstant(),true,true)));});
        var env=new MockEnvironment().withProperty("ctsv.shcn.signing.enabled","true").withProperty("ctsv.shcn.signing.mode","TEST").withProperty("ctsv.shcn.signing.provider-id","1").withProperty("ctsv.shcn.signing.category-id",category.toString())
                .withProperty("ctsv.shcn.signing.test-first-signer-email","officer.e@dut.udn.vn")
                .withProperty("ctsv.shcn.signing.test-second-signer-email","staff.c@dut.udn.vn");
        service=new BaoCaoKhoaSigningService(f.tx,f.identity,new BaoCaoKhoaSigningAccess(f.roles,f.participants,f.repo,repo),f.repo,f.participants,repo,pdf,files,ca,new PhanCongSigningOptions(env),dispatched::add,f.json,Clock.fixed(f.now.toInstant(),ZoneOffset.UTC));
    }
    void touch(){var v=root.getPhienBanGhi();v[7]++;ReflectionTestUtils.setField(root,"phienBanGhi",v);}
    Version version(){return new Version(root.getPhienBanGhi());}
    Sign sign(double x){return new Sign(root.getPhienBanGhi(),1,x,60,180,70);}
    HoSoKy preview(){return service.preview(f.principal,90,this::version);}
    void head(String faculty) {
        var who=new FoundationAccess.Identity(41,null,f.principal);when(f.identity.identify(f.principal,true)).thenReturn(who);
        when(f.repo.permissions(who)).thenReturn(new pbl6.ctsv.shcn.baocaokhoa.dto.BaoCaoKhoaDtos.Permissions(true,false,false));
        when(f.roles.resolveStaffIdentity(41)).thenReturn(Optional.of(new StaffIdentity(12,41,"CB41","Trưởng khoa","head@example.test")));
        when(repo.facultyScopes(eq(who),eq(5L),eq("shcn_truong_khoa"),eq(SECOND))).thenReturn(Set.of(faculty));
        when(repo.facultyReader(who,5,"CNTT")).thenReturn("CNTT".equals(faculty));
        when(f.roles.resolveFacultyRoleScopes(41,"shcn.baoCaoKhoa.read")).thenReturn(Set.of(faculty));
    }
    void waiting(){preview();service.sign(f.principal,90,1,()->sign(60));ReflectionTestUtils.setField(root,"trangThai","CHO_TRUONG_KHOA_KY");
        request.set(new RequestRow(30,20,1,"TEST",UUID.randomUUID(),category,"prepared",null));
        var s=steps.get(1);steps.put(1,new StepRow(40,1,31L,UUID.randomUUID(),s.name(),s.email(),UUID.randomUUID(),"65",new CaPdfPreflight.Box(1,60,60,180,70),"completed"));
        when(repo.output(30,1)).thenReturn(Optional.of(81L));head("CNTT");}
    void failure(String code,org.assertj.core.api.ThrowableAssert.ThrowingCallable action){assertThatThrownBy(action).isInstanceOfSatisfying(BaoCaoKhoaFailure.class,e->assertThat(e.code()).isEqualTo(code));}
    @Test void SK06_previewDoesNotReenterIndependentAuthAfterPendingPdfWrites(){
        when(f.identity.identify(f.principal,true)).thenAnswer(c->{if(doc.get()!=null)throw new IllegalStateException("Independent Auth called after local PDF writes");return f.who;});
        assertThat(preview().tepGoc().id()).isEqualTo("80");verify(f.identity,times(2)).identify(f.principal,true);
    }
    @Test void SK06_signDoesNotReenterIndependentAuthAfterPendingSigningWrites(){
        preview();clearInvocations(f.identity);
        when(f.identity.identify(f.principal,true)).thenAnswer(c->{if(request.get()!=null)throw new IllegalStateException("Independent Auth called after signing writes");return f.who;});
        assertThat(service.sign(f.principal,90,1,()->sign(60)).trangThaiKy()).isEqualTo("queued");verify(f.identity,times(2)).identify(f.principal,true);
    }
    @Test void BCK02_SVC_previewBindsSnapshotDigestOutsideSql(){var d=preview();assertThat(d.choPhepKyThuKy()).isTrue();assertThat(d.sha256TapDuLieu()).matches("[a-f0-9]{64}");assertThat(dispatched).isEmpty();}
    @ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(strings={"DANG_SOAN","CHO_THU_KY_KHOA_KY"})
    void BCK4_headCannotReadAnUnpresentedSigningDossier(String state){
        preview();head("CNTT");ReflectionTestUtils.setField(root,"trangThai",state);
        failure("NOT_FOUND",()->service.get(f.principal,90,()->{}));verify(repo,never()).enqueue(anyLong(),any(),any(),any(),anyLong(),any(),any(),any(),any(),anyLong(),any());
    }
    @Test void BCK_UPDATE_legacyBlankMeetingNumberIsBoundToTheRenderedPdfDigest(){
        var summary=f.repo.object(root.getMucITongHop()).put("lanSinhHoat","");ReflectionTestUtils.setField(root,"mucITongHop",summary.toString());
        String stored=root.getMucITongHop();var result=preview();var capture=org.mockito.ArgumentCaptor.forClass(BaoCaoKhoaPdfGenerator.Spec.class);
        verify(pdf).render(capture.capture());var rendered=capture.getValue();assertThat(rendered.summary().path("lanSinhHoat").asText()).isEqualTo("3");
        var data=f.json.createObjectNode();data.set("mucITongHop",rendered.summary());data.set("mucIiNoiDung",f.json.valueToTree(rendered.content()));
        assertThat(result.sha256TapDuLieu()).isEqualTo(BaoCaoKhoaSigningService.dataHash(data,f.json));assertThat(root.getMucITongHop()).isEqualTo(stored);
        service.sign(f.principal,90,1,()->sign(60));assertThat(dispatched).containsExactly(30L);
    }
    @Test void BCK_UPDATE_alreadySignedLegacyPdfKeepsItsHashAndCanContinueStepTwo(){
        waiting();var summary=f.repo.object(root.getMucITongHop()).put("lanSinhHoat","");ReflectionTestUtils.setField(root,"mucITongHop",summary.toString());
        var data=f.json.createObjectNode();data.set("mucITongHop",summary);data.set("mucIiNoiDung",f.json.valueToTree(f.repo.content(root.getMucIiNoiDung())));
        String oldHash=BaoCaoKhoaSigningService.dataHash(data,f.json);var d=doc.get();doc.set(new DocVersionRow(d.id(),d.title(),d.inputFileId(),d.inputHash(),oldHash,d.state()));
        service.sign(f.principal,90,2,()->sign(320));assertThat(dispatched).containsExactly(30L,30L);
        assertThat(doc.get().dataHash()).isEqualTo(oldHash);verify(repo,times(1)).preview(anyLong(),any(),anyLong(),anyLong(),any(),any());
    }
    @Test void BCK02_SVC_changedMucIiRequiresNewPreview(){preview();ReflectionTestUtils.setField(root,"mucIiNoiDung","{\"tinhHinhThucHien\":\"Thay đổi\"}");failure("SHCN_NOI_DUNG_DA_THAY_DOI_CAN_XEM_LAI_PDF",()->service.sign(f.principal,90,1,()->sign(60)));assertThat(dispatched).isEmpty();}
    @Test void BCK02_SVC_staleVersionStopsBeforeStorage(){touch();failure("VERSION_CONFLICT",()->service.preview(f.principal,90,()->new Version(new byte[8])));verifyNoInteractions(files,pdf);}
    @Test void BCK02_SVC_twoStepsCreatedWithoutArbitraryHeadSelection(){preview();var d=service.sign(f.principal,90,1,()->sign(60));assertThat(d.trangThai()).isEqualTo("CHO_THU_KY_KHOA_KY");assertThat(steps.get(2).userId()).isNull();assertThat(steps.get(2).state()).isEqualTo("pending");assertThat(dispatched).containsExactly(30L);}
    @Test void BCK_LOCK_firstConsentPreparesAllOriginalsWhileDraftBeforeEnqueue(){
        preview();
        doAnswer(a->{
            assertThat(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            assertThat(root.getTrangThai()).isEqualTo("DANG_SOAN");return null;
        }).when(f.repo).forwardAllOriginals(eq(7L),eq("CNTT"),eq(31L),any());
        service.sign(f.principal,90,1,()->sign(60));
        var order=inOrder(f.repo,repo);
        order.verify(f.repo).forwardAllOriginals(eq(7L),eq("CNTT"),eq(31L),any());
        order.verify(repo).enqueue(eq(90L),any(),any(),any(),eq(31L),any(),any(),any(),any(),eq(80L),any());
        assertThat(root.getTrangThai()).isEqualTo("CHO_THU_KY_KHOA_KY");assertThat(dispatched).containsExactly(30L);
    }
    @Test void BCK_LOCK_failedPreparationCannotQueueOrDispatchFirstSignature(){
        preview();doThrow(BaoCaoKhoaFailure.unavailable()).when(f.repo).forwardAllOriginals(anyLong(),anyString(),anyLong(),any());
        failure("DEPENDENCY_UNAVAILABLE",()->service.sign(f.principal,90,1,()->sign(60)));
        verify(repo,never()).enqueue(anyLong(),any(),any(),any(),anyLong(),any(),any(),any(),any(),anyLong(),any());
        assertThat(dispatched).isEmpty();assertThat(root.getTrangThai()).isEqualTo("DANG_SOAN");
    }
    @Test void BCK_LOCK_headConsentNeverChangesFrozenOriginalSelection(){
        waiting();clearInvocations(f.repo);
        service.sign(f.principal,90,2,()->sign(320));
        verify(f.repo,never()).forwardAllOriginals(anyLong(),anyString(),anyLong(),any());
        assertThat(dispatched).containsExactly(30L,30L);
    }
    @Test void BCK02_SVC_secretaryCannotSignSecond(){preview();failure("FORBIDDEN",()->service.sign(f.principal,90,2,()->sign(320)));}
    @Test void BCK02_SVC_headOtherFacultyIs404(){waiting();head("OTHER");failure("NOT_FOUND",()->service.sign(f.principal,90,2,()->sign(320)));}
    @Test void BCK4_secondBeforeSecretaryHandoffHidesTheDraft(){preview();head("CNTT");failure("NOT_FOUND",()->service.sign(f.principal,90,2,()->sign(320)));}
    @Test void BCK02_SVC_overlapCannotQueue(){waiting();failure("CA_GEOMETRY_OVERLAP",()->service.sign(f.principal,90,2,()->sign(100)));assertThat(dispatched).hasSize(1);}
    @Test void BCK02_SVC_headConsentBindsOwnUserAndStaffCode(){waiting();service.sign(f.principal,90,2,()->sign(320));verify(repo).enqueue(eq(90L),any(),any(),any(),eq(41L),eq("CB41"),any(),any(),eq(f.principal),eq(81L),any());assertThat(dispatched).hasSize(2);}
    @Test void BCK02_SVC_duplicateCertificateSerialReturns409BeforeAcceptingSecondConsent(){
        waiting();var first=steps.get(1);
        var cert=new pbl6.ctsv.shared.ca.CaProviderDtos.Certificate(UUID.randomUUID(),UUID.randomUUID(),"CA Head",first.serial(),"active",f.now.minusDays(1).toInstant(),f.now.plusDays(1).toInstant(),true,true);
        when(ca.certificates("staff.c@dut.udn.vn")).thenReturn(new pbl6.ctsv.shared.ca.CaProviderDtos.Certificates("staff.c@dut.udn.vn",List.of(cert)));
        failure("CA_SIGNERS_NOT_DISTINCT",()->service.sign(f.principal,90,2,()->sign(320)));assertThat(dispatched).hasSize(1);
    }
    @Test void BCK02_SVC_changeDuringStorageCannotBindPreview(){when(files.store(any(),anyLong(),any(),any())).thenAnswer(a->{touch();return new ManagedFiles.Info(80,31L,"p.pdf",original.length,CaPdfPreflight.sha256(original),true);});failure("VERSION_CONFLICT",this::preview);verify(repo,never()).preview(anyLong(),any(),anyLong(),anyLong(),any(),any());}
    @Test void BCK02_SVC_readSpecialistBeforeSubmissionIs404(){preview();when(f.repo.permissions(f.who)).thenReturn(new pbl6.ctsv.shcn.baocaokhoa.dto.BaoCaoKhoaDtos.Permissions(true,false,true));when(repo.facultyScopes(eq(f.who),anyLong(),anyString(),anyString())).thenReturn(Set.of());when(repo.facultyReader(f.who,5,"CNTT")).thenReturn(false);failure("NOT_FOUND",()->service.get(f.principal,90,()->{}));}
    @Test void BCK02_SVC_canonicalDigestIgnoresObjectOrderAndBindsValues()throws Exception {assertThat(BaoCaoKhoaSigningService.dataHash(f.json.readTree("{\"a\":1,\"b\":2}"),f.json)).isEqualTo(BaoCaoKhoaSigningService.dataHash(f.json.readTree("{\"b\":2,\"a\":1}"),f.json));}
    @Test void BCK02_SVC_reconcileRequiresOriginalConsentingUser(){waiting();var s=steps.get(2);steps.put(2,new StepRow(s.id(),2,99L,null,"Head","staff.c@dut.udn.vn",null,null,new CaPdfPreflight.Box(1,320,60,180,70),"unknown"));
        when(repo.latestWork(30)).thenReturn(Optional.of(new WorkRow(51,30,41,UUID.randomUUID(),81,CaPdfPreflight.sha256(first),"unknown",true,null,null,f.principal,"CA_TIMEOUT")));
        failure("FORBIDDEN",()->service.reconcile(f.principal,90,this::version));verify(repo,never()).resume(anyLong(),any(),any());}
}
