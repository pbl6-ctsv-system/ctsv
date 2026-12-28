package pbl6.ctsv.shcn.xemlich;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.*;
import pbl6.ctsv.shcn.shared.access.ShcnFacultyAccess;
import pbl6.ctsv.shcn.shared.access.ShcnFacultyHeadSource;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.SHCN;

import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.lichhop.repository.LichHopRepository;
import pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort;
import pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort.*;
import pbl6.ctsv.shcn.xemlich.dto.XemLichDtos.*;
import pbl6.ctsv.shcn.xemlich.exception.XemLichFailure;
import pbl6.ctsv.shcn.xemlich.repository.XemLichRepository;
import pbl6.ctsv.shcn.xemlich.service.XemLichService;
import static pbl6.ctsv.shcn.xemlich.dto.XemLichDtos.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class XemLichServiceTest {
 @Test void headAndManagementMenuPermissionsStayIndependent() {
  when(heads.resolve(31)).thenReturn(List.of(new ShcnFacultyHeadSource.Head(9,"CNTT","CNTT")));
  var allowed = AuthorizationDecision.allow();
  var denied = AuthorizationDecision.deny(
      DenialReason.PERMISSION_DENIED);
  when(authz.checkDynamic(any(),any(),anyString())).thenReturn(allowed, denied);
  when(authz.resolveManagementPermissions(31, SHCN)).thenReturn(view("shcn.phanCongTongHop.sign"));
  var result = service.permissions(principal, () -> {});
  assertThat(result.kyBaoCaoKhoa()).isTrue();
  assertThat(result.phanCongKhoa()).isFalse();
  assertThat(result.phanCongTongHop()).isTrue();
  assertThat(result.kienNghi()).isFalse();
  assertThat(result.dotSinhHoat()).isFalse();
  verify(heads).resolve(31);
  verify(authz).resolveManagementPermissions(31, SHCN);
  verify(authz, never()).checkManagement(anyLong(), any(), anyString());
 }
 final FoundationAccess access=mock(FoundationAccess.class);final ShcnParticipantRolePort roles=mock(ShcnParticipantRolePort.class);
 final XemLichRepository repo=mock(XemLichRepository.class);final LichHopRepository schedules=mock(LichHopRepository.class);
 final AuthAccess.Principal principal=new AuthAccess.Principal("ctsv",UUID.randomUUID(),1);
 final FoundationAccess.Identity teacher=new FoundationAccess.Identity(31,null,principal),student=new FoundationAccess.Identity(31,101L,principal);
 final Query query=new Query(null,null,Mode.TAT_CA,0,25);
 final FoundationAuthzPort authz = mock(FoundationAuthzPort.class);
 final ShcnFacultyHeadSource heads = mock(ShcnFacultyHeadSource.class);
 final ShcnFacultyAccess faculty = new ShcnFacultyAccess(heads, authz);
 static EffectivePermissionView view(String... codes) { return new EffectivePermissionView(Set.of(codes)); }
 void allowMenu(String... codes) { when(authz.resolveManagementPermissions(31, SHCN)).thenReturn(view(codes)); }
 final XemLichService service=new XemLichService(new Tx(),access,roles,repo,schedules,faculty,authz);
 Grants grants(Set<String> global,Set<String> faculty,boolean president,boolean manager){return new Grants(global,faculty,president,manager);}
 Stored stored(long id,String classroom,String gv,String semester,String state,String minutes){return new Stored(id,7,state,"Đợt 1",semester,"Học kỳ I","2026-2027","Mẫu lớp",minutes==null?null:90L,minutes,null,classroom,gv);}
 LichHopRepository.Row row(long id,String classroom,String gv,String name){return new LichHopRepository.Row(id,7,classroom,"Lớp "+classroom,"CNTT","Công nghệ thông tin",gv,name,"ONLINE",LocalDate.of(2026,12,10),LocalDate.of(2026,12,30),LocalDate.of(2026,12,20),11,12,null,null,"DA_XEP_LICH",null,null,new byte[8]);}
 void records(Stored... data){when(repo.page(eq(5L),any(),any())).thenReturn(new DataPage(List.of(data),data.length));when(schedules.publishedRows(any(),eq(5L))).thenReturn(Arrays.stream(data).map(s->row(s.id(),s.classroom(),s.teacher(),"Thầy "+s.teacher())).toList());}
 @BeforeEach void setup(){allowMenu();when(access.identify(principal,true)).thenReturn(teacher);when(repo.permissions(teacher)).thenReturn(grants(Set.of(READ_OWN,MINUTES,SIGN),Set.of(),false,false));when(repo.source()).thenReturn(5L);when(roles.resolveStaffIdentity(31)).thenReturn(Optional.of(new StaffIdentity(11,31,"A","Thầy A","a@example.test")));when(roles.resolveCurrentActiveHomeroomClasses("A")).thenReturn(Set.of("L1"));when(repo.page(eq(5L),any(),any())).thenReturn(new DataPage(List.of(),0));}
 void student(boolean president){when(access.identify(principal,true)).thenReturn(student);when(repo.permissions(student)).thenReturn(grants(president?Set.of(READ_OWN,MINUTES,"shcn.bienBanLop.prepare"):Set.of(READ_OWN),Set.of(),president,false));when(repo.semesters(5,query)).thenReturn(List.of("2610"));when(roles.resolveStudentClass(31,"2610")).thenReturn(Optional.of(new StudentClassIdentity(101,31,"SV1","Sinh viên","L1","CNTT",president)));}
 void failure(String code,org.assertj.core.api.ThrowableAssert.ThrowingCallable action){assertThatThrownBy(action).isInstanceOfSatisfying(XemLichFailure.class,e->assertThat(e.code()).isEqualTo(code));}
 @Test void LICH01_UNIT_01_currentTeacherOwnsClassAndCanSignPendingMinutes(){records(stored(1,"L1","A","2610","DA_PHAT_HANH","CHO_GVCN_KY"));var p=service.list(principal,()->query);assertThat(p.items()).singleElement().satisfies(r->{assertThat(r.loaiHienThiGvcn()).isEqualTo("DANG_PHU_TRACH");assertThat(r.cheDoBanGiao()).isFalse();assertThat(r.duocKyBienBan()).isTrue();});}
 @Test void LICH01_UNIT_02_oldTeacherRetainsAnUnfinishedPinnedSigningTask(){records(stored(1,"OLD","A","2610","DA_PHAT_HANH","CHO_GVCN_KY"));var r=service.list(principal,()->query).items().getFirst();assertThat(r.loaiHienThiGvcn()).isEqualTo("LICH_SU_DA_PHU_TRACH");assertThat(r.cheDoBanGiao()).isFalse();assertThat(r.duocKyBienBan()).isTrue();}
 @Test void LICH01_UNIT_03_newTeacherSeesHandoverWithOriginalTeacherAndNoSigning(){records(stored(1,"L1","B","2610","DA_PHAT_HANH","CHO_GVCN_KY"));var r=service.list(principal,()->query).items().getFirst();assertThat(r.loaiHienThiGvcn()).isEqualTo("HO_SO_BAN_GIAO");assertThat(r.cheDoBanGiao()).isTrue();assertThat(r.duocKyBienBan()).isFalse();assertThat(r.maGiaoVien()).isEqualTo("B");assertThat(r.tenGiaoVien()).isEqualTo("Thầy B");}
 @Test void LICH01_UNIT_04_unrelatedTeacherNeverGetsARecord(){var scope=new Scope(false,"A",Set.of("L1"),Map.of(),true);assertThat(scope.visible(stored(1,"OTHER","B","2610","DA_PHAT_HANH",null),Mode.TAT_CA)).isFalse();assertThat(service.list(principal,()->query).items()).isEmpty();}
 @Test void LICH01_UNIT_05_allUnpublishedStatesDeniedEvenToPinnedTeacher(){var scope=new Scope(false,"A",Set.of("L1"),Map.of(),true);for(String state:List.of("NHAP","BI_TRA_LAI","CHO_PHO_PHONG_DUYET_KY","DA_DUYET_KY")){assertThat(scope.visible(stored(1,"L1","A","2610",state,null),Mode.TAT_CA)).isFalse();records(stored(1,"L1","A","2610",state,null));failure("DEPENDENCY_UNAVAILABLE",()->service.list(principal,()->query));}}
 @Test void LICH01_UNIT_06_studentOnlySeesOwnClassAndDoesNotGetSigning(){student(false);records(stored(1,"L1","A","2610","DA_PHAT_HANH",null));var r=service.list(principal,()->query).items().getFirst();assertThat(r.laLopTruong()).isFalse();assertThat(r.duocKyBienBan()).isFalse();assertThat(r.loaiHienThiGvcn()).isNull();verify(roles,never()).resolveCurrentActiveHomeroomClasses(anyString());}
 @Test void LICH01_UNIT_07_presidentFlagComesFromClassIdentity(){student(true);records(stored(1,"L1","A","2610","DA_PHAT_HANH","DANG_SOAN"));assertThat(service.list(principal,()->query).items().getFirst().laLopTruong()).isTrue();when(roles.resolveStudentClass(31,"2610")).thenReturn(Optional.of(new StudentClassIdentity(101,31,"SV1","SV","L1","CNTT",false)));assertThat(service.list(principal,()->query).items().getFirst().laLopTruong()).isFalse();}
 @Test void LICH01_UNIT_08_classIsResolvedIndependentlyForEachSemester(){student(false);when(repo.semesters(5,query)).thenReturn(List.of("2610","2620"));when(roles.resolveStudentClass(31,"2620")).thenReturn(Optional.of(new StudentClassIdentity(101,31,"SV1","SV","RL2","CNTT",false)));records(stored(1,"L1","A","2610","DA_PHAT_HANH",null),stored(2,"RL2","A","2620","DA_PHAT_HANH",null));assertThat(service.list(principal,()->query).items()).extracting(Item::maLop).containsExactly("L1","RL2");var capture=org.mockito.ArgumentCaptor.forClass(Scope.class);verify(repo).page(eq(5L),capture.capture(),eq(query));assertThat(capture.getValue().students().get("2620").maLop()).isEqualTo("RL2");}
 @Test void LICH01_UNIT_09_foreignStudentMappingFailsClosed(){student(false);when(roles.resolveStudentClass(31,"2610")).thenReturn(Optional.of(new StudentClassIdentity(999,31,"OTHER","SV","L1","CNTT",false)));failure("DEPENDENCY_UNAVAILABLE",()->service.list(principal,()->query));verifyNoInteractions(schedules);}
 @Test void LICH01_UNIT_10_forbiddenBeforeQueryParsing(){when(repo.permissions(teacher)).thenReturn(grants(Set.of(),Set.of(),false,false));failure("FORBIDDEN",()->service.list(principal,()->{throw new AssertionError("Must authorize first");}));verify(repo,never()).source();}
 @Test void LICH01_UNIT_11_unmappedStaffReturnsEmptyAndHelpfulMessage(){when(roles.resolveStaffIdentity(31)).thenReturn(Optional.empty());var r=service.list(principal,()->query);assertThat(r.items()).isEmpty();assertThat(r.thongBao()).isEqualTo("Tài khoản chưa liên kết hồ sơ cán bộ");verify(repo,never()).page(anyLong(),any(),any());}
 @Test void LICH01_UNIT_12_readOnlyTeacherDoesNotGetSigningFlag(){when(repo.permissions(teacher)).thenReturn(grants(Set.of(READ_OWN,MINUTES),Set.of(),false,false));records(stored(1,"L1","A","2610","DA_PHAT_HANH","CHO_GVCN_KY"));assertThat(service.list(principal,()->query).items().getFirst().duocKyBienBan()).isFalse();}
 @Test void LICH01_UNIT_13_completedMinutesCannotBeSignedAgain(){records(stored(1,"L1","A","2610","DA_PHAT_HANH","HOAN_TAT"));assertThat(service.list(principal,()->query).items().getFirst().duocKyBienBan()).isFalse();}
 @Test void LICH01_UNIT_14_eachTeacherModeMatchesOnlyItsGroup(){var scope=new Scope(false,"A",Set.of("L1"),Map.of(),true);var current=stored(1,"L1","A","2610","DA_PHAT_HANH",null);var history=stored(2,"OLD","A","2610","DA_PHAT_HANH",null);var handover=stored(3,"L1","B","2610","DA_PHAT_HANH",null);for(var entry:Map.of(Mode.DANG_PHU_TRACH,current,Mode.LICH_SU_DA_PHU_TRACH,history,Mode.HO_SO_BAN_GIAO,handover).entrySet()){for(var row:List.of(current,history,handover))assertThat(scope.visible(row,entry.getKey())).isEqualTo(row.equals(entry.getValue()));}}
 @Test void LICH01_UNIT_15_presidentProbeWithoutPublishedRounds(){student(true);assertThat(service.permissions(principal,()->{})).isEqualTo(new Quyen(true,true,false,false,false,"LOP_TRUONG"));verify(repo,never()).semesters(anyLong(),any());}
 @Test void LICH01_UNIT_16_studentProbeOnlyShowsSchedule(){student(false);assertThat(service.permissions(principal,()->{})).isEqualTo(new Quyen(true,false,false,false,false,"SINH_VIEN"));}
 @Test void LICH01_UNIT_17_unrelatedActorProbeReturnsFalseFlags(){when(repo.permissions(teacher)).thenReturn(grants(Set.of(),Set.of(),false,false));assertThat(service.permissions(principal,()->{})).isEqualTo(new Quyen(false,false,false,false,false,null));}
 @Test void LICH01_UNIT_18_facultyProbeNeedsRealParticipantScopes(){when(repo.permissions(teacher)).thenReturn(grants(Set.of(),Set.of(MINUTES,REPORTS),false,false));when(repo.secretaryMinutesScopes(teacher)).thenReturn(Set.of("CNTT"));when(roles.resolveFacultyRoleScopes(31,REPORTS)).thenReturn(Set.of("CNTT"));assertThat(service.permissions(principal,()->{})).isEqualTo(new Quyen(false,true,true,false,false,null));when(roles.resolveFacultyRoleScopes(31,REPORTS)).thenReturn(Set.of());assertThat(service.permissions(principal,()->{}).baoCaoKhoa()).isFalse();}
 @Test void legacyOnlySpecialistCannotRecoverRevokedAccess(){
  when(repo.permissions(teacher)).thenReturn(grants(Set.of(REPORTS,"shcn.kienNghi.read"),Set.of(),false,true));
  assertThat(service.permissions(principal,()->{})).isEqualTo(new Quyen(false,false,false,false,false,null));
 }
 @Test void roundMenuUsesLiveAccess(){
  when(authz.resolveManagementPermissions(31, SHCN)).thenReturn(view("shcn.dot.manage"),view());
  assertThat(service.permissions(principal,()->{}).dotSinhHoat()).isTrue();
  assertThat(service.permissions(principal,()->{}).dotSinhHoat()).isFalse();
 }
 @Test void OWNER16_managerKeepsReportsAndRecommendationsButNotClassMinutes(){when(repo.permissions(teacher)).thenReturn(grants(Set.of(),Set.of(),false,false));allowMenu("shcn.kienNghi.manage");assertThat(service.permissions(principal,()->{})).isEqualTo(new Quyen(false,false,true,true,false,null));}
 @Test void LICH01_UNIT_20_studentTeacherModesAreEmpty(){student(false);var q=new Query(null,null,Mode.HO_SO_BAN_GIAO,0,25);assertThat(service.list(principal,()->q).items()).isEmpty();verifyNoInteractions(schedules);}
 @Test void LICH01_UNIT_21_missingHydratedRowFailsClosed(){records(stored(1,"L1","A","2610","DA_PHAT_HANH",null));when(schedules.publishedRows(any(),anyLong())).thenReturn(List.of());failure("DEPENDENCY_UNAVAILABLE",()->service.list(principal,()->query));}
 @Test void LICH01_UNIT_22_studentCannotSeeOldAdministrativeClassAfterMoving(){student(false);records(stored(1,"OLD","A","2610","DA_PHAT_HANH",null));failure("DEPENDENCY_UNAVAILABLE",()->service.list(principal,()->query));}
 @Test void LICH01_UNIT_23_changedPinnedSignerDoesNotGrantSigning(){var s=stored(1,"L1","A","2610","DA_PHAT_HANH","CHO_GVCN_KY");records(new Stored(s.id(),s.dotId(),s.state(),s.title(),s.semester(),s.semesterName(),s.year(),s.template(),s.minutesId(),s.minutesState(),"B",s.classroom(),s.teacher()));assertThat(service.list(principal,()->query).items().getFirst().duocKyBienBan()).isFalse();}
 @Test void LICH01_UNIT_24_unmappedLecturerProbeStillExplainsScheduleAccessButDoesNotGrantMinutes(){when(roles.resolveStaffIdentity(31)).thenReturn(Optional.empty());assertThat(service.permissions(principal,()->{})).isEqualTo(new Quyen(true,false,false,false,false,"GVCN"));}
 @Test void LICH01_UNIT_25_presidentRoleWithoutStudentProfileCannotListOrOpenMinutes(){when(repo.permissions(teacher)).thenReturn(grants(Set.of(MINUTES),Set.of(),true,false));assertThat(service.permissions(principal,()->{})).isEqualTo(new Quyen(false,false,false,false,false,null));failure("FORBIDDEN",()->service.list(principal,()->query));}
 @Test void BCK4_pureHeadProbeDoesNotAdvertiseClassMinutes(){when(repo.permissions(teacher)).thenReturn(grants(Set.of(),Set.of(MINUTES,REPORTS),false,false));when(roles.resolveFacultyRoleScopes(31,MINUTES)).thenReturn(Set.of("CNTT"));when(roles.resolveFacultyRoleScopes(31,REPORTS)).thenReturn(Set.of("CNTT"));assertThat(service.permissions(principal,()->{})).isEqualTo(new Quyen(false,false,true,false,false,null));}

 @Test void menuKeepsVerifiedManagementWhenParticipantSourceIsUnavailable(){
  when(repo.permissions(teacher)).thenThrow(new ShcnParticipantRolePort.Failure());
  when(heads.resolve(31)).thenThrow(new ShcnParticipantRolePort.Failure());
  allowMenu("shcn.kienNghi.manage", "shcn.dot.manage", "shcn.phanCongTongHop.manage");
  var result=service.permissions(principal,()->{});
  assertThat(result.kienNghi()).isTrue();assertThat(result.baoCaoKhoa()).isTrue();assertThat(result.dotSinhHoat()).isTrue();assertThat(result.phanCongTongHop()).isTrue();
  assertThat(result.xemLich()).isFalse();assertThat(result.bienBanLop()).isFalse();assertThat(result.phanCongKhoa()).isFalse();assertThat(result.kyBaoCaoKhoa()).isFalse();assertThat(result.vaiTro()).isNull();
 }
 @Test void unavailableHeadScopeDoesNotRemoveVerifiedLecturerMenu(){
  when(heads.resolve(31)).thenThrow(new ShcnParticipantRolePort.Failure());
  var result=service.permissions(principal,()->{});
  assertThat(result.xemLich()).isTrue();assertThat(result.bienBanLop()).isTrue();assertThat(result.baoCaoKhoa()).isFalse();assertThat(result.phanCongKhoa()).isFalse();
 }
 @Test void sourceOutageDoesNotGrantManagementToAnUnrelatedActor(){
  when(repo.permissions(teacher)).thenThrow(new ShcnParticipantRolePort.Failure());
  var result=service.permissions(principal,()->{});
  assertThat(result.kienNghi()).isFalse();assertThat(result.baoCaoKhoa()).isFalse();assertThat(result.dotSinhHoat()).isFalse();assertThat(result.phanCongTongHop()).isFalse();assertThat(result.xemLich()).isFalse();assertThat(result.bienBanLop()).isFalse();
 }
 @Test void authorizationFailureIsNotSwallowedBySourceFallback(){
  when(repo.permissions(teacher)).thenThrow(new ShcnParticipantRolePort.Failure());
  var failure=new IllegalStateException("canonical authorization unavailable");when(authz.resolveManagementPermissions(31, SHCN)).thenThrow(failure);
  assertThatThrownBy(()->service.permissions(principal,()->{})).isSameAs(failure);
 }
 @Test void calendarDataStillFailsClosedWhenSourceIsUnavailable(){
  when(repo.permissions(teacher)).thenThrow(new ShcnParticipantRolePort.Failure());
  assertThatThrownBy(()->service.list(principal,()->query)).isInstanceOf(ShcnParticipantRolePort.Failure.class);verify(repo,never()).page(anyLong(),any(),any());verifyNoInteractions(schedules);
 }

 @Test void partialSourceDiscoveryRollsBackBeforeFreshManagementTransaction(){
  var manager=new RecordingTx();var isolated=new XemLichService(manager,access,roles,repo,schedules,faculty,authz);
  when(repo.permissions(teacher)).thenThrow(new ShcnParticipantRolePort.Failure());
  when(authz.resolveManagementPermissions(31, SHCN)).thenAnswer(call->{assertThat(manager.rollbacks).isEqualTo(1);assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();return view("shcn.kienNghi.manage");});
  assertThat(isolated.permissions(principal,()->{}).kienNghi()).isTrue();
  assertThat(manager.begins).isEqualTo(4);assertThat(manager.commits).isEqualTo(3);assertThat(manager.rollbacks).isEqualTo(1);
 }
 @Test void sourceRecoveryReplacesUnavailableMenuWithoutCachingOldCapabilities(){
  when(repo.permissions(teacher)).thenThrow(new ShcnParticipantRolePort.Failure()).thenReturn(grants(Set.of(READ_OWN,MINUTES),Set.of(),false,false));
  var failed=service.permissions(principal,()->{});assertThat(failed.vaiTroDongSanSang()).isFalse();assertThat(failed.xemLich()).isFalse();
  var recovered=service.permissions(principal,()->{});assertThat(recovered.vaiTroDongSanSang()).isTrue();assertThat(recovered.xemLich()).isTrue();assertThat(recovered.bienBanLop()).isTrue();
 }
 @Test void revokedManagementDoesNotSurviveRepeatedSourceOutage(){
  when(repo.permissions(teacher)).thenThrow(new ShcnParticipantRolePort.Failure());when(authz.resolveManagementPermissions(31, SHCN)).thenReturn(view("shcn.kienNghi.manage"),view());
  assertThat(service.permissions(principal,()->{}).kienNghi()).isTrue();var revoked=service.permissions(principal,()->{});
  assertThat(revoked.kienNghi()).isFalse();assertThat(revoked.baoCaoKhoa()).isFalse();assertThat(revoked.vaiTroDongSanSang()).isFalse();
 }
 @Test void changedIdentityCannotCombineOldAndNewUsersMenuRights(){
  when(access.identify(principal,true)).thenReturn(teacher,new FoundationAccess.Identity(99,null,principal));
  assertThatThrownBy(()->service.permissions(principal,()->{})).isInstanceOfSatisfying(FoundationAccess.Failure.class,f->assertThat(f.code()).isEqualTo("PERMISSION_DENIED"));
  verifyNoInteractions(authz,heads);verify(repo,never()).permissions(any());
 }
 @Test void unexpectedSourceExceptionsAreNotDowngradedToPartialSuccess(){
  var failure=new IllegalStateException("unexpected reader failure");when(repo.permissions(teacher)).thenThrow(failure);
  assertThatThrownBy(()->service.permissions(principal,()->{})).isSameAs(failure);verifyNoInteractions(authz,heads);
 }
 @Test void sourceFailureInOneHeadCheckDoesNotPublishTheOtherHeadCapability(){
  when(heads.resolve(31)).thenReturn(List.of(new ShcnFacultyHeadSource.Head(9,"CNTT","CNTT")));
  when(authz.checkDynamic(any(),eq(SHCN),anyString())).thenReturn(AuthorizationDecision.allow()).thenThrow(new pbl6.ctsv.foundation.api.FoundationSyncReadPort.ReadUnavailable("SYNC_IN_PROGRESS","synthetic"));
  var result=service.permissions(principal,()->{});assertThat(result.xemLich()).isTrue();assertThat(result.bienBanLop()).isTrue();
  assertThat(result.kyBaoCaoKhoa()).isFalse();assertThat(result.baoCaoKhoa()).isFalse();assertThat(result.phanCongKhoa()).isFalse();assertThat(result.vaiTroDongSanSang()).isFalse();
 }
 @Test void secretarySourceErrorCannotRemoveCanonicalManagerReportAccess(){
  when(repo.permissions(teacher)).thenReturn(grants(Set.of(),Set.of(MINUTES,REPORTS),false,false));when(repo.secretaryMinutesScopes(teacher)).thenThrow(XemLichFailure.unavailable());allowMenu("shcn.kienNghi.manage");
  var result=service.permissions(principal,()->{});assertThat(result.kienNghi()).isTrue();assertThat(result.baoCaoKhoa()).isTrue();assertThat(result.bienBanLop()).isFalse();assertThat(result.vaiTroDongSanSang()).isFalse();
 }
 static class RecordingTx extends Tx {
  int begins,commits,rollbacks;
  @Override protected void doBegin(Object t,TransactionDefinition d){begins++;assertThat(d.isReadOnly()).isTrue();super.doBegin(t,d);}
  @Override protected void doCommit(DefaultTransactionStatus s){commits++;super.doCommit(s);}
  @Override protected void doRollback(DefaultTransactionStatus s){rollbacks++;super.doRollback(s);}
 }
 static class Tx extends AbstractPlatformTransactionManager {protected Object doGetTransaction(){return new Object();}protected void doBegin(Object t,TransactionDefinition d){}protected void doCommit(DefaultTransactionStatus s){}protected void doRollback(DefaultTransactionStatus s){}}
}
