package pbl6.ctsv.drl.controller;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pbl6.ctsv.drl.dto.DrlPaging;
import pbl6.ctsv.drl.dto.review.DrlReviewResponse;
import pbl6.ctsv.drl.exception.DrlProblemAdvice;
import pbl6.ctsv.drl.service.review.DrlRecordReviewService;
import pbl6.ctsv.shared.files.ManagedFiles;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class DrlRecordReviewWebTest {
    private final DrlRecordReviewService service = mock(DrlRecordReviewService.class);
    private final FoundationAuthzPort authz = mock(FoundationAuthzPort.class);
    private final UserIdentity actor = new UserIdentity(11, null, 42L);
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.standaloneSetup(new DrlRecordReviewController(service, authz))
                .setControllerAdvice(new DrlProblemAdvice()).build();
        when(authz.checkManagement(11L, FoundationAuthzPort.SubsystemCode.DRL, "drl.record.review"))
                .thenReturn(FoundationAuthzPort.AuthorizationDecision.allow());
    }

    @Test
    void adjustmentPermissionOnlyAllowsReadingDossier() throws Exception {
        when(authz.checkManagement(11L, FoundationAuthzPort.SubsystemCode.DRL, "drl.record.review"))
                .thenReturn(FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
        when(authz.checkManagement(11L, FoundationAuthzPort.SubsystemCode.DRL, "drl.record.adjust"))
                .thenReturn(FoundationAuthzPort.AuthorizationDecision.allow());
        var root = "/api/ctsv/drl/quan-ly/dot/84/lop/7/";
        mvc.perform(get(root + "ho-so").requestAttr(FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE, actor))
                .andExpect(status().isOk());
        verify(service).detail(84L, 7L, 11L);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(root + "xac-nhan")
                .requestAttr(FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE, actor)).andExpect(status().isForbidden());
        verifyNoMoreInteractions(service);
    }

    @Test
    void listRequiresPermissionAndReturnsReviewRows() throws Exception {
        when(service.list(84L, 0, 20, 11L)).thenReturn(new DrlReviewResponse.Collection(
                List.of(new DrlReviewResponse.ClassItem("84", "7", "K21", "Lớp 21", "2026-12-23T08:00:00Z", null, null, List.of())),
                DrlPaging.of(0, 20, 1), List.of()));
        mvc.perform(get("/api/ctsv/drl/quan-ly/dot/84/lop").requestAttr(FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE, actor))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].classRoundId").value("7"))
                .andExpect(jsonPath("$.items[0].allowedActions").isEmpty())
                .andExpect(jsonPath("$.meta.scope").value("QUAN_LY"));
        verify(service).list(84L, 0, 20, 11L);
    }

    @Test
    void deniesWithoutReviewPermission() throws Exception {
        when(authz.checkManagement(11L, FoundationAuthzPort.SubsystemCode.DRL, "drl.record.review"))
                .thenReturn(FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
        mvc.perform(get("/api/ctsv/drl/quan-ly/dot/84/lop").requestAttr(FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE, actor))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
        verifyNoInteractions(service);
    }

    @Test
    void detailAndPdfUseClassScopedReviewRoute() throws Exception {
        var detail = new DrlReviewResponse.Detail("84", "7", "K21", "Lớp 21", 5, 5,
                "2026-12-23T08:00:00Z",
                new DrlReviewResponse.PdfEvidence("101", "201", "signed.pdf", "application/pdf", "a".repeat(64), "3", 1, List.of("viewAttachment", "downloadPdf")),
                new DrlReviewResponse.PdfEvidence("102", "202", "signed.pdf", "application/pdf", "b".repeat(64), "3", 1, List.of("viewAttachment", "downloadPdf")),
                null, null, List.of("review"));
        when(service.detail(84L, 7L, 11L)).thenReturn(detail);
        when(service.readPdf(84L, 7L, 1, 11L)).thenReturn(new ManagedFiles.Pdf(201, "minutes.pdf", "a".repeat(64), new byte[] {'%', 'P', 'D', 'F'}));
        mvc.perform(get("/api/ctsv/drl/quan-ly/dot/84/lop/7/ho-so").requestAttr(FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE, actor))
                .andExpect(status().isOk()).andExpect(jsonPath("$.minutes.fileId").value("201"))
                .andExpect(jsonPath("$.minutes.size").value("3"))
                .andExpect(jsonPath("$.allowedActions[0]").value("review"));
        mvc.perform(get("/api/ctsv/drl/quan-ly/dot/84/lop/7/pdf/minutes").requestAttr(FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE, actor))
                .andExpect(status().isOk()).andExpect(content().contentType("application/pdf"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"drl-minutes.pdf\""))
                .andExpect(header().string("Content-Security-Policy", "sandbox"));
    }

    @Test
    void readerPreservesRevocationAndKillswitchDenials() throws Exception {
        when(authz.checkManagement(11L, FoundationAuthzPort.SubsystemCode.DRL, "drl.record.review"))
                .thenReturn(FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_REVOKED_OR_CHANGED));
        when(authz.checkManagement(11L, FoundationAuthzPort.SubsystemCode.DRL, "drl.record.adjust"))
                .thenReturn(FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
        when(authz.checkManagement(11L, FoundationAuthzPort.SubsystemCode.DRL, "drl.round.approve"))
                .thenReturn(FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
        mvc.perform(get("/api/ctsv/drl/quan-ly/dot/84/lop/7/ho-so")
                        .requestAttr(FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE, actor))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PERMISSION_REVOKED_OR_CHANGED"))
                .andExpect(jsonPath("$.authzAction").value("RELOAD_CAPABILITIES"));
        verifyNoInteractions(service);
    }

    @Test
    void approverCanReadDossierAndSummaryPdfAndConfirmReplaysWhileInvalidTypeRejects() throws Exception {
        when(authz.checkManagement(11L, FoundationAuthzPort.SubsystemCode.DRL, "drl.record.review"))
                .thenReturn(FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
        when(authz.checkManagement(11L, FoundationAuthzPort.SubsystemCode.DRL, "drl.record.adjust"))
                .thenReturn(FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
        when(authz.checkManagement(11L, FoundationAuthzPort.SubsystemCode.DRL, "drl.round.approve"))
                .thenReturn(FoundationAuthzPort.AuthorizationDecision.allow());
        when(service.readPdf(84L, 7L, 2, 11L))
                .thenReturn(new ManagedFiles.Pdf(202, "summary.pdf", "b".repeat(64), new byte[] {'%', 'P', 'D', 'F'}));
        mvc.perform(get("/api/ctsv/drl/quan-ly/dot/84/lop/7/pdf/summary")
                        .requestAttr(FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE, actor))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"drl-summary.pdf\""));
        mvc.perform(get("/api/ctsv/drl/quan-ly/dot/84/lop/7/pdf/other")
                        .requestAttr(FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE, actor))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("documentType"));

        when(authz.checkManagement(11L, FoundationAuthzPort.SubsystemCode.DRL, "drl.record.review"))
                .thenReturn(FoundationAuthzPort.AuthorizationDecision.allow());
        when(service.confirm(84L, 7L, 11L)).thenReturn(
                new DrlReviewResponse.Confirmation("7", "2026-12-23T09:00:00Z", "11", true));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/ctsv/drl/quan-ly/dot/84/lop/7/xac-nhan")
                        .requestAttr(FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE, actor))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.classRoundId").value("7"))
                .andExpect(jsonPath("$.replayed").value(true));
    }
}
