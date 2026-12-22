package pbl6.ctsv.foundation.web;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.foundation.repository.FoundationRepository;
class FoundationPermissionExecutionTest {
 final FoundationSecurity identities=mock(FoundationSecurity.class);
 final FoundationAuthzPort permissions=mock(FoundationAuthzPort.class);
 final AuthAccess.Principal principal=new AuthAccess.Principal("local",UUID.randomUUID(),1);
 final PlatformTransactionManager manager=mock(PlatformTransactionManager.class);
 FoundationService service(){when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());when(identities.identify(principal,true)).thenReturn(new FoundationAccess.Identity(5L,null,principal));return new FoundationService(identities,mock(FoundationRepository.class),manager,new ObjectMapper(),mock(FoundationUsage.class),permissions);}
 @Test void canonicalModulePermissionReplacesLegacyRoleBeforeBusinessAction(){var s=service();var called=new AtomicBoolean();when(permissions.checkManagement(5L,FoundationAuthzPort.SubsystemCode.MGHP,"mghp.record.review")).thenReturn(FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_REVOKED_OR_CHANGED));assertThrows(FoundationAccess.Failure.class,()->s.execute(principal,true,"mghp.record.review",id->{called.set(true);return id;}));assertFalse(called.get());verify(identities,never()).authorize(any(),anyBoolean(),any());}
 @Test void oldRoleStringCannotRemainAnAuthorizationBackdoor(){var s=service();assertThrows(FoundationAccess.Failure.class,()->s.execute(principal,true,"mghp_chuyen_vien",id->id));verifyNoInteractions(permissions);}
 @Test void ordinaryReferenceCatalogRequiresLiveIdentityButNoBusinessRole(){var s=service();long actual=s.execute(principal,false,null,id->id);assertEquals(5L,actual);verify(identities).identify(principal,true);verify(identities,never()).authorize(any(),anyBoolean(),any());}
 @Test void platformPermissionDoesNotBecomeModulePermission(){var s=service();when(permissions.checkPlatformPermission(5L,"ctsv.roles.manage")).thenReturn(FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED));assertThrows(FoundationAccess.Failure.class,()->s.execute(principal,true,"ctsv.roles.manage",id->id));verify(permissions).checkPlatformPermission(5L,"ctsv.roles.manage");verify(permissions,never()).checkManagement(anyLong(),any(),any());}
}
