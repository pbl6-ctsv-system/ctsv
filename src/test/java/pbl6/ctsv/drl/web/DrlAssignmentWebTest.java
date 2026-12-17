package pbl6.ctsv.drl.web;

import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pbl6.ctsv.drl.assignment.DrlAssignmentCommands;
import pbl6.ctsv.drl.assignment.DrlAssignmentReader;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;

class DrlAssignmentWebTest {
    private static final String ROUND = "/api/ctsv/drl/quan-ly/dot/19";
    private static final String CLASS = ROUND + "/phan-cong/lop/2";
    private static final String FACULTY = ROUND + "/phan-cong/khoa/3";
    private static final String OPEN = ROUND + "/mo";
    private static final String TAG = "\"strong\"";
    private final FoundationAuthzPort authz = mock(FoundationAuthzPort.class);
    private final DrlAssignmentCommands commands = mock(DrlAssignmentCommands.class);
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        when(authz.checkManagement(17, DRL, "drl.round.manage")).thenReturn(AuthorizationDecision.allow());
        var controller = new DrlAssignmentController(mock(DrlAssignmentReader.class), commands, authz);
        mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new DrlProblemAdvice()).build();
    }

    @AfterEach
    void noInvalidRequestReachesTheWriteTransaction() {
        verifyNoInteractions(commands);
    }

    @Test
    void deniesAllThreeCommandsBeforeReadingPreconditionsOrInputWhenDisabled() throws Exception {
        when(authz.checkManagement(17, DRL, "drl.round.manage"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.FEATURE_DISABLED_BY_KILLSWITCH));
        for (var request : List.of(put(CLASS), put(FACULTY), post(OPEN))) {
            mvc.perform(manager(request)).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.errorCode").value("FEATURE_DISABLED_BY_KILLSWITCH"));
        }
    }

    @Test
    void requiresOneStrongTagForEveryWrite() throws Exception {
        for (var request : List.of(put(CLASS), put(FACULTY), post(OPEN))) {
            mvc.perform(manager(request)).andExpect(status().is(428))
                    .andExpect(jsonPath("$.errorCode").value("PRECONDITION_REQUIRED"));
            mvc.perform(manager(request.header(HttpHeaders.IF_MATCH, "W/\"weak\"")))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("INVALID_PRECONDITION_HEADER"));
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            lop/2|leaderStudentId|"advisorStaffId":null
            lop/2|advisorStaffId|"leaderStudentId":"17"
            lop/2|leaderStudentId|"leaderStudentId":17,"advisorStaffId":"42"
            lop/2|advisorStaffId|"leaderStudentId":null,"advisorStaffId":"0042"
            lop/2|reason|"leaderStudentId":null,"advisorStaffId":null,"reason":false
            khoa/3|representativeStaffId|"reason":"Đủ độ dài"
            khoa/3|representativeStaffId|"representativeStaffId":"9223372036854775808"
            khoa/3|actorId|"representativeStaffId":"42","actorId":"9"
            """)
    void rejectsMissingExtraOrMalformedFields(String path, String field, String body) throws Exception {
        mvc.perform(manager(put(ROUND + "/phan-cong/" + path).header(HttpHeaders.IF_MATCH, TAG)
                        .contentType(MediaType.APPLICATION_JSON).content("{" + body + "}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value(field));
    }

    @Test
    void rejectsDuplicateOrTrailingJsonAndInvalidEncoding() throws Exception {
        for (String body : List.of("{\"representativeStaffId\":\"1\",\"representativeStaffId\":\"2\"}",
                "{\"representativeStaffId\":null} {}")) {
            mvc.perform(manager(put(FACULTY).header(HttpHeaders.IF_MATCH, TAG)
                            .contentType(MediaType.APPLICATION_JSON).content(body)))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].scope").value("REQUEST"));
        }
        mvc.perform(manager(put(CLASS).header(HttpHeaders.IF_MATCH, TAG)
                        .contentType("application/json;charset=UTF-16").content("{}")))
                .andExpect(status().isUnsupportedMediaType());
        mvc.perform(manager(put(CLASS).header(HttpHeaders.IF_MATCH, TAG).contentType(MediaType.APPLICATION_JSON)
                        .content(new byte[16_385])))
                .andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.errorCode").value("PAYLOAD_TOO_LARGE"));
    }

    @Test
    void rejectsUnknownQueryParametersOnAllThreeCommands() throws Exception {
        for (var request : List.of(put(CLASS), put(FACULTY), post(OPEN))) {
            mvc.perform(manager(request.header(HttpHeaders.IF_MATCH, TAG).param("actorId", "17")))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("query"));
        }
    }

    @Test
    void rejectsEvenAnEmptyJsonObjectOrWhitespaceWhenOpening() throws Exception {
        for (String body : List.of("{}", " ", "null")) {
            mvc.perform(manager(post(OPEN).header(HttpHeaders.IF_MATCH, TAG).content(body)))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
        }
    }

    private static MockHttpServletRequestBuilder manager(MockHttpServletRequestBuilder request) {
        return request.requestAttr(FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE, new UserIdentity(17, null, 42L));
    }
}
