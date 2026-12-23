package pbl6.ctsv.shcn.thongbaodot;

import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.*;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.*;
import pbl6.ctsv.shcn.shared.access.ShcnNoticeAccess;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shared.files.*;
import pbl6.ctsv.shcn.dotsinhhoat.entity.DotSinhHoat;
import pbl6.ctsv.shcn.dotsinhhoat.repository.DotRepository;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningOptions;
import pbl6.ctsv.shcn.thongbaodot.reference.ThongBaoDotReferencePort;
import pbl6.ctsv.shcn.thongbaodot.reference.ThongBaoDotReferencePort.Actor;
import pbl6.ctsv.shcn.thongbaodot.signing.*;
import pbl6.ctsv.shcn.thongbaodot.signing.PhoPhongSigningRepository.*;
import pbl6.ctsv.shcn.thongbaodot.validation.PhoPhongSigningRequests.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** PP03-SVC: real transaction demarcation/preflight, SQL/IAM/files mocked. */
class PhoPhongSigningServiceTest {
 static final Clock CLOCK=Clock.fixed(Instant.parse("2026-12-10T03:00:00Z"),ZoneOffset.UTC);
 static final UUID CATEGORY=UUID.randomUUID();
 static final CaPdfPreflight.Box BOX=new CaPdfPreflight.Box(1,20,30,200,60);
 final AuthAccess.Principal principal=new AuthAccess.Principal("synthetic",UUID.randomUUID(),0);
 final Actor deputy=new Actor(7,principal.accountId().toString(),true,false,false,false,true);
 final FoundationAuthzPort authz=mock(FoundationAuthzPort.class);
 final ShcnNoticeAccess authority=new ShcnNoticeAccess(authz);
 void grant(String... codes){
  var values=Set.of(codes);
  when(authz.checkManagement(eq(7L),eq(SubsystemCode.SHCN),anyString())).thenAnswer(call->
   values.contains(call.getArgument(2))?AuthorizationDecision.allow():AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
  when(authz.resolveManagementPermissions(7,SubsystemCode.SHCN)).thenReturn(new EffectivePermissionView(values));
 }
 void grant(Actor actor){
  var codes=new ArrayList<String>();
  if(actor.prepare())codes.add("shcn.thongBaoDot.manage");
  if(actor.approveSign())codes.add("shcn.thongBaoDot.approveSign");
  grant(codes.toArray(String[]::new));
 }
 final FoundationAccess identities=mock(FoundationAccess.class);
 final ThongBaoDotReferencePort ref=mock(ThongBaoDotReferencePort.class);
 final DotRepository roots=mock(DotRepository.class);
 final PhoPhongSigningRepository repo=mock(PhoPhongSigningRepository.class);
 final ManagedFiles files=mock(ManagedFiles.class);
 final DotSinhHoat root=mock(DotSinhHoat.class);
 final MemoryTransactions manager=new MemoryTransactions();
 final AtomicReference<String> state=new AtomicReference<>("CHO_PHO_PHONG_DUYET_KY");
 final AtomicReference<RequestRow> request=new AtomicReference<>();final AtomicReference<StepRow> step=new AtomicReference<>();
 final List<Long> triggered=new ArrayList<>();
 final MockEnvironment env=new MockEnvironment().withProperty("ctsv.shcn.signing.enabled","true").withProperty("ctsv.shcn.signing.mode","TEST").withProperty("ctsv.shcn.signing.provider-id","8").withProperty("ctsv.shcn.signing.category-id",CATEGORY.toString()).withProperty("ctsv.shcn.signing.test-signer-email","staff.c@dut.udn.vn");
 byte[] bytes;String hash;PhoPhongSigningService service;
 static byte[] pdf()throws Exception{return ThongBaoPdfMergerTest.pdf(2,false);}
 RequestRow request(String status,UUID external,String error){return new RequestRow(30,21,8,"TEST",external,CATEGORY,status,error);}
 StepRow step(String status){return new StepRow(40,7L,"Lãnh đạo mẫu","staff.c@dut.udn.vn",null,null,BOX,status);}
 WorkRow work(String phase,String error){return new WorkRow(50,30,40,UUID.randomUUID(),90,hash,phase,false,null,null,principal,error);}
 Sign signCommand(){return new Sign(new byte[8],1,20,30,200,60);}
 Reason reason(){return new Reason(new byte[8],"Sửa thể thức phụ lục");}
 PhoPhongSigningService newService(java.util.function.LongConsumer trigger){return new PhoPhongSigningService(manager,identities,authority,roots,repo,files,new PhanCongSigningOptions(env),trigger,()->true);}
 @BeforeEach void setup()throws Exception{
  bytes=pdf();hash=CaPdfPreflight.sha256(bytes);var identity=new FoundationAccess.Identity(7,null,principal);
  when(identities.identify(principal,true)).thenReturn(identity);when(identities.identify(principal,false)).thenReturn(identity);grant("shcn.thongBaoDot.approveSign");
  when(root.getId()).thenReturn(1L);when(root.getTrangThai()).thenAnswer(a->state.get());when(roots.find(1,true)).thenReturn(root);
  when(repo.lockNotice(1,9)).thenAnswer(a->new NoticeRow(9,1,state.get(),new byte[8],21,90,1));
  when(repo.docVersion(21)).thenReturn(new DocVersionRow(21,"Thông báo",90,hash));
  when(repo.profile(7)).thenReturn(new PhanCongSigningOptions.SignerProfile("Lãnh đạo mẫu","pp@example.test"));
  request.set(request("prepared",null,null));step.set(step("waiting"));
  when(repo.requestByVersion(21)).thenAnswer(a->Optional.of(request.get()));when(repo.lockRequest(30)).thenAnswer(a->request.get());when(repo.singleStep(30)).thenAnswer(a->step.get());
  when(repo.latestWork(30)).thenReturn(Optional.empty());when(repo.verifiedOutput(30)).thenReturn(Optional.empty());when(repo.history(9)).thenReturn(List.of());
  when(files.describe(90)).thenAnswer(a->{outside();return new ManagedFiles.Info(90,5L,"notice.pdf",bytes.length,hash,true);});
  when(files.read(90)).thenAnswer(a->{outside();return new ManagedFiles.Pdf(90,"notice.pdf",hash,bytes);});
  doAnswer(a->{request.set(request("queued",null,null));step.set(step("queued"));return null;}).when(repo).enqueue(eq(9L),any(),eq(30L),eq(40L),eq(7L),any(),any(),eq(principal),eq(90L),eq(hash));
  service=newService(id->{outside();triggered.add(id);});
 }
 static void outside(){assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();}
 @Test void PP03_SVC_01_queuesAfterRevalidationAndNeverDispatchesInsideTx(){var result=service.duyetKy(principal,1,9,this::signCommand);assertThat(result.yeuCauKy().status()).isEqualTo("queued");assertThat(result.choPhepKy()).isFalse();assertThat(triggered).containsExactly(30L);assertThat(manager.committed).isEqualTo(2);}
 @Test void PP03_SVC_02_rejectsAppendixEvenWhenItIsARealPdfPage(){assertThatThrownBy(()->service.duyetKy(principal,1,9,()->new Sign(new byte[8],2,20,30,200,60))).hasMessage("VALIDATION_ERROR");verifyNoInteractions(files);}
 @Test void PP03_SVC_03_rejectsBoxOutsideActualMediaBox(){assertThatThrownBy(()->service.duyetKy(principal,1,9,()->new Sign(new byte[8],1,600,700,200,60))).hasMessage("VALIDATION_ERROR");verify(repo,never()).enqueue(anyLong(),any(),anyLong(),anyLong(),anyLong(),any(),any(),any(),anyLong(),any());}
 @Test void PP03_SVC_04_permissionPrecedesBodyAndLookup(){grant(new Actor(7,"cv",true,true,true,true,false));assertThatThrownBy(()->service.traLai(principal,1,9,()->{throw new AssertionError("must not parse");})).hasMessage("PERMISSION_DENIED");verifyNoInteractions(roots,repo,files);}
 @Test void PP03_SVC_05_staleCasNeverStoresConsent(){assertThatThrownBy(()->service.duyetKy(principal,1,9,()->new Sign(new byte[]{1,0,0,0,0,0,0,0},1,20,30,200,60))).hasMessage("VERSION_CONFLICT");verifyNoInteractions(files);}
 @Test void PP03_SVC_06_duplicateAndUnknownAreBlocked(){for(String status:List.of("queued","signing","completed","unknown")){request.set(request(status,null,null));assertThatThrownBy(()->service.duyetKy(principal,1,9,this::signCommand)).hasMessage(switch(status){case "completed"->"SHCN_DA_KY_SO";case "unknown"->"SHCN_CAN_DOI_SOAT_KY";default->"SHCN_DANG_KY_SO";});}verifyNoInteractions(files);}
 @Test void PP03_SVC_07_revokedDuringFileReadCannotQueue(){when(files.read(90)).thenAnswer(a->{outside();grant(new Actor(7,"revoked",true,false,false,false,false));return new ManagedFiles.Pdf(90,"notice.pdf",hash,bytes);});assertThatThrownBy(()->service.duyetKy(principal,1,9,this::signCommand)).hasMessage("PERMISSION_DENIED");assertThat(triggered).isEmpty();}
 @Test void PP03_SVC_08_returnCallsAtomicRepositoryOnlyAtPrepared(){doAnswer(a->{state.set("BI_TRA_LAI");request.set(request("cancelled",null,null));return null;}).when(repo).returnNotice(any(),eq(30L),eq(7L),any(),any());assertThat(service.traLai(principal,1,9,this::reason).trangThai()).isEqualTo("BI_TRA_LAI");verify(repo).returnNotice(any(),eq(30L),eq(7L),eq(principal.accountId().toString()),eq(reason().lyDo()));verify(files,never()).read(anyLong());}
 @Test void PP03_SVC_09_runningSessionCannotBeReturned(){request.set(request("signing",null,null));assertThatThrownBy(()->service.traLai(principal,1,9,this::reason)).hasMessage("SHCN_DANG_KY_SO");verify(repo,never()).returnNotice(any(),anyLong(),anyLong(),any(),any());}
 @Test void PP03_SVC_10_deputyCannotReadDraftDossier(){state.set("NHAP");assertThatThrownBy(()->service.hoSo(principal,1,9)).hasMessage("NOT_FOUND");verifyNoInteractions(files);}
 @Test void PP03_SVC_11_executorSaturationKeepsDurableQueue(){service=newService(id->{throw new java.util.concurrent.RejectedExecutionException();});assertThat(service.duyetKy(principal,1,9,this::signCommand).yeuCauKy().status()).isEqualTo("queued");}
 @Test void PP03_SVC_12_unknownReconciliationDoesNotCreateNewAttempt(){var w=new WorkRow(50,30,40,UUID.randomUUID(),90,hash,"unknown",true,null,null,principal,"CA_TIMEOUT");request.set(request("unknown",UUID.randomUUID(),"CA_TIMEOUT"));when(repo.latestWork(30)).thenReturn(Optional.of(w));when(repo.canReconcile(w)).thenReturn(true);service.doiSoat(principal,1,9,this::reason);verify(repo).resumeUnknown(eq(9L),any(),eq(w));verify(repo,never()).enqueue(anyLong(),any(),anyLong(),anyLong(),anyLong(),any(),any(),any(),anyLong(),any());}
 @Test void PP03_SVC_13_cropLargerThanPhysicalPageCannotBypassMediaBox()throws Exception{
  try(var pdf=org.apache.pdfbox.Loader.loadPDF(bytes);var out=new java.io.ByteArrayOutputStream()){pdf.getPage(0).setCropBox(new org.apache.pdfbox.pdmodel.common.PDRectangle(1000,1000));pdf.save(out);bytes=out.toByteArray();}
  hash=CaPdfPreflight.sha256(bytes);when(repo.docVersion(21)).thenReturn(new DocVersionRow(21,"Thông báo",90,hash));
  assertThatThrownBy(()->service.duyetKy(principal,1,9,()->new Sign(new byte[8],1,620,20,100,50))).hasMessage("VALIDATION_ERROR");
  verify(repo,never()).enqueue(anyLong(),any(),anyLong(),anyLong(),anyLong(),any(),any(),any(),anyLong(),any());
 }
 @Test void reconciliationCannotResumeAnotherAccountsConsent(){
  var other=new AuthAccess.Principal(principal.issuer(),UUID.randomUUID(),principal.tokenVersion());
  var w=new WorkRow(50,30,40,UUID.randomUUID(),90,hash,"unknown",true,null,null,other,"CA_TIMEOUT");
  request.set(request("unknown",UUID.randomUUID(),"CA_TIMEOUT"));
  when(repo.latestWork(30)).thenReturn(Optional.of(w));when(repo.canReconcile(w)).thenReturn(true);
  assertThatThrownBy(()->service.doiSoat(principal,1,9,this::reason)).isInstanceOf(pbl6.ctsv.shcn.thongbaodot.exception.ThongBaoDotFailure.class);
  verify(repo,never()).resumeUnknown(anyLong(),any(),any());
 }
 @Test void otherSignerCannotSeeReconcileCapability(){
  var w=work("unknown","CA_TIMEOUT");when(repo.latestWork(30)).thenReturn(Optional.of(w));when(repo.canReconcile(w)).thenReturn(true);
  request.set(request("unknown",UUID.randomUUID(),"CA_TIMEOUT"));
  step.set(new StepRow(40,8L,"Other","other@example.test",null,null,BOX,"unknown"));
  assertThat(service.hoSo(principal,1,9).choPhepDoiSoat()).isFalse();
  assertThatThrownBy(()->service.doiSoat(principal,1,9,this::reason)).hasMessage("PERMISSION_DENIED");
  verify(repo,never()).resumeUnknown(anyLong(),any(),any());
 }
 @Test void revokedDossierReadDoesNotReturnFileMetadata(){
  when(files.describe(90)).thenAnswer(call->{grant();return new ManagedFiles.Info(90,5L,"notice.pdf",bytes.length,hash,true);});
  assertThatThrownBy(()->service.hoSo(principal,1,9)).hasMessage("PERMISSION_DENIED");
 }
 static class MemoryTransactions extends AbstractPlatformTransactionManager {
  int committed;
  @Override protected Object doGetTransaction(){return new Object();}
  @Override protected void doBegin(Object tx,TransactionDefinition definition){}
  @Override protected void doCommit(DefaultTransactionStatus s){committed++;}
  @Override protected void doRollback(DefaultTransactionStatus s){}
 }
}
