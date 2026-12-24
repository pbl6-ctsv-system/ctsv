package pbl6.ctsv.drl.controller;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pbl6.ctsv.drl.dto.publication.DrlPublicationResponse.Receipt;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.exception.DrlProblemAdvice;
import pbl6.ctsv.drl.service.publication.DrlPublicationService;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class DrlPublicationWebTest {
    private final DrlPublicationService service = mock(DrlPublicationService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new DrlPublicationController(service))
            .setControllerAdvice(new DrlProblemAdvice()).build();
    private final UserIdentity actor = new UserIdentity(11, null, 42L);
    private static final String IDENTITY = FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE;
    private static final String PATH = "/api/ctsv/drl/quan-ly/dot/84/cong-bo";

    @Test
    void publicationHasNoPreviewTokenAndKeepsBigintStrings() throws Exception {
        when(service.publish(11, 84)).thenReturn(new Receipt("84", true, "0", List.of()));
        mvc.perform(post(PATH).requestAttr(IDENTITY, actor)).andExpect(status().isOk())
                .andExpect(jsonPath("$.roundId").isString()).andExpect(jsonPath("$.resultRevision").value("0"))
                .andExpect(jsonPath("$.allowedActions").isEmpty()).andExpect(jsonPath("$.published").value(true));
        verify(service).requirePermission(11, true);
    }

    @Test
    void readGrantCannotListConfirmedClassesOrPublish() throws Exception {
        when(service.requirePermission(11, true)).thenThrow(DrlProblem.publicFailure(403, "PERMISSION_DENIED"));
        mvc.perform(get(PATH + "/lop").requestAttr(IDENTITY, actor)).andExpect(status().isForbidden());
        mvc.perform(post(PATH).requestAttr(IDENTITY, actor)).andExpect(status().isForbidden());
        verify(service, never()).publish(anyLong(), anyLong());
        verify(service, never()).classes(anyLong(), anyLong(), anyInt(), anyInt());
    }

    @Test
    void publishRejectsUnexpectedPayloadBeforeWriting() throws Exception {
        mvc.perform(post(PATH).contentType("application/json").content("{}").requestAttr(IDENTITY, actor))
                .andExpect(status().isBadRequest());
        verify(service, never()).publish(anyLong(), anyLong());
    }

    @Test
    void progressRejectsUnknownQuery() throws Exception {
        mvc.perform(get(PATH).param("expectedRevision", "1").requestAttr(IDENTITY, actor))
                .andExpect(status().isBadRequest());
        verify(service, never()).progress(anyLong(), anyLong());
    }
}
