package pbl6.ctsv.mghp.authz;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.mghp.controller.evidence.EvidenceLifecycleController;
import pbl6.ctsv.mghp.controller.intake.ApplicationController;
import pbl6.ctsv.mghp.repository.authz.MghpOwnershipRepository;
import pbl6.ctsv.mghp.service.authz.MghpAuthorization;
import pbl6.ctsv.mghp.service.authz.MghpPersonalResourceChecks;
import pbl6.ctsv.mghp.controller.authz.MghpPersonalResources;
import pbl6.ctsv.mghp.service.intake.MghpFiles;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;


class MghpPersonalResourceChecksTest {
    final MghpOwnershipRepository repository = mock(MghpOwnershipRepository.class);
    final MghpPersonalResources checks = new pbl6.ctsv.mghp.controller.authz.MghpPersonalResourceHttp(new MghpPersonalResourceChecks(repository,mock(pbl6.ctsv.mghp.service.intake.MghpFiles.class)));
    final UserIdentity identity = new UserIdentity(4L, 11L, null);
    static class ApplicationController { public void detail() {} public void declaration() {} public void list() {} public void unknown() {} }
    static class EvidenceLifecycleController { public void context() {} }
    HandlerMethod method(Object controller, String name) throws Exception { return new HandlerMethod(controller, controller.getClass().getMethod(name)); }
    MockHttpServletRequest request(Map<String,String> variables) {
        var r = new MockHttpServletRequest(); r.setAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, variables); return r;
    }
    @Test void disabledFileServiceDeniesFileRoutes() {
        var service = new MghpPersonalResourceChecks(repository, null);
        for (String route : java.util.List.of("download", "operation", "evidence")) {
            var request = new pbl6.ctsv.mghp.dto.authz.OwnershipRequest("MghpFileController." + route,
                    Map.of("idTep", "5", "operation", java.util.UUID.randomUUID().toString()), null);
            assertThrows(pbl6.ctsv.mghp.HandlerException.AuthorizationFailure.class,
                    () -> service.requireOwnership(request, identity));
        }
        verifyNoInteractions(repository);
    }
    @Test void rootSeekIsAlwaysIntersectedWithAuthenticatedStudent() throws Exception {
        when(repository.application(50L,11L)).thenReturn(new pbl6.ctsv.mghp.dto.authz.ResourceAccess(true));
        assertTrue(checks.requireOwnership(request(Map.of("idHoSo","50")),identity,method(new ApplicationController(),"detail")).readOnly());
        verify(repository).application(50L,11L); verifyNoMoreInteractions(repository);
    }
    @Test void submissionUsesBothRootAndVersion() throws Exception {
        checks.requireOwnership(request(Map.of("idHoSo","50","idPhienBan","61")),identity,method(new ApplicationController(),"declaration"));
        verify(repository).submission(50L,61L,11L);
    }
    @Test void independentEvidenceContextHasItsOwnLifecycle() throws Exception {
        when(repository.context(70L,11L)).thenReturn(new pbl6.ctsv.mghp.dto.authz.ResourceAccess(false));
        assertFalse(checks.requireOwnership(request(Map.of("context","70")),identity,method(new EvidenceLifecycleController(),"context")).readOnly());
    }
    @Test void unknownPersonalHandlerFailsClosed() throws Exception {
        var e=assertThrows(pbl6.ctsv.mghp.HandlerException.AuthorizationFailure.class,()->checks.requireOwnership(request(Map.of()),identity,method(new ApplicationController(),"unknown")));
        assertEquals(403,e.status()); verifyNoInteractions(repository);
    }
    @Test void malformedTargetDoesNotReachSql() throws Exception {
        var e=assertThrows(pbl6.ctsv.mghp.HandlerException.AuthorizationFailure.class,()->checks.requireOwnership(request(Map.of("idHoSo","1 OR 1=1")),identity,method(new ApplicationController(),"detail")));
        assertEquals(400,e.status()); verifyNoInteractions(repository);
    }
    @Test void collectionDoesNotLoadAllDossiers() throws Exception {
        assertFalse(checks.requireOwnership(request(Map.of()),identity,method(new ApplicationController(),"list")).readOnly()); verifyNoInteractions(repository);
    }
}
