package pbl6.ctsv.drl.controller;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pbl6.ctsv.drl.dto.DrlPaging;
import pbl6.ctsv.drl.dto.signing.DrlReconciliationResponse.*;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.exception.DrlProblemAdvice;
import pbl6.ctsv.drl.repository.signing.DrlReconciliationLedger.Action;
import pbl6.ctsv.drl.service.signing.DrlReconciliationService;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class DrlReconciliationWebTest {
    private static final String ROOT = "/api/ctsv/drl/quan-ly/doi-soat";
    private static final String TAG = "\"c9-84-v7\"";
    private static final String FENCE = "AAAAAAAAAAc";
    private static final String NOW = "2026-12-23T08:20:00Z";
    private static final UUID KEY = UUID.randomUUID();
    private static final UserIdentity ACTOR = new UserIdentity(11, null, 42L);
    private static final String SAVE = "{\"fence\":\"AAAAAAAAAAc\",\"reason\":\"  abcde  \"}";
    private static final String ACCEPT = "{\"fence\":\"AAAAAAAAAAc\",\"reason\":\"  abcde  \",\"evidenceRef\":\"Ref_1\"}";
    private final DrlReconciliationService service = mock(DrlReconciliationService.class);
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.standaloneSetup(new DrlReconciliationController(service))
                .setControllerAdvice(new DrlProblemAdvice()).build();
    }

    @Test
    void rejectInvalidQueueFilters() throws Exception {
        for (var key : List.of("facultyCode", "roundId", "keyword")) {
            mvc.perform(as(get(ROOT).param(key, " "))).andExpect(status().isBadRequest());
            mvc.perform(as(get(ROOT).param(key, "1", "2"))).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(service);
    }

    @Test
    void queueAndDetailExposeOnlyWhitelistedMetadataAndDetailTag() throws Exception {
        var scope = new Context("3", "RL3", "HK I", "102", "21T", "IT", "CNTT", "BIEN_BAN", "gvcn");
        var row = new QueueRow("84", "SAVE", "PENDING_SAVE", NOW, NOW, false, List.of(), scope);
        when(service.list(ACTOR, 0, 20, new Filter("SAVE", null, null, null))).thenReturn(new Queue(List.of(row), DrlPaging.of(0, 20, 1), List.of(), Map.of()));
        mvc.perform(as(get(ROOT).param("phase", "SAVE"))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store, private"))
                .andExpect(jsonPath("$.items[0].attemptId").value("84"))
                .andExpect(jsonPath("$.items[0].fence").doesNotExist())
                .andExpect(jsonPath("$.items[0].allowedActions").isEmpty());
        when(service.get(ACTOR, 84)).thenReturn(new View(new AttemptDetail("84", "SAVE", "PENDING_SAVE", NOW, NOW,
                false, List.of("retrySave"), FENCE, null, null, scope), TAG));
        mvc.perform(as(get(ROOT + "/84"))).andExpect(status().isOk()).andExpect(header().string("ETag", TAG))
                .andExpect(jsonPath("$.fence").value(FENCE)).andExpect(jsonPath("$.allowedActions[0]").value("retrySave"))
                .andExpect(jsonPath("$.context.className").value("21T"))
                .andExpect(jsonPath("$.file").doesNotExist()).andExpect(jsonPath("$.reason").doesNotExist());
    }

    @ParameterizedTest
    @CsvSource({
            "ghi-nhan-tai-len,recordUploadedDocument,UPLOAD_RESOLVED,200,false",
            "tiep-nhan-bien-nhan,acceptSigningReceipt,PENDING_SAVE,200,true",
            "xac-nhan-chua-thuc-hien,confirmNotExecuted,FAILED,200,false",
            "thu-luu-lai,retrySave,PENDING_SAVE,202,true",
            "thu-luu-lai,retrySave,SIGNED,200,false"
    })
    void routesEachDecisionWithTrimmedReasonAndOriginalStatus(String path, Action action, String state,
                                                              int http, boolean replay) throws Exception {
        boolean save = action == Action.retrySave;
        when(service.decide(ACTOR, 84, action, KEY, TAG, FENCE, "abcde", save ? null : "Ref_1"))
                .thenReturn(new Outcome(new DecisionResult("84", action.name(), state, NOW), http, replay));
        mvc.perform(command(path, save ? SAVE : ACCEPT)).andExpect(status().is(http))
                .andExpect(header().string("Idempotency-Replayed", Boolean.toString(replay)))
                .andExpect(header().doesNotExist("ETag"))
                .andExpect(jsonPath("$.state").value(state)).andExpect(jsonPath("$.action").value(action.name()))
                .andExpect(jsonPath("$.evidenceRef").doesNotExist());
    }

    @Test
    void rejectsUnknownDuplicateOrMalformedInputBeforeDecision() throws Exception {
        for (var body : List.of(ACCEPT.replace("abcde", "abcd"), ACCEPT.replace("abcde", "x".repeat(501)),
                ACCEPT.replace("Ref_1", "https://example.org"), ACCEPT.replace("Ref_1", "a".repeat(101)),
                ACCEPT.replace(FENCE, "AAAAAAAAAAd"), ACCEPT.replace(FENCE, "invalid"),
                ACCEPT.replace("\"Ref_1\"", "null"), ACCEPT.replace("\"Ref_1\"", "42"),
                ACCEPT.replace("{", "{\"reason\":\"other\","), ACCEPT.replace("{", "{\"actor\":1,"),
                ACCEPT + "{}", SAVE)) {
            mvc.perform(command("tiep-nhan-bien-nhan", body)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
        }
        mvc.perform(command("thu-luu-lai", ACCEPT)).andExpect(status().isBadRequest());
        mvc.perform(command("thu-luu-lai", SAVE).param("hidden", "1")).andExpect(status().isBadRequest());
        mvc.perform(command("thu-luu-lai", "x".repeat(8193))).andExpect(status().isPayloadTooLarge());
        verifyNoInteractions(service);
    }

    @Test
    void rejectsMissingIdentityAndInvalidHeadersIdsOrQueries() throws Exception {
        mvc.perform(get(ROOT)).andExpect(status().isForbidden());
        mvc.perform(as(get(ROOT).param("phase", "OTHER"))).andExpect(status().isBadRequest());
        mvc.perform(as(get(ROOT).param("size", "101"))).andExpect(status().isBadRequest());
        mvc.perform(as(get(ROOT).param("page", "2", "2"))).andExpect(status().isBadRequest());
        mvc.perform(as(get(ROOT + "/084"))).andExpect(status().isBadRequest());
        mvc.perform(as(get(ROOT + "/84").content("{}"))).andExpect(status().isBadRequest());
        mvc.perform(as(post(ROOT + "/84/thu-luu-lai").contentType(MediaType.APPLICATION_JSON).content(SAVE)
                .header("Idempotency-Key", KEY))).andExpect(status().isPreconditionRequired());
        mvc.perform(command("thu-luu-lai", SAVE).header("If-Match", TAG)).andExpect(status().isBadRequest());
        mvc.perform(command("thu-luu-lai", SAVE).header("Idempotency-Key", KEY)).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void rejectionHasNoReplayHeader() throws Exception {
        var reason = "x".repeat(500);
        when(service.decide(ACTOR, 84, Action.retrySave, KEY, TAG, FENCE, reason, null))
                .thenThrow(DrlProblem.staleIfMatch());
        mvc.perform(command("thu-luu-lai", SAVE.replace("abcde", reason))).andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.errorCode").value("ETAG_MISMATCH"))
                .andExpect(header().doesNotExist("Idempotency-Replayed"));
    }

    private static MockHttpServletRequestBuilder command(String path, String json) {
        return as(post(ROOT + "/84/" + path).contentType(MediaType.APPLICATION_JSON).content(json)
                .header("Idempotency-Key", KEY).header("If-Match", TAG));
    }

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request) {
        return request.requestAttr(FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE, ACTOR);
    }
}
