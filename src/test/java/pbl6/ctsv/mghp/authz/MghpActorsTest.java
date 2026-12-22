package pbl6.ctsv.mghp.authz;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
class MghpActorsTest {
    final MghpActors actors=new MghpActors();
    final AuthAccess.Principal principal=mock(AuthAccess.Principal.class);
    @AfterEach void clear(){RequestContextHolder.resetRequestAttributes();}
    void context(String area){var r=new MockHttpServletRequest();FoundationAuthzRequestContext.bindIdentity(r,new FoundationAuthzPort.UserIdentity(8L,11L,99L));r.setAttribute(MghpAuthorizationInterceptor.AUTHORIZED_AREA,area);RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(r));}
    @Test void multiRoleUserUsesExplicitManagementArea(){context("MANAGEMENT");assertEquals(8L,actors.actor(principal).userId());assertNull(actors.actor(principal).studentId());}
    @Test void sameUserKeepsStudentOwnershipInPersonalArea(){context("PERSONAL");assertEquals(11L,actors.actor(principal).studentId());assertThrows(MghpAuthorization.Failure.class,()->actors.management(principal));}
    @Test void noTrustedRequestFailsClosed(){assertThrows(MghpAuthorization.Failure.class,()->actors.actor(principal));}
    @Test void platformAreaCannotBecomeBusinessManagement(){context("PLATFORM");assertThrows(MghpAuthorization.Failure.class,()->actors.management(principal));}
}
