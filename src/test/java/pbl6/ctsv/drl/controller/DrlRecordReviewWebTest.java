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
    void listRequiresPermissionAndReturnsReviewRows() throws Exception {
        when(service.list(84L, 0, 20)).thenReturn(new DrlReviewResponse.Collection(
                List.of(new DrlReviewResponse.ClassItem("84", "7", "K21", "Lớp 21", "2026-12-23T08:00:00Z", null, null, List.of("review", "confirm"))),
                DrlPaging.of(0, 20, 1), List.of()));
        mvc.perform(get("/api/ctsv/drl/quan-ly/dot/84/lop").requestAttr(FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE, actor))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].classRoundId").value("7"))
                .andExpect(jsonPath("$.items[0].allowedActions[1]").value("confirm"));
        verify(service).list(84L, 0, 20);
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
                new DrlReviewResponse.PdfEvidence("101", "201", "a".repeat(64), 3, 1, List.of("viewAttachment", "downloadPdf")),
                new DrlReviewResponse.PdfEvidence("102", "202", "b".repeat(64), 3, 1, List.of("viewAttachment", "downloadPdf")),
                null, null, List.of("review", "confirm"));
        when(service.detail(84L, 7L)).thenReturn(detail);
        when(service.readPdf(84L, 7L, 1)).thenReturn(new ManagedFiles.Pdf(201, "minutes.pdf", "a".repeat(64), new byte[] {'%', 'P', 'D', 'F'}));
        mvc.perform(get("/api/ctsv/drl/quan-ly/dot/84/lop/7/ho-so").requestAttr(FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE, actor))
                .andExpect(status().isOk()).andExpect(jsonPath("$.minutes.fileId").value("201"));
        mvc.perform(get("/api/ctsv/drl/quan-ly/dot/84/lop/7/pdf/minutes").requestAttr(FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE, actor))
                .andExpect(status().isOk()).andExpect(content().contentType("application/pdf"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Security-Policy", "sandbox"));
    }
}
