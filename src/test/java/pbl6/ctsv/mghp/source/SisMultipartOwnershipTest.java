package pbl6.ctsv.mghp.source;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.web.method.HandlerMethod;
import pbl6.ctsv.mghp.controller.authz.MghpPersonalResourceHttp;
import pbl6.ctsv.mghp.controller.intake.MghpFileController;
import pbl6.ctsv.mghp.dto.authz.OwnershipRequest;
import pbl6.ctsv.mghp.dto.authz.ResourceAccess;
import pbl6.ctsv.mghp.service.authz.MghpPersonalResourceChecks;

class SisMultipartOwnershipTest {
    @Test void fileOwnershipBridgeNeverParsesTheMultipartBodyAsFormParameters() throws Exception {
        var request=mock(HttpServletRequest.class);
        when(request.getParameter(anyString())).thenThrow(new AssertionError("Servlet parameter parsing consumes the upload stream"));
        var checks=mock(MghpPersonalResourceChecks.class);
        when(checks.requireOwnership(any(),isNull())).thenReturn(new ResourceAccess(false));
        var controller=mock(MghpFileController.class);
        var handler=new HandlerMethod(controller,MghpFileController.class.getMethod("evidence",HttpServletRequest.class));
        assertThat(new MghpPersonalResourceHttp(checks).requireOwnership(request,null,handler).readOnly()).isFalse();
        verify(request,never()).getParameter(anyString());
        verify(checks).requireOwnership(argThat(input->input.handlerKey().equals("MghpFileController.evidence")&&input.roundParameter()==null),isNull());
    }
}
