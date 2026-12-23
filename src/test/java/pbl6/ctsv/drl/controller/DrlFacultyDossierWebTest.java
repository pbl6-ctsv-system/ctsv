package pbl6.ctsv.drl.controller;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pbl6.ctsv.drl.dto.DrlPaging;
import pbl6.ctsv.drl.dto.signing.DrlSigningResponse;
import pbl6.ctsv.drl.service.signing.DrlFacultyDossierService;
import pbl6.ctsv.drl.service.signing.DrlSigningService;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DrlFacultyDossierWebTest {
    private final DrlSigningService signing = mock(DrlSigningService.class);
    private final DrlFacultyDossierService faculty = mock(DrlFacultyDossierService.class);
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.standaloneSetup(new DrlFacultyDossierController(faculty))
                .setControllerAdvice(new pbl6.ctsv.drl.exception.DrlProblemAdvice()).build();
    }

    @Test
    void returnsPagedFacultyRowsAndPassesValidatedPage() throws Exception {
        var actor = new UserIdentity(11, null, 24L);
        when(faculty.list(eq(actor), eq(1), eq(2))).thenReturn(new DrlSigningResponse.FacultyDossierCollection(
                List.of(new DrlSigningResponse.FacultyDossierRow("5", "D25", "19", "C01", "Class",
                        "2026-12-23T01:00:00Z", null, "41", "42", List.of())),
                new DrlPaging(1, 2, 3, 2), List.of(), Map.of()));

        mvc.perform(get("/api/ctsv/drl/don-vi/lop-dot?page=1&size=2")
                        .requestAttr(FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE, actor))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].classRoundId").value("19"))
                .andExpect(jsonPath("$.page.totalElements").value(3))
                .andExpect(jsonPath("$.allowedActions").isEmpty());
        verify(faculty).list(actor, 1, 2);
        verifyNoInteractions(signing);
    }

    @Test
    void rejectsUnknownQueryWithoutCallingService() throws Exception {
        mvc.perform(get("/api/ctsv/drl/don-vi/lop-dot?facultyId=1")
                        .requestAttr(FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE,
                                new UserIdentity(11, null, 24L)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("query"));
        verifyNoInteractions(faculty, signing);
    }

    @Test
    void passesTheLargestAcceptedPageWithoutNarrowingIt() throws Exception {
        var actor = new UserIdentity(11, null, 24L);
        when(faculty.list(eq(actor), eq(Integer.MAX_VALUE), eq(100))).thenReturn(
                new DrlSigningResponse.FacultyDossierCollection(List.of(), new DrlPaging(Integer.MAX_VALUE, 100, 0, 0), List.of(), Map.of()));

        mvc.perform(get("/api/ctsv/drl/don-vi/lop-dot?page=" + Integer.MAX_VALUE + "&size=100")
                        .requestAttr(FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE, actor))
                .andExpect(status().isOk());
        verify(faculty).list(actor, Integer.MAX_VALUE, 100);
    }
}
