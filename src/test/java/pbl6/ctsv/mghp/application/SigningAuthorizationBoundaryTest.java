package pbl6.ctsv.mghp.application;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.mghp.authz.*;
class SigningAuthorizationBoundaryTest {
 final MghpAuthorization permissions=mock(MghpAuthorization.class);
 final SigningRepository repository=mock(SigningRepository.class);
 final SigningAccess access=new SigningAccess(mock(FoundationAccess.class),mock(MghpActors.class),permissions,repository,mock(AuthAccess.class));
 @Test void globalMghpReadCannotAuthorizeAnotherModulesDocument(){when(permissions.canManagement(3L,"mghp.signing.read")).thenReturn(true);when(permissions.canManagement(3L,"mghp.signing.all.read")).thenReturn(true);when(repository.mghpVersion(10L)).thenReturn(false);assertFalse(access.readable(3L,10L));verify(repository,never()).request(anyLong());}
 @Test void globalReadStillWorksForAnActualMghpLinkedVersion(){when(permissions.canManagement(3L,"mghp.signing.read")).thenReturn(true);when(permissions.canManagement(3L,"mghp.signing.all.read")).thenReturn(true);when(repository.mghpVersion(10L)).thenReturn(true);assertTrue(access.readable(3L,10L));}
 @Test void signingRequiresBothCommonAndExactBusinessStepPermission(){access.require(4L,"pho_phong");verify(permissions).requireManagement(4L,"mghp.signing.sign");verify(permissions).requireManagement(4L,"mghp.signing.decision.sign");}
 @Test void revokedExactStepPreservesCanonicalDenialAndRefreshHint(){doThrow(new MghpAuthorization.Failure(403,"PERMISSION_REVOKED_OR_CHANGED","RELOAD_CAPABILITIES")).when(permissions).requireManagement(4L,"mghp.signing.decision.sign");var e=assertThrows(MghpAuthorization.Failure.class,()->access.require(4L,"pho_phong"));assertEquals("RELOAD_CAPABILITIES",e.authzAction());}
}
