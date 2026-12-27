package pbl6.ctsv.shcn.shared.access;

import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.*;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.SHCN;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.KHOA;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ShcnSecretaryAccessTest {
 final ShcnSecretarySource source=mock(ShcnSecretarySource.class);
 final FoundationAuthzPort authz=mock(FoundationAuthzPort.class);
 final ShcnFacultyHeadSource heads=mock(ShcnFacultyHeadSource.class);
 final ShcnFacultyAccess access=new ShcnFacultyAccess(heads,authz,source);
 @Test void SK01_verifiedDutyAndCanonicalManageGiveOnlyTheExactFaculty(){
  when(source.resolve(7)).thenReturn(List.of(new ShcnSecretarySource.Duty(7,13,9,"CNTT")));
  when(authz.checkDynamic(KHOA,SHCN,"shcn.baoCaoKhoa.manage")).thenReturn(AuthorizationDecision.allow());
  assertThat(access.secretaryScopes(7)).containsExactly("CNTT");
  verify(authz).checkDynamic(KHOA,SHCN,"shcn.baoCaoKhoa.manage");verifyNoInteractions(heads);
 }
 @Test void SK01_noDutyCannotBorrowTheSharedKhoaTemplate(){
  assertThat(access.secretaryScopes(7)).isEmpty();verifyNoInteractions(authz,heads);
 }
 @Test void SK02_permissionRevocationOrKillSwitchCannotBeRestoredByDuty(){
  when(source.resolve(7)).thenReturn(List.of(new ShcnSecretarySource.Duty(7,13,9,"CNTT")));
  when(authz.checkDynamic(KHOA,SHCN,"shcn.baoCaoKhoa.manage")).thenReturn(AuthorizationDecision.deny(DenialReason.FEATURE_DISABLED_BY_KILLSWITCH));
  assertThat(access.secretaryScopes(7)).isEmpty();
 }
 @Test void SK02_anotherUsersDutyFailsClosedBeforeConsultingPermissions(){
  when(source.resolve(7)).thenReturn(List.of(new ShcnSecretarySource.Duty(8,13,9,"CNTT")));
  assertThatThrownBy(()->access.secretaryScopes(7)).isInstanceOf(ShcnParticipantRolePort.Failure.class);verifyNoInteractions(authz);
 }
}
