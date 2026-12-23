package pbl6.ctsv.mghp.authz;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.mghp.controller.authz.MghpAuthorizationInterceptor;
import pbl6.ctsv.mghp.service.authz.MghpActors;
import pbl6.ctsv.mghp.service.authz.MghpAuthorization;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;


class MghpActorsTest {
    final MghpActors actors=new MghpActors(new pbl6.ctsv.mghp.controller.authz.ServletMghpActorContext());
    final AuthAccess.Principal principal=mock(AuthAccess.Principal.class);
    @AfterEach void clear(){RequestContextHolder.resetRequestAttributes();}
    void context(String area){var r=new MockHttpServletRequest();FoundationAuthzRequestContext.bindIdentity(r,new FoundationAuthzPort.UserIdentity(8L,11L,99L));r.setAttribute(MghpAuthorizationInterceptor.AUTHORIZED_AREA,area);RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(r));}
    @Test void multiRoleUserUsesExplicitManagementArea(){context("MANAGEMENT");assertEquals(8L,actors.actor(principal).userId());assertNull(actors.actor(principal).studentId());}
    @Test void sameUserKeepsStudentOwnershipInPersonalArea(){context("PERSONAL");assertEquals(11L,actors.actor(principal).studentId());assertThrows(pbl6.ctsv.mghp.HandlerException.AuthorizationFailure.class,()->actors.management(principal));}
    @Test void noTrustedRequestFailsClosed(){assertThrows(pbl6.ctsv.mghp.HandlerException.AuthorizationFailure.class,()->actors.actor(principal));}
    @Test void platformAreaCannotBecomeBusinessManagement(){context("PLATFORM");assertThrows(pbl6.ctsv.mghp.HandlerException.AuthorizationFailure.class,()->actors.management(principal));}
}
