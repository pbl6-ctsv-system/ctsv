package pbl6.ctsv.shcn.phathanh;

import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.*;
import pbl6.ctsv.shcn.shared.access.ShcnManagementAccess;
import pbl6.ctsv.shcn.dotsinhhoat.entity.*;
import pbl6.ctsv.shcn.dotsinhhoat.reference.*;
import pbl6.ctsv.shcn.dotsinhhoat.repository.*;
import pbl6.ctsv.shcn.dotsinhhoat.validation.*;
import pbl6.ctsv.shcn.phathanh.dto.PhatHanhDtos.*;
import pbl6.ctsv.shcn.phathanh.exception.PhatHanhFailure;
import pbl6.ctsv.shcn.phathanh.repository.*;
import pbl6.ctsv.shcn.phathanh.service.PhatHanhDotService;
import pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort;
import pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort.ClassPresidentIdentity;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PhatHanhDotServiceTest {
 final FoundationAuthzPort authz=mock(FoundationAuthzPort.class);
 void grant(String... codes){var values=Set.of(codes);when(authz.checkManagement(eq(31L),eq(SubsystemCode.SHCN),anyString())).thenAnswer(c->
  values.contains(c.getArgument(2))?AuthorizationDecision.allow():AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));}
 final FoundationAccess access=mock(FoundationAccess.class);
 final DotRepository dots=mock(DotRepository.class);final MauRepository templates=mock(MauRepository.class);
 final DotReference audience=mock(DotReference.class);final ShcnParticipantRolePort roles=mock(ShcnParticipantRolePort.class);
 final PhatHanhRepository repo=mock(PhatHanhRepository.class);final ShcnNotificationWriter writer=mock(ShcnNotificationWriter.class);
 final DotSinhHoat root=mock(DotSinhHoat.class);final MauBienBan template=mock(MauBienBan.class);
 final AuthAccess.Principal principal=new AuthAccess.Principal("ctsv",UUID.randomUUID(),1);
 final FoundationAccess.Identity who=new FoundationAccess.Identity(31L,null,principal);
 final byte[] version={0,0,0,0,0,0,0,1};final Tx tx=new Tx();
 final PhatHanhDotService service=new PhatHanhDotService(tx,access,dots,templates,new MauRequests(),audience,roles,repo,writer,Clock.fixed(Instant.parse("2026-12-14T00:00:00Z"),ZoneOffset.UTC),new ShcnManagementAccess(authz));
 ClassRow row(String code,Long teacher){return new ClassRow(9,40,code,"Lớp "+code,"CNTT","GV01","Nguyễn Văn A",teacher,"DA_XEP_LICH",LocalDate.of(2026,12,20),11,12,"OFFLINE","A101");}
 ClassPresidentIdentity president(long user){return new ClassPresidentIdentity(user,user+100,UUID.randomUUID(),"SV"+user,"Lớp trưởng","p@example.test","L1");}
 @BeforeEach void setup(){
  when(access.identify(principal,true)).thenReturn(who);grant("shcn.dot.publish");
  when(dots.find(7,true)).thenReturn(root);when(root.getTrangThai()).thenReturn("DA_DUYET_KY");when(root.getPhienBanGhi()).thenReturn(version);when(root.getMaHocKy()).thenReturn("2610");when(root.getTenDot()).thenReturn("Đợt 1");
  when(repo.verifiedNotice(7)).thenReturn(true);when(repo.classes(7)).thenReturn(List.of(row("L1",50L)));
  when(repo.semesterName("2610")).thenReturn("Học kỳ I");when(templates.find(7)).thenReturn(template);when(template.id()).thenReturn(2L);when(template.state()).thenReturn("NHAP");when(template.name()).thenReturn("Biên bản sinh hoạt chủ nhiệm");when(templates.sections(2)).thenReturn(TemplateDictionary.defaults());
  when(audience.projection("2610")).thenReturn(SemesterAudienceResolver.resolve(List.of(),List.of()));
  when(roles.findActiveClassPresidentsByClasses(eq("2610"),any())).thenReturn(Map.of("L1",List.of(president(60))));
  when(writer.write(anyLong(),anyLong(),any(),any(),anyString(),anyString(),anyString(),anyString(),any())).thenReturn(80L);
 }
 @Test void changedSemesterScopeBlocksBeforeResolvingOrNotifyingRecipients(){
  when(dots.audienceChanged(eq(7L),anyLong())).thenReturn(true);
  var check=service.check(principal,()->7);
  assertThat(check.duocPhatHanh()).isFalse();
  assertThat(check.lyDo()).containsExactly("SHCN_PHAM_VI_LOP_DA_THAY_DOI");
  assertThat(check.lopLoi()).isEmpty();
  fails("SHCN_PHAM_VI_LOP_DA_THAY_DOI",()->service.publish(principal,()->7,()->version));
  verifyNoInteractions(roles,audience);verify(repo,never()).lockTemplate(anyLong(),any());
 }
 void fails(String code,org.assertj.core.api.ThrowableAssert.ThrowingCallable call){assertThatThrownBy(call).isInstanceOfSatisfying(PhatHanhFailure.class,e->assertThat(e.code()).isEqualTo(code));verifyNoInteractions(writer);}
 @Test void CV10_UNIT_01_readyIsReadOnly(){var r=service.check(principal,()->7);assertThat(r.duocPhatHanh()).isTrue();assertThat(r.lopLoi()).isEmpty();verifyNoInteractions(writer);}
 @Test void CV10_UNIT_02_teacherAccountMissingBlocksAllWrites(){when(repo.classes(7)).thenReturn(List.of(row("L1",null)));fails("SHCN_THIEU_TAI_KHOAN_PHAT_HANH",()->service.publish(principal,()->7,()->version));var r=service.check(principal,()->7);assertThat(r.lopLoi().getFirst().thieuTaiKhoanGvcn()).isTrue();verify(repo,never()).lockTemplate(anyLong(),any());}
 @Test void CV10_UNIT_03_missingPresidentWarnsButPublishesToExistingRecipients(){
  when(roles.findActiveClassPresidentsByClasses(anyString(),any())).thenReturn(Map.of());
  var student=new SemesterAudienceResolver.Member(170,"SV70","Sinh viên",40,"L1","Lớp 1",1L,"K26","2026","THUONG");
  when(audience.projection("2610")).thenReturn(SemesterAudienceResolver.resolve(List.of(student),List.of()));
  when(repo.studentAccounts(any())).thenReturn(Map.of(170L,70L));
  var check=service.check(principal,()->7);
  assertThat(check.duocPhatHanh()).isTrue();assertThat(check.lyDo()).isEmpty();
  assertThat(check.lopLoi()).singleElement().satisfies(issue->{
   assertThat(issue.thieuTaiKhoanLopTruong()).isTrue();
   assertThat(issue.thieuTaiKhoanGvcn()).isFalse();
  });
  var result=service.publish(principal,()->7,()->version);
  assertThat(result.trangThai()).isEqualTo("DA_PHAT_HANH");
  assertThat(result.soNguoiNhan()).isEqualTo(2);
  verify(writer).write(eq(7L),eq(31L),any(),
    eq(List.of(new Recipient(50,"GVCN"),new Recipient(70,"SINH_VIEN"))),
    anyString(),anyString(),anyString(),anyString(),any());
 }
 @Test void missingPresidentWarningDoesNotBypassAnUnsignedNotice(){
  when(roles.findActiveClassPresidentsByClasses(anyString(),any())).thenReturn(Map.of());
  when(repo.verifiedNotice(7)).thenReturn(false);
  var check=service.check(principal,()->7);
  assertThat(check.duocPhatHanh()).isFalse();
  assertThat(check.lyDo()).containsExactly("SHCN_THONG_BAO_CHUA_DUYET_KY");
  assertThat(check.lopLoi()).singleElement().satisfies(issue->assertThat(issue.thieuTaiKhoanLopTruong()).isTrue());
  fails("SHCN_THONG_BAO_CHUA_DUYET_KY",()->service.publish(principal,()->7,()->version));
 }
 @Test void CV10_UNIT_04_duplicatePresidentBlocks(){when(roles.findActiveClassPresidentsByClasses(anyString(),any())).thenReturn(Map.of("L1",List.of(president(60),president(61))));fails("SHCN_THIEU_TAI_KHOAN_PHAT_HANH",()->service.publish(principal,()->7,()->version));assertThat(service.check(principal,()->7).lopLoi().getFirst().trungLopTruong()).isTrue();}
 @Test void CV10_UNIT_05_unsignedAndUnverifiedNotPublished(){when(root.getTrangThai()).thenReturn("NHAP");fails("STATE_CONFLICT",()->service.publish(principal,()->7,()->version));when(root.getTrangThai()).thenReturn("DA_DUYET_KY");when(repo.verifiedNotice(7)).thenReturn(false);fails("SHCN_THONG_BAO_CHUA_DUYET_KY",()->service.publish(principal,()->7,()->version));}
 @Test void CV10_UNIT_06_emptyOrIncompleteScheduleBlocked(){when(repo.classes(7)).thenReturn(List.of());fails("SHCN_CHUA_DU_LICH_HOP",()->service.publish(principal,()->7,()->version));}
 @Test void CV10_UNIT_07_missingTemplateBlocked(){when(templates.find(7)).thenReturn(null);fails("SHCN_CHUA_CO_MAU_BIEN_BAN",()->service.publish(principal,()->7,()->version));}
 @Test void CV10_UNIT_08_staleAndReplayDoNotWrite(){fails("VERSION_CONFLICT",()->service.publish(principal,()->7,()->new byte[8]));when(root.getTrangThai()).thenReturn("DA_PHAT_HANH");fails("SHCN_DOT_DA_PHAT_HANH",()->service.publish(principal,()->7,()->version));}
 @Test void CV10_UNIT_09_authorizationPrecedesParsing(){grant("shcn.dot.manage");fails("PERMISSION_DENIED",()->service.publish(principal,()->{throw new AssertionError("No parsing");},()->version));verifyNoInteractions(dots);}
 @Test void CV10_UNIT_10_publishLocksWritesCasAndAudits(){var r=service.publish(principal,()->7,()->version);assertThat(r.soThongBao()).isEqualTo(1);assertThat(r.soNguoiNhan()).isEqualTo(2);var order=inOrder(repo,writer);order.verify(repo).lockTemplate(eq(7L),any());order.verify(writer).write(eq(7L),eq(31L),any(),any(),eq("Đợt 1"),eq("Học kỳ I"),eq("Biên bản sinh hoạt chủ nhiệm"),anyString(),any());order.verify(repo).publish(eq(7L),eq(version),eq(principal.accountId().toString()),eq(80L),any());order.verify(repo).audit(eq(31L),eq(7L),any());}
 @Test void CV10_UNIT_11_contentContainsScheduleAndNoPdfLink(){String content=ShcnNotificationWriter.content("Đợt 1","Học kỳ I",row("L1",50L),"Mẫu biên bản");assertThat(content).contains("Đợt 1","Học kỳ I","Lớp L1","2026-12-20","11–12","A101","Nguyễn Văn A","Mẫu biên bản").doesNotContain(".pdf","/tep/","thong-bao/");}
 @Test void CV10_UNIT_12_readRequiresGlobalCapability(){grant();fails("PERMISSION_DENIED",()->service.check(principal,()->7));verifyNoInteractions(dots);}
 @Test void CV10_UNIT_13_delayedStudentsUseReceivingClassDeduplicatePresidentAndCountMissingAccounts(){
  var old=new SemesterAudienceResolver.Member(160,"SV60","Lớp trưởng",41,"OLD","Lớp cũ",1L,"K26","2026","THUONG");
  var moved=new SemesterAudienceResolver.Member(160,"SV60","Lớp trưởng",40,"L1","Lớp mới",1L,"K26","2026","TRE_TIEN_DO");
  var student=new SemesterAudienceResolver.Member(170,"SV70","Sinh viên",40,"L1","Lớp mới",1L,"K26","2026","TRE_TIEN_DO");
  var missing=new SemesterAudienceResolver.Member(180,"SV80","Chưa có IAM",40,"L1","Lớp mới",1L,"K26","2026","TRE_TIEN_DO");
  when(audience.projection("2610")).thenReturn(SemesterAudienceResolver.resolve(List.of(old),List.of(moved,student,missing)));
  when(repo.studentAccounts(any())).thenReturn(Map.of(160L,60L,170L,70L));
  var r=service.publish(principal,()->7,()->version);assertThat(r.soSinhVienChuaCoTaiKhoan()).isEqualTo(1);assertThat(r.soNguoiNhan()).isEqualTo(3);
  var people=org.mockito.ArgumentCaptor.forClass(List.class);verify(writer).write(eq(7L),eq(31L),any(),people.capture(),anyString(),anyString(),anyString(),anyString(),any());
  assertThat(people.getValue()).containsExactly(new Recipient(50,"GVCN"),new Recipient(60,"LOP_TRUONG"),new Recipient(70,"SINH_VIEN"));
 }
 @Test void CV10_UNIT_14_sameTeacherReceivesOneNoticePerClass(){
  var b=new ClassRow(10,41,"L2","Lớp 2","CNTT","GV01","Nguyễn Văn A",50L,"DA_XEP_LICH",LocalDate.of(2026,12,20),11,12,"ONLINE",null);
  when(repo.classes(7)).thenReturn(List.of(row("L1",50L),b));var p=new ClassPresidentIdentity(61,161,UUID.randomUUID(),"SV61","Lớp trưởng 2","p@example.test","L2");
  when(roles.findActiveClassPresidentsByClasses(anyString(),any())).thenReturn(Map.of("L1",List.of(president(60)),"L2",List.of(p)));
  var r=service.publish(principal,()->7,()->version);assertThat(r.soThongBao()).isEqualTo(2);assertThat(r.soNguoiNhan()).isEqualTo(4);verify(writer,times(2)).write(anyLong(),anyLong(),any(),any(),anyString(),anyString(),anyString(),anyString(),any());
  assertThat(ShcnNotificationWriter.content("Đợt 1","Học kỳ I",b,"Mẫu")).contains("Trực tuyến / Ms Teams").doesNotContain("null");
 }
 @Test void CV10_UNIT_15_oneInvalidClassBlocksEntireRound(){
  var b=new ClassRow(10,41,"L2","Lớp 2","CNTT","GV02","Nguyễn Văn B",null,"DA_XEP_LICH",LocalDate.of(2026,12,20),11,12,"ONLINE",null);
  when(repo.classes(7)).thenReturn(List.of(row("L1",50L),b));fails("SHCN_THIEU_TAI_KHOAN_PHAT_HANH",()->service.publish(principal,()->7,()->version));
  var r=service.check(principal,()->7);assertThat(r.lopLoi()).hasSize(1);assertThat(r.lopLoi().getFirst().maLop()).isEqualTo("L2");verify(repo,never()).lockTemplate(anyLong(),any());
 }
 @Test void CV10_UNIT_16_progressCountsDeliveryReadAndFiltersUsingSnapshotGroups(){
  when(root.getTrangThai()).thenReturn("DA_PHAT_HANH");when(repo.progress(7,"CNTT","L1")).thenReturn(List.of(new ProgressRow("L1","Lớp 1","CNTT","GVCN",1,1,1),new ProgressRow("L1","Lớp 1","CNTT","LOP_TRUONG",1,1,0),new ProgressRow("L1","Lớp 1","CNTT","SINH_VIEN",38,37,10)));
  var r=service.progress(principal,()->7,()->"CNTT",()->"L1");assertThat(r.tong()).isEqualTo(new Counts(40,39,11));assertThat(r.theoNhom()).containsExactly(new CountsByGroup("GVCN",1,1,1),new CountsByGroup("LOP_TRUONG",1,1,0),new CountsByGroup("SINH_VIEN",38,37,10));assertThat(r.theoLop()).hasSize(1);verifyNoInteractions(roles,audience);
 }
 @Test void CV10_UNIT_17_unpublishedProgressHasNoRecipients(){var r=service.progress(principal,()->7,()->null,()->null);assertThat(r.tong()).isEqualTo(Counts.zero());assertThat(r.theoLop()).isEmpty();verify(repo,never()).progress(anyLong(),any(),any());}
 @Test void CV10_UNIT_18_invalidTemplateReturnsReadinessConflict(){when(templates.sections(2)).thenReturn(List.of());assertThat(service.check(principal,()->7).lyDo()).contains("SHCN_CHUA_CO_MAU_BIEN_BAN");fails("SHCN_CHUA_CO_MAU_BIEN_BAN",()->service.publish(principal,()->7,()->version));}
 @Test void CV10_UNIT_19_unfinishedScheduleNeverWrites(){var r=row("L1",50L);when(repo.classes(7)).thenReturn(List.of(new ClassRow(r.id(),r.classId(),r.maLop(),r.tenLop(),r.maKhoa(),r.maGiaoVien(),r.tenGiaoVien(),r.teacherUser(),"CHUA_XEP_LICH",null,null,null,"ONLINE",null)));fails("SHCN_CHUA_DU_LICH_HOP",()->service.publish(principal,()->7,()->version));}
 @Test void CV10_UNIT_20_batchFailureDoesNotReachRoundOrAudit(){doThrow(new IllegalStateException("batch failed")).when(writer).write(anyLong(),anyLong(),any(),any(),anyString(),anyString(),anyString(),anyString(),any());assertThatThrownBy(()->service.publish(principal,()->7,()->version)).hasMessage("batch failed");verify(repo,never()).publish(anyLong(),any(),anyString(),anyLong(),any());verify(repo,never()).audit(anyLong(),anyLong(),any());}
 @Test void CV10_UNIT_21_invalidTemplateTitleIsNotPublishable(){when(template.name()).thenReturn(" ");fails("SHCN_CHUA_CO_MAU_BIEN_BAN",()->service.publish(principal,()->7,()->version));}
 @Test void manageReadsChecksButCannotPublish(){
  grant("shcn.dot.manage");assertThat(service.check(principal,()->7).dotId()).isEqualTo("7");
  fails("PERMISSION_DENIED",()->service.publish(principal,()->7,()->version));
 }
 @Test void legacyReadDoesNotReadReadiness(){
  grant("shcn.dot.read");fails("PERMISSION_DENIED",()->service.check(principal,()->7));verifyNoInteractions(dots);
 }
 static class Tx extends AbstractPlatformTransactionManager {protected Object doGetTransaction(){return new Object();}protected void doBegin(Object t,TransactionDefinition d){}protected void doCommit(DefaultTransactionStatus s){}protected void doRollback(DefaultTransactionStatus s){}}
}
