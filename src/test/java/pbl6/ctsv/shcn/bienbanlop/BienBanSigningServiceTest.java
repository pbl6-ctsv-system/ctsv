package pbl6.ctsv.shcn.bienbanlop;

import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shared.ca.*;
import pbl6.ctsv.shared.files.*;
import pbl6.ctsv.shcn.bienbanlop.dto.BienBanSigningDtos.*;
import pbl6.ctsv.shcn.bienbanlop.exception.BienBanLopFailure;
import pbl6.ctsv.shcn.bienbanlop.pdf.BienBanLopPdfGenerator;
import pbl6.ctsv.shcn.bienbanlop.signing.*;
import pbl6.ctsv.shcn.bienbanlop.signing.BienBanSigningRepository.*;
import pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort.StaffIdentity;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningOptions;
import pbl6.ctsv.shcn.xemlich.dto.XemLichDtos.Grants;
import static pbl6.ctsv.shcn.bienbanlop.dto.BienBanLopDtos.READ;
import static pbl6.ctsv.shcn.bienbanlop.dto.BienBanSigningDtos.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class BienBanSigningServiceTest {
    final BienBanLopServiceTest f=new BienBanLopServiceTest();
    final BienBanSigningRepository repo=mock(BienBanSigningRepository.class);
    final ManagedFiles files=mock(ManagedFiles.class);
    final BienBanLopPdfGenerator pdf=mock(BienBanLopPdfGenerator.class);
    final AtomicReference<DocVersionRow> doc=new AtomicReference<>();
    final AtomicReference<RequestRow> request=new AtomicReference<>();
    final Map<Integer,StepRow> steps=new HashMap<>();
    final List<Long> dispatched=new ArrayList<>();
    final UUID category=UUID.randomUUID();
    pbl6.ctsv.shcn.bienbanlop.entity.BienBanLop root;
    BienBanSigningAccess access;
    BienBanSigningService service;
    static byte[] original,first;
    @BeforeAll static void pdfs()throws Exception{BienBanSigningWorkerTest.signatures();original=BienBanSigningWorkerTest.original;first=BienBanSigningWorkerTest.first;}
    @BeforeEach void setup(){
        f.setup();root=f.root("DANG_SOAN");when(f.repo.find(1,true)).thenAnswer(a->root);
        when(f.participants.permissions(f.student)).thenReturn(new Grants(Set.of(READ,FIRST,"shcn.bienBanLop.prepare"),Set.of(),true,false));
        access=new BienBanSigningAccess(f.roles,f.participants);when(repo.link(90)).thenReturn(Optional.of(new Link(90,1)));
        when(repo.latestDocument(90)).thenAnswer(a->Optional.ofNullable(doc.get()));
        when(repo.requestByVersion(20)).thenAnswer(a->Optional.ofNullable(request.get()));when(repo.lockRequest(30)).thenAnswer(a->request.get());
        when(repo.steps(30)).thenAnswer(a->List.of(steps.get(1),steps.get(2)));when(repo.step(eq(30L),anyInt())).thenAnswer(a->steps.get(a.getArgument(1,Integer.class)));
        when(pdf.render(any())).thenAnswer(a->{BienBanSigningWorkerTest.outside();return original;});
        when(files.store(any(),eq(31L),any(),any())).thenAnswer(a->{BienBanSigningWorkerTest.outside();return new ManagedFiles.Info(80,31L,"preview.pdf",original.length,CaPdfPreflight.sha256(original),true);});
        when(files.read(80)).thenAnswer(a->{BienBanSigningWorkerTest.outside();return new ManagedFiles.Pdf(80,"preview.pdf",CaPdfPreflight.sha256(original),original);});
        when(files.read(81)).thenAnswer(a->{BienBanSigningWorkerTest.outside();return new ManagedFiles.Pdf(81,"first.pdf",CaPdfPreflight.sha256(first),first);});
        when(files.describe(anyLong())).thenAnswer(a->new ManagedFiles.Info(a.getArgument(0),31L,"file.pdf",original.length,"a".repeat(64),true));
        doAnswer(a->{doc.set(new DocVersionRow(20,"Biên bản",80,CaPdfPreflight.sha256(original),a.getArgument(4),"draft"));touch();return null;}).when(repo).preview(eq(90L),any(),eq(31L),eq(80L),any(),any());
        when(repo.profile(31)).thenReturn(new PhanCongSigningOptions.SignerProfile("Lớp trưởng","president@example.test"));
        when(repo.profile(41)).thenReturn(new PhanCongSigningOptions.SignerProfile("Thầy A","teacher@example.test"));
        when(repo.teacher(5,"A")).thenReturn(new Staff(41,"A",new PhanCongSigningOptions.SignerProfile("Thầy A","teacher@example.test")));
        when(repo.prepare(any(),eq(31L),any(),any(),any())).thenAnswer(a->{request.set(new RequestRow(30,20,1,"TEST",null,category,"prepared",null));
            steps.put(1,new StepRow(40,1,31L,null,"Lớp trưởng","officer.e@dut.udn.vn",null,null,null,"waiting"));
            steps.put(2,new StepRow(41,2,41L,null,"Thầy A","staff.c@dut.udn.vn",null,null,null,"pending"));return 30L;});
        doAnswer(a->{StepRow s=a.getArgument(3);ReflectionTestUtils.setField(root,"trangThai",s.order()==1?"CHO_LOP_TRUONG_KY":"CHO_GVCN_KY");touch();var q=request.get();request.set(new RequestRow(q.id(),q.versionId(),q.providerId(),q.mode(),q.externalId(),q.categoryId(),"queued",null));return null;}).when(repo).enqueue(anyLong(),any(),any(),any(),anyLong(),nullable(String.class),any(),any(),any(),anyLong(),any());
        var env=new MockEnvironment().withProperty("ctsv.shcn.signing.enabled","true").withProperty("ctsv.shcn.signing.mode","TEST").withProperty("ctsv.shcn.signing.provider-id","1").withProperty("ctsv.shcn.signing.category-id",category.toString())
                .withProperty("ctsv.shcn.signing.test-first-signer-email","officer.e@dut.udn.vn")
                .withProperty("ctsv.shcn.signing.test-second-signer-email","staff.c@dut.udn.vn");
        service=new BienBanSigningService(f.tx,f.access,access,f.repo,f.participants,f.templates,repo,new pbl6.ctsv.shcn.bienbanlop.validation.BienBanLopValidator(),pdf,files,new PhanCongSigningOptions(env),dispatched::add,f.json,Clock.fixed(f.now.toInstant(),ZoneOffset.UTC));
    }
    void touch(){byte[] v=root.getPhienBanGhi();v[7]++;ReflectionTestUtils.setField(root,"phienBanGhi",v);}
    Version version(){return new Version(root.getPhienBanGhi());}
    Sign sign(double x){return new Sign(root.getPhienBanGhi(),1,x,60,180,70);}
    HoSoKy preview(){return service.preview(f.principal,90,this::version);}
    void teacher(String code){var who=new FoundationAccess.Identity(41,null,f.principal);when(f.access.identify(f.principal,true)).thenReturn(who);when(f.participants.permissions(who)).thenReturn(new Grants(Set.of(READ,SECOND,"shcn.lichHop.readOwn"),Set.of(),false,false));when(f.roles.resolveStaffIdentity(41)).thenReturn(Optional.of(new StaffIdentity(6,41,code,"Thầy "+code,"teacher@example.test")));when(f.roles.resolveCurrentActiveHomeroomClasses(code)).thenReturn(Set.of("L1"));}
    void waiting(){preview();service.sign(f.principal,90,1,()->sign(60));ReflectionTestUtils.setField(root,"trangThai","CHO_GVCN_KY");request.set(new RequestRow(30,20,1,"TEST",UUID.randomUUID(),category,"prepared",null));var s=steps.get(1);steps.put(1,new StepRow(40,1,31L,UUID.randomUUID(),s.name(),s.email(),UUID.randomUUID(),"65",new CaPdfPreflight.Box(1,60,60,180,70),"completed"));when(repo.output(30,1)).thenReturn(Optional.of(81L));teacher("A");}
    void failure(String code,org.assertj.core.api.ThrowableAssert.ThrowingCallable call){assertThatThrownBy(call).isInstanceOfSatisfying(BienBanLopFailure.class,e->assertThat(e.code()).isEqualTo(code));}
    @Test void previewDoesNotReenterIndependentAuthWhilePdfWritesArePending(){
        when(f.access.identify(f.principal,true)).thenAnswer(call->{
            if(doc.get()!=null)throw new IllegalStateException("Independent Auth called while local PDF writes are pending");
            return f.student;
        });
        var result=preview();
        assertThat(result.tepGoc().id()).isEqualTo("80");
        verify(f.access,times(2)).identify(f.principal,true);
    }
    @Test void signDoesNotReenterIndependentAuthWhileRequestWritesArePending(){
        preview();clearInvocations(f.access);
        when(f.access.identify(f.principal,true)).thenAnswer(call->{
            if(request.get()!=null)throw new IllegalStateException("Independent Auth called while signing writes are pending");
            return f.student;
        });
        var result=service.sign(f.principal,90,1,()->sign(60));
        assertThat(result.trangThaiKy()).isEqualTo("queued");
        verify(f.access,times(2)).identify(f.principal,true);
    }
    @Test void previewBindsPdfHashAndDataHashAfterOutsideRendering(){var d=preview();assertThat(d.tepGoc().id()).isEqualTo("80");assertThat(d.sha256TapDuLieu()).matches("[0-9a-f]{64}");assertThat(d.choPhepKyLopTruong()).isTrue();assertThat(d.trangThai()).isEqualTo("DANG_SOAN");assertThat(dispatched).isEmpty();verify(repo).preview(eq(90L),any(),eq(31L),eq(80L),any(),any());}
    @Test void BCK4_pureHeadCannotReadClassSigningDossier(){
        when(f.access.identify(f.principal,true)).thenReturn(f.staff);when(f.participants.permissions(f.staff)).thenReturn(new Grants(Set.of(),Set.of(),false,false));
        when(f.roles.resolveFacultyRoleScopes(31,READ)).thenReturn(Set.of("CNTT"));
        failure("FORBIDDEN",()->service.get(f.principal,90,()->{}));verifyNoInteractions(files);
    }
    @Test void oldSavedDraftUsesLiveMeetingNumberInBothRenderedSpecAndCanonicalHash() {
        String snapshot=root.getThongTinChot();f.c.facts().put("lanSinhHoatMacDinh","2");
        var d=preview();var capture=org.mockito.ArgumentCaptor.forClass(BienBanLopPdfGenerator.Spec.class);verify(pdf).render(capture.capture());var s=capture.getValue();
        assertThat(s.template().cauHinhHanhChinh().lanSinhHoat()).isEqualTo("2");assertThat(root.getThongTinChot()).isEqualTo(snapshot);
        var data=f.json.createObjectNode().put("renderer",BienBanLopPdfGenerator.VERSION);data.set("snapshot",s.facts());data.set("template",f.json.valueToTree(s.template()));data.set("content",s.content());
        data.put("total",s.total()).put("present",s.present()).put("absent",s.absent());data.set("students",f.json.valueToTree(s.students()));data.set("teachers",f.json.valueToTree(s.teachers()));
        assertThat(d.sha256TapDuLieu()).isEqualTo(BienBanSigningService.dataHash(data,f.json));
        f.c.facts().put("lanSinhHoatMacDinh","3");failure("SHCN_NOI_DUNG_DA_THAY_DOI_CAN_XEM_LAI_PDF",()->service.sign(f.principal,90,1,()->sign(60)));assertThat(dispatched).isEmpty();
    }
    @Test void explicitMeetingNumberIsNotOverriddenByLiveFallback() {
        var a=pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.HanhChinh.defaults();when(f.templates.administrative(any())).thenReturn(new pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.HanhChinh(a.maBieuMau(),a.tieuDe(),"4",a.kinhGui(),a.canCuThongBao()));
        f.c.facts().put("lanSinhHoatMacDinh","2");preview();var capture=org.mockito.ArgumentCaptor.forClass(BienBanLopPdfGenerator.Spec.class);verify(pdf).render(capture.capture());assertThat(capture.getValue().template().cauHinhHanhChinh().lanSinhHoat()).isEqualTo("4");
    }
    @Test void incompleteAttendanceBlocksPdfAndStorage(){ReflectionTestUtils.setField(root,"tongSoSv",null);failure("VALIDATION_ERROR",this::preview);verifyNoInteractions(pdf,files);}
    @Test void requiredSectionWithOptionalFieldsStillNeedsContent(){
        var section=new pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.Muc("TRIEN_KHAI","Mục bắt buộc",1,"NOI_DUNG",true,List.of(new pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.Truong("NOI_DUNG","Nội dung","VAN_BAN",false,"NGUOI_NHAP",null)),false);
        when(f.templates.sections(8)).thenReturn(List.of(section));ReflectionTestUtils.setField(root,"noiDung","{}");failure("VALIDATION_ERROR",this::preview);verifyNoInteractions(pdf,files);
    }
    @Test void staleVersionStopsBeforeStorage(){touch();failure("VERSION_CONFLICT",()->service.preview(f.principal,90,()->new Version(new byte[8])));verifyNoInteractions(pdf,files);}
    @Test void changedBodyAfterPreviewRequiresNewPdf(){preview();ReflectionTestUtils.setField(root,"noiDung","{\"TRIEN_KHAI\":{\"NOI_DUNG\":\"Nội dung mới\"}}");failure("SHCN_NOI_DUNG_DA_THAY_DOI_CAN_XEM_LAI_PDF",()->service.sign(f.principal,90,1,()->sign(60)));}
    @Test void changedRecommendationAfterPreviewRequiresNewPdf(){preview();var k=pbl6.ctsv.shcn.kiennghi.entity.KienNghi.original(7,90,"CNTT","SINH_VIEN","Kiến nghị mới","31",f.now);ReflectionTestUtils.setField(k,"id",1L);when(f.repo.originals(90)).thenReturn(List.of(k));failure("SHCN_NOI_DUNG_DA_THAY_DOI_CAN_XEM_LAI_PDF",()->service.sign(f.principal,90,1,()->sign(60)));assertThat(dispatched).isEmpty();}
    @Test void firstCreatesTwoStepsAndQueuesOnlyOneConsent(){preview();var d=service.sign(f.principal,90,1,()->sign(60));assertThat(d.trangThai()).isEqualTo("CHO_LOP_TRUONG_KY");assertThat(steps).hasSize(2);assertThat(steps.get(2).state()).isEqualTo("pending");assertThat(dispatched).containsExactly(30L);verify(repo).prepare(any(),eq(31L),any(),any(),any());}
    @Test void secondCannotRunBeforeFirst(){preview();teacher("A");failure("SIGNING_NOT_READY",()->service.sign(f.principal,90,2,()->sign(320)));verify(repo,never()).enqueue(anyLong(),any(),any(),any(),anyLong(),any(),any(),any(),any(),anyLong(),any());}
    @Test void presidentCannotSignSecond(){preview();failure("FORBIDDEN",()->service.sign(f.principal,90,2,()->sign(320)));}
    @Test void handoverTeacherReadsButCannotSignPinnedOldMinutes(){waiting();teacher("B");assertThat(service.get(f.principal,90,()->{}).id()).isEqualTo("90");failure("FORBIDDEN",()->service.sign(f.principal,90,2,()->sign(320)));}
    @Test void secondRejectsOverlappingBox(){waiting();failure("CA_GEOMETRY_OVERLAP",()->service.sign(f.principal,90,2,()->sign(100)));assertThat(dispatched).containsExactly(30L);}
    @Test void pinnedOldTeacherCanFinishAnActiveSigningTaskWithoutCurrentClass(){waiting();when(f.roles.resolveCurrentActiveHomeroomClasses("A")).thenReturn(Set.of());assertThat(service.get(f.principal,90,()->{}).choPhepKyGvcn()).isTrue();service.sign(f.principal,90,2,()->sign(320));assertThat(dispatched).containsExactly(30L,30L);}
    FoundationAccess.Identity scopedTeacher(){
        var who=new FoundationAccess.Identity(41,null,f.principal);
        when(f.participants.permissions(who)).thenReturn(new Grants(Set.of(READ,SECOND,"shcn.lichHop.readOwn"),Set.of(),false,false));
        when(f.participants.teacherCanSignInFaculty(who,"CNTT")).thenReturn(true);
        return who;
    }
    @Test void currentLecturerCanSignPinnedMinutesWithoutSecretaryOrHeadScope(){
        waiting();scopedTeacher();
        assertThat(service.get(f.principal,90,()->{}).choPhepKyGvcn()).isTrue();
        service.sign(f.principal,90,2,()->sign(320));assertThat(dispatched).containsExactly(30L,30L);
        verify(f.roles,never()).resolveFacultyRoleScopes(41,SECOND);
    }
    @Test void secretaryFacultyScopeDoesNotSubstituteForLecturerSigningScope(){
        waiting();var who=scopedTeacher();when(f.participants.permissions(who)).thenReturn(new Grants(Set.of(READ,"shcn.lichHop.readOwn"),Set.of(),false,false));
        when(f.roles.resolveFacultyRoleScopes(41,SECOND)).thenReturn(Set.of("CNTT"));
        failure("FORBIDDEN",()->service.sign(f.principal,90,2,()->sign(320)));assertThat(dispatched).containsExactly(30L);
    }
    @Test void facultyScopedLecturerStillCannotSignAnotherPinnedTeachersMinutes(){
        waiting();scopedTeacher();teacher("B");scopedTeacher();
        failure("FORBIDDEN",()->service.sign(f.principal,90,2,()->sign(320)));assertThat(dispatched).containsExactly(30L);
    }
    @Test void revokedSigningCapabilityBlocksFacultyScopedLecturer(){
        waiting();var who=scopedTeacher();when(f.participants.permissions(who)).thenReturn(new Grants(Set.of(READ,"shcn.lichHop.readOwn"),Set.of(),false,false));
        failure("FORBIDDEN",()->service.sign(f.principal,90,2,()->sign(320)));
    }
    @Test void lecturerSigningScopeDoesNotGrantFacultyWideRead(){
        waiting();scopedTeacher();teacher("B");scopedTeacher();when(f.roles.resolveCurrentActiveHomeroomClasses("B")).thenReturn(Set.of());
        assertThat(access.actor(new FoundationAccess.Identity(41,null,f.principal),f.c).read()).isFalse();
    }
    @Test void unpublishedRoundBlocksSigning(){f.c=f.context("NHAP","L1","CNTT","A");failure("SHCN_DOT_CHUA_PHAT_HANH",this::preview);}
    @Test void roleRevokedDuringRenderingDoesNotBindStoredFile(){when(pdf.render(any())).thenAnswer(a->{when(f.participants.permissions(f.student)).thenReturn(new Grants(Set.of(READ),Set.of(),true,false));return original;});failure("FORBIDDEN",this::preview);verify(repo,never()).preview(anyLong(),any(),anyLong(),anyLong(),any(),any());}
    @Test void contentVersionChangedDuringStorageDoesNotBindFile(){when(files.store(any(),anyLong(),any(),any())).thenAnswer(a->{touch();return new ManagedFiles.Info(80,31L,"preview.pdf",original.length,CaPdfPreflight.sha256(original),true);});failure("VERSION_CONFLICT",this::preview);verify(repo,never()).preview(anyLong(),any(),anyLong(),anyLong(),any(),any());}
    @Test void canonicalHashIgnoresObjectFieldOrderButBindsArrayOrderAndValues()throws Exception{var a=f.json.readTree("{\"b\":2,\"a\":{\"x\":1,\"z\":[1,2]}}");var b=f.json.readTree("{\"a\":{\"z\":[1,2],\"x\":1},\"b\":2}");assertThat(BienBanSigningService.dataHash(a,f.json)).isEqualTo(BienBanSigningService.dataHash(b,f.json));assertThat(BienBanSigningService.dataHash(a,f.json)).isNotEqualTo(BienBanSigningService.dataHash(f.json.readTree("{\"a\":{\"z\":[2,1],\"x\":1},\"b\":2}"),f.json));}
    WorkRow unknownSecond(){waiting();var w=new WorkRow(51,30,41,UUID.randomUUID(),81,CaPdfPreflight.sha256(first),"unknown",true,null,null,f.principal,"CA_TIMEOUT");when(repo.latestWork(30)).thenReturn(Optional.of(w));when(repo.canReconcile(w)).thenReturn(true);return w;}
    @Test void reconciliationResumesSameAttemptWithoutNewConsent(){var w=unknownSecond();int accepted=dispatched.size();var d=service.reconcile(f.principal,90,this::version);verify(repo).resume(eq(90L),any(),eq(w));assertThat(dispatched).hasSize(accepted+1);assertThat(d.id()).isEqualTo("90");verify(repo,times(1)).enqueue(anyLong(),any(),any(),any(),anyLong(),nullable(String.class),any(),any(),any(),anyLong(),any());}
    @Test void handoverTeacherCannotReconcilePinnedTeachersAttempt(){unknownSecond();teacher("B");failure("FORBIDDEN",()->service.reconcile(f.principal,90,this::version));verify(repo,never()).resume(anyLong(),any(),any());}
    @Test void presidentCannotReconcileTeachersAttempt(){unknownSecond();when(f.access.identify(f.principal,true)).thenReturn(f.student);failure("FORBIDDEN",()->service.reconcile(f.principal,90,this::version));verify(repo,never()).resume(anyLong(),any(),any());}
    @Test void differentUserCannotAdoptAcceptedConsentEvenWithSamePinnedStaffCode(){unknownSecond();var s=steps.get(2);steps.put(2,new StepRow(s.id(),s.order(),99L,s.caUser(),s.name(),s.email(),s.certificate(),s.serial(),s.box(),s.state()));failure("FORBIDDEN",()->service.reconcile(f.principal,90,this::version));verify(repo,never()).resume(anyLong(),any(),any());}
}
