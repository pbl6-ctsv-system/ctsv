package pbl6.ctsv.shcn.shared.access;

import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.*;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.SHCN;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ShcnParticipantAuthorizationTest {
 final FoundationAuthzPort authz=mock(FoundationAuthzPort.class);
 final ShcnParticipantPresence presence=mock(ShcnParticipantPresence.class);
 final ShcnParticipantAuthorization access=new ShcnParticipantAuthorization(authz,presence);
 final FoundationAccess.Identity who=new FoundationAccess.Identity(7,11L,new AuthAccess.Principal("ctsv",UUID.randomUUID(),1));
 void facts(boolean student,boolean president,boolean teacher,boolean history){when(presence.resolve(new UserIdentity(7,11L,null))).thenReturn(new ShcnParticipantPresence.Presence(student,president,teacher,history));}
 void allow(){when(authz.checkDynamic(any(),eq(SHCN),anyString())).thenReturn(AuthorizationDecision.allow());}
 @Test void noAssignmentMeansNoDynamicPermissionLookup(){facts(false,false,false,false);var result=access.resolve(who,Set.of());assertThat(result.global()).isEmpty();verifyNoInteractions(authz);}
 @Test void ordinaryStudentOnlyHasOwnSchedule(){facts(true,false,false,false);allow();var g=access.resolve(who,Set.of());assertThat(g.studentRead()).isTrue();assertThat(g.has("shcn.bienBanLop.read")).isFalse();assertThat(g.presidentManage()).isFalse();verify(authz).checkDynamic(SINH_VIEN,SHCN,"shcn.lichHop.readOwn");verifyNoMoreInteractions(authz);}
 @Test void presidentUsesOneManagePermissionIncludingReadAndSigning(){facts(true,true,false,false);allow();var g=access.resolve(who,Set.of());assertThat(g.presidentManage()).isTrue();assertThat(g.studentRead()).isTrue();assertThat(g.global()).contains("shcn.bienBanLop.read","shcn.bienBanLop.prepare","shcn.bienBanLop.signLopTruong");verify(authz).checkDynamic(LOP_TRUONG,SHCN,"shcn.bienBanLop.manage");}
 @Test void historyLecturerCannotRecoverSigningFromAnActiveTemplate(){facts(false,false,true,true);allow();var g=access.resolve(who,Set.of());assertThat(g.lecturerRead()).isTrue();assertThat(g.lecturerSign()).isFalse();verify(authz,never()).checkDynamic(GVCN,SHCN,"shcn.bienBanLop.signGvcn");}
 @Test void revokedReadDoesNotBorrowStudentReadToOpenLecturerMinutes(){facts(true,false,true,false);allow();when(authz.checkDynamic(GVCN,SHCN,"shcn.lop.read")).thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED));var g=access.resolve(who,Set.of());assertThat(g.studentRead()).isTrue();assertThat(g.lecturerRead()).isFalse();assertThat(g.has("shcn.bienBanLop.read")).isFalse();}
 @Test void activeLecturerSigningCanBeRevokedIndependently(){facts(false,false,true,false);allow();when(authz.checkDynamic(GVCN,SHCN,"shcn.bienBanLop.signGvcn")).thenReturn(AuthorizationDecision.deny(DenialReason.FEATURE_DISABLED_BY_KILLSWITCH));var g=access.resolve(who,Set.of());assertThat(g.lecturerRead()).isTrue();assertThat(g.lecturerSign()).isFalse();}
 @Test void SK02_callerSuppliedLegacyMarkersCannotCreateSecretaryRights(){facts(false,false,false,false);var g=access.resolve(who,Set.of("shcn.bienBanLop.read"));assertThat(g.faculty()).isEmpty();assertThat(g.lecturerRead()).isFalse();verifyNoInteractions(authz);}
 @Test void SK05_oneCanonicalManageDutyOpensInputReadsAndReportsWithoutClassSigning(){
  facts(false,false,false,false);var faculty=mock(ShcnFacultyAccess.class);when(faculty.secretaryScopes(7)).thenReturn(Set.of("CNTT"));
  var g=new ShcnParticipantAuthorization(authz,presence,faculty).resolve(who,Set.of());
  assertThat(g.faculty()).containsExactlyInAnyOrder("shcn.bienBanLop.read","shcn.baoCaoKhoa.read");
  assertThat(g.global()).isEmpty();assertThat(g.presidentManage()).isFalse();assertThat(g.lecturerSign()).isFalse();
 }

}
