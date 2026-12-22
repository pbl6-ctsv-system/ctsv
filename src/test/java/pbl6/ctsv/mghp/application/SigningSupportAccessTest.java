package pbl6.ctsv.mghp.application;
import java.util.*;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.mghp.authz.*;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;
class SigningSupportAccessTest {
 @Test void requiresApprovedPlatformPermissionWithoutBusinessGrant(){
  var foundation=mock(FoundationAccess.class);var actors=mock(MghpActors.class);var permissions=mock(MghpAuthorization.class);
  var p=new AuthAccess.Principal("local",UUID.randomUUID(),1);var identity=new FoundationAccess.Identity(71,null,p);
  when(actors.actor(p)).thenReturn(identity);
  doThrow(new MghpAuthorization.Failure(403,"PERMISSION_DENIED","NONE")).when(permissions).requirePlatform(71,"ctsv.signing.support");
  var access=new SigningSupportAccess(foundation,actors,permissions,mock(AuthAccess.class));
  assertThatThrownBy(()->access.require(p)).hasMessage("PERMISSION_DENIED");
  doNothing().when(permissions).requirePlatform(71,"ctsv.signing.support");
  assertThat(access.require(p)).isEqualTo(identity);
  verify(permissions,times(2)).requirePlatform(71,"ctsv.signing.support");verifyNoInteractions(foundation);
 }
}
