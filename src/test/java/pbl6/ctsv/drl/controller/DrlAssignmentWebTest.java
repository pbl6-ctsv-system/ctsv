package pbl6.ctsv.drl.controller;

import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pbl6.ctsv.drl.exception.DrlProblemAdvice;
import pbl6.ctsv.drl.service.assignment.DrlAssignmentCommands;
import pbl6.ctsv.drl.service.assignment.DrlAssignmentReader;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.drl.fixture.DrlFormWebFixture.as;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;

class DrlAssignmentWebTest {
    private static final String ROUND = "/api/ctsv/drl/quan-ly/dot/19";
    private static final String OVERVIEW = ROUND + "/phan-cong";
    private static final String OPTIONS = OVERVIEW + "/lua-chon";
    private static final String CLASS = OVERVIEW + "/lop/2";
    private static final String FACULTY = OVERVIEW + "/khoa/3";
    private static final String OPEN = ROUND + "/mo";
    private static final String TAG = "\"strong\"";
    private final FoundationAuthzPort authz = mock(FoundationAuthzPort.class);
    private final DrlAssignmentReader reader = mock(DrlAssignmentReader.class);
    private final DrlAssignmentCommands commands = mock(DrlAssignmentCommands.class);
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        when(authz.checkManagement(17, DRL, "drl.round.manage")).thenReturn(AuthorizationDecision.allow());
        var controller = new DrlAssignmentController(reader, commands, authz);
        mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new DrlProblemAdvice()).build();
    }

    @AfterEach
    void noInvalidRequestReachesApplicationServices() {
        verifyNoInteractions(reader, commands);
    }

    @Test
    void deniesAllThreeCommandsBeforeReadingPreconditionsOrInputWhenDisabled() throws Exception {
        when(authz.checkManagement(17, DRL, "drl.round.manage"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.FEATURE_DISABLED_BY_KILLSWITCH));
        for (var request : List.of(put(CLASS), put(FACULTY), post(OPEN))) {
            mvc.perform(as(17, request)).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.errorCode").value("FEATURE_DISABLED_BY_KILLSWITCH"));
        }
    }

    @Test
    void requiresOneStrongTagForEveryWrite() throws Exception {
        for (var request : List.of(put(CLASS), put(FACULTY), post(OPEN))) {
            mvc.perform(as(17, request)).andExpect(status().is(428))
                    .andExpect(jsonPath("$.errorCode").value("PRECONDITION_REQUIRED"));
            mvc.perform(as(17, request.header(HttpHeaders.IF_MATCH, "W/\"weak\"")))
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
        mvc.perform(as(17, put(ROUND + "/phan-cong/" + path).header(HttpHeaders.IF_MATCH, TAG)
                        .contentType(MediaType.APPLICATION_JSON).content("{" + body + "}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value(field));
    }

    @Test
    void rejectsDuplicateOrTrailingJsonAndInvalidEncoding() throws Exception {
        for (String body : List.of("{\"representativeStaffId\":\"1\",\"representativeStaffId\":\"2\"}",
                "{\"representativeStaffId\":null} {}")) {
            mvc.perform(as(17, put(FACULTY).header(HttpHeaders.IF_MATCH, TAG)
                            .contentType(MediaType.APPLICATION_JSON).content(body)))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].scope").value("REQUEST"));
        }
        mvc.perform(as(17, put(CLASS).header(HttpHeaders.IF_MATCH, TAG)
                        .contentType("application/json;charset=UTF-16").content("{}")))
                .andExpect(status().isUnsupportedMediaType());
        mvc.perform(as(17, put(CLASS).header(HttpHeaders.IF_MATCH, TAG).contentType(MediaType.APPLICATION_JSON)
                        .content(new byte[16_385])))
                .andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.errorCode").value("PAYLOAD_TOO_LARGE"));
    }

    @Test
    void rejectsUnknownQueryParametersOnAllThreeCommands() throws Exception {
        for (var request : List.of(put(CLASS), put(FACULTY), post(OPEN))) {
            mvc.perform(as(17, request.header(HttpHeaders.IF_MATCH, TAG).param("actorId", "17")))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("query"));
        }
    }

    @Test
    void rejectsEvenAnEmptyJsonObjectOrWhitespaceWhenOpening() throws Exception {
        for (String body : List.of("{}", " ", "null")) {
            mvc.perform(as(17, post(OPEN).header(HttpHeaders.IF_MATCH, TAG).content(body)))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
        }
    }

    @Test
    void rejectsWildcardOrDuplicateIfMatchAndMissingIdentityOrRevokedGrant() throws Exception {
        for (var request : List.of(put(CLASS), put(FACULTY), post(OPEN))) {
            mvc.perform(as(17, request.header(HttpHeaders.IF_MATCH, "*")))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("INVALID_PRECONDITION_HEADER"));
        }
        mvc.perform(as(17, post(OPEN).header(HttpHeaders.IF_MATCH, TAG).header(HttpHeaders.IF_MATCH, "\"other\"")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_PRECONDITION_HEADER"));
        mvc.perform(get(OVERVIEW)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
        when(authz.checkManagement(17, DRL, "drl.round.manage"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED));
        mvc.perform(as(17, get(OVERVIEW))).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PERMISSION_REVOKED_OR_CHANGED"))
                .andExpect(jsonPath("$.authzAction").value("RELOAD_CAPABILITIES"));
    }

    @Test
    void rejectsUnknownQueryAndInvalidAdvisorScopeOrPathIdsOnReadEndpoints() throws Exception {
        for (var request : List.of(get(OVERVIEW), get(CLASS), get(FACULTY))) {
            mvc.perform(as(17, request.param("extra", "1")))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("query"));
        }
        mvc.perform(as(17, get(OPTIONS).param("role", "LEADER").param("classRoundId", "2")
                        .param("advisorScope", "ALL_FACULTIES")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("advisorScope"));
        mvc.perform(as(17, get(OPTIONS).param("role", "REPRESENTATIVE").param("facultyRoundId", "3")
                        .param("advisorScope", "MANAGING_FACULTY")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("advisorScope"));
        mvc.perform(as(17, get(OPTIONS).param("role", "ADVISOR").param("classRoundId", "2")
                        .param("advisorScope", "SAME_FACULTY")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("advisorScope"));
        mvc.perform(as(17, get(ROUND + "/phan-cong/lop/0"))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("classRoundId"));
        mvc.perform(as(17, get(ROUND + "/phan-cong/khoa/-1"))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("facultyRoundId"));
    }
}
