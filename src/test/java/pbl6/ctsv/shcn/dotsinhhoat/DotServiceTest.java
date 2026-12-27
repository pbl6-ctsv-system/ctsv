package pbl6.ctsv.shcn.dotsinhhoat;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.*;
import pbl6.ctsv.shcn.shared.access.ShcnDotAccess;
import pbl6.ctsv.shcn.dotsinhhoat.dto.DotDtos.*;
import pbl6.ctsv.shcn.dotsinhhoat.entity.DotSinhHoat;
import pbl6.ctsv.shcn.dotsinhhoat.exception.DotFailure;
import pbl6.ctsv.shcn.dotsinhhoat.reference.*;
import pbl6.ctsv.shcn.dotsinhhoat.repository.DotRepository;
import pbl6.ctsv.shcn.dotsinhhoat.service.*;
import pbl6.ctsv.shcn.dotsinhhoat.service.DotService.Action;

/** CV03-WF. SQL/repositories are mocks; transaction demarcation is real Spring. */
class DotServiceTest {
 final FoundationAccess access=mock(FoundationAccess.class);final DotReference reference=mock(DotReference.class);final DotRepository repository=mock(DotRepository.class);final MauService templates=mock(MauService.class);
 final AuthAccess.Principal principal=new AuthAccess.Principal("ctsv",UUID.randomUUID(),1);final FoundationAccess.Identity identity=new FoundationAccess.Identity(31L,null,principal);
 final Clock clock=Clock.fixed(Instant.parse("2026-12-09T00:00:00Z"),ZoneOffset.UTC);final byte[] token={0,0,0,0,0,0,0,1};
 final CauHinh input=new CauHinh("0010","Synthetic round",11,12,List.of(new DoiTuong("KHOA_HOC","2023","OFFLINE",LocalDate.of(2026,12,1),LocalDate.of(2026,12,7))));
 final FoundationAuthzPort authz=mock(FoundationAuthzPort.class);
 final ShcnDotAccess rights=new ShcnDotAccess(authz);
 void grant(String... codes){
  var view=new EffectivePermissionView(Set.of(codes));
  when(authz.resolveManagementPermissions(31,SubsystemCode.SHCN)).thenReturn(view);
  when(authz.checkManagement(eq(31L),eq(SubsystemCode.SHCN),anyString())).thenAnswer(call->
   view.has(call.getArgument(2))?AuthorizationDecision.allow():AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
 }
 final LocalTx manager=new LocalTx();final DotService service=new DotService(manager,access,reference,repository,clock,templates,rights);
 @BeforeEach void setup(){
  when(access.identify(principal,true)).thenReturn(identity);grant("shcn.dot.manage");when(reference.semester("0010")).thenReturn(new HocKyDTO("0010","Học kỳ 1","2026-2027"));when(reference.semesterName("0010")).thenReturn("Học kỳ 1");
  var m=new SemesterAudienceResolver.Member(1,"SV1","Sinh viên",10,"L1","Lớp 1",23L,"2023","2023","THUONG",23L,"102","Khoa A",null,null);
  var projection=SemesterAudienceResolver.resolve(List.of(m),List.of());
  when(reference.projection("0010")).thenReturn(projection);
  when(reference.requireAudiences(eq("0010"),any())).thenReturn(projection);
  when(repository.activeAssignment("2026-2027")).thenReturn(4L);when(repository.assignmentClasses(4)).thenReturn(List.of(new PhanCongLop(14,"L1","GV1","102")));
  when(repository.audiences(7)).thenReturn(input.doiTuongApDung());when(repository.information(any())).thenReturn(new ThongTinDot(null,"2026-2027",1,1,0,0,false,true));
  when(repository.find(7,false)).thenAnswer(i->root());when(repository.find(7,true)).thenAnswer(i->root());when(repository.create(any(),anyLong(),any(),any())).thenAnswer(i->root());when(repository.update(anyLong(),any(),any(),any())).thenAnswer(i->root());
 }
 DotSinhHoat root(){var d=DotSinhHoat.nhap(input,4,"OTHER-CREATOR",OffsetDateTime.now(clock));ReflectionTestUtils.setField(d,"id",7L);ReflectionTestUtils.setField(d,"phienBanGhi",token);return d;}
 CauHinh patch(){return new CauHinh(null,"Tên mới",null,null,null);}
 DotFailure fails(String code,Runnable fn){var e=assertThrows(DotFailure.class,fn::run);assertEquals(code,e.code());return e;}
 DotDTO detail(){return (DotDTO)service.execute(principal,Action.READ,a->service.detail(a,7)).value();}
 DotDTO create(){return service.execute(principal,Action.PREPARE,a->service.create(a,input)).value();}
 DotDTO update(CauHinh c){return service.execute(principal,Action.PREPARE,a->service.update(a,7,new SuaDot(token,c))).value();}
 @Test void checksOnlineIdentityAndPermissionsWithinTransaction(){assertEquals(1,service.execute(principal,Action.READ,a->{assertTrue(TransactionSynchronizationManager.isActualTransactionActive());return 1;}).value());assertEquals(1,manager.commits);verify(access).identify(principal,true);}
 @Test void readOnlyGrantCannotWrite(){grant("shcn.thongBaoDot.approveSign");assertFalse(service.execute(principal,Action.READ,a->1).canPrepare());fails("PERMISSION_DENIED",this::create);verify(repository,never()).create(any(),anyLong(),any(),any());}
 @Test void prepareIncludesRead(){grant("shcn.dot.manage");assertEquals(2,service.execute(principal,Action.READ,a->2).value());}
 @Test void semesterOnlyCannotAccessGroups(){grant("shcn.phanCongTongHop.manage");fails("PERMISSION_DENIED",()->service.execute(principal,Action.PREPARE,a->1));}
 @Test void annualAssignmentOutsideTheSelectedSemesterCannotBlockOrEnterTheRound(){
  var selected=new PhanCongLop(14,"L1","GV1","102");
  when(repository.assignmentClasses(4)).thenReturn(List.of(selected,
      new PhanCongLop(15,"OLD","GV2","101"),new PhanCongLop(16,"OLD","GV3","102")));
  assertEquals(1,create().tongSoLop());
  verify(repository).synchronize(eq(7L),any(),any(),eq(java.util.Map.of("L1",selected)),any());
 }
 @Test void revocationTakesEffectOnNextRequest(){service.execute(principal,Action.READ,a->1);grant();fails("PERMISSION_DENIED",()->service.execute(principal,Action.READ,a->1));}
 @Test void createPinsActiveAssignmentSynchronizesAndBuildsDefaultTemplate(){var out=create();assertEquals("NHAP",out.trangThai());assertEquals("4",out.maDanhSachPhanCongTongHop());assertEquals(1,out.phienBanPhanCongApDung());assertTrue(out.mauBienBanHopLe());assertEquals(1,out.tongSoLop());var order=inOrder(repository,templates);order.verify(repository).activeAssignment("2026-2027");order.verify(repository).requireNoOpenRound("0010");order.verify(repository).assignmentClasses(4);order.verify(repository).create(eq(input),eq(4L),eq(principal.accountId().toString()),any());order.verify(repository).synchronize(eq(7L),eq(input.doiTuongApDung()),any(),any(),any());order.verify(templates).saveWithRound(eq(7L),argThat(t->t.muc().size()==5),any());order.verify(repository).audit(31L,"SHCN_DOT_CREATE",7);}
 @Test void sourceFailureCannotWrite(){when(reference.semester(any())).thenThrow(DotFailure.unavailable());fails("DEPENDENCY_UNAVAILABLE",this::create);verify(repository,never()).create(any(),anyLong(),any(),any());assertEquals(1,manager.rollbacks);}
 @Test void missingAssignmentBlocksBeforeInsert(){when(repository.activeAssignment(any())).thenThrow(new DotFailure(409,"SHCN_CHUA_CO_PHAN_CONG_HIEU_LUC"));fails("SHCN_CHUA_CO_PHAN_CONG_HIEU_LUC",this::create);verify(repository,never()).create(any(),anyLong(),any(),any());}
 @Test void duplicateOpenRoundBlocksBeforeInsert(){doThrow(new DotFailure(409,"SHCN_DOT_DANG_MO_DA_TON_TAI")).when(repository).requireNoOpenRound("0010");fails("SHCN_DOT_DANG_MO_DA_TON_TAI",this::create);verify(repository,never()).create(any(),anyLong(),any(),any());}
 @Test void missingClassesAreReported(){when(repository.assignmentClasses(4)).thenReturn(List.of());assertEquals(List.of("L1"),fails("SHCN_PHAN_CONG_THIEU_LOP",this::create).missingClasses());verify(repository,never()).create(any(),anyLong(),any(),any());}
 @Test void wrongFacultyIsMissingCoverage(){when(repository.assignmentClasses(4)).thenReturn(List.of(new PhanCongLop(14,"L1","GV1","OTHER")));fails("SHCN_PHAN_CONG_THIEU_LOP",this::create);}
 @Test void historicalDetailDoesNotRequireCurrentSemester(){assertEquals("0010",service.execute(principal,Action.READ,a->service.detail(a,7)).value().maHocKy());verify(reference,never()).semester(any());}
 @Test void metadataPatchPreservesPinnedAssignmentAndDoesNotReResolveRoster(){var out=update(patch());assertEquals("4",out.maDanhSachPhanCongTongHop());verify(repository,never()).activeAssignment(any());verify(reference,never()).projection(any());verify(repository,never()).synchronize(anyLong(),any(),any(),any(),any());verify(repository).update(eq(7L),eq(token),argThat(c->c.tenDot().equals("Tên mới")&&c.tietUuTienDau()==11&&c.maHocKy().equals("0010")),any());}
 @Test void audiencePatchUsesPinnedAssignmentEvenAfterNewActiveVersion(){when(repository.activeAssignment(any())).thenReturn(99L);update(new CauHinh(null,null,null,null,input.doiTuongApDung()));verify(repository).assignmentClasses(4);verify(repository,never()).assignmentClasses(99);verify(repository).synchronize(eq(7L),eq(input.doiTuongApDung()),any(),any(),any());}
 @Test void staleTokenPrecedesClosedState(){var d=root();ReflectionTestUtils.setField(d,"trangThai","DA_PHAT_HANH");when(repository.find(7,true)).thenReturn(d);fails("VERSION_CONFLICT",()->service.execute(principal,Action.PREPARE,a->service.update(a,7,new SuaDot(new byte[8],patch()))));verify(repository,never()).update(anyLong(),any(),any(),any());}
 @Test void closedRootStateRejectsCurrentToken(){var d=root();ReflectionTestUtils.setField(d,"trangThai","CHO_PHO_PHONG_DUYET_KY");when(repository.find(7,true)).thenReturn(d);fails("STATE_CONFLICT",()->update(patch()));}
 @Test void runningScheduleBlocksPatch(){doThrow(new DotFailure(409,"SHCN_DANG_XEP_LICH")).when(repository).requireNotScheduling(7);fails("SHCN_DANG_XEP_LICH",()->update(patch()));verify(repository,never()).update(anyLong(),any(),any(),any());}
 @Test void semesterAndTemplateCannotBeChangedViaPatch(){fails("VALIDATION_ERROR",()->update(input));verify(repository,never()).update(anyLong(),any(),any(),any());}
 @Test void partialPeriodPatchIsValidatedAgainstCurrentRange(){fails("VALIDATION_ERROR",()->update(new CauHinh(null,null,13,null,null)));}
 @Test void auditFailureRollsBackOperation(){doThrow(new IllegalStateException("audit unavailable")).when(repository).audit(anyLong(),any(),anyLong());assertThrows(IllegalStateException.class,this::create);assertEquals(0,manager.commits);assertEquals(1,manager.rollbacks);}
 @Test void dtoWhitelistIncludesDerivedEnvelopeAndProgress(){var dto=detail();assertEquals("AAAAAAAAAAE=",dto.version());assertEquals(LocalDate.of(2026,12,1),dto.tuNgayTongQuan());assertEquals("CHUA_XEP_LICH",dto.trangThaiXepLichTongHop());assertFalse(Arrays.stream(dto.getClass().getRecordComponents()).anyMatch(c->c.getName().contains("Nguoi")||c.getName().contains("HoSo")||c.getName().contains("hanChot")));}
 @Test void deleteDraftLocksChecksAndAuditsInTransaction(){service.execute(principal,Action.PREPARE,a->{service.delete(a,7,token);return null;});var order=inOrder(repository);order.verify(repository).find(7,true);order.verify(repository).requireNotScheduling(7);order.verify(repository).hardDeleteDraft(7,token);order.verify(repository).audit(31L,"SHCN_DOT_DELETE",7);}
 @Test void returnedRoundCannotBeDeleted(){var d=root();ReflectionTestUtils.setField(d,"trangThai","BI_TRA_LAI");when(repository.find(7,true)).thenReturn(d);fails("SHCN_KHONG_THE_XOA_DOT",()->service.execute(principal,Action.PREPARE,a->{service.delete(a,7,token);return null;}));verify(repository,never()).hardDeleteDraft(anyLong(),any());}
 @Test void deleteStaleTokenReturns412(){var e=fails("VERSION_CONFLICT",()->service.execute(principal,Action.PREPARE,a->{service.delete(a,7,new byte[8]);return null;}));assertEquals(412,e.status());}
 @Test void deleteDuringSchedulingDoesNotWrite(){doThrow(new DotFailure(409,"SHCN_DANG_XEP_LICH")).when(repository).requireNotScheduling(7);fails("SHCN_DANG_XEP_LICH",()->service.execute(principal,Action.PREPARE,a->{service.delete(a,7,token);return null;}));verify(repository,never()).hardDeleteDraft(anyLong(),any());}
 static class LocalTx extends AbstractPlatformTransactionManager {
  int commits,rollbacks;protected Object doGetTransaction(){return new Object();}protected void doBegin(Object t,TransactionDefinition d){assertEquals(TransactionDefinition.ISOLATION_SERIALIZABLE,d.getIsolationLevel());}protected void doCommit(DefaultTransactionStatus s){commits++;}protected void doRollback(DefaultTransactionStatus s){rollbacks++;}
 }
}
