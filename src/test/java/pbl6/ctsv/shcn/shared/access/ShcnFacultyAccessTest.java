package pbl6.ctsv.shcn.shared.access;

import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.*;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.SHCN;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.KHOA;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class ShcnFacultyAccessTest {
 final ShcnFacultyHeadSource heads=mock(ShcnFacultyHeadSource.class);final FoundationAuthzPort authz=mock(FoundationAuthzPort.class);
 final ShcnFacultyAccess access=new ShcnFacultyAccess(heads,authz);
 final FoundationAccess.Identity who=new FoundationAccess.Identity(7,null,new AuthAccess.Principal("ctsv",UUID.randomUUID(),1));
 @Test void mereFacultyEmploymentDoesNotReachTheKhoaTemplate(){assertThat(access.assignments(who).khoa()).isEmpty();assertThat(access.reportScopes(7)).isEmpty();verifyNoInteractions(authz);}
 @Test void verifiedHeadGetsOnlyTheExactFacultyAndNoDescendants(){when(heads.resolve(7)).thenReturn(List.of(new ShcnFacultyHeadSource.Head(9,"CNTT","CNTT")));when(authz.checkDynamic(KHOA,SHCN,"shcn.phanCongKhoa.manage")).thenReturn(AuthorizationDecision.allow());var actor=access.assignments(who);assertThat(actor.khoa()).singleElement().satisfies(k->{assertThat(k.id()).isEqualTo(9);assertThat(k.ma()).isEqualTo("CNTT");assertThat(k.lap()).isTrue();assertThat(k.guiChuyenVien()).isTrue();});}
 @Test void revokedManageCannotBeRestoredByCurrentHeadDuty(){when(heads.resolve(7)).thenReturn(List.of(new ShcnFacultyHeadSource.Head(9,"CNTT","CNTT")));when(authz.checkDynamic(KHOA,SHCN,"shcn.phanCongKhoa.manage")).thenReturn(AuthorizationDecision.deny(DenialReason.FEATURE_DISABLED_BY_KILLSWITCH));assertThatThrownBy(()->access.assignments(who)).hasMessage("FEATURE_DISABLED_BY_KILLSWITCH");}
 @Test void facultySigningIncludesReadButDoesNotGrantDraftPreparation(){when(heads.resolve(7)).thenReturn(List.of(new ShcnFacultyHeadSource.Head(9,"CNTT","CNTT")));when(authz.checkDynamic(KHOA,SHCN,"shcn.baoCaoKhoa.signTruongKhoa")).thenReturn(AuthorizationDecision.allow());assertThat(access.reportScopes(7)).containsExactly("CNTT");verify(authz).checkDynamic(KHOA,SHCN,"shcn.baoCaoKhoa.signTruongKhoa");verifyNoMoreInteractions(authz);}
}
