package pbl6.ctsv.shcn.thongbaodot;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;
import org.springframework.test.util.ReflectionTestUtils;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.*;
import pbl6.ctsv.shcn.shared.access.ShcnNoticeAccess;
import pbl6.ctsv.shared.files.ManagedFiles;
import pbl6.ctsv.shcn.dotsinhhoat.entity.*;
import pbl6.ctsv.shcn.dotsinhhoat.repository.*;
import pbl6.ctsv.shcn.dotsinhhoat.validation.MauRequests;
import pbl6.ctsv.shcn.thongbaodot.entity.ThongBaoDot;
import pbl6.ctsv.shcn.thongbaodot.reference.ThongBaoDotReferencePort;
import pbl6.ctsv.shcn.thongbaodot.reference.ThongBaoDotReferencePort.Actor;
import pbl6.ctsv.shcn.thongbaodot.repository.ThongBaoDotRepository;
import pbl6.ctsv.shcn.thongbaodot.repository.ThongBaoDotRepository.Stored;
import pbl6.ctsv.shcn.thongbaodot.service.ThongBaoDotService;
import pbl6.ctsv.shcn.thongbaodot.pdf.*;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningOptions;
import pbl6.ctsv.shcn.thongbaodot.exception.ThongBaoDotFailure;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ThongBaoDotServiceTest {
 @Test void CVPP09_CAP_01_listingUsesCurrentBackendCapabilities(){
  when(root.getTrangThai()).thenReturn("CHO_PHO_PHONG_DUYET_KY");when(repository.list(7)).thenReturn(List.of());
  for(var permission:List.of(new Actor(31,"CV",true,true,true,true,false),new Actor(32,"PP",true,false,false,true,true),new Actor(33,"COMBINED",true,true,true,false,true))){
   grant(permission);
   var response=new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(service.list(principal,7));
   assertThat(response.has("canPrepare")).isTrue();assertThat(response.get("canPrepare").booleanValue()).isEqualTo(permission.prepare());
   assertThat(response.get("canSubmit").booleanValue()).isEqualTo(permission.submit());assertThat(response.get("canApproveSign").booleanValue()).isEqualTo(permission.approveSign());
  }
 }
 final FoundationAuthzPort authz=mock(FoundationAuthzPort.class);
 final ShcnNoticeAccess authority=new ShcnNoticeAccess(authz);
 void grant(String... codes){
  var values=Set.of(codes);
  when(authz.checkManagement(eq(31L),eq(SubsystemCode.SHCN),anyString())).thenAnswer(call->
   values.contains(call.getArgument(2))?AuthorizationDecision.allow():AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
  when(authz.resolveManagementPermissions(31,SubsystemCode.SHCN)).thenReturn(new EffectivePermissionView(values));
 }
 void grant(Actor actor){
  var codes=new ArrayList<String>();
  if(actor.prepare())codes.add("shcn.thongBaoDot.manage");
  if(actor.approveSign())codes.add("shcn.thongBaoDot.approveSign");
  grant(codes.toArray(String[]::new));
 }
 final FoundationAccess identity=mock(FoundationAccess.class);final ThongBaoDotReferencePort reference=mock(ThongBaoDotReferencePort.class);final ThongBaoDotRepository repository=mock(ThongBaoDotRepository.class);
 final DotRepository dots=mock(DotRepository.class);final MauRepository templates=mock(MauRepository.class);final ManagedFiles files=mock(ManagedFiles.class);final PhanCongSigningOptions options=mock(PhanCongSigningOptions.class);
 final Tx manager=new Tx();final AuthAccess.Principal principal=new AuthAccess.Principal("ctsv",UUID.randomUUID(),1);final FoundationAccess.Identity who=new FoundationAccess.Identity(31L,null,principal);
 final DotSinhHoat root=mock(DotSinhHoat.class);final MauBienBan template=mock(MauBienBan.class);final Actor actor=new Actor(31,principal.accountId().toString(),true,true,true,true);
 final byte[] version={0,0,0,0,0,0,0,1};
 final ThongBaoDotService service=new ThongBaoDotService(manager,identity,reference,repository,dots,templates,new MauRequests(),files,new PhuLucLichPdfGenerator(),new ThongBaoPdfMerger(),new LichHopExcelExporter(),options,new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules(),Clock.systemUTC(),authority);
 Stored stored;
 @BeforeEach void setup()throws Exception{
  when(identity.identify(principal,true)).thenReturn(who);grant("shcn.thongBaoDot.manage");when(dots.find(7,true)).thenReturn(root);when(root.getTrangThai()).thenReturn("NHAP");when(root.getPhienBanGhi()).thenReturn(version);when(templates.find(7)).thenReturn(template);when(template.id()).thenReturn(19L);when(template.state()).thenReturn("NHAP");when(templates.sections(19)).thenReturn(pbl6.ctsv.shcn.dotsinhhoat.validation.TemplateDictionary.defaults());
  when(templates.administrative(template)).thenReturn(pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.HanhChinh.defaults());
  var schedule=ThongBaoPdfMergerTest.spec(List.of(ThongBaoPdfMergerTest.row("K","L1")));when(reference.schedule(7)).thenReturn(schedule);
  var n=ThongBaoDot.draft(7,1,UUID.randomUUID().toString(),actor.accountId(),OffsetDateTime.now());ReflectionTestUtils.setField(n,"id",9L);ReflectionTestUtils.setField(n,"phienBanGhi",version);
  stored=new Stored(n,20,30,service.hash(schedule),1,1);when(repository.find(7,9)).thenReturn(stored);when(files.describe(30)).thenReturn(new ManagedFiles.Info(30,31L,"test.pdf",1,"hash",true));when(files.read(30)).thenReturn(new ManagedFiles.Pdf(30,"test.pdf","hash",ThongBaoPdfMergerTest.pdf(2,false)));
 }
 void fails(String code,org.assertj.core.api.ThrowableAssert.ThrowingCallable call){assertThatThrownBy(call).isInstanceOfSatisfying(ThongBaoDotFailure.class,e->assertThat(e.code()).isEqualTo(code));}
 @Test void PPUI_SVC_01_exportRequiresPrepareBeforeValidationOrLookup(){
  for(var permission:List.of(new Actor(31,"PP",true,false,false,true,true),new Actor(31,"READ",true,false,false,false,false),new Actor(31,"SCHEDULE_READ",false,false,false,true,false))){
   grant(permission);fails("PERMISSION_DENIED",()->service.export(principal,7,()->{throw new AssertionError("Must deny before validation");}));
  }
  verifyNoInteractions(dots,repository,files,options);verify(reference,never()).schedule(anyLong());
 }
 @Test void PPUI_SVC_02_prepareAloneAndCombinedCapabilitiesCanExport(){
  for(var permission:List.of(new Actor(31,"PREPARE",false,true,false,false,false),new Actor(31,"COMBINED",true,true,true,true,true))){
   grant(permission);assertThat(service.export(principal,7,()->{})).startsWith((byte)'P',(byte)'K');
  }
 }
 @Test void CV08_SVC_01_missingPreviewNeverPreparesSigning(){fails("SHCN_CAN_XEM_TRUOC_PDF",()->service.submit(principal,7,9,()->new ThongBaoDotService.Submit(version,false)));verify(repository,never()).submit(anyLong(),any(),any(),anyLong(),any(),any());}
 @Test void CV08_SVC_02_changedScheduleBlocksSubmit(){when(reference.schedule(7)).thenReturn(ThongBaoPdfMergerTest.spec(List.of(ThongBaoPdfMergerTest.row("K","CHANGED"))));fails("SHCN_LICH_DA_THAY_DOI_CAN_GHEP_LAI",()->service.submit(principal,7,9,()->new ThongBaoDotService.Submit(version,true)));verifyNoInteractions(options);}
 @Test void CV08_SVC_03_permissionPrecedesParsing(){grant(new Actor(31,actor.accountId(),true,false,false,true));fails("PERMISSION_DENIED",()->service.upload(principal,7,()->{throw new AssertionError("must not parse upload");}));verifyNoInteractions(files,dots);}
 @Test void CV08_SVC_04_missingTemplateBlocksStore()throws Exception{when(templates.find(7)).thenReturn(null);fails("SHCN_CHUA_CO_MAU_BIEN_BAN",()->service.upload(principal,7,()->ThongBaoPdfMergerTest.pdf(1,false)));verifyNoInteractions(files);}
 @Test void CV08_SVC_05_emptyScheduleBlocksStore()throws Exception{when(reference.schedule(7)).thenReturn(ThongBaoPdfMergerTest.spec(List.of()));fails("SHCN_CHUA_DU_LICH_HOP",()->service.upload(principal,7,()->ThongBaoPdfMergerTest.pdf(1,false)));verifyNoInteractions(files);}
 @Test void CV08_SVC_06_fileAndRenderingOutsideTransactionThenRevalidate()throws Exception{
  when(files.store(any(),eq(31L),any(),any())).thenAnswer(i->{assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();when(reference.schedule(7)).thenReturn(ThongBaoPdfMergerTest.spec(List.of(ThongBaoPdfMergerTest.row("K","RACE"))));return new ManagedFiles.Info(30,31L,"test.pdf",1,"hash",true);});
  fails("SHCN_LICH_HOP_VUA_THAY_DOI",()->service.upload(principal,7,()->ThongBaoPdfMergerTest.pdf(1,false)));verify(repository,never()).save(anyLong(),any(),any(),anyLong(),anyLong(),any(),anyInt(),any());
 }
 @Test void CV08_SVC_07_staleVersionBlocksSubmit(){fails("VERSION_CONFLICT",()->service.submit(principal,7,9,()->new ThongBaoDotService.Submit(new byte[8],true)));verifyNoInteractions(options);}
 @Test void CV08_SVC_08_deputyDoesNotSeeDraft(){grant("shcn.thongBaoDot.approveSign");when(repository.list(7)).thenReturn(List.of(stored));assertThatThrownBy(()->service.list(principal,7)).hasMessage("NOT_FOUND");verifyNoInteractions(files);}
 @Test void CV08_READ_13_publishedRoundKeepsApprovedNoticeReadableWithoutPreparingOrSigning()throws Exception{
  when(root.getTrangThai()).thenReturn("DA_PHAT_HANH");when(template.state()).thenReturn("DA_KHOA");
  ReflectionTestUtils.setField(stored.root(),"trangThai","DA_DUYET_KY");when(repository.list(7)).thenReturn(List.of(stored));
  when(files.read(30)).thenAnswer(i->{assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();return new ManagedFiles.Pdf(30,"test.pdf","hash",ThongBaoPdfMergerTest.pdf(2,false));});
  var result=service.list(principal,7);
  assertThat(result.hienHanh()).isNotNull();assertThat(result.hienHanh().trangThai()).isEqualTo("DA_DUYET_KY");assertThat(result.hienHanh().tepPdfId()).isEqualTo("30");assertThat(result.hienHanh().tongSoTrang()).isEqualTo(2);assertThat(result.hienHanh().duLieuLichDaThayDoi()).isFalse();assertThat(result.items()).containsExactly(result.hienHanh());
  verifyNoInteractions(options);verify(templates,never()).find(anyLong());verify(repository,never()).audit(anyLong(),anyString(),anyLong());
 }
 @org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(strings={"CHUA_XEP_LICH","DANG_XEP_LICH","LOI_XEP_LICH"}) void CV08_SVC_09_onlyFullyScheduledClassesCanUpload(String state){var r=ThongBaoPdfMergerTest.row("K","L1");var pending=new pbl6.ctsv.shcn.thongbaodot.dto.ThongBaoDotDtos.ScheduleRow(r.maKhoa(),r.tenKhoa(),r.maLop(),r.tenLop(),r.maGiaoVien(),r.hoTenGvcn(),r.hinhThuc(),r.ngayHop(),r.tietDau(),r.tietCuoi(),r.maPhong(),state,false);when(reference.schedule(7)).thenReturn(ThongBaoPdfMergerTest.spec(List.of(pending)));fails("SHCN_CHUA_DU_LICH_HOP",()->service.upload(principal,7,()->ThongBaoPdfMergerTest.pdf(1,false)));verifyNoInteractions(files);}
 @Test void CV08_SVC_10_hashIsCanonicalAndRoomChangesInvalidateIt(){var a=ThongBaoPdfMergerTest.row("K","A");var b=ThongBaoPdfMergerTest.row("K","B");assertThat(service.hash(ThongBaoPdfMergerTest.spec(List.of(a,b)))).isEqualTo(service.hash(ThongBaoPdfMergerTest.spec(List.of(b,a))));var changed=new pbl6.ctsv.shcn.thongbaodot.dto.ThongBaoDotDtos.ScheduleRow(a.maKhoa(),a.tenKhoa(),a.maLop(),a.tenLop(),a.maGiaoVien(),a.hoTenGvcn(),"OFFLINE",a.ngayHop(),a.tietDau(),a.tietCuoi(),"F101",a.trangThai(),false);assertThat(service.hash(ThongBaoPdfMergerTest.spec(List.of(a)))).isNotEqualTo(service.hash(ThongBaoPdfMergerTest.spec(List.of(changed))));}
 @Test void CV08_REV_SVC_11_uploadUsesAdministrativeSnapshotInStoredPdf()throws Exception{
  var original=pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.HanhChinh.defaults();var admin=new pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.HanhChinh(original.maBieuMau(),original.tieuDe(),"5",original.kinhGui(),"77/TB-ĐHBK ngày 10/12/2026");when(templates.administrative(template)).thenReturn(admin);
  when(files.store(any(),eq(31L),any(),any())).thenAnswer(i->{assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();try(var pdf=org.apache.pdfbox.Loader.loadPDF(i.getArgument(2,byte[].class))){assertThat(new org.apache.pdfbox.text.PDFTextStripper().getText(pdf).replaceAll("\\s+"," ")).contains("LẦN 5","Kèm theo thông báo số 77/TB-ĐHBK ngày 10/12/2026");}return new ManagedFiles.Info(30,31L,"test.pdf",1,"hash",true);});
  when(repository.save(anyLong(),any(),any(),anyLong(),anyLong(),any(),anyInt(),any())).thenReturn(stored);assertThat(service.upload(principal,7,()->ThongBaoPdfMergerTest.pdf(1,false)).soTrangThongBao()).isEqualTo(1);
 }
 @Test void CV08_REV_SVC_12_administrativeEditDuringRenderingIsRejectedByRootCas(){when(files.store(any(),eq(31L),any(),any())).thenAnswer(i->{when(root.getPhienBanGhi()).thenReturn(new byte[8]);return new ManagedFiles.Info(30,31L,"test.pdf",1,"hash",true);});fails("VERSION_CONFLICT",()->service.upload(principal,7,()->ThongBaoPdfMergerTest.pdf(1,false)));verify(repository,never()).save(anyLong(),any(),any(),anyLong(),anyLong(),any(),anyInt(),any());}
 @Test void revocationDuringPdfHydrationDoesNotReturnListing()throws Exception{
  when(repository.list(7)).thenReturn(List.of(stored));
  when(files.read(30)).thenAnswer(call->{
   grant(new Actor(31,actor.accountId(),false,false,false,false,false));
   return new ManagedFiles.Pdf(30,"test.pdf","hash",ThongBaoPdfMergerTest.pdf(2,false));
  });
  assertThatThrownBy(()->service.list(principal,7)).isInstanceOf(ThongBaoDotFailure.class);
 }
 @Test void managerCannotSignAndApproverCannotSeeDraftItemsInReturnedRound(){
  when(root.getTrangThai()).thenReturn("BI_TRA_LAI");
  grant("shcn.thongBaoDot.approveSign");when(repository.list(7)).thenReturn(List.of(stored));
  var listing=service.list(principal,7);
  assertThat(listing.items()).isEmpty();assertThat(listing.canPrepare()).isFalse();assertThat(listing.canSubmit()).isFalse();
  assertThat(listing.canApproveSign()).isTrue();verifyNoInteractions(files);
 }
 static class Tx extends AbstractPlatformTransactionManager{protected Object doGetTransaction(){return new Object();}protected void doBegin(Object t,TransactionDefinition d){}protected void doCommit(DefaultTransactionStatus s){}protected void doRollback(DefaultTransactionStatus s){}}
}
