package pbl6.ctsv.drl.personal;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import pbl6.ctsv.drl.controller.DrlPersonalController;
import pbl6.ctsv.drl.exception.DrlProblemAdvice;
import pbl6.ctsv.drl.repository.form.DrlFormRepository;
import pbl6.ctsv.drl.repository.personal.DrlPersonalRepository;
import pbl6.ctsv.drl.service.personal.DrlPersonalService;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static pbl6.ctsv.drl.dto.DrlWire.RoundStatus.OPEN;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.SINH_VIEN;

class DrlPersonalApiTest {
    private static final String PATH = "/api/ctsv/drl/ca-nhan/phieu";
    private DrlPersonalRepository repository;
    private FoundationAuthzPort authz;
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        repository = mock(DrlPersonalRepository.class);
        var forms = mock(DrlFormRepository.class);
        authz = mock(FoundationAuthzPort.class);
        var transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        when(authz.checkDynamic(eq(SINH_VIEN), eq(DRL), any())).thenReturn(AuthorizationDecision.allow());
        var row = DrlPersonalServiceTest.row(OPEN, false, null, 0, null);
        when(repository.find(31)).thenReturn(Optional.of(row));
        when(repository.serverTime()).thenReturn(java.time.Instant.parse("2026-12-21T12:00:00Z"));
        when(repository.list(21, OPEN, 0, 20)).thenReturn(new DrlPersonalRepository.Page(List.of(row), 1));
        when(forms.load(71)).thenReturn(DrlPersonalServiceTest.form());
        var students = mock(StudentReferenceSource.class);
        when(students.studentIdentities(any())).thenReturn(Map.of(21L,
                new StudentReferenceSource.StudentIdentity(21, "00123", "Sinh viên kiểm thử", 81L)));
        mvc = MockMvcBuilders.standaloneSetup(new DrlPersonalController(
                        new DrlPersonalService(repository, forms, transactions, authz, students)))
                .setControllerAdvice(new DrlProblemAdvice()).build();
    }

    @Test
    void ownListHasNoDraftTotalAndUsesThePublishedCollectionContract() throws Exception {
        mvc.perform(as(21L, get(PATH))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store, private"))
                .andExpect(header().string("Vary", "Authorization"))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].ballotId").value("31"))
                .andExpect(jsonPath("$.items[0].roundName").value("Đợt 2510"))
                .andExpect(jsonPath("$.items[0].selfTotal", nullValue()))
                .andExpect(jsonPath("$.items[0].draftTotal").doesNotExist())
                .andExpect(jsonPath("$.items[0].draftState").value("NOT_SAVED"))
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.meta.scope").value("CA_NHAN"));
    }

    @Test
    void ownDetailIsFlatRetainsLeadingZeroStudentCodeAndIncludesPinnedScoringCells() throws Exception {
        mvc.perform(as(21L, get(PATH + "/31"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.ballotId").value("31"))
                .andExpect(jsonPath("$.ballot").doesNotExist())
                .andExpect(jsonPath("$.studentCode").value("00123"))
                .andExpect(jsonPath("$.form.formVersionId").value("71"))
                .andExpect(jsonPath("$.scores", hasSize(1)))
                .andExpect(jsonPath("$.scores[0].selfScore", nullValue()));
    }

    @Test
    void crossOwnerReturns404BeforeMalformedBodyOrPermission() throws Exception {
        mvc.perform(as(22L, put(PATH + "/31/nhap").contentType(MediaType.TEXT_PLAIN).content("broken")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));
        verifyNoInteractions(authz);
    }

    @Test
    void missingStudentIdentityCannotListEvenWithGlobalPermissions() throws Exception {
        mvc.perform(as(null, get(PATH))).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
    }

    @Test
    void rejectsUnknownDuplicateQueryAndNonStringIds() throws Exception {
        mvc.perform(as(21L, get(PATH).queryParam("studentId", "22"))).andExpect(status().isBadRequest());
        mvc.perform(as(21L, get(PATH).queryParam("page", "0", "1"))).andExpect(status().isBadRequest());
        mvc.perform(as(21L, get(PATH).queryParam("roundLifecycle", "ALL"))).andExpect(status().isBadRequest());
        mvc.perform(as(21L, get(PATH + "/01"))).andExpect(status().isBadRequest());
        mvc.perform(as(21L, get(PATH).queryParam("size", "101"))).andExpect(status().isBadRequest());
    }

    @Test
    void draftAndConfirmationHaveNoResponseBodyOrPreconditionHeader() throws Exception {
        String body = "{\"scores\":[{\"criterionId\":\"101\",\"selfScore\":\"2.35\"}]}";
        mvc.perform(as(21L, put(PATH + "/31/nhap").contentType(MediaType.APPLICATION_JSON).content(body)))
                .andExpect(status().isNoContent()).andExpect(content().string(""))
                .andExpect(header().doesNotExist("ETag"));
        mvc.perform(as(21L, post(PATH + "/31/xac-nhan").contentType(MediaType.APPLICATION_JSON).content(body)))
                .andExpect(status().isNoContent()).andExpect(content().string(""));
    }

    @Test
    void scoreErrorsHaveAuthorizedCellLocationAndRawJsonTypesAreRejected() throws Exception {
        mvc.perform(as(21L, put(PATH + "/31/nhap").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scores\":[{\"criterionId\":\"101\",\"selfScore\":\"2.300\"}]}")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("DRL_SCORE_DETAIL_INVALID"))
                .andExpect(jsonPath("$.errors[0].scope").value("CELL"))
                .andExpect(jsonPath("$.errors[0].ballotId").value("31"))
                .andExpect(jsonPath("$.errors[0].criterionId").value("101"))
                .andExpect(jsonPath("$.errors[0].column").value("SELF"));
        mvc.perform(as(21L, put(PATH + "/31/nhap").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scores\":[{\"criterionId\":\"101\",\"selfScore\":2.3}]}")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
    }

    @Test
    void readPermissionAndWritePermissionAreIndependentAndPreserveFoundationAction() throws Exception {
        when(authz.checkDynamic(SINH_VIEN, DRL, "drl.self.read"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED));
        mvc.perform(as(21L, get(PATH + "/31"))).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.authzAction").value("RELOAD_CAPABILITIES"));
        mvc.perform(as(21L, post(PATH + "/31/xac-nhan").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scores\":[{\"criterionId\":\"101\",\"selfScore\":null}]}")))
                .andExpect(status().isNoContent());
    }

    static MockHttpServletRequestBuilder as(Long studentId, MockHttpServletRequestBuilder request) {
        return request.requestAttr(FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE, new UserIdentity(11, studentId, null));
    }
}
