package pbl6.ctsv.mghp.authz;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.HandlerMapping;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode;
import pbl6.ctsv.mghp.HandlerException.MghpAuthorizationErrors;
import pbl6.ctsv.mghp.controller.authz.MghpAuthorizationInterceptor;
import pbl6.ctsv.mghp.controller.intake.ApplicationController;
import pbl6.ctsv.mghp.controller.intake.MghpController;
import pbl6.ctsv.mghp.controller.signing.SigningSupportController;
import pbl6.ctsv.mghp.service.authz.MghpAuthorization;
import pbl6.ctsv.mghp.controller.authz.MghpPersonalResources;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;


/** MockMvc gate tests only. Trusted request attributes model the separate tested L0/L1 entry filter. */
class MghpAuthorizationInterceptorTest {
    private static final UserIdentity STUDENT = new UserIdentity(101, 201L, null);
    private static final UserIdentity STAFF = new UserIdentity(102, null, 301L);
    private static final String IDENTITY = FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE;
    private FoundationAuthzPort port;
    private MghpPersonalResources resources;
    private MockMvc mvc;
    private final AtomicInteger writes = new AtomicInteger();

    @BeforeEach void setUp() {
        writes.set(0);
        port = mock(FoundationAuthzPort.class);
        resources = mock(MghpPersonalResources.class);
        when(port.isPermissionActive(anyString())).thenReturn(true);
        when(port.isRoleActive(DynamicRoleCode.SINH_VIEN)).thenReturn(true);
        when(port.checkManagement(anyLong(), eq(SubsystemCode.MGHP), anyString())).thenReturn(AuthorizationDecision.allow());
        when(port.checkDynamic(eq(DynamicRoleCode.SINH_VIEN), eq(SubsystemCode.MGHP), anyString())).thenReturn(AuthorizationDecision.allow());
        when(port.checkPlatformPermission(anyLong(), anyString())).thenReturn(AuthorizationDecision.allow());
        when(resources.requireOwnership(any(), any(), any())).thenAnswer(invocation -> {
            var request = (jakarta.servlet.http.HttpServletRequest) invocation.getArgument(0);
            var variables = (Map<?, ?>) request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
            if (variables != null && variables.containsKey("id") && !"11".equals(variables.get("id")))
                throw new pbl6.ctsv.mghp.HandlerException.AuthorizationFailure(404, "RESOURCE_NOT_FOUND", "NONE");
            return new pbl6.ctsv.mghp.dto.authz.ResourceAccess(false);
        });
        mvc = MockMvcBuilders.standaloneSetup(new ApplicationController(writes), new MghpController(writes), new SigningSupportController())
                .addInterceptors(new MghpAuthorizationInterceptor(new MghpAuthorization(port), resources))
                .setControllerAdvice(new MghpAuthorizationErrors()).build();
    }

    @Test void missingTrustedEntryIdentityFailsClosed() throws Exception {
        mvc.perform(get("/api/ctsv/mghp/quan-ly/ho-so/11"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.errorCode").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.authzAction").value("RELOGIN"));
        verifyNoInteractions(resources);
        verify(port, never()).checkManagement(anyLong(), any(), anyString());
    }

    @Test void managementPermissionIsCheckedBeforeRequestBodyAndCommandExecution() throws Exception {
        when(port.checkManagement(102, SubsystemCode.MGHP, "mghp.round.manage"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
        mvc.perform(post("/api/ctsv/mghp/quan-ly/dot-xet").requestAttr(IDENTITY, STAFF)
                .contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
        org.junit.jupiter.api.Assertions.assertEquals(0, writes.get());
        verifyNoInteractions(resources);
    }

    @Test void studentWithoutStudentBindingIsDeniedBeforeObjectSeek() throws Exception {
        mvc.perform(get("/api/ctsv/mghp/ca-nhan/ho-so/11").requestAttr(IDENTITY, STAFF)).andExpect(status().isForbidden());
        verifyNoInteractions(resources);
    }

    @Test void ownershipComesBeforeDynamicTemplateForPersonalDetail() throws Exception {
        mvc.perform(get("/api/ctsv/mghp/ca-nhan/ho-so/11").requestAttr(IDENTITY, STUDENT))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value("11"));
        var sequence = inOrder(port, resources);
        sequence.verify(port).isPermissionActive("mghp.self.read");
        sequence.verify(port).isRoleActive(DynamicRoleCode.SINH_VIEN);
        sequence.verify(resources).requireOwnership(any(), eq(STUDENT), any());
        sequence.verify(port).checkDynamic(DynamicRoleCode.SINH_VIEN, SubsystemCode.MGHP, "mghp.self.read");
    }

    @Test void otherStudentsRecordHasSame404AsMissingAndNoTemplateProbe() throws Exception {
        mvc.perform(get("/api/ctsv/mghp/ca-nhan/ho-so/12").requestAttr(IDENTITY, STUDENT))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));
        verify(port, never()).checkDynamic(any(), any(), anyString());
    }

    @Test void historyCanBeReadButNotWithdrawn() throws Exception {
        doReturn(new pbl6.ctsv.mghp.dto.authz.ResourceAccess(true)).when(resources).requireOwnership(any(), any(), any());
        mvc.perform(get("/api/ctsv/mghp/ca-nhan/ho-so/11").requestAttr(IDENTITY, STUDENT)).andExpect(status().isOk());
        mvc.perform(post("/api/ctsv/mghp/ca-nhan/ho-so/11/rut").requestAttr(IDENTITY, STUDENT))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("ROUND_READ_ONLY"));
        org.junit.jupiter.api.Assertions.assertEquals(0, writes.get());
    }

    @Test void killSwitchDeniesBeforeReadingObjectOrCallingCommand() throws Exception {
        when(port.isPermissionActive("mghp.self.interact")).thenReturn(false);
        mvc.perform(post("/api/ctsv/mghp/ca-nhan/ho-so/11/rut").requestAttr(IDENTITY, STUDENT))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.authzAction").value("RELOAD_CAPABILITIES"));
        verifyNoInteractions(resources);
        org.junit.jupiter.api.Assertions.assertEquals(0, writes.get());
    }

    @Test void activeRoleHeaderCannotChooseAnotherActorsAuthority() throws Exception {
        mvc.perform(get("/api/ctsv/mghp/ca-nhan/ho-so/11").requestAttr(IDENTITY, STUDENT).header("X-Active-Role", "admin_ctsv"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(resources);
    }

    @Test void unregisteredHandlerHasNoControllerWideDefaultAllow() throws Exception {
        mvc.perform(get("/api/ctsv/mghp/quan-ly/unreviewed").requestAttr(IDENTITY, STAFF)).andExpect(status().isForbidden());
        verifyNoInteractions(resources);
    }

    @Test void matrixParamsDoNotChangeManagementScopeOrBypassPermission() throws Exception {
        when(port.checkManagement(102, SubsystemCode.MGHP, "mghp.record.read"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
        mvc.perform(get("/api/ctsv/mghp/quan-ly;x=1/ho-so/11").requestAttr(IDENTITY, STAFF)).andExpect(status().isForbidden());
        verify(port).checkManagement(102, SubsystemCode.MGHP, "mghp.record.read");
    }

    @Test void platformSupportPermissionDoesNotOpenBusinessDossiers() throws Exception {
        mvc.perform(get("/api/ctsv/nen-tang/quan-tri/ky-so/mghp/su-co/7").requestAttr(IDENTITY, STAFF))
                .andExpect(status().isOk());
        verify(port).checkPlatformPermission(102, "ctsv.signing.support");
        when(port.checkManagement(102, SubsystemCode.MGHP, "mghp.record.read"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
        mvc.perform(get("/api/ctsv/mghp/quan-ly/ho-so/11").requestAttr(IDENTITY, STAFF)).andExpect(status().isForbidden());
    }

    @RestController static class ApplicationController {
        private final AtomicInteger writes;
        ApplicationController(AtomicInteger writes) { this.writes = writes; }
        @GetMapping({"/api/ctsv/mghp/quan-ly/ho-so/{id}", "/api/ctsv/mghp/ca-nhan/ho-so/{id}"})
        Map<String,String> detail(@PathVariable String id) { return Map.of("id",id); }
        @PostMapping("/api/ctsv/mghp/ca-nhan/ho-so/{id}/rut") Map<String,Integer> withdraw() { return Map.of("writes",writes.incrementAndGet()); }
        @GetMapping("/api/ctsv/mghp/quan-ly/unreviewed") String unregistered() { return "must never execute"; }
    }
    @RestController static class MghpController {
        private final AtomicInteger writes;
        MghpController(AtomicInteger writes) { this.writes = writes; }
        @PostMapping("/api/ctsv/mghp/quan-ly/dot-xet") Map<String,Integer> createRound(@RequestBody Map<String,Object> body) { return Map.of("writes",writes.incrementAndGet()); }
    }
    @RestController static class SigningSupportController {
        @GetMapping("/api/ctsv/nen-tang/quan-tri/ky-so/mghp/su-co/{id}") Map<String,String> read(@PathVariable String id) { return Map.of("incidentId",id); }
    }
}
