package pbl6.ctsv.drl.controller;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pbl6.ctsv.drl.dto.signing.DrlSigningResponse;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.exception.DrlProblemAdvice;
import pbl6.ctsv.drl.service.signing.DrlSigningService;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DrlSigningWebTest {
    private static final String ROOT = "/api/ctsv/drl/van-ban";
    private static final UUID ACCOUNT = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final String KEY = "22222222-2222-4222-8222-222222222222";
    private static final String ETAG = "\"drl-signing-v1\"";
    private final DrlSigningService service = mock(DrlSigningService.class);
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.standaloneSetup(new DrlSigningController(service))
                .setControllerAdvice(new DrlProblemAdvice()).build();
    }

    @Test
    void rejectsReadsAndWritesWithoutFoundationIdentityBeforeCallingService() throws Exception {
        mvc.perform(get(ROOT + "/41")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
        mvc.perform(post(ROOT + "/41/vi-tri/7/ky").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
        verifyNoInteractions(service);
    }

    @Test
    void retrySaveRejectsMissingIdentityAndOverridesFromBodyBeforeClaim() throws Exception {
        var route = ROOT + "/41/luot-ky/91/thu-luu-lai";
        mvc.perform(post(route).contentType(MediaType.APPLICATION_JSON).content("{}")
                        .header(HttpHeaders.IF_MATCH, ETAG).header("Idempotency-Key", KEY))
                .andExpect(status().isForbidden());
        mvc.perform(as(18L, 24L, post(route).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"bypass\"}").header(HttpHeaders.IF_MATCH, ETAG)
                        .header("Idempotency-Key", KEY))).andExpect(status().isBadRequest());
        mvc.perform(as(18L, 24L, post(route).contentType(MediaType.APPLICATION_JSON).content("{}")
                        .header("Idempotency-Key", KEY))).andExpect(status().isPreconditionRequired());
        verifyNoInteractions(service);
    }

    @Test
    void validatesQueryBodyAndConcurrencyHeadersBeforeCallingService() throws Exception {
        var actor = as(18L, 24L, get(ROOT + "/41").param("extra", "1"));
        mvc.perform(actor).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("query"));
        mvc.perform(as(18L, 24L, post(ROOT + "/41/vi-tri/7/ky")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"extra\":1}")))
                .andExpect(status().isBadRequest());
        mvc.perform(as(18L, 24L, post(ROOT + "/41/vi-tri/7/ky")
                        .contentType(MediaType.APPLICATION_JSON).content("{}")
                        .header(HttpHeaders.IF_MATCH, ETAG)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
        verifyNoInteractions(service);
    }

    @Test
    void returnsDocumentEtagAndPassesIdentityToReadService() throws Exception {
        var document = document();
        when(service.get(any(UserIdentity.class), eq(ACCOUNT), eq(41L))).thenReturn(new DrlSigningService.View(document, ETAG));
        mvc.perform(as(18L, 24L, get(ROOT + "/41"))).andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, ETAG))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store, private"))
                .andExpect(jsonPath("$.documentId").value("41"))
                .andExpect(jsonPath("$.file.sha256").value("a".repeat(64)));
        verify(service).get(eq(new UserIdentity(11, 18L, 24L)), eq(ACCOUNT), eq(41L));
    }

    @Test
    void marksBothOriginalAndReplayedFailuresWithoutExposingAnAttempt() throws Exception {
        for (boolean replay : new boolean[]{false, true}) {
            org.mockito.Mockito.doThrow(DrlProblem.publicFailure(409, "DRL_SIGNING_CERTIFICATE_INVALID").recorded(replay))
                    .when(service).sign(any(UserIdentity.class), eq(ACCOUNT), eq(41L), eq(7L), eq(UUID.fromString(KEY)), eq(ETAG));
            mvc.perform(as(18L, 24L, post(ROOT + "/41/vi-tri/7/ky")
                            .contentType(MediaType.APPLICATION_JSON).content("{}").header(HttpHeaders.IF_MATCH, ETAG)
                            .header("Idempotency-Key", KEY)))
                    .andExpect(status().isConflict())
                    .andExpect(header().string("Idempotency-Replayed", Boolean.toString(replay)))
                    .andExpect(jsonPath("$.errorCode").value("DRL_SIGNING_CERTIFICATE_INVALID"))
                    .andExpect(jsonPath("$.attemptId").doesNotExist());
        }
    }

    @Test
    void returnsReplayHeaderAndResultForAValidSigningCommand() throws Exception {
        var result = new DrlSigningResponse.SignResult("91", "41", "7", "SIGNED");
        when(service.sign(any(UserIdentity.class), eq(ACCOUNT), eq(41L), eq(7L), eq(UUID.fromString(KEY)), eq(ETAG)))
                .thenReturn(new DrlSigningService.Outcome(result, 200, true));
        mvc.perform(as(18L, 24L, post(ROOT + "/41/vi-tri/7/ky")
                        .contentType(MediaType.APPLICATION_JSON).content("{}").header(HttpHeaders.IF_MATCH, ETAG)
                        .header("Idempotency-Key", KEY).requestAttr(
                                FoundationAuthzRequestContext.class.getName() + ".ACCOUNT_ID", ACCOUNT)))
                .andExpect(status().isOk()).andExpect(header().string("Idempotency-Replayed", "true"))
                .andExpect(jsonPath("$.attemptId").value("91"))
                .andExpect(jsonPath("$.state").value("SIGNED"));
    }

    @Test
    void enforcesPreconditionHeadersAndMapsStaleReadOnlyAndAcceptedStates() throws Exception {
        mvc.perform(as(18L, 24L, post(ROOT + "/41/vi-tri/7/ky")
                        .contentType(MediaType.APPLICATION_JSON).content("{}")
                        .header("Idempotency-Key", KEY)))
                .andExpect(status().isPreconditionRequired())
                .andExpect(jsonPath("$.errorCode").value("PRECONDITION_REQUIRED"));
        verifyNoInteractions(service);

        when(service.sign(any(UserIdentity.class), eq(ACCOUNT), eq(41L), eq(7L), eq(UUID.fromString(KEY)), eq(ETAG)))
                .thenThrow(DrlProblem.staleIfMatch());
        mvc.perform(as(18L, 24L, post(ROOT + "/41/vi-tri/7/ky")
                        .contentType(MediaType.APPLICATION_JSON).content("{}")
                        .header(HttpHeaders.IF_MATCH, ETAG).header("Idempotency-Key", KEY)))
                .andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.errorCode").value("ETAG_MISMATCH"));

        when(service.sign(any(UserIdentity.class), eq(ACCOUNT), eq(41L), eq(7L), eq(UUID.fromString(KEY)), eq(ETAG)))
                .thenThrow(DrlProblem.forbiddenState("ROUND_READ_ONLY", "Đợt không còn mở ký."));
        mvc.perform(as(18L, 24L, post(ROOT + "/41/vi-tri/7/ky")
                        .contentType(MediaType.APPLICATION_JSON).content("{}")
                        .header(HttpHeaders.IF_MATCH, ETAG).header("Idempotency-Key", KEY)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ROUND_READ_ONLY"))
                .andExpect(jsonPath("$.authzAction").value("NONE"));

        when(service.sign(any(UserIdentity.class), eq(ACCOUNT), eq(41L), eq(7L), eq(UUID.fromString(KEY)), eq(ETAG)))
                .thenReturn(new DrlSigningService.Outcome(new DrlSigningResponse.SignResult("92", "41", "7", "PENDING_SAVE"), 202, false));
        mvc.perform(as(18L, 24L, post(ROOT + "/41/vi-tri/7/ky")
                        .contentType(MediaType.APPLICATION_JSON).content("{}")
                        .header(HttpHeaders.IF_MATCH, ETAG).header("Idempotency-Key", KEY)))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Idempotency-Replayed", "false"))
                .andExpect(jsonPath("$.state").value("PENDING_SAVE"));
    }

    @Test
    void retrySaveReturnsTheOriginalSignersResultAndReplayHeader() throws Exception {
        var result = new DrlSigningResponse.SignResult("91", "41", "7", "SIGNED");
        when(service.retrySave(eq(new UserIdentity(11, 18L, 24L)), eq(41L), eq(91L), eq(UUID.fromString(KEY)), eq(ETAG)))
                .thenReturn(new DrlSigningService.Outcome(result, 200, true));
        mvc.perform(as(18L, 24L, post(ROOT + "/41/luot-ky/91/thu-luu-lai")
                        .contentType(MediaType.APPLICATION_JSON).content("{}")
                        .header(HttpHeaders.IF_MATCH, ETAG).header("Idempotency-Key", KEY)))
                .andExpect(status().isOk()).andExpect(header().string("Idempotency-Replayed", "true"))
                .andExpect(jsonPath("$.attemptId").value("91")).andExpect(jsonPath("$.state").value("SIGNED"));
    }

    private static DrlSigningResponse.SigningDocument document() {
        var file = new DrlSigningResponse.File("9", "drl.pdf", "application/pdf", "3", "a".repeat(64), 1,
                List.of("downloadPdf"));
        return new DrlSigningResponse.SigningDocument("19", "41", "51", "BANG_LOP", "ĐRL", "v1", "STUB", file,
                List.of(), List.of("downloadPdf"), null, null);
    }

    private static MockHttpServletRequestBuilder as(Long studentId, Long staffId,
                                                    MockHttpServletRequestBuilder request) {
        return request.requestAttr(FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE,
                new UserIdentity(11, studentId, staffId)).requestAttr(
                FoundationAuthzRequestContext.class.getName() + ".ACCOUNT_ID", ACCOUNT);
    }
}
