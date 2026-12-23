package pbl6.ctsv.mghp.authz;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.EffectivePermissionView;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode;
import pbl6.ctsv.mghp.service.authz.MghpAuthorization;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;


/** AZ02/AZ03/AZ04: the module consumes the team port; a legacy role is never an authority. */
class MghpAuthorizationTest {
    private FoundationAuthzPort port;
    private MghpAuthorization authorization;
    private static final UserIdentity STUDENT = new UserIdentity(101, 201L, null);

    @BeforeEach void setUp() {
        port = mock(FoundationAuthzPort.class);
        authorization = new MghpAuthorization(port);
    }

    @Test void managementChecksExactlyTheRequestedModulePermission() {
        when(port.checkManagement(101, SubsystemCode.MGHP, "mghp.record.review"))
                .thenReturn(AuthorizationDecision.allow());
        assertDoesNotThrow(() -> authorization.requireManagement(101, "mghp.record.review"));
        verify(port).checkManagement(101, SubsystemCode.MGHP, "mghp.record.review");
        verifyNoMoreInteractions(port);
    }

    @Test void revokedManagementPermissionPreservesHotReloadInstruction() {
        when(port.checkManagement(101, SubsystemCode.MGHP, "mghp.record.review"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED));
        var failure = assertThrows(pbl6.ctsv.mghp.HandlerException.AuthorizationFailure.class,
                () -> authorization.requireManagement(101, "mghp.record.review"));
        assertEquals(403, failure.status());
        assertEquals("PERMISSION_REVOKED_OR_CHANGED", failure.code());
        assertEquals("RELOAD_CAPABILITIES", failure.authzAction());
    }

    @Test void missingStudentIdentityFailsBeforeAnyPermissionOrDatabaseProbe() {
        var failure = assertThrows(pbl6.ctsv.mghp.HandlerException.AuthorizationFailure.class,
                () -> authorization.requirePersonalIdentity(new UserIdentity(101, null, 301L), "mghp.self.read"));
        assertEquals("PERMISSION_DENIED", failure.code());
        assertEquals("NONE", failure.authzAction());
        verifyNoInteractions(port);
    }

    @Test void inactivePersonalPermissionIsFailClosedBeforeLookingUpAnyObject() {
        when(port.isPermissionActive("mghp.self.read")).thenReturn(false);
        var failure = assertThrows(pbl6.ctsv.mghp.HandlerException.AuthorizationFailure.class,
                () -> authorization.requirePersonalIdentity(STUDENT, "mghp.self.read"));
        assertEquals("FEATURE_DISABLED_BY_KILLSWITCH", failure.code());
        assertEquals("RELOAD_CAPABILITIES", failure.authzAction());
        verify(port, never()).checkDynamic(any(), any(), anyString());
    }

    @Test void inactiveStudentRoleCannotKeepItsPersonalActions() {
        when(port.isPermissionActive("mghp.self.interact")).thenReturn(true);
        when(port.isRoleActive(DynamicRoleCode.SINH_VIEN)).thenReturn(false);
        var failure = assertThrows(pbl6.ctsv.mghp.HandlerException.AuthorizationFailure.class,
                () -> authorization.requirePersonalIdentity(STUDENT, "mghp.self.interact"));
        assertEquals("FEATURE_DISABLED_BY_KILLSWITCH", failure.code());
        verify(port, never()).checkDynamic(any(), any(), anyString());
    }

    @Test void personalPermissionUsesOnlyStudentDynamicRoleAfterOwnershipWasChecked() {
        activeStudent("mghp.self.read");
        when(port.checkDynamic(DynamicRoleCode.SINH_VIEN, SubsystemCode.MGHP, "mghp.self.read"))
                .thenReturn(AuthorizationDecision.allow());
        assertDoesNotThrow(() -> authorization.requirePersonalPermission(STUDENT, "mghp.self.read"));
        verify(port).checkDynamic(DynamicRoleCode.SINH_VIEN, SubsystemCode.MGHP, "mghp.self.read");
        verify(port, never()).checkManagement(anyLong(), any(), anyString());
    }

    @Test void templateDenyCannotBeBypassedByHavingAStudentId() {
        activeStudent("mghp.self.interact");
        when(port.checkDynamic(DynamicRoleCode.SINH_VIEN, SubsystemCode.MGHP, "mghp.self.interact"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
        assertThrows(pbl6.ctsv.mghp.HandlerException.AuthorizationFailure.class,
                () -> authorization.requirePersonalPermission(STUDENT, "mghp.self.interact"));
    }

    @Test void managementActionsIntersectBusinessActionsAndLiveEffectivePermissions() {
        when(port.resolveManagementPermissions(101, SubsystemCode.MGHP)).thenReturn(
                new EffectivePermissionView(Set.of("mghp.record.read", "mghp.record.review")));
        assertEquals(List.of("review", "view"), authorization.managementActions(101,
                Map.of("view", "mghp.record.read", "review", "mghp.record.review", "publish", "mghp.round.approve")));
        verify(port).resolveManagementPermissions(101, SubsystemCode.MGHP);
        verifyNoMoreInteractions(port);
    }

    @Test void permissionRevocationIsVisibleOnNextCallWithoutAnyModuleCache() {
        when(port.checkManagement(101, SubsystemCode.MGHP, "mghp.record.review"))
                .thenReturn(AuthorizationDecision.allow())
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED));
        authorization.requireManagement(101, "mghp.record.review");
        assertThrows(pbl6.ctsv.mghp.HandlerException.AuthorizationFailure.class,
                () -> authorization.requireManagement(101, "mghp.record.review"));
        verify(port, times(2)).checkManagement(101, SubsystemCode.MGHP, "mghp.record.review");
    }

    private void activeStudent(String permission) {
        when(port.isPermissionActive(permission)).thenReturn(true);
        when(port.isRoleActive(DynamicRoleCode.SINH_VIEN)).thenReturn(true);
    }

    @Test void supportUsesPlatformPermissionOnlyWithoutGrantingBusinessRights() {
        when(port.checkPlatformPermission(101, "ctsv.signing.support")).thenReturn(AuthorizationDecision.allow());
        authorization.requirePlatform(101, "ctsv.signing.support");
        verify(port).checkPlatformPermission(101, "ctsv.signing.support");
        verifyNoMoreInteractions(port);
    }

    @Test void platformDenyDoesNotFallbackToALegacyAdminOrMghpRole() {
        when(port.checkPlatformPermission(101, "ctsv.signing.support"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
        assertThrows(pbl6.ctsv.mghp.HandlerException.AuthorizationFailure.class,
                () -> authorization.requirePlatform(101, "ctsv.signing.support"));
        verify(port, never()).checkManagement(anyLong(), any(), anyString());
    }
}
