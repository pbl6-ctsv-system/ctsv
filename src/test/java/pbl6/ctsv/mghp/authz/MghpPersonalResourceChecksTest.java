package pbl6.ctsv.mghp.authz;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;

class MghpPersonalResourceChecksTest {
    final MghpOwnershipRepository repository = mock(MghpOwnershipRepository.class);
    final MghpPersonalResourceChecks checks = new MghpPersonalResourceChecks(repository,mock(pbl6.ctsv.mghp.application.MghpFiles.class));
    final UserIdentity identity = new UserIdentity(4L, 11L, null);
    static class ApplicationController { public void detail() {} public void declaration() {} public void list() {} public void unknown() {} }
    static class EvidenceLifecycleController { public void context() {} }
    HandlerMethod method(Object controller, String name) throws Exception { return new HandlerMethod(controller, controller.getClass().getMethod(name)); }
    MockHttpServletRequest request(Map<String,String> variables) {
        var r = new MockHttpServletRequest(); r.setAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, variables); return r;
    }
    @Test void rootSeekIsAlwaysIntersectedWithAuthenticatedStudent() throws Exception {
        when(repository.application(50L,11L)).thenReturn(new MghpPersonalResources.ResourceAccess(true));
        assertTrue(checks.requireOwnership(request(Map.of("idHoSo","50")),identity,method(new ApplicationController(),"detail")).readOnly());
        verify(repository).application(50L,11L); verifyNoMoreInteractions(repository);
    }
    @Test void submissionUsesBothRootAndVersion() throws Exception {
        checks.requireOwnership(request(Map.of("idHoSo","50","idPhienBan","61")),identity,method(new ApplicationController(),"declaration"));
        verify(repository).submission(50L,61L,11L);
    }
    @Test void independentEvidenceContextHasItsOwnLifecycle() throws Exception {
        when(repository.context(70L,11L)).thenReturn(new MghpPersonalResources.ResourceAccess(false));
        assertFalse(checks.requireOwnership(request(Map.of("context","70")),identity,method(new EvidenceLifecycleController(),"context")).readOnly());
    }
    @Test void unknownPersonalHandlerFailsClosed() throws Exception {
        var e=assertThrows(MghpAuthorization.Failure.class,()->checks.requireOwnership(request(Map.of()),identity,method(new ApplicationController(),"unknown")));
        assertEquals(403,e.status()); verifyNoInteractions(repository);
    }
    @Test void malformedTargetDoesNotReachSql() throws Exception {
        var e=assertThrows(MghpAuthorization.Failure.class,()->checks.requireOwnership(request(Map.of("idHoSo","1 OR 1=1")),identity,method(new ApplicationController(),"detail")));
        assertEquals(400,e.status()); verifyNoInteractions(repository);
    }
    @Test void collectionDoesNotLoadAllDossiers() throws Exception {
        assertFalse(checks.requireOwnership(request(Map.of()),identity,method(new ApplicationController(),"list")).readOnly()); verifyNoInteractions(repository);
    }
}
